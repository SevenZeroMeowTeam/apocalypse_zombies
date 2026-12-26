package com.apocalypse.zombies.client.renderer;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.orbital.OrbitalStrikeMode;
import com.apocalypse.zombies.orbital.engine.StrikeProtocols;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL11;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 实体光柱 v5.2：移植参考包 {@code star_beam.fsh} 的体积渐变，改用世界空间圆柱 quad。
 *
 * <p>参考包是屏幕空间深度重建（需要 {@code scenePosAt}/{@code skyAt} 的深度副本）；
 * 我们不建深度副本（Embeddium 下 FBO 风险高），改由 Java 每帧画一根<b>面向相机的圆柱 quad</b>，
 * UV0 = (绕柱角/TAU, 沿柱高度)，片元着色器据此重建「面向相机程度」并算出四段体积渐变。</p>
 *
 * <p>v5.2 补两层参考包最有辨识度的东西：柱芯的「至少 N 个屏幕像素」下限（{@code MinPix}，
 * 远景不再退化成一条会闪没的子像素线），以及 {@code orbit_flare} 那两张以像素计尺的光斑 ——
 * 落点热斑（P0.w）与天上那颗一路压下来、命中后再飞回去的星（P1.z）。两者都只需要相机
 * 基向量与「一像素等于多少世界格」，不需要深度。</p>
 *
 * <p>只画三种协议的柱体：焚城（动能弹通道）、隔离（引力柱）、黑雨（陨石通道）。
 * 断层的矛、蜂群的巢荚、黎明的光速束保持原有的线条/圆环节奏 —— 它们的形态本来就不同。</p>
 *
 * <p>失败即静默：shader 注册失败时整个类不画，退回原有渲染，不影响游戏。</p>
 */
@Mod.EventBusSubscriber(modid = ApocalypseZombies.MOD_ID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class OrbitalBeam {

    private static final int SEGMENTS = 20;
    /** 平台/天顶高度，和 {@code OrbitalStrikeHighlighter.BEAM_TOP_Y} 同一个值。 */
    private static final double SKY_TOP_Y = 320.0D;
    private static ShaderInstance shader;
    private static ShaderInstance flare;

    private OrbitalBeam() {
    }

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) throws java.io.IOException {
        ShaderInstance instance = new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ApocalypseZombies.MOD_ID, "orbit_beam"),
                DefaultVertexFormat.POSITION_TEX_COLOR);
        event.registerShader(instance, loaded -> shader = loaded);
        ShaderInstance flareInstance = new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(ApocalypseZombies.MOD_ID, "orbit_flare"),
                DefaultVertexFormat.POSITION_TEX_COLOR);
        event.registerShader(flareInstance, loaded -> flare = loaded);
    }

    /** 在客户端 {@code RenderLevelStageEvent} 里调用；内部自己判断阶段/协议。 */
    public static void render(RenderLevelStageEvent event) {
        if (shader == null) {
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        if (OrbitalCinematic.isSpaceStage()) {
            return; // 太空段由轨道舞台画，别叠加
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        if (!com.apocalypse.zombies.Config.ORBITAL_STRIKE_BEAM_ENABLED.get()) {
            return;
        }
        if (!com.apocalypse.zombies.client.OrbitalStrikeClientState.isActive()) {
            return;
        }
        net.minecraft.core.BlockPos target =
                com.apocalypse.zombies.client.OrbitalStrikeClientState.target();
        if (target == null) {
            return;
        }

        OrbitalStrikeMode mode = com.apocalypse.zombies.client.OrbitalStrikeClientState.mode();
        // v6.14：六种弹式都画体积柱。原来只有焚城/隔离/黑雨三种有实体柱，另外三种
        // 在屏幕上是「一条线 + 几个环」，而参考包不管哪个技能都有一根有厚度、会被地形挡住的光体
        // —— 这是「我们的打击像贴图、它的不像」里最直观的一条。
        boolean isCannon = mode == OrbitalStrikeMode.CANNON
                && "cinder".equals(StrikeProtocols.protocolFor(mode).id());
        boolean isGravity = mode == OrbitalStrikeMode.GRAVITY;
        boolean isPlanet = mode == OrbitalStrikeMode.PLANET;

        long elapsed = com.apocalypse.zombies.client.OrbitalStrikeClientState.elapsed();
        int lockTicks = com.apocalypse.zombies.client.OrbitalStrikeClientState.lockTicks();
        long impactAge = com.apocalypse.zombies.client.OrbitalStrikeClientState.impactAge();
        float partial = event.getPartialTick();
        double time = (minecraft.level.getGameTime() + partial) / 20.0F;

        // —— 时间轴：锁定末段细柱（瞄准线）→ 命中后主柱 12 tick
        double cx = target.getX() + 0.5D;
        double cz = target.getZ() + 0.5D;
        double baseY = target.getY() + 0.5D;
        int strikeRadius = com.apocalypse.zombies.client.OrbitalStrikeClientState.radius();
        double fullR = Math.max(0.6D, strikeRadius * 0.42D);

        float strength;
        float energy;
        float haze;
        float scanline;
        float topFade;
        double radius;
        double topY;
        float coreR;
        float coreG;
        float coreB;
        float bodyR;
        float bodyG;
        float bodyB;
        float deepR;
        float deepG;
        float deepB;

        int rgb = StrikeProtocols.protocolFor(mode).color();
        bodyR = ((rgb >> 16) & 0xFF) / 255.0F;
        bodyG = ((rgb >> 8) & 0xFF) / 255.0F;
        bodyB = (rgb & 0xFF) / 255.0F;

        if (isPlanet) {
            // 黑雨：陨石砸出的是「又大又浅的坑」，柱体是冲击柱而不是贯穿井
            radius = fullR * 0.75D;
            topY = baseY + 42.0D;
            topFade = 0.30F;
            coreR = 1.0F; coreG = 0.97F; coreB = 0.90F;
            deepR = 0.55F; deepG = 0.02F; deepB = 0.02F;
            haze = 1.0F;
            scanline = 0.0F;
            energy = 1.0F;
            if (impactAge >= 0) {
                float age = impactAge + partial;
                strength = Mth.clamp(1.0F - age / 14.0F, 0.0F, 1.0F);
            } else {
                strength = 0.0F;
            }
        } else if (isGravity) {
            // 隔离：引力柱全程都在，向内塌缩的视觉由 Ease 曲线给
            radius = fullR * 0.6D;
            topY = baseY + 120.0D;
            topFade = 0.18F;
            coreR = 0.72F; coreG = 0.86F; coreB = 1.0F;
            deepR = 0.10F; deepG = 0.22F; deepB = 0.45F;
            haze = 0.7F;
            scanline = 0.35F;
            energy = 1.0F;
            if (impactAge >= 0) {
                float age = impactAge + partial;
                strength = Mth.clamp(1.0F - age / 20.0F, 0.0F, 1.0F);
            } else if (elapsed < lockTicks) {
                float p = Mth.clamp((float) elapsed / Math.max(1, lockTicks), 0.0F, 1.0F);
                strength = 0.45F * p;
                energy = 0.5F + 0.5F * p;
            } else {
                strength = 0.55F;
            }
        } else if (isCannon) {
            // 焚城：动能弹通道 —— 锁定末段一根细瞄准线，命中后是主柱
            coreR = 1.0F; coreG = 0.98F; coreB = 0.92F;
            deepR = 0.62F; deepG = 0.0F; deepB = 0.02F;
            haze = 1.0F;
            scanline = 0.0F;
            if (impactAge >= 0) {
                float age = impactAge + partial;
                radius = fullR;
                strength = Mth.clamp(1.0F - age / 16.0F, 0.0F, 1.0F);
                // 参考包的柱子随能量塌下来（柱顶从 3000 落回坑底）。我们不让柱顶淡出，
                // 让它直接插进天幕，柱子长度本身就成了「还剩多少能量」的读数。
                topY = baseY + Mth.lerp(strength, 56.0D, Math.max(60.0D, SKY_TOP_Y + 8.0D - baseY));
                topFade = 0.0F;
                energy = 1.2F;
            } else {
                radius = Math.max(0.10D, fullR * 0.05D);
                topY = SKY_TOP_Y + 6.0D;   // 瞄准线一路连到平台，抬头就能看到链路
                topFade = 0.0F;
                float p = Mth.clamp((float) elapsed / Math.max(1, lockTicks), 0.0F, 1.0F);
                // 只在锁定最后 25% 出现瞄准线
                strength = p < 0.75F ? 0.0F : (p - 0.75F) / 0.25F * 0.35F;
                energy = 0.6F;
            }
        } else {
            // 矛 / 光束 / 巢群：形态各异但都必须有「一根有厚度的光」，参数按弹式分档
            boolean isLaser = mode == OrbitalStrikeMode.LASER;
            boolean isLance = mode == OrbitalStrikeMode.LANCE;
            radius = fullR * (isLaser ? 0.55D : isLance ? 0.28D : 0.38D);
            topY = SKY_TOP_Y + (isLaser ? 4.0D : 2.0D);
            topFade = 0.0F;
            coreR = 1.0F; coreG = 0.96F; coreB = 0.90F;
            // 深层色取协议色本身，只有焚城/黑雨那种「烧红」才用固定暖色
            deepR = Math.max(0.18F, bodyR); deepG = bodyG * 0.35F; deepB = bodyB * 0.30F;
            haze = isLaser ? 1.15F : 0.85F;
            scanline = isLance ? 0.55F : 0.15F;
            if (impactAge >= 0) {
                float age = impactAge + partial;
                // 光束是持续照射，柱子塌得慢；矛和巢群按命中一次性收掉
                strength = Mth.clamp(1.0F - age / (isLaser ? 26.0F : 16.0F), 0.0F, 1.0F);
                energy = isLaser ? 1.35F : 1.0F;
            } else {
                float p = Mth.clamp((float) elapsed / Math.max(1, lockTicks), 0.0F, 1.0F);
                strength = p < 0.6F ? 0.0F : (p - 0.6F) / 0.4F * 0.45F;
                energy = 0.7F;
            }
        }

        if (strength < 0.01F) {
            return;
        }

        // 顶点色 = 协议色（fsh 只做轻染色）
        float tr = bodyR;
        float tg = bodyG;
        float tb = bodyB;

        PoseStack pose = event.getPoseStack();
        Camera camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        pose.pushPose();
        pose.translate(-camPos.x, -camPos.y, -camPos.z);

        // 一个屏幕像素在这个距离上等于多少世界格：柱芯下限与所有光斑尺寸都要用它换算
        double pillarDist = Math.max(2.0D, camPos.distanceTo(Vec3.atCenterOf(target)));
        double tanHalf = Math.tan(Math.toRadians(minecraft.options.fov().get()) * 0.5D);
        int winH = Math.max(1, minecraft.getWindow().getHeight());
        float wpp = (float) (2.0D * pillarDist * tanHalf / winH);

        try {
            RenderSystem.setShader(() -> shader);
            shader.safeGetUniform("GameTime").set((float) time);
            shader.safeGetUniform("Radius").set((float) radius);
            shader.safeGetUniform("Strength").set(strength);
            shader.safeGetUniform("Energy").set(energy);
            shader.safeGetUniform("Haze").set(haze);
            shader.safeGetUniform("Core").set(coreR, coreG, coreB);
            shader.safeGetUniform("Body").set(bodyR, bodyG, bodyB);
            shader.safeGetUniform("Deep").set(deepR, deepG, deepB);
            shader.safeGetUniform("Scanline").set(scanline);
            shader.safeGetUniform("MinPix").set(wpp);
            shader.safeGetUniform("TopFade").set(topFade);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            // —— v6.14 两批绘制（照抄参考包 GlowBatch 的 GLOW / GLARE 两批，它压根没读深度缓冲）：
            //    第一批开深度测试（LEQUAL），光柱被山体和建筑正确挡住 —— 这一批让柱子在「世界里」；
            //    第二批关深度、只留四成强度、外扩一圈，光因此溢出到遮挡物背后。
            //    只有第一批像一根实心管子，只有第二批像贴在屏幕上的一张贴纸，
            //    两批叠起来才是参考包那种「有体积、又在发光」的光柱。
            RenderSystem.enableDepthTest();
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            drawCylinder(pose, cx, baseY, cz, radius, topY - baseY, tr, tg, tb);

            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA,
                    GlStateManager.DestFactor.ONE,
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);
            RenderSystem.disableDepthTest();
            shader.safeGetUniform("Strength").set(strength * 0.40F);
            shader.safeGetUniform("Energy").set(energy * 0.85F);
            drawCylinder(pose, cx, baseY - 0.05D, cz, radius * 1.4D, topY - baseY + 0.05D, tr, tg, tb);
            shader.safeGetUniform("Strength").set(strength);
            shader.safeGetUniform("Energy").set(energy);

            // 光斑是加色的（参考包也是把 glow 直接加到画面上），换完要在 finally 里还原
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA,
                    GlStateManager.DestFactor.ONE,
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);
            if (flare != null && impactAge >= 0) {
                float age = impactAge + partial;
                drawContactHalo(pose, camera, cx, baseY, cz, fullR, age,
                        coreR, coreG, coreB, bodyR, bodyG, bodyB, (float) time);
            }
            if (flare != null) {
                // 参考包里那颗「星」：前摇/坠落段一路压下来，命中后再一路飞回去。
                // v6.14 起六种弹式都有 —— 天上「有个东西正在下来」这件事，本来就不该只属于动能弹。
                float grow;
                if (impactAge >= 0) {
                    grow = Mth.clamp(1.0F - (impactAge + partial) / 26.0F, 0.0F, 1.0F);
                } else if (elapsed >= lockTicks) {
                    float fall = Math.max(1, com.apocalypse.zombies.client.OrbitalStrikeClientState.fallTicks());
                    grow = Mth.clamp((float) (elapsed - lockTicks) + partial, 0.0F, fall) / fall;
                } else {
                    grow = 0.0F;
                }
                drawSkyFlare(pose, camera, cx, baseY, cz, grow, winH,
                        coreR, coreG, coreB, bodyR, bodyG, bodyB, (float) time);
            }
        } catch (Throwable error) {
            // 任何 GL 问题只记一次 warn 并停止画（不影响游戏）
            ApocalypseZombies.LOGGER.warn("[天陨] 实体光柱绘制失败，已停用该层。", error);
            shader = null;
            flare = null;
        } finally {
            // 深度函数不再改回 LESS：GL_LEQUAL 就是原版各 RenderType 清理状态后的默认值，
            // 在这里改回去反而会让后续批次和原版不一致。
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            pose.popPose();
        }
    }

    /** 画一根面向相机的圆柱：UV0.x 绕柱、UV0.y 沿高度，侧面双面（禁剔除）。 */
    private static void drawCylinder(PoseStack pose, double cx, double baseY, double cz,
                                     double radius, double height, float r, float g, float b) {
        var matrix = pose.last().pose();
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int i = 0; i < SEGMENTS; i++) {
            float a0 = (float) (Math.PI * 2.0D * i / SEGMENTS);
            float a1 = (float) (Math.PI * 2.0D * (i + 1) / SEGMENTS);
            float u0 = (float) i / SEGMENTS;
            float u1 = (float) (i + 1) / SEGMENTS;
            double x0 = cx + Math.cos(a0) * radius;
            double z0 = cz + Math.sin(a0) * radius;
            double x1 = cx + Math.cos(a1) * radius;
            double z1 = cz + Math.sin(a1) * radius;
            float y0 = (float) baseY;
            float y1 = (float) (baseY + height);
            VertexConsumer vc = builder;
            vc.vertex(matrix, (float) x0, y0, (float) z0).uv(u0, 0.0F).color(r, g, b, 1.0F).endVertex();
            vc.vertex(matrix, (float) x1, y0, (float) z1).uv(u1, 0.0F).color(r, g, b, 1.0F).endVertex();
            vc.vertex(matrix, (float) x1, y1, (float) z1).uv(u1, 1.0F).color(r, g, b, 1.0F).endVertex();
            vc.vertex(matrix, (float) x0, y1, (float) z0).uv(u0, 1.0F).color(r, g, b, 1.0F).endVertex();
        }
        BufferUploader.draw(builder.end());
    }

    /** 这个距离上一个屏幕像素等于多少世界格。 */
    private static float worldPerPixel(Camera camera, Vec3 pos) {
        Minecraft mc = Minecraft.getInstance();
        double dist = Math.max(2.0D, camera.getPosition().distanceTo(pos));
        double tanHalf = Math.tan(Math.toRadians(mc.options.fov().get()) * 0.5D);
        int winH = Math.max(1, mc.getWindow().getHeight());
        return (float) (2.0D * dist * tanHalf / winH);
    }

    /**
     * 一张面向相机的加色光斑。所有形状参数都以<b>屏幕像素</b>计（和参考包同一口径），
     * 只有 quad 自己的边长在换算法线上回到世界格 —— 于是它在任何分辨率、任何距离上
     * 都是「一颗小核心 + 几道细得只有一像素的十字 + 一圈软晕」，不会糊也不会消失。
     */
    private static void drawBillboard(PoseStack pose, Camera camera, Vec3 pos, float halfPx,
                                      float corePx, float armPx, float thinPx, float haloPx,
                                      float diagonal, float strength,
                                      float cr, float cg, float cb, float tr, float tg, float tb,
                                      float time) {
        if (flare == null || strength < 0.01F || halfPx < 1.0F) {
            return;
        }
        RenderSystem.setShader(() -> flare);
        float wpp = worldPerPixel(camera, pos);
        float half = halfPx * wpp;

        // 相机三轴：right 取水平方向里与视线垂直的那条，up = right × forward。
        // 光斑本身四向对称，right 的正负号不影响结果。
        double yaw = Math.toRadians(camera.getYRot());
        double pitch = Math.toRadians(camera.getXRot());
        double fx = -Math.sin(yaw) * Math.cos(pitch);
        double fy = -Math.sin(pitch);
        double fz = Math.cos(yaw) * Math.cos(pitch);
        double flat = Math.hypot(fx, fz);
        double rx = flat < 1e-4D ? 1.0D : -fz / flat;
        double ry = 0.0D;
        double rz = flat < 1e-4D ? 0.0D : fx / flat;
        double ux = ry * fz - rz * fy;
        double uy = rz * fx - rx * fz;
        double uz = rx * fy - ry * fx;

        flare.safeGetUniform("Half").set(half);
        flare.safeGetUniform("Pix").set(wpp);
        flare.safeGetUniform("Core").set(cr, cg, cb);
        flare.safeGetUniform("Tint").set(tr, tg, tb);
        flare.safeGetUniform("Strength").set(strength);
        flare.safeGetUniform("CorePx").set(corePx);
        flare.safeGetUniform("ArmPx").set(armPx);
        flare.safeGetUniform("ThinPx").set(thinPx);
        flare.safeGetUniform("HaloPx").set(haloPx);
        flare.safeGetUniform("Diagonal").set(diagonal);
        flare.safeGetUniform("GameTime").set(time);

        float h = (float) half;
        double px = pos.x, py = pos.y, pz = pos.z;
        var matrix = pose.last().pose();
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        VertexConsumer vc = builder;
        vc.vertex(matrix, (float) (px - rx * h - ux * h), (float) (py - ry * h - uy * h),
                (float) (pz - rz * h - uz * h)).uv(0.0F, 0.0F).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
        vc.vertex(matrix, (float) (px + rx * h - ux * h), (float) (py + ry * h - uy * h),
                (float) (pz + rz * h - uz * h)).uv(1.0F, 0.0F).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
        vc.vertex(matrix, (float) (px + rx * h + ux * h), (float) (py + ry * h + uy * h),
                (float) (pz + rz * h + uz * h)).uv(1.0F, 1.0F).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
        vc.vertex(matrix, (float) (px - rx * h + ux * h), (float) (py - ry * h + uy * h),
                (float) (pz - rz * h + uz * h)).uv(0.0F, 1.0F).color(1.0F, 1.0F, 1.0F, 1.0F).endVertex();
        BufferUploader.draw(builder.end());
    }

    /**
     * 落点热斑（移植参考包 star_beam.fsh 的 P0.w 段）：命中点上一颗白热芯、外面一圈绯色晕，
     * 芯在 0.35~1.5 格里、晕在 1.8~6 格里随能量涨落 —— 砸下去那一下地面先「烧」出一个亮点。
     */
    private static void drawContactHalo(PoseStack pose, Camera camera, double cx, double baseY,
                                        double cz, double fullR, float age,
                                        float cr, float cg, float cb,
                                        float tr, float tg, float tb, float time) {
        float k = Mth.clamp(1.0F - age / 12.0F, 0.0F, 1.0F);
        if (k < 0.02F) {
            return;
        }
        Vec3 at = new Vec3(cx, baseY + 0.6D + fullR * 0.10D, cz);
        float wpp = worldPerPixel(camera, at);
        float corePx = (float) ((0.35D + 1.5D * k) * (1.0D + fullR * 0.10D)) / Math.max(wpp, 1e-4F);
        float haloPx = (float) ((1.8D + 6.0D * k) * (1.0D + fullR * 0.16D)) / Math.max(wpp, 1e-4F);
        drawBillboard(pose, camera, at, Math.max(corePx, haloPx) * 3.0F, corePx, 0.0F, 0.9F, haloPx,
                0.0F, k * k * 0.9F + 0.1F, 1.0F, 0.88F, 0.88F, tr, tg, tb, time);
    }

    /**
     * 天上那颗星（移植参考包 P1.z 段）：白热芯 1.2~4.7 像素、四向十字臂占屏高 3%~33%、
     * 45° 斜叉、6~46 像素的软晕；高度按 {@code 20 + 8980 * (1-强度)^1.5} 走 ——
     * 强度涨起来时它从高空一路压到落点上方，命中后强度退去，它又飞回天上。
     */
    private static void drawSkyFlare(PoseStack pose, Camera camera, double cx, double baseY,
                                     double cz, float grow, int winH,
                                     float cr, float cg, float cb,
                                     float tr, float tg, float tb, float time) {
        float g = Mth.clamp(grow, 0.0F, 1.0F);
        float shape = Mth.clamp((g - 0.2F) / 0.8F, 0.0F, 1.0F);
        if (shape < 0.02F) {
            return;
        }
        double height = 20.0D + 8980.0D * Math.pow(Math.max(1.0D - g, 0.0D), 1.5D);
        Vec3 at = new Vec3(cx, baseY + height, cz);
        // 在相机背后就不画（参考包用的是投影 z > 0，同一件事）
        Vec3 to = at.subtract(camera.getPosition());
        double yaw = Math.toRadians(camera.getYRot());
        double pitch = Math.toRadians(camera.getXRot());
        double dot = to.x * (-Math.sin(yaw) * Math.cos(pitch))
                + to.y * (-Math.sin(pitch))
                + to.z * (Math.cos(yaw) * Math.cos(pitch));
        if (dot <= 0.0D) {
            return;
        }
        float flick = 0.7F + 0.3F * (float) (Math.sin(time * 53.0D) * Math.sin(time * 31.0D + 2.0D));
        float armPx = (0.03F + 0.3F * shape * shape) * winH * flick;
        float corePx = 1.2F + 3.5F * shape;
        float haloPx = 6.0F + 40.0F * shape;
        drawBillboard(pose, camera, at, Math.max(armPx, haloPx) * 2.6F, corePx, armPx, 0.8F, haloPx,
                1.0F, shape * shape * 1.1F, cr, cg, cb, tr, tg, tb, time);
    }
}
