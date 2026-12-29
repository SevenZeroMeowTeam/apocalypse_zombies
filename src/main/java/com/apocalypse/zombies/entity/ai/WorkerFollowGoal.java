package com.apocalypse.zombies.entity.ai;

import com.apocalypse.zombies.entity.worker.WorkerHost;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * 跟着「她服务的那个人」走 —— 给不是原版宠物的载体用（银铃）。
 *
 * <p>为什么不直接用原版 {@code FollowOwnerGoal}：那个目标的构造参数写死了
 * {@code TamableAnimal}，而银铃刻意不占玩家的宠物栏（见 {@code SilverBellEntity} 的类注释），
 * 她是 {@code PathfinderMob}。逻辑照搬原版那条的三段式：太近不看、中等距离重算路径、
 * 太远直接传送回身边。</p>
 *
 * <p>优先级要排在劳作目标<b>之上</b>：主人走出去十几格，她应该先跟上再回去砍树，
 * 而不是抱着斧子在原地对着空气挥（猫耳娘那条 {@code FollowOwnerGoal} 也是这个次序）。</p>
 *
 * @param <W> 宿主类型（需要同时是 {@code Mob} 与 {@link WorkerHost}）
 */
public class WorkerFollowGoal<W extends Mob & WorkerHost> extends Goal {

    /** 超过这个距离就传送回身边（她的索敌视野 24 格，比这还远说明已经不在一个片区域了）。 */
    private static final double TELEPORT_DIST = 24.0D;

    /** 重算路径的间隔：每 tick 调一次 moveTo 会把寻路开销摊满整帧。 */
    private static final int REPATH_TICKS = 10;

    /** 落点从主人脚下往上最多找几格（主人站在坑里时，传送到坑底会被卡住）。 */
    private static final int LANDING_SEARCH = 48;

    private final W mob;
    private final double speed;
    private final float startDist;
    private final float stopDist;

    private LivingEntity target;
    private int timeToRecalcPath;

    /**
     * @param mob       宿主
     * @param speed     跟随速度倍率（乘在移动属性上）
     * @param startDist 隔多久开始追（格）
     * @param stopDist  追到多近算停（格，别贴脸挡视线）
     */
    public WorkerFollowGoal(W mob, double speed, float startDist, float stopDist) {
        this.mob = mob;
        this.speed = speed;
        this.startDist = startDist;
        this.stopDist = stopDist;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (!this.mob.workerEnabled() || !this.mob.followEnabled() || !this.mob.isBonded()) {
            return false;
        }
        LivingEntity owner = this.mob.workerOwner();
        if (owner == null || !owner.isAlive() || owner.isSpectator()) {
            return false;
        }
        if (this.mob.distanceToSqr(owner) < (double) (this.startDist * this.startDist)) {
            return false;
        }
        this.target = owner;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity owner = this.target;
        if (!this.mob.isBonded() || owner == null || !owner.isAlive() || owner.isSpectator()) {
            return false;
        }
        double distSq = this.mob.distanceToSqr(owner);
        return distSq > (double) (this.stopDist * this.stopDist) && distSq > 4.0D;
    }

    @Override
    public void start() {
        this.timeToRecalcPath = REPATH_TICKS;
    }

    @Override
    public void stop() {
        this.target = null;
        this.mob.getNavigation().stop();
    }

    @Override
    public void tick() {
        LivingEntity owner = this.target;
        if (owner == null) {
            return;
        }
        this.mob.lookAt(owner, 30.0F, 30.0F);
        double distSq = this.mob.distanceToSqr(owner);
        if (distSq > TELEPORT_DIST * TELEPORT_DIST) {
            if (this.teleportNear(owner)) {
                return;
            }
        }
        if (--this.timeToRecalcPath <= 0) {
            this.timeToRecalcPath = REPATH_TICKS;
            // 贴得越近越慢：全速冲过来会把她自己甩过头，来回抖动很难看
            double rate = distSq > 100.0D ? this.speed : this.speed * 0.75D;
            this.mob.getNavigation().moveTo(owner, rate);
        }
    }

    /**
     * 传送回主人身边。落点必须是一块干净的地方 —— 原版允许把宠物塞进主人脚边任意一格，
     * 我们宁可这一拍不传（继续走路追），也不要她卡进石头里。
     *
     * @return 传成功返回 true
     */
    private boolean teleportNear(LivingEntity owner) {
        if (!(this.mob.level() instanceof ServerLevel server)) {
            return false;
        }
        BlockPos base = BlockPos.containing(owner.getX(), owner.getY(), owner.getZ());
        for (int dy = 0; dy <= LANDING_SEARCH; ++dy) {
            BlockPos feet = base.above(dy);
            if (!server.isEmptyBlock(feet) || !server.isEmptyBlock(feet.above())) {
                continue;
            }
            this.mob.teleportTo(feet.getX() + 0.5D, feet.getY() + 1.0D, feet.getZ() + 0.5D);
            this.mob.setDeltaMovement(0.0D, 0.0D, 0.0D);
            this.mob.getNavigation().stop();
            server.playSound(null, feet, SoundEvents.ENDERMAN_TELEPORT, SoundSource.NEUTRAL, 0.5F, 1.0F);
            server.sendParticles(ParticleTypes.PORTAL, this.mob.getX(), this.mob.getY() + 0.5D,
                    this.mob.getZ(), 24, 0.3D, 0.6D, 0.3D, 0.1D);
            return true;
        }
        return false;
    }
}
