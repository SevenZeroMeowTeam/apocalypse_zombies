package com.apocalypse.zombies.client.sky;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.client.ClientConfig;
import com.apocalypse.zombies.orbit.OrbitDimension;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * 6.6.0 平滑蓬松云 —— 云海平面渲染器（纯客户端演出层：不写世界数据、不发网络包、无 Mixin）。
 *
 * <p><b>为什么原版云一定是方块云：</b>1.20.1 原版 {@code renderClouds} 把 clouds.png 的
 * <b>每格纹素</b>变成 12×12×4 的方块单元格（FANCY 还有 0.9/0.7/0.8 明暗的侧壁，FAST 连
 * 侧壁都没有）—— 方块感来自渲染路径本身，贴图换成照片蓬松云也一样是「像素块拼的」。
 * 所以 6.6.0 不再修贴图，直接换渲染路径：{@link SkyTextureOverrides} 的平滑模式给原版
 * 云槽位装一张<b>全透明</b>贴图（原版照常建网格，但每个片元 alpha&lt;0.1 全部 discard，
 * 一个单元格都画不出来），云海由本类整张画。</p>
 *
 * <p><b>画的是什么：</b>一张世界锚定的水平云海平面（网格化的巨大 quad 群，REPEAT 采样
 * 蓬松贴图 {@code clouds_fluffy.png}）。云形不再被格子化，双线性 + 软 alpha 边缘 =
 * 平滑蓬松；体积感（受光顶面亮 / 云底暗 / 羽缘灰蓝）烘焙在贴图 RGB 里，
 * {@code tools/env_clouds_smooth.py} 烘焙。</p>
 *
 * <p><b>挂在哪个阶段：</b>{@code RenderLevelStageEvent.Stage.AFTER_PARTICLES} —— 1.20.1
 * 的 {@code LevelRenderer.renderLevel} 两个画质分支都在粒子之后、<b>原版 clouds 块之前</b>
 * 派发这个阶段，所以雨/雪仍在云海之后画（雨丝叠在云前），而华丽画质下该阶段仍处于
 * {@code PARTICLES_TARGET} 里 —— 云海与粒子同层合成，不碰 {@code CLOUDS_TARGET} /
 * {@code WEATHER_TARGET}。</p>
 *
 * <p><b>清掉原版 / Embeddium 的方块云：</b>只把原版云槽位换成透明贴图<b>不够</b> ——
 * Embeddium（Sodium 系）有自己的 {@code CloudRenderer}，它重载贴图时直接读
 * {@code ResourceManager} 里的真实 {@code clouds.png}，根本不经过 {@code TextureManager}，
 * 于是方块云照画不误。这里改用渲染阶段本身：{@code AFTER_PARTICLES} 在
 * {@code LevelRenderer.renderLevel} 的 {@code getCloudsType() != OFF} 判断<b>之前</b>，
 * 把本帧的云质量临时报成 {@code OFF}，紧接着的云阶段（原版和 Embeddium 共用同一个判断）
 * 整段跳过；{@code AFTER_WEATHER} 再按帧把用户真实设置还回去。用户自己设成 OFF 时
 * 连云海也不画。全程只碰 {@code OptionInstance} 的运行时值，不写配置文件。</p>
 *
 * <p><b>坐标系：</b>该阶段的事件 {@code PoseStack} = 相机<b>旋转</b>（无平移），GL applied
 * modelview 为恒等 —— 与 {@code SkyWeatherEffects#renderHalo} 同一套写法：顶点用
 * <b>相机相对</b>坐标（XZ 是本地偏移，±{@link #PLANE_EXTENT}，Y 是绝对云高），矩阵把
 * 相机旋转烘进顶点，平面始终围着相机；UV 取「相机 + 本地偏移 + 风」的世界坐标，
 * 每帧只减一个整数贴图周期（{@link #drawLayer}），云形因此钉在世界里，且跨周期边界的
 * quad 不会像逐顶点取模那样被拉成一整条贴图。</p>
 *
 * <p><b>shader 与雾：</b>用原版云同一个 {@code position_tex_color_normal}（自带
 * FogStart/FogEnd/FogColor + fragment 里的 {@code linear_fog}）—— 云海地平线自动融进
 * 雾色，行为与原版云完全一致；{@code FogRenderer.levelFogColor()} 补雾色 uniform
 * （原版 {@code renderClouds} 也是这么干的），FogStart/End/Shape 沿用当前关卡雾
 * （FOG_TERRAIN，含 SkyWeatherEffects 的雨雾收紧）。</p>
 *
 * <p><b>染色与雨：</b>基础色 = {@code ClientLevel.getCloudColor(partialTick)} —— 与原版云
 * 同一套昼夜/雨势染色（正午白、夜晚深蓝灰、雨天压暗）。雨势上升时晴天层交叉淡出，
 * 阴雨云毯（{@code clouds_overcast.png}，覆盖 ~88% 的大团软层毯）交叉淡入，整层随
 * rainLevel 下沉 {@link #STORM_DIP}——暴雨云压低，风暴压迫感；两层漂移速度不同产生
 * 视差。对雷暴的进一步压暗走 SkyWeatherEffects 的雾/分级层，不在这里重复。</p>
 *
 * <p><b>状态卫生：</b>进出场状态保存/恢复沿用 renderHalo 的同一套写法；深度<b>只测不写</b>
 * （depthMask(false)）—— 云与云两层之间不会 z-fighting，地形（山峰穿过云面）照常
 * 通过深度测试遮挡云；disableCull 双面渲染，云下云上（鞘翅飞行）都看得见。</p>
 *
 * <p><b>开关与边界：</b>{@code sky.realistic_sky_effects} + {@code sky.texture_override} +
 * {@code sky.smooth_clouds} 三开关齐备且 SkyTextureOverrides 平滑模式已生效才画；
 * 视频设置里云质量 = OFF 时尊重用户不画（此时也不会临时改云设置）；维度门槛同
 * SkyWeatherEffects（{@code natural()} 且非轨道维度）。性能上每帧重建约 2×576 个 quad
 * （约 4600 顶点），Tesselator 共享 builder，零分配路径。</p>
 */
@Mod.EventBusSubscriber(modid = ApocalypseZombies.MOD_ID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SmoothClouds {

    /** 云海平面半径（格）：雾距上限约 renderDistance*16，3072 保证最远片元已完全融进雾色。 */
    private static final float PLANE_EXTENT = 3072.0F;
    /** 网格单元（格）：256 格一格，linear_fog 的逐顶点距离插值在这个尺度上足够平滑。 */
    private static final float CELL = 256.0F;
    /** 主层贴图周期（格）：1024 格一个循环，云团 ~340 格宽 —— 真实积云的量级。 */
    private static final float TILE_FLUFFY = 1024.0F;
    /** 阴雨层贴图周期（格）：细一圈，两层速度与尺度都不同 → 视差层次。 */
    private static final float TILE_OVERCAST = 640.0F;
    /** 云层整体不透明度（原版恒定 0.8；贴图自带软边与薄雾垫底，稍高一点点）。 */
    private static final float BASE_ALPHA = 0.85F;
    /** 风速（格/秒）：大尺度云团漂移太快会显得假，略慢于原版云的 7.2 格/秒。 */
    private static final float WIND_X = 0.10F;
    private static final float WIND_Z = 0.024F;
    /** 阴雨层风速系数（与主层不同步 → 层间视差）。 */
    private static final float WIND_OVERCAST = 0.55F;
    /** 雨势=1 时云海下沉量（格）：192 → 168，暴雨云压低的风暴压迫感。 */
    private static final float STORM_DIP = 24.0F;
    /** 阴雨层相对主层的抬起量（格）：层级间隙 + 深度不写，双层绝不打架。 */
    private static final float OVERCAST_LIFT = 1.5F;
    /** 阴雨层相对主层的额外压暗（叠在 getCloudColor 的雨势压暗之上，云毯更重）。 */
    private static final float OVERCAST_DIM = 0.88F;

    /** 本帧临时改成 OFF 之前的真实云质量；非 null = AFTER_WEATHER 必须还回去。 */
    private static CloudStatus suppressedClouds;

    private SmoothClouds() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            restoreClouds();
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || !inVanillaSkyDimension(level)) {
            return;
        }
        // 三开关齐备（总开关 / 槽位强装 / 平滑云）且平滑模式真的已生效（原版槽位 = 全透明）。
        if (!ClientConfig.REALISTIC_SKY_EFFECTS.get() || !ClientConfig.SKY_TEXTURE_OVERRIDE.get()
                || !ClientConfig.SKY_SMOOTH_CLOUDS.get()
                || !SkyTextureOverrides.smoothCloudsActive()) {
            return;
        }
        float cloudHeight = level.effects().getCloudHeight();
        if (Float.isNaN(cloudHeight)) {
            return;    // 无云维度的兜底（natural 维度之外已在 inVanillaSkyDimension 排除）
        }
        // 尊重用户视频设置：云质量 = OFF 就是不要云（F3 里切 OFF 也能快速对照原版）。
        CloudStatus actual = minecraft.options.getCloudsType();
        if (suppressedClouds == null) {
            if (actual == CloudStatus.OFF) {
                return;
            }
            suppressedClouds = actual;
        } else if (actual != CloudStatus.OFF) {
            // 上一帧没等到 AFTER_WEATHER（异常路径留下的 OFF），以当前真实值为准。
            suppressedClouds = actual;
        }
        // 紧随其后的云阶段只认原版那个 OFF 判断 —— 原版方块云与 Embeddium 的自绘云一起让路，
        // 本类画的云海是这段时间里唯一的云。
        minecraft.options.cloudStatus().set(CloudStatus.OFF);
        render(event.getPoseStack(), level, event.getCamera(), cloudHeight, event.getPartialTick());
    }

    /** 云阶段结束后把用户真实云设置还回去（每帧调用，没压制过就什么都不做）。 */
    private static void restoreClouds() {
        if (suppressedClouds == null) {
            return;
        }
        Minecraft.getInstance().options.cloudStatus().set(suppressedClouds);
        suppressedClouds = null;
    }

    private static void render(PoseStack pose, ClientLevel level, Camera camera,
                               float cloudHeight, float partialTick) {
        float rain = level.getRainLevel(partialTick);
        Vec3 tint = level.getCloudColor(partialTick);      // 原版同款昼夜/雨势云染色
        Vec3 cam = camera.getPosition();
        double time = level.getGameTime() + partialTick;   // 与原版云同源的时间轴（漂移用）

        float baseY = cloudHeight - rain * STORM_DIP;
        float alphaFluffy = BASE_ALPHA * (1.0F - rain);    // 雨越大晴天层越淡
        float alphaOvercast = BASE_ALPHA * rain;           // 阴雨云毯随雨势淡入

        pose.pushPose();                                   // 顶点是相机相对坐标，矩阵只带旋转
        Matrix4f matrix = pose.last().pose();

        // 进出场状态沿用 renderHalo 的写法；混合与原版云同一组（vanilla renderClouds 同款）。
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);                     // 只测不写：双层不打架，地形照常遮挡
        RenderSystem.disableCull();                        // 双面：云下 / 鞘翅在云上都看得见
        RenderSystem.setShader(GameRenderer::getPositionTexColorNormalShader);
        FogRenderer.levelFogColor();                       // 原版 renderClouds 同款：装雾色 uniform

        if (alphaFluffy > 0.04F) {
            drawLayer(matrix, cam.x, cam.z, baseY, alphaFluffy, tint,
                    time, 1.0F, SkyTextureOverrides.OURS_FLUFFY, TILE_FLUFFY);
        }
        if (alphaOvercast > 0.04F) {
            Vec3 dim = new Vec3(tint.x * OVERCAST_DIM, tint.y * OVERCAST_DIM,
                    tint.z * OVERCAST_DIM);
            drawLayer(matrix, cam.x, cam.z, baseY + OVERCAST_LIFT, alphaOvercast, dim,
                    time, WIND_OVERCAST, SkyTextureOverrides.OURS_OVERCAST, TILE_OVERCAST);
        }

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        pose.popPose();
    }

    /** 画一层云海：以相机为中心的 CELL 网格平面，REPEAT 采样云贴图，UV 锚定世界坐标。 */
    private static void drawLayer(Matrix4f matrix, double camX, double camZ, float y, float alpha,
                                  Vec3 tint, double time, float windScale, ResourceLocation texture,
                                  float tile) {
        double windX = time * WIND_X * windScale;
        double windZ = time * WIND_Z * windScale;
        // 只把「相机 + 风」对齐到整数个贴图周期，UV 保持连续（范围只有 ±几周期，
        // float 精度绰绰有余）。逐顶点再取模会让跨周期边界的 quad 正反插值一整条贴图。
        double baseU = Math.floor((camX + windX) / tile) * tile;
        double baseV = Math.floor((camZ + windZ) / tile) * tile;

        RenderSystem.setShaderTexture(0, texture);

        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buffer = tesselator.getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        int cells = (int) (PLANE_EXTENT / CELL);           // 3072/256 = 12 → 24×24 = 576 quads
        for (int gx = -cells; gx < cells; ++gx) {
            float x0 = gx * CELL;
            float x1 = x0 + CELL;
            double u0 = (camX + x0 + windX - baseU) / tile;
            double u1 = (camX + x1 + windX - baseU) / tile;
            for (int gz = -cells; gz < cells; ++gz) {
                float z0 = gz * CELL;
                float z1 = z0 + CELL;
                double v0 = (camZ + z0 + windZ - baseV) / tile;
                double v1 = (camZ + z1 + windZ - baseV) / tile;
                quad(buffer, matrix, x0, x1, y, z0, z1, u0, u1, v0, v1, tint, alpha);
            }
        }
        tesselator.end();
    }

    /** 一个网格 quad（双面，disableCull 下绕向无所谓）。顶点 Y 是绝对云高。 */
    private static void quad(BufferBuilder buffer, Matrix4f matrix, float x0, float x1, float y,
                             float z0, float z1, double u0, double u1, double v0, double v1,
                             Vec3 tint, float alpha) {
        float r = (float) tint.x;
        float g = (float) tint.y;
        float b = (float) tint.z;
        buffer.vertex(matrix, x0, y, z1).uv((float) u0, (float) v1)
                .color(r, g, b, alpha).normal(0.0F, 1.0F, 0.0F).endVertex();
        buffer.vertex(matrix, x1, y, z1).uv((float) u1, (float) v1)
                .color(r, g, b, alpha).normal(0.0F, 1.0F, 0.0F).endVertex();
        buffer.vertex(matrix, x1, y, z0).uv((float) u1, (float) v0)
                .color(r, g, b, alpha).normal(0.0F, 1.0F, 0.0F).endVertex();
        buffer.vertex(matrix, x0, y, z0).uv((float) u0, (float) v0)
                .color(r, g, b, alpha).normal(0.0F, 1.0F, 0.0F).endVertex();
    }

    /** 只在「自然天空」维度生效（与 SkyWeatherEffects 同一套门槛：下界/末地/轨道维度不碰）。 */
    private static boolean inVanillaSkyDimension(ClientLevel level) {
        return level.dimensionType().natural()
                && !level.dimension().equals(OrbitDimension.LEVEL);
    }
}
