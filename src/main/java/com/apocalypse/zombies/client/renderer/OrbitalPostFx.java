package com.apocalypse.zombies.client.renderer;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.client.OrbitalStrikeClientState;
import com.apocalypse.zombies.orbital.OrbitalStrikeMode;
import com.apocalypse.zombies.orbital.engine.StrikeProtocols;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EffectInstance;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.core.BlockPos;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * 一条轻量后处理链（v4.0.3）：把世界画面先画进 swap，再用
 * {@code apocalypse_zombies:orbital} 做「径向模糊 + 色差 + 廉价 bloom + 白闪 + 调色 + 暗角」，
 * 最后用 passthrough 画回主目标。
 *
 * <p><b>为什么不用 {@code PostChain}</b>：{@code PostChain} 不暴露 pass 列表，没法每帧写自定义
 * uniform。这里直接组合两个 {@link PostPass}（效果 → blit），拿到 {@code getEffect()} 设置
 * Strength/Radial/Chroma/Impact/Flash/Vignette/Grade。</p>
 *
 * <p><b>失败即回退</b>：任何异常（驱动不支持 GLSL 150、程序编译失败、窗口重建）都会把
 * {@link #failed} 置真并永久关闭这条链；{@code OrbitalScreenFX} 里的纯 GUI 近似层继续工作。
 * 配置 {@code [orbital_strike] post_shader=false} 可手动关闭。</p>
 *
 * <p>只在打击演出期间运行；没有打击时这张 pass 完全不参与，零常态开销。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class OrbitalPostFx {

    private static TextureTarget swap;
    /**
     * 「特效之前」的画面副本 —— 供 bloom 做<b>差分</b>亮部提取：
     * 只有打击特效新加上去的光会发光，原版天空/雪地不会整片糊掉
     * （参考包 bloom_down.fsh 的 Prefilter 分支就是这么做的）。
     */
    private static TextureTarget sceneCopy;
    /**
     * 定格帧（v6.14，参考包 {@code stoppedWorld(..., 12)} 的做法）：命中那一 tick 把整张画面
     * 拍下来按住几 tick，冲击帧/闪白/暗角继续在这张静止画面之上翻。世界在动、画面不动，
     * 这才是漫画式「时间停住」的关键 —— 没有它，再多的闪白也只是闪光而不是分镜。
     */
    private static TextureTarget hold;
    private static boolean holdValid;
    private static PostPass effectPass;
    private static PostPass blitPass;
    private static int width = -1;
    private static int height = -1;
    private static boolean failed;
    private static boolean announced;
    private static boolean runtimeOff;

    private OrbitalPostFx() {
    }

    /** 后处理链是否可用（配置开、没失败、没被运行时关掉）。GUI 近似层据此决定要不要让位。 */
    public static boolean active() {
        return !failed && !runtimeOff && Config.ORBITAL_STRIKE_POST_FX.get();
    }

    /**
     * 运行时开关（{@code /orbitpost on|off}）：v5.0 加，用来在「配置开但画面异常」时
     * 不必退出游戏或改文件就能立刻切回 GUI 近似层。
     */
    public static void setRuntimeEnabled(boolean enabled) {
        runtimeOff = !enabled;
        if (runtimeOff) {
            // 立刻回收 FBO，避免关掉之后还占一份显存
            close();
        }
    }

    public static boolean runtimeEnabled() {
        return !runtimeOff;
    }

    /** 每帧在 GUI 之前调用：把当前主画面做一次后处理再画回去。 */
    public static void process(float partialTick) {
        if (!active()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        if (!OrbitalStrikeClientState.isActive()) {
            return;
        }
        long elapsed = OrbitalStrikeClientState.elapsed();
        int lock = OrbitalStrikeClientState.lockTicks();
        int fall = OrbitalStrikeClientState.fallTicks();
        long impactAge = OrbitalStrikeClientState.impactAge();

        // 太空段从升空开始淡入。
        double ascent = OrbitalCinematic.ascentStartTicks();
        float space = Mth.clamp((float) ((elapsed - ascent) / 24.0D), 0.0F, 1.0F);

        // 弹体下落段：径向模糊拉满。
        float radial = 0.0F;
        double radialStart = lock * 0.55D;
        if (elapsed >= radialStart && elapsed <= (long) lock + fall) {
            float in = Mth.clamp((float) ((elapsed - radialStart) / Math.max(1.0D, lock * 0.45D)), 0.0F, 1.0F);
            float out = Mth.clamp((float) (((long) lock + fall - elapsed) / Math.max(1.0D, fall * 0.6D)), 0.0F, 1.0F);
            radial = (float) Math.sin(in * Math.PI * 0.5D) * out;
        }

        // —— 命中后的曲线全部按「tick」给，形状照抄参考包 HalleyFx.screen 的窗口函数。
        //    我们原来是「12 tick 内一切归零」，参考包是「6 tick 换帧 + 白闪 3 tick 衰减 +
        //    震动/色差拖到 60~70 tick + 辉光与去饱和按住 90~180 tick」，所以它打完之后
        //    画面还在余震，我们这边已经切回日常渲染了 —— 这是「打完没劲」的主因之一。
        double age = impactAge >= 0L ? impactAge + (double) partialTick : -1.0D;
        // 白闪：命中帧顶格（1.3 由着色器 clamp），随后 exp(-(a-1)/3.3) 收掉
        float flash = age < 0.0D ? 0.0F
                : (age < 1.0D ? 1.3F : (float) (1.3D * Math.exp(-(age - 1.0D) / 3.3D)));
        // 色差：1 tick 起来，30 tick 前满值，60 tick 消失
        float chroma = window(age, 0.0D, 1.0D, 30.0D, 60.0D);
        // 「命中强度」总驱动（辉光/对比/泛光都读它）
        float impact = Mth.clamp(1.0F - (float) (age < 0.0D ? 999.0D : age) / 18.0F, 0.0F, 1.0F);
        // 定格按住的那段：6 tick 内满，90 tick 前不退，140 tick 收干净
        float tail = window(age, 0.0D, 6.0D, 90.0D, 140.0D);
        // 定格混合量：命中后 0.3 tick 内拉满、按住 5 tick、9 tick 回到实时画面
        float holdMix = window(age, 0.0D, 0.3D, 5.0D, 9.0D);
        float vignette = Math.max(space * 0.5F, Math.max(impact * 0.25F, tail * 0.35F));
        float strength = Math.max(Math.max(space, radial), Math.max(Math.max(chroma, flash), tail));
        if (strength < 0.01F) {
            return;
        }

        if (!ensure(minecraft)) {
            return;
        }

        OrbitalStrikeMode mode = OrbitalStrikeClientState.mode();
        int rgb = StrikeProtocols.protocolFor(mode).color();
        float gradeR = ((rgb >> 16) & 0xFF) / 255.0F * 0.16F;
        float gradeG = ((rgb >> 8) & 0xFF) / 255.0F * 0.16F;
        float gradeB = (rgb & 0xFF) / 255.0F * 0.16F;
        float accentR = ((rgb >> 16) & 0xFF) / 255.0F;
        float accentG = ((rgb >> 8) & 0xFF) / 255.0F;
        float accentB = (rgb & 0xFF) / 255.0F;

        // v5.0：冲击帧样式按协议分配（6 种，见 orbital.fsh 的 impactFrame）
        float baseMode = switch (mode) {
            case CANNON -> 0.0F;   // 墨线：动能弹的硬直
            case LANCE -> 3.0F;    // 墨线 + 青饰：贯穿
            case GRAVITY -> 5.0F;  // 余烬线稿：奇点灼烧
            case STORM -> 4.0F;    // 半调网点：多点击碎的噪点
            case LASER -> 1.0F;    // 反相：过曝
            case PLANET -> 2.0F;   // 绯红：陨石
        };
        // v6.14：参考包的冲击帧不是「一个样式淡出」，而是一路换拍的漫画序列（composite.fsh 里
        // 36 张动画帧按 Impact.y 逐拍翻），所以看着像手翻动画而不是闪光。这里给每种弹式排 6 拍、
        // 每拍 1 tick，-1 = 这一拍留白：留白那拍什么都不叠加，眼睛会读成「闪了一下」，
        // 比连续铺满更狠；奇数拍压到 0.72，形成「重-轻-重」的节奏而不是匀速闪烁。
        int[] beats = switch (mode) {
            case CANNON -> new int[] { 0, 1, -1, 4, 0, 1 };   // 墨线 / 反相 / 网点
            case LANCE -> new int[] { 3, 1, -1, 3, 4, 1 };    // 青饰墨线为主
            case GRAVITY -> new int[] { 5, 4, -1, 5, 1, 4 };  // 余烬线稿 + 网点
            case STORM -> new int[] { 4, 1, 4, -1, 4, 1 };    // 连打：网点最密
            case LASER -> new int[] { 1, 4, 1, -1, 1, 4 };    // 过曝：反相打头
            case PLANET -> new int[] { 2, 1, -1, 2, 4, 1 };   // 绯红
        };
        float impactMode = baseMode;
        float frameStrength = 0.0F;
        int beat = impactAge >= 0L && impactAge < beats.length ? (int) impactAge : -1;
        if (age >= 0.0D) {
            if (beat >= 0 && beats[beat] >= 0) {
                impactMode = beats[beat];
                frameStrength = (beat % 2 == 0 ? 1.0F : 0.72F) * 0.95F;
            } else if (age < 14.0D) {
                // 6 拍之后不硬切，留一条慢慢退掉的尾巴（原来是 12 tick 直接归零）
                frameStrength = 0.4F * Mth.clamp((float) (1.0D - age / 14.0D), 0.0F, 1.0F);
            }
        }
        // 变焦模糊：命中后 0.6 tick 内拉满，7 tick 前保持，28 tick 收干净（原来 12 tick 线性退）
        float zoomBlur = 0.6F * window(age, 0.0D, 0.6D, 7.0D, 28.0D);
        // 去饱和：命中 2 tick 后才起来、按住到 60 tick —— 参考包打完画面是「灰」的，
        // 灰的时间比亮的时间长得多，这才是「一击之后世界安静了」的来源。
        float desaturate = space * 0.35F + 0.55F * window(age, 2.0D, 10.0D, 60.0D, 180.0D);
        float contrast = impact * 0.55F;
        float grain = 0.35F * Math.max(space, impact);
        float exposure = 1.0F;
        // 冲击帧中心：优先落在屏幕上的落点，取不到就居中
        float centerX = 0.5F;
        float centerY = 0.5F;
        try {
            BlockPos target = OrbitalStrikeClientState.target();
            Camera camera = minecraft.gameRenderer.getMainCamera();
            if (target != null) {
                Vec3 to = Vec3.atCenterOf(target).subtract(camera.getPosition());
                double dist = to.length();
                if (dist > 0.01D) {
                    double yaw = Math.toRadians(camera.getYRot());
                    double pitch = Math.toRadians(camera.getXRot());
                    // 相机三轴（Minecraft yaw：0 = 朝 +Z；右侧 = -X）
                    double sx = -Math.sin(yaw) * Math.cos(pitch);
                    double sy = -Math.sin(pitch);
                    double sz = Math.cos(yaw) * Math.cos(pitch);
                    double rx = -Math.cos(yaw);
                    double rz = -Math.sin(yaw);
                    double ux = -Math.sin(yaw) * Math.sin(pitch);
                    double uy = Math.cos(pitch);
                    double uz = Math.cos(yaw) * Math.sin(pitch);
                    double nx = to.x / dist;
                    double ny = to.y / dist;
                    double nz = to.z / dist;
                    double z = nx * sx + ny * sy + nz * sz;
                    if (z > 0.05D) {
                        double tanHalf = Math.tan(
                                Math.toRadians(minecraft.options.fov().get()) * 0.5D);
                        double aspect = (double) minecraft.getWindow().getWidth()
                                / Math.max(1.0D, (double) minecraft.getWindow().getHeight());
                        double px = (nx * rx + nz * rz) / (z * tanHalf * aspect);
                        double py = (nx * ux + ny * uy + nz * uz) / (z * tanHalf);
                        centerX = (float) Mth.clamp(0.5D + px * 0.5D, 0.0D, 1.0D);
                        centerY = (float) Mth.clamp(0.5D - py * 0.5D, 0.0D, 1.0D);
                    }
                }
            }
        } catch (Throwable ignored) {
            // 落点取不到就用屏幕中心，冲击帧照常
        }

        try {
            EffectInstance fx = effectPass.getEffect();
            RenderTarget main = minecraft.getMainRenderTarget();
            // 画面尺寸：OutSize 决定宽高比（色差/暗角/冲击帧的取样步长都靠它），
            // InSize 是主画面像素尺寸（径向速度模糊按像素定步长）。
            // v5.2 之前这两个 uniform 从没被赋值过，一直是 json 里的默认 (1,1)，
            // 所以宽高比是 1:1、非方屏上色差和暗角都是歪的。
            fx.safeGetUniform("OutSize").set((float) main.width, (float) main.height);
            fx.safeGetUniform("InSize").set((float) main.width, (float) main.height);
            fx.safeGetUniform("Time").set((minecraft.level.getGameTime() + partialTick) / 20.0F);
            fx.safeGetUniform("Strength").set(strength);
            fx.safeGetUniform("Radial").set(radial);
            fx.safeGetUniform("Chroma").set(chroma);
            fx.safeGetUniform("Impact").set(impact);
            fx.safeGetUniform("Flash").set(flash);
            fx.safeGetUniform("Vignette").set(vignette);
            fx.safeGetUniform("Grade").set(gradeR, gradeG, gradeB);
            fx.safeGetUniform("ZoomBlur").set(zoomBlur);
            fx.safeGetUniform("Bloom").set(0.65F);
            fx.safeGetUniform("Desaturate").set(desaturate);
            fx.safeGetUniform("Contrast").set(contrast);
            fx.safeGetUniform("Grain").set(grain);
            fx.safeGetUniform("ImpactMode").set(impactMode);
            fx.safeGetUniform("ImpactStrength").set(frameStrength);
            fx.safeGetUniform("ImpactCenter").set(centerX, centerY);
            fx.safeGetUniform("Exposure").set(exposure);
            fx.safeGetUniform("Accent").set(accentR, accentG, accentB);
            // 光轴（v5.2，移植参考包 star_rays.fsh）：光源就是屏幕上的落点，
            // 强度在落地那一下拉满，随后随冲击帧一起退下去。
            float shaft = Math.max(impact, impactAge >= 0L && impactAge < 24L
                    ? (1.0F - impactAge / 24.0F) * 0.6F : 0.0F);
            fx.safeGetUniform("ShaftPos").set(centerX, centerY);
            fx.safeGetUniform("ShaftStrength").set(shaft);
            // 定格：着色器里只在 HoldMix>0 时才读这张图，但采样器始终绑一个**存在**的纹理，
            // 免得某些驱动（这台 MTT S70 就有前科）在采样器指向 0 号纹理时直接报错。
            TextureTarget holdSrc = holdValid && hold != null ? hold : sceneCopy;
            if (holdSrc != null) {
                int holdTex = holdSrc.getColorTextureId();
                fx.setSampler("HoldSampler", () -> holdTex);
            }
            fx.safeGetUniform("HoldMix").set(holdValid ? holdMix : 0.0F);

            // 关键：PostPass 画的是一个全屏四边形，默认的背面剔除会把整个画面剔掉
            // （GUI 前这个状态还留着世界渲染的 cull = on），结果是主目标被 clear 成黑。
            RenderSystem.disableCull();
            RenderSystem.disableDepthTest();
            float time = (minecraft.level.getGameTime() + partialTick) / 20.0F;

            // —— 先把「特效之前」的画面留一份（bloom 差分用）
            boolean haveOriginal = false;
            if (sceneCopy != null) {
                try {
                    copyTo(sceneCopy, main);
                    haveOriginal = true;
                } catch (Throwable error) {
                    // 复制失败就退化成普通阈值 bloom，不影响主流程
                    haveOriginal = false;
                }
            }

            // v6.14：定格帧。命中那一 tick 拍一张，之后几 tick 着色器把画面按回这张静止帧上，
            // 冲击帧与闪白继续在上面翻（参考包 HalleyFx.stoppedWorld 的同款手法）。
            // 中途进场的客户端不会有 impact==0 这一帧，所以首帧兜底补拍一张。
            if (impactAge < 0L) {
                holdValid = false;
            } else if (hold != null && (!holdValid || impactAge == 0L)) {
                try {
                    copyTo(hold, main);
                    holdValid = true;
                } catch (Throwable error) {
                    holdValid = false;
                }
            }

            effectPass.process(time);

            // v6.0：这里不再是「原样 blit 回去」，而是走 bloom 金字塔 ——
            // 5 级降采样 + 4 级升采样，辉光加回画面（参考包 composite.fsh 的那套）。
            // 顺序：**先 bloom 再特效**，所以打击特效本身也会被辉光影响（和参考包一致）。
            boolean bloomed = false;
            try {
                if (!bloomEnabled()) {
                    throw new IllegalStateException("bloom disabled by config");
                }
                // swap（特效结果）+ bloom → main
                // 辉光强度跟着长尾走：命中瞬间最亮，之后几十 tick 仍然压着一层余晖（原来 12 tick 就没了）
                float bloomStrength = Mth.clamp(0.5F + 0.35F * Math.max(impact, flash)
                        + 0.25F * tail, 0.0F, 1.0F);
                bloomed = OrbitalBloomChain.render(swap, main, bloomStrength, 0.72F,
                        haveOriginal ? sceneCopy : null);
            } catch (Throwable error) {
                ApocalypseZombies.LOGGER.warn("[天陨] bloom 金字塔失败，改用原样 blit", error);
            }
            if (!bloomed) {
                // bloom 不可用（配置关闭 / 之前失败过）→ 退回最朴素的 blit
                blitPass.process(time);
            }

            // 后处理在部分驱动上会留下 GL 错误；一旦出现就永久关闭，避免继续刷黑屏。
            int glError = GL11.glGetError();
            if (glError != 0) {
                failed = true;
                ApocalypseZombies.LOGGER.warn("[天陨] 后处理 GL 错误 0x{}，已关闭后处理。",
                        Integer.toHexString(glError));
            }

            // PostPass 结束时会 unbindWrite；必须把主目标重新绑回来，
            // 否则后面的 GUI 会画到默认帧缓冲，最终 blit 出来的就是黑屏。
            main.bindWrite(false);
            RenderSystem.viewport(0, 0, main.width, main.height);
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        } catch (Throwable error) {
            failed = true;
            ApocalypseZombies.LOGGER.warn("[天陨] 后处理链启动失败，回退到 GUI 近似层。", error);
        }
    }

    private static boolean ensure(Minecraft minecraft) {
        RenderTarget main = minecraft.getMainRenderTarget();
        if (main == null) {
            return false;
        }
        if (swap != null && width == main.width && height == main.height) {
            return true;
        }
        close();
        try {
            ResourceManager resources = minecraft.getResourceManager();
            swap = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
            swap.setClearColor(0.0F, 0.0F, 0.0F, 0.0F);
            sceneCopy = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
            sceneCopy.setClearColor(0.0F, 0.0F, 0.0F, 0.0F);
            hold = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
            hold.setClearColor(0.0F, 0.0F, 0.0F, 0.0F);
            holdValid = false;
            effectPass = new PostPass(resources, "apocalypse_zombies:orbital", main, swap);
            blitPass = new PostPass(resources, "apocalypse_zombies:orbital_blit", swap, main);
            Matrix4f ortho = new Matrix4f().setOrtho(0.0F, main.width, 0.0F, main.height, 0.1F, 1000.0F);
            effectPass.setOrthoMatrix(ortho);
            blitPass.setOrthoMatrix(ortho);
            width = main.width;
            height = main.height;
            if (!announced) {
                announced = true;
                ApocalypseZombies.LOGGER.info("[天陨] 后处理链已启用 {}x{}（实验性，可在配置关闭）",
                        main.width, main.height);
            }
            return true;
        } catch (Throwable error) {
            failed = true;
            ApocalypseZombies.LOGGER.warn("[天陨] 后处理程序加载失败（{}x{}），回退到 GUI 近似层。",
                    main.width, main.height, error);
            return false;
        }
    }

    /**
     * 把一张 RenderTarget 的颜色拷到另一张。
     *
     * <p>用 blit（{@code glBlitFramebuffer}）最快，但要求两张 FBO 的格式一致 ——
     * 这里都是同样的 TextureTarget，没问题。</p>
     */
    private static void copyTo(RenderTarget dst, RenderTarget src) {
        RenderSystem.assertOnRenderThread();
        int prev = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER);
        try {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, src.frameBufferId);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, dst.frameBufferId);
            GL30.glBlitFramebuffer(0, 0, src.width, src.height,
                    0, 0, dst.width, dst.height,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prev);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, 0);
        }
    }

    /**
     * 参考包 HalleyFx.window(t, in0, in1, out0, out1) 的同款窗口函数：
     * {@code in0→in1} 从 0 升到 1，{@code in1→out0} 保持 1，{@code out0→out1} 降回 0。
     * t 为负（还没命中）时恒为 0。
     */
    private static float window(double t, double in0, double in1, double out0, double out1) {
        if (t < 0.0D) {
            return 0.0F;
        }
        double rise = Mth.clamp((t - in0) / Math.max(in1 - in0, 1.0E-3D), 0.0D, 1.0D);
        double fall = Mth.clamp((t - out0) / Math.max(out1 - out0, 1.0E-3D), 0.0D, 1.0D);
        return (float) (rise * (1.0D - fall));
    }

    /** bloom 是否启用（配置没就绪时按开处理）。 */
    private static boolean bloomEnabled() {
        try {
            return Config.ORBITAL_STRIKE_BLOOM.get();
        } catch (Throwable t) {
            return true;
        }
    }

    private static void close() {
        holdValid = false;
        if (hold != null) {
            hold.destroyBuffers();
            hold = null;
        }
        if (sceneCopy != null) {
            sceneCopy.destroyBuffers();
            sceneCopy = null;
        }
        if (blitPass != null) {
            blitPass.close();
            blitPass = null;
        }
        if (effectPass != null) {
            effectPass.close();
            effectPass = null;
        }
        if (swap != null) {
            swap.destroyBuffers();
            swap = null;
        }
        width = -1;
        height = -1;
    }
}
