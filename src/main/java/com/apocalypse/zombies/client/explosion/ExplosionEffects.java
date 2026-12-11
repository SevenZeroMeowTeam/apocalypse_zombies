package com.apocalypse.zombies.client.explosion;

import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.client.texture.TextureEnhancer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Random;

/**
 * 增强爆炸观感（v6.7.0，纯客户端）：冲击波环 + 中心闪光 + 弹坑焦痕 + 碎屑粒子 + 镜头震动。
 *
 * <p><b>数据从哪来</b>：{@code ExplosionEvent} 在客户端根本不触发，客户端无从得知「哪里炸了、
 * 炸掉了什么」—— 所以一切由服务端 {@link com.apocalypse.zombies.event.ExplosionFxEvents} 通过
 * {@link com.apocalypse.zombies.network.ExplosionFxPacket} 广播（爆心 / 半径 / 实际被毁方块的
 * 原状态 id），本类在收包侧把数据变成画面。方块破坏本身仍是原版行为，这里只做观感。</p>
 *
 * <p><b>渲染口径</b>：挂在 {@code RenderLevelStageEvent} 的 {@code AFTER_PARTICLES}。
 * 这一刻的 PoseStack 与原版画月亮用的是同一套世界轴（相机平移已折算），所以先把位姿
 * 平移到「爆心 − 相机」再画局部图形；公告板（闪光）朝向用相机的旋转基向量现场算。
 * 三样东西共用一次位姿推入，混色/深度状态进出自洽，不漏给后面的天气渲染。</p>
 *
 * <p><b>焦痕贴花</b>：8×8 网格逐顶点查 heightmap 贴着弹坑底面走 —— 弹坑是随后才形成的，
 * 固定高度的贴花要么悬空要么埋进土里，跟着 heightmap 走才能「躺」在坑底。</p>
 */
@Mod.EventBusSubscriber(modid = "apocalypse_zombies", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ExplosionEffects {

    /** 同屏最多几场爆炸观感（爆破者成波来的时候旧的先让）。 */
    private static final int MAX_ACTIVE = 8;

    /** 中心闪光时长（tick）。 */
    private static final int FLASH_TICKS = 6;
    /** 冲击波环时长（tick）：18 tick 内从中心推到 1.3 倍半径再散掉。 */
    private static final int RING_TICKS = 18;
    /** 焦痕停留时长（tick）：10 秒后完全淡出。 */
    private static final int SCORCH_TICKS = 200;
    /** 镜头震动时长（tick）。 */
    private static final int SHAKE_TICKS = 8;
    /** 震动幅度上限（度）：再大的爆炸也就这么抖，防止把人晃吐。 */
    private static final float MAX_SHAKE_DEGREES = 1.6F;
    /** 镜头感知半径（格）：再远的爆炸不参与震动。 */
    private static final double SHAKE_RANGE = 48.0D;

    private static final Random RANDOM = new Random();

    /** 进行中的爆炸观感（插入序，队首最老）。 */
    private static final ArrayDeque<ActiveExplosion> ACTIVE = new ArrayDeque<>();

    private ExplosionEffects() {
    }

    // ------------------------------------------------------------------ 数据

    /** 一场爆炸的全部观感状态：闪光 / 环 / 焦痕共用同一条时间轴。 */
    public static final class ActiveExplosion {
        public final Vec3 position;
        public final float radius;
        public int age;

        ActiveExplosion(Vec3 position, float radius) {
            this.position = position;
            this.radius = Math.max(1.5F, radius);
        }

        boolean isExpired() {
            return age >= SCORCH_TICKS;
        }
    }

    /** 服务端广播进来的一发新爆炸（含要生成碎屑的方块清单）。 */
    public static void spawnFromPacket(double x, double y, double z, float radius,
                                       List<Integer> stateIds, List<Long> positions) {
        if (!Config.ENABLE_ENHANCED_EXPLOSIONS.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        while (ACTIVE.size() >= MAX_ACTIVE) {
            ACTIVE.pollFirst();
        }
        ActiveExplosion explosion = new ActiveExplosion(new Vec3(x, y, z), radius);
        ACTIVE.addLast(explosion);

        if (Config.ENABLE_ENHANCED_PARTICLES.get()) {
            spawnParticles(mc.level, explosion, stateIds, positions);
        }
    }

    /** 每 tick 推进时间轴（由 ClientEvents 的客户端 tick 调用）。 */
    public static final class Manager {
        private Manager() {
        }

        public static void tick() {
            if (ACTIVE.isEmpty()) {
                return;
            }
            for (ActiveExplosion explosion : ACTIVE) {
                explosion.age++;
            }
            ACTIVE.removeIf(ActiveExplosion::isExpired);
        }

        /** 退出世界清场：上一局的弹坑不能带进下一局。 */
        public static void reset() {
            ACTIVE.clear();
        }
    }

    // ------------------------------------------------------------------ 粒子

    /**
     * 烟 / 火 / 碎屑三路粒子。碎屑用快照里的原方块状态 —— 砖墙炸出来飞砖屑，
     * 不是一律灰烟；收包时方块多半已经塌了，所以状态必须由服务端带来。
     */
    private static void spawnParticles(Level level, ActiveExplosion explosion,
                                       List<Integer> stateIds, List<Long> positions) {
        double x = explosion.position.x;
        double y = explosion.position.y;
        double z = explosion.position.z;
        float radius = explosion.radius;

        // 烟：从爆心往外冒，带一点向上的势
        int smoke = (int) (10 + radius * 5);
        for (int i = 0; i < smoke; i++) {
            double dx = (RANDOM.nextDouble() - 0.5D) * radius * 1.6D;
            double dy = RANDOM.nextDouble() * radius * 0.6D;
            double dz = (RANDOM.nextDouble() - 0.5D) * radius * 1.6D;
            level.addParticle(ParticleTypes.CLOUD,
                    x + dx, y + dy, z + dz,
                    dx * 0.05D, 0.12D + RANDOM.nextDouble() * 0.08D, dz * 0.05D);
        }

        // 火：贴着爆心，寿命短，比烟更密
        int flame = (int) (6 + radius * 3);
        for (int i = 0; i < flame; i++) {
            double dx = (RANDOM.nextDouble() - 0.5D) * radius * 0.8D;
            double dy = (RANDOM.nextDouble() - 0.3D) * radius * 0.4D;
            double dz = (RANDOM.nextDouble() - 0.5D) * radius * 0.8D;
            level.addParticle(ParticleTypes.FLAME,
                    x + dx, y + dy, z + dz,
                    dx * 0.04D, 0.05D, dz * 0.04D);
        }

        // 碎屑：按被毁方块的原状态喷方块屑，方向 = 从爆心往外抛
        for (int i = 0; i < positions.size(); i++) {
            BlockPos pos = BlockPos.of(positions.get(i));
            var blockState = Block.stateById(stateIds.get(i));
            if (blockState.isAir()) {
                continue;   // 状态 id 对不上（客户端缺方块），这粒碎屑放弃
            }
            double dx = pos.getX() + 0.5D - x;
            double dy = pos.getY() + 0.5D - y;
            double dz = pos.getZ() + 0.5D - z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist < 1.0E-4D) {
                dist = 1.0D;
            }
            double speed = 0.28D + RANDOM.nextDouble() * 0.24D;
            level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, blockState),
                    pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                    dx / dist * speed, dy / dist * speed + 0.18D, dz / dist * speed);
        }
    }

    // ------------------------------------------------------------------ 渲染

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || ACTIVE.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.gameRenderer == null) {
            return;
        }
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 eye = camera.getPosition();
        PoseStack pose = event.getPoseStack();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);

        for (ActiveExplosion explosion : ACTIVE) {
            double dist = eye.distanceTo(explosion.position);
            if (dist > 256.0D) {
                continue;
            }
            pose.pushPose();
            pose.translate(explosion.position.x - eye.x,
                    explosion.position.y - eye.y,
                    explosion.position.z - eye.z);
            renderFlash(mc, pose, explosion);
            renderShockwave(pose, explosion);
            renderScorch(mc, pose, explosion);
            pose.popPose();
        }

        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * 中心闪光：一张贴着 glow 贴图的相机朝向公告板，0.35 秒内膨胀再散掉。
     *
     * <p>公告板基向量直接从相机旋转算（right / up 各乘一个四元数），不依赖任何
     * 事件给的矩阵 —— {@code RenderLevelStageEvent} 的 PoseStack 是世界轴的，
     * 把这两个向量当局部轴用，四边形天然正对镜头。</p>
     */
    private static void renderFlash(Minecraft mc, PoseStack pose, ActiveExplosion explosion) {
        if (explosion.age >= FLASH_TICKS) {
            return;
        }
        float t = explosion.age / (float) FLASH_TICKS;
        float size = explosion.radius * (0.7F + 0.6F * t);
        float fade = (1.0F - t) * (1.0F - t);

        Camera camera = mc.gameRenderer.getMainCamera();
        Quaternionf rotation = camera.rotation();
        Vector3f right = rotation.transform(new Vector3f(1.0F, 0.0F, 0.0F));
        Vector3f up = rotation.transform(new Vector3f(0.0F, 1.0F, 0.0F));

        ResourceLocation texture = TextureEnhancer.glowTexture();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, fade);

        renderBillboard(matrix(pose), right, up, size);
    }

    /** 公告板的四张脸：right/up 是相机旋转基向量，size 是半边长。 */
    private static void renderBillboard(Matrix4f matrix, Vector3f right, Vector3f up, float size) {
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buffer = tesselator.getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buffer.vertex(matrix, -right.x * size - up.x * size, -right.y * size - up.y * size,
                -right.z * size - up.z * size).uv(0.0F, 1.0F).endVertex();
        buffer.vertex(matrix, right.x * size - up.x * size, right.y * size - up.y * size,
                right.z * size - up.z * size).uv(1.0F, 1.0F).endVertex();
        buffer.vertex(matrix, right.x * size + up.x * size, right.y * size + up.y * size,
                right.z * size + up.z * size).uv(1.0F, 0.0F).endVertex();
        buffer.vertex(matrix, -right.x * size + up.x * size, -right.y * size + up.y * size,
                -right.z * size + up.z * size).uv(0.0F, 0.0F).endVertex();
        tesselator.end();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** 冲击波环：水平面上的一圈平环，白→橙→暗红推出去，18 tick 后散掉。 */
    private static void renderShockwave(PoseStack pose, ActiveExplosion explosion) {
        if (explosion.age >= RING_TICKS) {
            return;
        }
        float t = explosion.age / (float) RING_TICKS;
        // 先快后慢的推出曲线：前一半时间走完 80%，剩下留给消散
        float eased = 1.0F - (1.0F - t) * (1.0F - t);
        float outer = explosion.radius * 1.3F * eased;
        if (outer < 0.2F) {
            return;
        }
        float inner = outer * 0.55F;
        float alpha = (1.0F - t) * 0.85F;

        // 白热 → 橙 → 暗红
        int r = 255;
        int g = (int) Mth.lerp(eased, 240.0F, 90.0F);
        int b = (int) Mth.lerp(eased, 190.0F, 20.0F);

        Matrix4f matrix = matrix(pose);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buffer = tesselator.getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        int segments = 48;
        for (int i = 0; i < segments; i++) {
            double a0 = (i * Math.PI * 2.0D) / segments;
            double a1 = ((i + 1) * Math.PI * 2.0D) / segments;
            buffer.vertex(matrix, (float) (Math.cos(a0) * inner), 0.1F, (float) (Math.sin(a0) * inner))
                    .color(r, g, b, (int) (alpha * 255)).endVertex();
            buffer.vertex(matrix, (float) (Math.cos(a1) * inner), 0.1F, (float) (Math.sin(a1) * inner))
                    .color(r, g, b, (int) (alpha * 255)).endVertex();
            buffer.vertex(matrix, (float) (Math.cos(a1) * outer), 0.1F, (float) (Math.sin(a1) * outer))
                    .color(r, g, b, 0).endVertex();
            buffer.vertex(matrix, (float) (Math.cos(a0) * outer), 0.1F, (float) (Math.sin(a0) * outer))
                    .color(r, g, b, 0).endVertex();
        }
        tesselator.end();
    }

    /**
     * 弹坑焦痕：8×8 网格贴花，逐顶点查 heightmap 压在弹坑底面上，10 秒淡出。
     *
     * <p>alpha 从贴图里来（边缘透明 + 零星孔洞），整体淡出走 {@code setShaderColor}。
     * 开着深度测试画 —— 焦痕是贴在地面上的，被墙挡住就该看不见。</p>
     */
    private static void renderScorch(Minecraft mc, PoseStack pose, ActiveExplosion explosion) {
        if (explosion.age >= SCORCH_TICKS) {
            return;
        }
        float fade = 1.0F - explosion.age / (float) SCORCH_TICKS;
        float half = explosion.radius * 1.35F;
        int cells = 8;

        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, TextureEnhancer.scorchTexture());
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, fade * 0.9F);

        Matrix4f matrix = matrix(pose);
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buffer = tesselator.getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);

        Level level = mc.level;
        for (int cz = 0; cz < cells; cz++) {
            for (int cx = 0; cx < cells; cx++) {
                float x0 = -half + (half * 2.0F * cx) / cells;
                float x1 = -half + (half * 2.0F * (cx + 1)) / cells;
                float z0 = -half + (half * 2.0F * cz) / cells;
                float z1 = -half + (half * 2.0F * (cz + 1)) / cells;
                float y00 = surfaceY(level, explosion.position, x0, z0);
                float y10 = surfaceY(level, explosion.position, x1, z0);
                float y11 = surfaceY(level, explosion.position, x1, z1);
                float y01 = surfaceY(level, explosion.position, x0, z1);
                float u0 = (float) cx / cells;
                float u1 = (float) (cx + 1) / cells;
                float v0 = (float) cz / cells;
                float v1 = (float) (cz + 1) / cells;
                buffer.vertex(matrix, x0, y00, z0).uv(u0, v0).endVertex();
                buffer.vertex(matrix, x0, y01, z1).uv(u0, v1).endVertex();
                buffer.vertex(matrix, x1, y11, z1).uv(u1, v1).endVertex();
                buffer.vertex(matrix, x1, y10, z0).uv(u1, v0).endVertex();
            }
        }
        tesselator.end();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** 贴花顶点的地面高度：heightmap 顶面再抬 0.05 防 z-fight。 */
    private static float surfaceY(Level level, Vec3 origin, float dx, float dz) {
        int x = (int) Math.floor(origin.x + dx);
        int z = (int) Math.floor(origin.z + dz);
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) + 0.05F;
    }

    private static Matrix4f matrix(PoseStack pose) {
        return pose.last().pose();
    }

    // ------------------------------------------------------------------ 镜头

    /**
     * 爆炸镜头震动：距离衰减 + 8 tick 指数消散，三个轴用不同频率的假噪声。
     * 由 ClientEvents 的 {@code ComputeCameraAngles} 处理器调用（震动要叠在其它机位之后）。
     */
    public static void applyCameraShake(ViewportEvent.ComputeCameraAngles event, Minecraft mc) {
        if (!Config.ENABLE_ENHANCED_EXPLOSIONS.get() || ACTIVE.isEmpty() || mc.player == null) {
            return;
        }
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 eye = camera.getPosition();
        float time = (mc.level == null ? 0L : mc.level.getGameTime()) + (float) event.getPartialTick();
        float pitch = 0.0F;
        float yaw = 0.0F;
        float roll = 0.0F;
        for (ActiveExplosion explosion : ACTIVE) {
            if (explosion.age >= SHAKE_TICKS) {
                continue;
            }
            double dist = eye.distanceTo(explosion.position);
            if (dist > SHAKE_RANGE) {
                continue;
            }
            float falloff = (float) Mth.clamp(1.0D - dist / SHAKE_RANGE, 0.0D, 1.0D);
            float decay = 1.0F - explosion.age / (float) SHAKE_TICKS;
            float amp = Math.min(MAX_SHAKE_DEGREES, explosion.radius * 0.35F) * falloff * decay;
            if (amp <= 0.01F) {
                continue;
            }
            pitch += Mth.sin(time * 1.7F) * amp * 0.6F;
            yaw += Mth.cos(time * 2.3F) * amp * 0.6F;
            roll += Mth.sin(time * 2.9F) * amp * 0.3F;
        }
        if (pitch != 0.0F) {
            event.setPitch(event.getPitch() + pitch);
        }
        if (yaw != 0.0F) {
            event.setYaw(event.getYaw() + yaw);
        }
        if (roll != 0.0F) {
            event.setRoll(event.getRoll() + roll);
        }
    }
}
