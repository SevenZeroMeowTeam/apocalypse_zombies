package com.apocalypse.zombies.entity.ai;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.entity.SiegeZombie;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * 攻城僵尸的「拆墙」：被挡住时砸穿挡路的白名单方块。
 *
 * <p><b>只在真的走不过去时成立</b>：目标贴脸（≤ 2 格）让给近战；导航还能算出路时不拆 ——
 * 否则僵尸会绕着玩家的房子见墙就砸，看起来像个失控的拆迁机。</p>
 *
 * <p><b>只砸白名单</b>：{@link #SIEGE_BREAKABLE} 标签里全是木板 / 门 / 栅栏 / 玻璃 / 石砖之类的
 * 「工事材料」，基岩、黑曜石、矿石、箱子都不在里面；代码里再加一道 {@code getDestroySpeed < 0}
 * 的保险（基岩级的方块即使误进标签也砸不动）。</p>
 *
 * <p><b>方向过滤</b>：候选方块必须落在「自己 → 目标」这条线的 ±70° 扇面内 ——
 * 这样它砸的一定是通向玩家的那面墙，而不是身后的栅栏。</p>
 *
 * <p>破坏无掉落（{@code destroyBlock(pos, false)}）：拆家是手段，不是给玩家送建材的途径。</p>
 */
public class SiegeBreakGoal extends Goal {

    /** 可拆方块的标签。数据包在 {@code data/apocalypse_zombies/tags/blocks/siege_breakable.json}。 */
    public static final TagKey<Block> SIEGE_BREAKABLE =
            BlockTags.create(new ResourceLocation(ApocalypseZombies.MOD_ID, "siege_breakable"));

    /** 索敌扫描间隔（tick）：Goal 没运行时每 tick 都会被问一次 canUse，全量扫必须节流。 */
    private static final int SCAN_INTERVAL = 20;

    /** 够不到就把方块拉黑这么久，防「走不到 → 换目标 → 又是它」的死循环。 */
    private static final int UNREACHABLE_COOLDOWN = 200;

    /** 导航走不动超过这么多 tick 就拉黑换目标。 */
    private static final int STUCK_TICKS = 60;

    /** 够得着的距离（格，眼睛到方块中心）。 */
    private static final double REACH = 2.9D;

    /** 候选方块与「指向目标」方向的点积下限（≈ ±70° 扇面）。 */
    private static final double DIRECTION_DOT = 0.35D;

    private final SiegeZombie zombie;

    private BlockPos targetPos;
    private BlockPos blacklist;
    private int blacklistTicks;
    private int scanCooldown;
    private int workTicks;
    private int cooldown;
    private int stuckTicks;
    /** 「从哪一 tick 开始被挡住」的时间戳（-1 = 没卡住）。见 {@link #isBlocked} 的注释。 */
    private long blockedSince = -1L;

    public SiegeBreakGoal(SiegeZombie zombie) {
        this.zombie = zombie;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.zombie.level().isClientSide()) {
            return false;   // 客户端也 tick Goal，世界改动只能在服务端做
        }
        if (this.cooldown > 0) {
            this.cooldown--;
            return false;
        }
        LivingEntity target = this.zombie.getTarget();
        if (target == null || !target.isAlive()) {
            return false;
        }
        if (!this.zombie.hasSiegeAbility(Config.SIEGE_BREAK_FROM_TIER.get())) {
            return false;
        }
        // 贴脸就交给近战，不去啃脚下的方块
        if (this.zombie.distanceToSqr(target) < 4.0D) {
            return false;
        }
        if (!isBlocked(target)) {
            return false;
        }
        if (this.blacklistTicks > 0) {
            this.blacklistTicks--;
        }
        if (this.scanCooldown > 0) {
            this.scanCooldown--;
            return false;
        }
        this.scanCooldown = SCAN_INTERVAL;
        this.targetPos = findBlock(target);
        return this.targetPos != null;
    }

    /**
     * 「走不过去」的判据：撞墙累计，或者寻路给不出任何路径。
     *
     * <p>{@code Navigation#isDone()} 在「没有路径」时也为真（实现是
     * {@code path == null || path.isDone()}），所以不能拿它当「走不到」的证据 ——
     * 真正区分得开的是 {@code getPath() == null} 加上「目标还远」。
     * 这个组合同时覆盖了「刚生成、还没算路」的一两 tick，代价只是让它先砸眼前的墙，方向是对的。</p>
     *
     * <p>撞墙那一路按 {@code tickCount} 的时间差算，而不是在 {@code canUse} 里累加：GoalSelector
     * 只在这条 Goal 能拿到旗子时才问 {@code canUse}，近战/游荡占着 MOVE 的 tick 里这里不会被调用，
     * 局部计数器会被「问一拍占三拍」的节奏永远清零。</p>
     */
    private boolean isBlocked(LivingEntity target) {
        boolean colliding = this.zombie.horizontalCollision;
        boolean pathless = this.zombie.getNavigation().getPath() == null
                && this.zombie.distanceToSqr(target) > 9.0D;
        long now = this.zombie.tickCount;
        if (colliding) {
            if (this.blockedSince < 0L) {
                this.blockedSince = now;
            }
            if (now - this.blockedSince >= 10) {
                return true;
            }
        } else {
            this.blockedSince = -1L;
        }
        return pathless;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.zombie.level().isClientSide() || this.targetPos == null) {
            return false;
        }
        LivingEntity target = this.zombie.getTarget();
        if (target == null || !target.isAlive()) {
            return false;
        }
        if (!this.zombie.level().getBlockState(this.targetPos).is(SIEGE_BREAKABLE)) {
            return false;   // 别人先拆了 / 方块变了
        }
        return this.zombie.distanceToSqr(Vec3.atCenterOf(this.targetPos)) < 36.0D;
    }

    @Override
    public void start() {
        this.workTicks = 0;
        this.stuckTicks = 0;
        if (this.targetPos != null) {
            Vec3 center = Vec3.atCenterOf(this.targetPos);
            this.zombie.getNavigation().moveTo(center.x, center.y, center.z, 1.0D);
        }
    }

    @Override
    public void stop() {
        this.zombie.getNavigation().stop();
        this.zombie.setSiegeAction(SiegeZombie.ACTION_NONE);
        this.targetPos = null;
        this.workTicks = 0;
    }

    @Override
    public void tick() {
        if (this.targetPos == null) {
            return;
        }
        Vec3 center = Vec3.atCenterOf(this.targetPos);
        this.zombie.getLookControl().setLookAt(center.x, center.y, center.z, 30.0F, 30.0F);

        double distance = this.zombie.getEyePosition().distanceTo(center);
        if (distance > REACH) {
            // 走路阶段：让行走动画说话
            this.zombie.setSiegeAction(SiegeZombie.ACTION_NONE);
            if (this.zombie.getNavigation().isDone() || this.zombie.horizontalCollision) {
                this.stuckTicks++;
                if (this.stuckTicks % 20 == 0) {
                    this.zombie.getNavigation().moveTo(center.x, center.y, center.z, 1.0D);
                }
                if (this.stuckTicks > STUCK_TICKS) {
                    blacklistAndStop();
                }
            } else {
                this.stuckTicks = 0;
            }
            return;
        }

        // 到位：站定，开砸
        this.stuckTicks = 0;
        this.zombie.getNavigation().stop();
        this.zombie.setSiegeAction(SiegeZombie.ACTION_SMASH);
        this.workTicks++;

        if (this.workTicks % 6 == 0) {
            this.zombie.swing(InteractionHand.MAIN_HAND, true);
        }
        if (this.workTicks % 4 == 0) {
            emitHitFeedback(center);
        }
        if (this.workTicks >= Math.max(1, Config.SIEGE_BREAK_TICKS.get())) {
            smash();
        }
    }

    private void emitHitFeedback(Vec3 center) {
        if (!(this.zombie.level() instanceof ServerLevel server)) {
            return;
        }
        BlockState state = server.getBlockState(this.targetPos);
        server.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                center.x, center.y, center.z, 8, 0.25D, 0.25D, 0.25D, 0.02D);
        server.playSound(null, this.targetPos, state.getSoundType().getHitSound(),
                SoundSource.BLOCKS, 0.7F, 0.8F);
    }

    private void smash() {
        Level level = this.zombie.level();
        BlockState state = level.getBlockState(this.targetPos);
        if (state.is(SIEGE_BREAKABLE) && state.getDestroySpeed(level, this.targetPos) >= 0.0F) {
            level.destroyBlock(this.targetPos, false);
            level.playSound(null, this.targetPos, state.getSoundType().getBreakSound(),
                    SoundSource.BLOCKS, 1.0F, 0.75F);
        }
        this.zombie.setSiegeAction(SiegeZombie.ACTION_NONE);
        this.cooldown = Math.max(0, Config.SIEGE_BREAK_COOLDOWN.get());
        this.targetPos = null;
        this.workTicks = 0;
    }

    private void blacklistAndStop() {
        this.blacklist = this.targetPos;
        this.blacklistTicks = UNREACHABLE_COOLDOWN;
        this.zombie.getNavigation().stop();
        this.zombie.setSiegeAction(SiegeZombie.ACTION_NONE);
        this.targetPos = null;
        this.workTicks = 0;
    }

    /**
     * 在半径内找「通向目标」的最近可拆方块。
     *
     * <p>评分 = 水平距离 − 2 × 方向点积：近的优先，越正对目标越优先。
     * 自己身体占的两格、以及脚下那一格永远跳过（砸自己地板等于自掘坟墓）。</p>
     */
    private BlockPos findBlock(LivingEntity target) {
        int radius = Config.SIEGE_BREAK_RADIUS.get();
        BlockPos origin = this.zombie.blockPosition();
        Level level = this.zombie.level();

        double dx = target.getX() - this.zombie.getX();
        double dz = target.getZ() - this.zombie.getZ();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-4D) {
            return null;
        }
        double dirX = dx / length;
        double dirZ = dz / length;

        BlockPos floor = origin.below();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(
                origin.offset(-radius, -1, -radius),
                origin.offset(radius, 2, radius))) {
            if (pos.equals(floor)) {
                continue;
            }
            if (this.blacklistTicks > 0 && pos.equals(this.blacklist)) {
                continue;
            }
            if (this.zombie.getBoundingBox().intersects(new AABB(pos))) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (!state.is(SIEGE_BREAKABLE)) {
                continue;
            }
            // 基岩级（getDestroySpeed < 0）连误配进标签也砸不动
            if (state.getDestroySpeed(level, pos) < 0.0F) {
                continue;
            }
            double toX = pos.getX() + 0.5D - this.zombie.getX();
            double toZ = pos.getZ() + 0.5D - this.zombie.getZ();
            double blockDistance = Math.max(0.5D, Math.sqrt(toX * toX + toZ * toZ));
            double dot = (toX * dirX + toZ * dirZ) / blockDistance;
            if (dot < DIRECTION_DOT) {
                continue;
            }
            double score = blockDistance - dot * 2.0D;
            if (score < bestScore) {
                bestScore = score;
                best = pos.immutable();
            }
        }
        return best;
    }
}
