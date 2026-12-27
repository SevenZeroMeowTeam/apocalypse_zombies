package com.apocalypse.zombies.client.renderer;

import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.event.MythicToolHarvest;
import com.apocalypse.zombies.network.MythicMineRequestPacket;
import com.apocalypse.zombies.network.NetworkHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import org.joml.Vector3f;

import java.util.List;
import java.util.Random;

/**
 * 神话工具的「拆不可破坏方块」客户端演出与计时（v6.15.0）。
 *
 * <p>两件活计：</p>
 * <ol>
 *   <li><b>mine 手感的计时器</b>。原版看见硬度 -1 就直接不给挖掘进度，服务端也没有这件事的概念，
 *       所以「按住左键钻 N tick」只能在本地数：钻满了发一个 C2S 包，够不够拆仍由服务端判定。
 *       进度本身借原版的龟裂贴图（{@code ClientLevel#destroyBlockProgress}）—— 那就是玩家最熟悉的
 *       「还剩多少」语言，不额外造一套条。</li>
 *   <li><b>拆成那一下的演出</b>。照着 The Shooting Star Addition 的 HalleyFx 那几招搬：方块碎屑按
 *       <b>原方块状态</b>喷（基岩崩出基岩屑，不是通用灰烟）、镜头用「先快后慢」的 trauma 包络而不是
 *       每帧随机（随机是「画面坏了」，正弦衰减才是「震了一下」）、神话色只落在粉尘与边缘闪上。</li>
 * </ol>
 *
 * <p>全部是纯观感：{@code effects=0} 时连包都不发，判定与掉落照旧成立。</p>
 */
public final class MythicToolFx {

    /** CD 的神话品质色（{@code ItemQuality.MYTHIC} 的 0xFF00FF）。 */
    private static final int MYTHIC_RGB = 0xFF00FF;
    private static final float MYTHIC_RED = 0.86F;
    private static final float MYTHIC_GREEN = 0.28F;
    private static final float MYTHIC_BLUE = 0.98F;
    /** 粉尘粒子吃的是 0~1 的 RGB 三元组，0xFF00FF 换算过来就是纯洋红。 */
    private static final Vector3f MYTHIC_DUST = new Vector3f(1.0F, 0.0F, 1.0F);

    /** 镜头震动上限（度）—— 一格方块的冲击，比轨道轰炸小一个数量级才不违和。 */
    private static final float MAX_SHAKE_DEGREES = 0.85F;
    /** trauma 每 tick 的衰减量，与 The Shooting Star Addition 的 {@code j -= 0.035} 同值。 */
    private static final float TRAUMA_DECAY = 0.035F;
    /** 边缘闪的持续 tick 数。 */
    private static final int FLASH_TICKS = 9;
    /** 钻孔时每秒补几团粉尘（按 tick 取模）。 */
    private static final int DRILL_DUST_PERIOD = 3;

    private static final Random RANDOM = new Random();

    /** 按住钻的累计 tick 与当前目标格（换了格子就清零重来）。 */
    private static BlockPos drillingPos;
    private static int drilledTicks;
    /** 上一次真正发包的时刻，用于在本地复现服务端冷却，免得白钻一场。 */
    private static long lastRequestTick = Long.MIN_VALUE;

    /** HalleyFx 的两段式镜头包络：{@code j} 是剩余冲击力，{@code k} 是平滑后的实际幅度。 */
    private static float trauma;
    private static float shake;
    private static int flashAge = -1;

    private MythicToolFx() {
    }

    // ------------------------------------------------------------------ tick

    /** 由 {@code ClientEvents} 的客户端 tick 每帧调用（放在枪械那几个提前 return 之前，否则会被掐掉）。 */
    public static void tick(Minecraft minecraft) {
        if (trauma > 0.0F) {
            trauma = Math.max(0.0F, trauma - TRAUMA_DECAY);
        }
        shake = Math.min(1.0F, shake * 0.4F + trauma * trauma * 0.35F);
        if (flashAge >= 0) {
            flashAge++;
            if (flashAge >= FLASH_TICKS) {
                flashAge = -1;
            }
        }
        tickDrilling(minecraft);
    }

    /** mine 手感：按住左键 & 瞄着够格的方块 → 累计；钻满 → 发包并清零。 */
    private static void tickDrilling(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null || minecraft.screen != null
                || !Config.MYTHIC_TOOL_ENABLED.get() || !MythicToolHarvest.mineMode()) {
            forget(minecraft);
            return;
        }
        if (MythicToolHarvest.mythicToolInHand(player).isEmpty() || !minecraft.options.keyAttack.isDown()) {
            forget(minecraft);
            return;
        }
        if (minecraft.hitResult == null || minecraft.hitResult.getType() != HitResult.Type.BLOCK) {
            forget(minecraft);
            return;
        }
        BlockPos pos = ((BlockHitResult) minecraft.hitResult).getBlockPos();
        BlockState state = minecraft.level.getBlockState(pos);
        if (!MythicToolHarvest.qualifies(minecraft.level, pos, state)) {
            forget(minecraft);
            return;
        }
        if (!pos.equals(drillingPos)) {
            clearCrack(minecraft, drillingPos);
            drillingPos = pos.immutable();
            drilledTicks = 0;
        }

        int needed = Math.max(1, Config.MYTHIC_MINE_TICKS.get());
        long now = minecraft.level.getGameTime();
        long cooldown = Config.MYTHIC_COOLDOWN.get();
        boolean throttled = lastRequestTick != Long.MIN_VALUE && now - lastRequestTick < cooldown;
        if (drilledTicks < needed || throttled) {
            drilledTicks++;
        }
        // 1.20.1 的龟裂层吃 0~9 档（原版自己算 (int)(progress*10)），-1 才是清除
        int stage = Math.min(9, (int) (drilledTicks * 10.0F / needed));
        // 钻满后被服务端冷却卡住时，裂缝停在最后一档：一看就知道「在等下一刀」而不是「钻坏了」
        minecraft.level.destroyBlockProgress(player.getId(), pos, stage);
        if (drilledTicks % DRILL_DUST_PERIOD == 0) {
            spawnDrillDust(pos, state);
        }
        if (drilledTicks >= needed && !throttled) {
            lastRequestTick = now;
            NetworkHandler.CHANNEL.sendToServer(new MythicMineRequestPacket(pos));
            forget(minecraft);
        }
    }

    /** 换目标 / 松手 / 关开关：把龟裂层抹掉，别在原地留一张永远钻不完的裂缝。 */
    private static void forget(Minecraft minecraft) {
        clearCrack(minecraft, drillingPos);
        drillingPos = null;
        drilledTicks = 0;
    }

    private static void clearCrack(Minecraft minecraft, BlockPos pos) {
        if (pos != null && minecraft.level != null && minecraft.player != null) {
            minecraft.level.destroyBlockProgress(minecraft.player.getId(), pos, -1);
        }
    }

    /** 退世界清场：龟裂层跟着 ClientLevel 一起没了，本地计数得自己归零。 */
    public static void reset() {
        drillingPos = null;
        drilledTicks = 0;
        lastRequestTick = Long.MIN_VALUE;
        trauma = 0.0F;
        shake = 0.0F;
        flashAge = -1;
    }

    // ------------------------------------------------------------------ 拆成一下

    /**
     * {@code MythicBreakPacket} 落地：这一格刚被神话工具拆掉。
     *
     * <p>碎屑数量、镜头幅度、粉尘浓度都按 {@code strength} 缩放（{@code effects} 配置），
     * 并且<b>不在远处抢戏</b>：离得越远震得越轻，20 格外的碎屑减半。</p>
     */
    public static void onBreak(BlockPos pos, BlockState state, float strength) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        strength = Mth.clamp(strength, 0.0F, 2.0F);
        if (strength <= 0.0F) {
            return;
        }
        double x = pos.getX() + 0.5D;
        double y = pos.getY() + 0.5D;
        double z = pos.getZ() + 0.5D;
        float near = 1.0F;
        if (minecraft.player != null) {
            double dist = minecraft.player.position().distanceToSqr(x, y, z);
            near = Mth.clamp(1.0F - (float) Math.sqrt(dist) / 20.0F, 0.25F, 1.0F);
        }

        // 1) 方块碎屑：向四面八方崩出去，带一点上抛 —— 用原方块状态，所以基岩崩的是基岩屑
        if (!state.isAir()) {
            int chips = (int) (26 * strength * near);
            for (int i = 0; i < chips; i++) {
                double angle = RANDOM.nextDouble() * Math.PI * 2.0D;
                double speed = 0.18D + RANDOM.nextDouble() * 0.34D;
                minecraft.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, state),
                        x + (RANDOM.nextDouble() - 0.5D) * 0.7D,
                        y + (RANDOM.nextDouble() - 0.5D) * 0.7D,
                        z + (RANDOM.nextDouble() - 0.5D) * 0.7D,
                        Math.cos(angle) * speed,
                        0.12D + RANDOM.nextDouble() * 0.30D,
                        Math.sin(angle) * speed);
            }
        }
        // 2) 神话色粉尘：一圈慢慢散开的洋红雾，把「这东西不该被拆掉」标成本模组的颜色
        int dust = (int) (14 * strength * near);
        for (int i = 0; i < dust; i++) {
            double angle = RANDOM.nextDouble() * Math.PI * 2.0D;
            double radius = 0.25D + RANDOM.nextDouble() * 0.6D;
            minecraft.level.addParticle(new DustParticleOptions(MYTHIC_DUST, 1.0F + RANDOM.nextFloat()),
                    x + Math.cos(angle) * radius, y + RANDOM.nextDouble() * 0.9D - 0.2D,
                    z + Math.sin(angle) * radius,
                    Math.cos(angle) * 0.03D, 0.02D + RANDOM.nextDouble() * 0.03D, Math.sin(angle) * 0.03D);
        }
        // 3) 电弧 + 末影烛光点：寿命长、不发光污染，只负责「裂开的一瞬间有东西漏出来」
        int sparks = (int) (10 * strength * near);
        for (int i = 0; i < sparks; i++) {
            minecraft.level.addParticle(ParticleTypes.ELECTRIC_SPARK,
                    x + (RANDOM.nextDouble() - 0.5D) * 1.1D,
                    y + (RANDOM.nextDouble() - 0.5D) * 1.1D,
                    z + (RANDOM.nextDouble() - 0.5D) * 1.1D,
                    (RANDOM.nextDouble() - 0.5D) * 0.10D,
                    RANDOM.nextDouble() * 0.08D,
                    (RANDOM.nextDouble() - 0.5D) * 0.10D);
        }
        for (int i = 0; i < (int) (6 * strength * near); i++) {
            minecraft.level.addParticle(ParticleTypes.END_ROD,
                    x + (RANDOM.nextDouble() - 0.5D), y + RANDOM.nextDouble() * 1.2D - 0.4D,
                    z + (RANDOM.nextDouble() - 0.5D), 0.0D, 0.06D + RANDOM.nextDouble() * 0.05D, 0.0D);
        }

        trauma = Math.min(1.0F, trauma + 0.75F * strength * near);
        if (flashAge < 0) {
            flashAge = 0;
        }
    }

    // ------------------------------------------------------------------ 渲染

    /**
     * 钻孔中的那一格描一圈神话色边（{@link VeinMineHighlighter#paintOutlines} 同一套笔画）。
     * 只画「正在钻」的那一格：瞄着但还没按左键时原版已有黑框，叠上去只会闪。
     */
    public static void renderOutline(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (drillingPos == null || drilledTicks <= 0 || minecraft.player == null || minecraft.level == null) {
            return;
        }
        if (minecraft.level.getBlockState(drillingPos).isAir()) {
            return;
        }
        VeinMineHighlighter.paintOutlines(event, List.of(drillingPos), null,
                MYTHIC_RED, MYTHIC_GREEN, MYTHIC_BLUE, 0.9F);
    }

    /** 准星下方那条极细的进度线：龟裂贴图是主语言，这条只是补「还差多少」。 */
    public static void renderProgress(GuiGraphics graphics, Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != null
                || drillingPos == null || drilledTicks <= 0) {
            return;
        }
        if (minecraft.level.getBlockState(drillingPos).isAir()) {
            return;
        }
        int needed = Math.max(1, Config.MYTHIC_MINE_TICKS.get());
        float t = Math.min(1.0F, drilledTicks / (float) needed);
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();
        int barW = 22;
        int cx = w / 2;
        // 放在准星**上方**：下方那两行已经被「会连挖几格 / 会砍倒几格」占着（h/2 + 14），叠上去糊成一片
        int top = h / 2 - 12;
        graphics.fill(cx - barW / 2 - 1, top - 1, cx + barW / 2 + 1, top + 3, 0x80000000);
        graphics.fill(cx - barW / 2, top, cx - barW / 2 + Math.max(1, Math.round(barW * t)), top + 2,
                0xFF000000 | (MYTHIC_RGB & 0xFFFFFF));
    }

    /** 拆成那一下的边缘闪（只在屏幕四边各压一条，不像轨道轰炸那样糊全屏）。 */
    public static void renderFlash(GuiGraphics graphics, Minecraft minecraft) {
        if (flashAge < 0 || minecraft.player == null) {
            return;
        }
        if (minecraft.options.hideGui) {
            return;
        }
        float t = 1.0F - flashAge / (float) FLASH_TICKS;
        int alpha = (int) (70 * t * t);
        if (alpha <= 0) {
            return;
        }
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();
        int bandH = Math.max(2, (int) (h * 0.05F));
        int bandW = Math.max(2, (int) (w * 0.02F));
        int rgb = MYTHIC_RGB & 0xFFFFFF;
        graphics.fill(0, 0, w, bandH, (alpha << 24) | rgb);
        graphics.fill(0, h - bandH, w, h, (alpha << 24) | rgb);
        graphics.fill(0, 0, bandW, h, (alpha << 24) | rgb);
        graphics.fill(w - bandW, 0, w, h, (alpha << 24) | rgb);
    }

    /**
     * 镜头震动，挂在 {@code ViewportEvent.ComputeCameraAngles}。
     *
     * <p>三段不同频率的正弦（偏航/俯仰/翻滚各占一份），幅度由 {@link #shake} 包络给出 ——
     * 这套写法与 {@code OrbitalScreenFX.shakeCamera} 一致，纯随机的每帧跳变看起来像掉帧。</p>
     */
    public static void applyCameraShake(ViewportEvent.ComputeCameraAngles event, Minecraft minecraft) {
        if (shake <= 0.001F || minecraft.player == null) {
            return;
        }
        float amp = MAX_SHAKE_DEGREES * shake;
        float phase = (minecraft.level == null ? 0L : minecraft.level.getGameTime()) + (float) event.getPartialTick();
        event.setYaw(event.getYaw() + Mth.sin(phase * 2.3F) * amp);
        event.setPitch(event.getPitch() + Mth.cos(phase * 3.1F) * amp * 0.7F);
        event.setRoll(event.getRoll() + Mth.sin(phase * 4.7F) * amp * 0.4F);
    }

    /** 钻孔途中从命中面飘起的粉尘（每 DRILL_DUST_PERIOD tick 一小撮，不至于糊眼）。 */
    private static void spawnDrillDust(BlockPos pos, BlockState state) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        for (int i = 0; i < 3; i++) {
            minecraft.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, state),
                    pos.getX() + RANDOM.nextDouble(), pos.getY() + 0.85D, pos.getZ() + RANDOM.nextDouble(),
                    (RANDOM.nextDouble() - 0.5D) * 0.02D, -0.01D - RANDOM.nextDouble() * 0.02D,
                    (RANDOM.nextDouble() - 0.5D) * 0.02D);
        }
    }
}
