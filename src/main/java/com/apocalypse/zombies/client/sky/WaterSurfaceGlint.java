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
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 6.9.0 水面反光 —— 在自然水面上自绘一层太阳/月亮波光与天空反光（纯客户端演出层，
 * 不写世界数据、不发网络包、无 Mixin）。
 *
 * <p><b>为什么自绘而不是换水贴图：</b>1.20.1 的水由 {@code LiquidBlockRenderer} 用
 * {@code minecraft:block/water_still} 出网格，贴图在资源栈里被本实例的原版/程序员艺术包
 * 盖住（{@code mod_resources} 优先级最低），换不了；水贴图 alpha 也不能从渲染阶段改。
 * 所以「反光」只能叠在原版水面之上：本类在 {@code AFTER_TRANSLUCENT_BLOCKS}（半透明
 * 层刚画完、水体已写入深度）沿缓存的水面方块画两层加性 quad ——</p>
 * <ul>
 *   <li><b>天空反光</b>：不带贴图、只用顶点色的低 alpha 掠射层，颜色取
 *       {@code level.getSkyColor}，按视线与水面夹角（菲涅耳式）增强 —— 越贴近水面看，
 *       水越像镜面映着天色；</li>
 *   <li><b>日月波光</b>：{@code water_glint.png}（`tools/env_water_glint.py` 烘的可平铺
 *       碎光）在世界锚定的 UV 上滚动，亮度按「视线经水面反射后与日月方向的对齐度」+
 *       平滑明灭调制 —— 太阳/月亮在水面拉出一条亮路，正是肉眼认「反光」的特征。</li>
 * </ul>
 *
 * <p><b>水面从哪来：</b>不做逐帧体素扫描。每 {@link #SCAN_INTERVAL} tick（或相机移动
 * 超过几格）用 {@code Heightmap.Types.WORLD_SURFACE} 在半径 {@link #SCAN_RADIUS} 内取
 * 每列最高块，只有「该块是水 + 正上方是空气」才收进缓存（水面高度用
 * {@code FluidState#getHeight} 在扫描时一并算好）。这样洞穴水、树冠下的水、玻璃缸里的水
 * 都不会出波光；每帧只剩读缓存、算顶点。</p>
 *
 * <p><b>坐标与状态：</b>与 {@link SmoothClouds} 同一套写法 —— 事件 PoseStack 只带相机
 * 旋转，顶点用相机相对 XZ + 绝对 Y，UV 锚定世界坐标（减整数个贴图周期，避免大坐标
 * 精度丢失）。深度只测不写（水体与地形已经写了深度，波光不会浮到前景物体上），
 * 加性混合（SRC_ALPHA × ONE），画完恢复混合/深度/剔除状态。</p>
 *
 * <p><b>开关与边界：</b>{@code sky.realistic_sky_effects} + {@code sky.water_reflections}；
 * 亮度随昼夜（太阳/月亮方位）、雨势、雷暴衰减，距离 24→40 格平滑淡出（与缓存半径一致，边界处 alpha 已到 0）。只在自然天空
 * 维度（非轨道维度）；相机在水下时整层跳过（水下看到的是水面背面，不该有太阳亮路）。
 * 性能上缓存最多 {@link #MAX_SURFACES} 个水面方块、每 {@link #SCAN_INTERVAL} tick 重建一次；每帧约
 * 2×N 个 quad（N 通常几百到几千），Tesselator 共享 builder，渲染路径零分配。</p>
 */
@Mod.EventBusSubscriber(modid = ApocalypseZombies.MOD_ID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class WaterSurfaceGlint {

    /** 可平铺的碎光贴图：白点 + 极淡的大尺度底纹（烘制脚本见 tools/env_water_glint.py）。
     *  两参构造器而非 fromNamespaceAndPath：网易端运行时没有 1.19.3 的便捷静态（见 RLs）。 */
    private static final ResourceLocation GLINT_TEXTURE =
            new ResourceLocation(ApocalypseZombies.MOD_ID,
                    "textures/environment/water_glint.png");

    /** 水面缓存半径（格）：太大的海面一次扫描太贵，56 格的淡出距离也刚好盖住。 */
    private static final int SCAN_RADIUS = 40;
    private static final int SCAN_RADIUS_SQ = SCAN_RADIUS * SCAN_RADIUS;
    /** 两次扫描间隔（tick）：水面变化慢，1 秒一次足够；移动超过 6 格会提前重建。 */
    private static final int SCAN_INTERVAL = 20;
    /** 缓存上限（方块）：同时确保一帧的顶点量可控。 */
    private static final int MAX_SURFACES = 8192;

    /** 波光最近/最远可见距离（格）：近处满强度，56 格外完全淡出。 */
    private static final float FADE_NEAR = 24.0F;
    private static final float FADE_FAR = 40.0F;
    /** 碎光贴图的世界周期（格）：8 格一循环，单颗碎光约 0.1~0.2 格。 */
    private static final float UV_TILE = 8.0F;
    /** 贴图漂移速度（格/tick）：两层不同速度模拟风与水面纹理的相对流动。 */
    private static final float WIND_U = 0.010F;
    private static final float WIND_V = 0.006F;
    /** 掠射天空反光的最大 alpha（加性，实际观感更低）。 */
    private static final float SHEEN_MAX = 0.22F;
    /** 日月波光的最大 alpha（贴图大部分是透明的，只有碎光点亮）。 */
    private static final float GLINT_MAX = 0.72F;

    /** 缓存：水面方块位置（BlockPos.asLong）与扫描时算好的水面世界高度。 */
    private static long[] surfaces = new long[0];
    private static float[] surfaceYs = new float[0];
    private static int surfaceCount;

    private static int scanTimer;
    private static double scanX = Double.NaN;
    private static double scanY;
    private static double scanZ;

    private WaterSurfaceGlint() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || !inVanillaSkyDimension(level)) {
            return;
        }
        if (!ClientConfig.REALISTIC_SKY_EFFECTS.get() || !ClientConfig.SKY_WATER_REFLECTIONS.get()) {
            return;
        }
        Camera camera = event.getCamera();
        if (camera.getFluidInCamera() == FogType.WATER) {
            return;
        }
        Vec3 cam = camera.getPosition();
        updateCache(level, cam);
        if (surfaceCount == 0) {
            return;
        }
        render(event.getPoseStack(), level, camera, event.getPartialTick());
    }

    /**
     * 每 {@link #SCAN_INTERVAL} tick（或相机移动超过阈值）重建一次水面缓存：只收「最高块是水、头顶是空气」
     * 的列，水面高度当场算好，渲染阶段不再查流体。
     */
    private static void updateCache(ClientLevel level, Vec3 cam) {
        boolean moved = Double.isNaN(scanX)
                || Math.abs(cam.x - scanX) > 6.0D
                || Math.abs(cam.z - scanZ) > 6.0D
                || Math.abs(cam.y - scanY) > 8.0D;
        if (!moved && --scanTimer > 0) {
            return;
        }
        scanTimer = SCAN_INTERVAL;
        scanX = cam.x;
        scanY = cam.y;
        scanZ = cam.z;

        if (surfaces.length < MAX_SURFACES) {
            surfaces = new long[MAX_SURFACES];
            surfaceYs = new float[MAX_SURFACES];
        }
        int centerX = Mth.floor(cam.x);
        int centerZ = Mth.floor(cam.z);
        int minY = Mth.floor(cam.y) - 48;
        int maxY = Mth.floor(cam.y) + 12;

        int found = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        scan:
        for (int dz = -SCAN_RADIUS; dz <= SCAN_RADIUS; ++dz) {
            for (int dx = -SCAN_RADIUS; dx <= SCAN_RADIUS; ++dx) {
                if (dx * dx + dz * dz > SCAN_RADIUS_SQ) {
                    continue;
                }
                int x = centerX + dx;
                int z = centerZ + dz;
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    continue;
                }
                int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                if (y < minY || y > maxY) {
                    continue;
                }
                cursor.set(x, y, z);
                FluidState fluid = level.getFluidState(cursor);
                if (fluid.isEmpty() || !fluid.is(FluidTags.WATER)) {
                    continue;
                }
                if (!level.getBlockState(cursor.above()).isAir()) {
                    continue;
                }
                float height = fluid.getHeight(level, cursor);
                if (height <= 0.0F) {
                    continue;
                }
                surfaces[found] = cursor.asLong();
                surfaceYs[found] = y + height;
                if (++found >= MAX_SURFACES) {
                    break scan;
                }
            }
        }
        surfaceCount = found;
    }

    private static void render(PoseStack pose, ClientLevel level, Camera camera, float partialTick) {
        Vec3 cam = camera.getPosition();
        Vector3f look = camera.getLookVector();
        double time = level.getGameTime() + partialTick;

        float rain = level.getRainLevel(partialTick);
        float thunder = level.getThunderLevel(partialTick);
        float strength = (1.0F - 0.60F * rain) * (1.0F - 0.30F * thunder);

        float sunAngle = level.getSunAngle(partialTick);
        float sunHeight = Mth.cos(sunAngle);                    // 太阳方向的 Y 分量
        boolean day = sunHeight > 0.0F;
        float lightHeight = Mth.clamp(day ? sunHeight : -sunHeight, 0.0F, 1.0F);
        float lightGain = (day ? 0.35F + 0.65F * lightHeight : 0.18F + 0.42F * lightHeight)
                * strength;
        // 指向日月（等长单位向量）：太阳 = (-sin, cos, 0)，月亮是它的反向。
        Vector3f light = day
                ? new Vector3f(-Mth.sin(sunAngle), sunHeight, 0.0F)
                : new Vector3f(Mth.sin(sunAngle), -sunHeight, 0.0F);
        // 低太阳偏金、正午偏白；夜里月光冷蓝。
        float warm = 1.0F - lightHeight;
        Vector3f glintTint = day
                ? new Vector3f(1.0F, 0.95F - 0.18F * warm, 0.82F - 0.34F * warm)
                : new Vector3f(0.60F, 0.72F, 1.0F);

        Vec3 sky = level.getSkyColor(cam, partialTick);
        float sheenR = (float) Math.min(1.0D, sky.x * 1.7D + 0.06D);
        float sheenG = (float) Math.min(1.0D, sky.y * 1.7D + 0.06D);
        float sheenB = (float) Math.min(1.0D, sky.z * 1.7D + 0.06D);

        pose.pushPose();
        Matrix4f matrix = pose.last().pose();
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        drawSheen(matrix, cam, look, sheenR, sheenG, sheenB, strength);
        drawGlint(matrix, cam, look, light, glintTint, lightGain, time);

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        pose.popPose();
    }

    /** 掠射天空反光：无贴图，纯顶点色，越平视水面越亮。 */
    private static void drawSheen(Matrix4f matrix, Vec3 cam, Vector3f look,
                                  float r, float g, float b, float strength) {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buffer = tesselator.getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        for (int i = 0; i < surfaceCount; ++i) {
            long packed = surfaces[i];
            double x = BlockPos.getX(packed);
            double z = BlockPos.getZ(packed);
            float y = surfaceYs[i] + 0.02F;
            if (behind(cam, look, x, z, y)) {
                continue;
            }
            float a00 = sheenAlpha(cam, x, z, y, strength);
            float a10 = sheenAlpha(cam, x + 1.0D, z, y, strength);
            float a11 = sheenAlpha(cam, x + 1.0D, z + 1.0D, y, strength);
            float a01 = sheenAlpha(cam, x, z + 1.0D, y, strength);
            buffer.vertex(matrix, (float) (x - cam.x), y, (float) (z + 1.0D - cam.z))
                    .color(r, g, b, a01).endVertex();
            buffer.vertex(matrix, (float) (x + 1.0D - cam.x), y, (float) (z + 1.0D - cam.z))
                    .color(r, g, b, a11).endVertex();
            buffer.vertex(matrix, (float) (x + 1.0D - cam.x), y, (float) (z - cam.z))
                    .color(r, g, b, a10).endVertex();
            buffer.vertex(matrix, (float) (x - cam.x), y, (float) (z - cam.z))
                    .color(r, g, b, a00).endVertex();
        }
        tesselator.end();
    }

    /** 日月波光：碎光贴图 + 反射方向对齐度（逐顶点插值，块与块之间连续）。 */
    private static void drawGlint(Matrix4f matrix, Vec3 cam, Vector3f look, Vector3f light,
                                  Vector3f tint, float gain, double time) {
        if (gain <= 0.01F) {
            return;
        }
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, GLINT_TEXTURE);

        double windU = time * WIND_U;
        double windV = time * WIND_V;
        double baseU = Math.floor((cam.x + windU) / UV_TILE) * UV_TILE;
        double baseV = Math.floor((cam.z + windV) / UV_TILE) * UV_TILE;

        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buffer = tesselator.getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);

        for (int i = 0; i < surfaceCount; ++i) {
            long packed = surfaces[i];
            double x = BlockPos.getX(packed);
            double z = BlockPos.getZ(packed);
            float y = surfaceYs[i] + 0.02F;
            if (behind(cam, look, x, z, y)) {
                continue;
            }
            // 明灭按顶点用连续函数取（不是逐块随机相位），相邻方块间平滑过渡，
            // 远处海面不会出现方块状的亮度台阶。
            float t00 = twinkle(x, z, time);
            float t10 = twinkle(x + 1.0D, z, time);
            float t11 = twinkle(x + 1.0D, z + 1.0D, time);
            float t01 = twinkle(x, z + 1.0D, time);

            float a00 = glintAlpha(cam, x, z, y, light) * gain * t00;
            float a10 = glintAlpha(cam, x + 1.0D, z, y, light) * gain * t10;
            float a11 = glintAlpha(cam, x + 1.0D, z + 1.0D, y, light) * gain * t11;
            float a01 = glintAlpha(cam, x, z + 1.0D, y, light) * gain * t01;

            float u0 = (float) ((x + windU - baseU) / UV_TILE);
            float u1 = (float) ((x + 1.0D + windU - baseU) / UV_TILE);
            float v0 = (float) ((z + windV - baseV) / UV_TILE);
            float v1 = (float) ((z + 1.0D + windV - baseV) / UV_TILE);

            buffer.vertex(matrix, (float) (x - cam.x), y, (float) (z + 1.0D - cam.z))
                    .uv(u0, v1).color(tint.x, tint.y, tint.z, a01).endVertex();
            buffer.vertex(matrix, (float) (x + 1.0D - cam.x), y, (float) (z + 1.0D - cam.z))
                    .uv(u1, v1).color(tint.x, tint.y, tint.z, a11).endVertex();
            buffer.vertex(matrix, (float) (x + 1.0D - cam.x), y, (float) (z - cam.z))
                    .uv(u1, v0).color(tint.x, tint.y, tint.z, a10).endVertex();
            buffer.vertex(matrix, (float) (x - cam.x), y, (float) (z - cam.z))
                    .uv(u0, v0).color(tint.x, tint.y, tint.z, a00).endVertex();
        }
        tesselator.end();
    }

    /** 掠射反光 alpha：视线越接近平行水面（|垂直分量| 越小）越亮。 */
    private static float sheenAlpha(Vec3 cam, double wx, double wz, float y, float strength) {
        double dx = wx - cam.x;
        double dy = y - cam.y;
        double dz = wz - cam.z;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 0.01D) {
            return 0.0F;
        }
        float fade = fade(dist);
        if (fade <= 0.0F) {
            return 0.0F;
        }
        double grazing = 1.0D - Math.abs(dy) / dist;
        grazing *= grazing;
        return SHEEN_MAX * strength * (float) grazing * fade;
    }

    /** 日月波光 alpha：视线关于水面法线的反射方向与日月方向越对齐越亮（exp 48 + 宽瓣 8）。 */
    private static float glintAlpha(Vec3 cam, double wx, double wz, float y, Vector3f light) {
        double dx = wx - cam.x;
        double dy = y - cam.y;
        double dz = wz - cam.z;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 0.01D) {
            return 0.0F;
        }
        float fade = fade(dist);
        if (fade <= 0.0F) {
            return 0.0F;
        }
        // 反射方向 R = (dx, -dy, dz)/dist，与指向日月的光方向点乘。
        double dot = (dx * light.x - dy * light.y + dz * light.z) / dist;
        if (dot <= 0.0D) {
            return 0.0F;
        }
        float v = (float) dot;
        float v2 = v * v;
        float v4 = v2 * v2;
        float v8 = v4 * v4;
        float v16 = v8 * v8;
        float narrow = v16 * v16 * v16;                  // v^48
        float wide = v8 * 0.06F;                        // 宽瓣，让亮路有厚度
        return GLINT_MAX * (narrow + wide) * fade;
    }

    private static float fade(double dist) {
        if (dist >= FADE_FAR) {
            return 0.0F;
        }
        float t = (float) ((FADE_FAR - dist) / (FADE_FAR - FADE_NEAR));
        t = Mth.clamp(t, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    /** 相机背后 / 远到淡出之外的整块水面直接跳过，节省顶点与三角。 */
    private static boolean behind(Vec3 cam, Vector3f look, double x, double z, float y) {
        double cx = x + 0.5D - cam.x;
        double cz = z + 0.5D - cam.z;
        if (cx * cx + cz * cz > FADE_FAR * FADE_FAR) {
            return true;
        }
        double cy = y - cam.y;
        return cx * look.x() + cy * look.y() + cz * look.z() < -8.0D;
    }

    /** 平滑的世界空间明灭：波长约 7–11 格、随时间漂移，顶点间连续（整片海面一起呼吸）。 */
    private static float twinkle(double wx, double wz, double time) {
        return 0.62F + 0.38F * Mth.sin((float) wx * 0.55F + (float) wz * 0.83F
                + (float) time * 0.08F);
    }

    /** 只在「自然天空」维度生效（与 SkyWeatherEffects 同一套门槛：下界/末地/轨道维度不碰）。 */
    private static boolean inVanillaSkyDimension(ClientLevel level) {
        return level.dimensionType().natural()
                && !level.dimension().equals(OrbitDimension.LEVEL);
    }
}
