package com.apocalypse.zombies.entity.ai;

import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.entity.SiegeZombie;
import com.apocalypse.zombies.registry.ModBlocks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import com.apocalypse.zombies.util.RLs;

import java.util.EnumSet;

/**
 * 攻城僵尸的「工事」能力：目标在高处就叠柱爬上去，前方是坑就搭桥。
 *
 * <p>两种模式共用一套落子逻辑，差别只在「往哪放」：</p>
 * <ul>
 *   <li><b>叠柱</b>（{@link #bridging} = false）—— 玩家站在柱顶 / 房顶 / 两格以上的高台上，
 *       寻路给不出路径时，僵尸原地起跳，在到达顶点那一刻把方块垫到脚下，一级一级往上盖。
 *       起跳与落子在同一个 tick 内配合：{@code deltaMovement.y} 由正转负的顶点就是落子时机。</li>
 *   <li><b>搭桥</b>（{@link #bridging} = true）—— 正前方两格可通行、但再下一格没有地板时，
 *       把方块铺在「前方脚下一格」，然后走上去。</li>
 * </ul>
 *
 * <p><b>用的是凭空生成的方块，不是背包</b>：模组的僵尸没有物品栏，这一条是设计上的取舍 ——
 * 放的是硬度 0.5 的尸壤块（config 可换），玩家空手一秒就能拆掉，所以「它们会搭路」是压力，
 * 不是无法拆除的违章建筑。</p>
 *
 * <p>所有世界改动都先过 {@code level.isClientSide()} 的门：Goal 在客户端实体上也会 tick。</p>
 */
public class SiegePillarGoal extends Goal {

    /** 水平距离上限（格）：目标跑到别的街区就别在这儿傻盖了。 */
    private static final double MAX_HORIZONTAL = 6.0D;

    /** 撞墙/走不动累计多少 tick 才认定「上不去」。 */
    private static final int STUCK_TICKS = 12;

    /** 起跳后的最小间隔（tick）：给物理一点时间离地。 */
    private static final int JUMP_INTERVAL = 4;

    private final SiegeZombie zombie;

    private int cooldown;
    private int jumpTicks;
    private int buildAnimTicks;
    /** 「从哪一 tick 开始走不动」的时间戳（-1 = 没卡住）。按 tickCount 算，不靠连续调用累加。 */
    private long stuckSince = -1L;
    /** 放下一格之后的停顿：让 build 动画播完，同时把 config 的冷却真正落到两次落子之间。 */
    private int restTicks;
    private boolean bridging;

    public SiegePillarGoal(SiegeZombie zombie) {
        this.zombie = zombie;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.zombie.level().isClientSide()) {
            return false;
        }
        if (this.cooldown > 0) {
            this.cooldown--;
            return false;
        }
        if (!this.zombie.hasSiegeAbility(Config.SIEGE_BUILD_FROM_TIER.get())) {
            return false;
        }
        LivingEntity target = this.zombie.getTarget();
        if (target == null || !target.isAlive()) {
            return false;
        }
        double horizontal = horizontalDistanceTo(target);
        if (horizontal > MAX_HORIZONTAL) {
            return false;
        }
        if (!this.zombie.onGround()) {
            return false;
        }
        double dy = target.getY() - this.zombie.getY();

        if (dy >= 1.2D) {
            // 目标在上方：只有「正常走不上去」才叠柱；楼梯/斜坡交给导航。
            // 这里要求连续 stuck 计数，而不是「这一 tick 没路径」—— 寻路刚被清空的那一两 tick
            // 也算没路径，直接信它会把它变成见坡就盖楼的傻瓜。
            if (!stuck(target, true)) {
                return false;
            }
            this.bridging = false;
            return true;
        }

        if (!Config.SIEGE_BRIDGE_ENABLED.get() || horizontal < 1.5D) {
            return false;
        }
        if (!stuck(target, false)) {
            return false;
        }
        this.bridging = true;
        return findGap() != null;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.zombie.level().isClientSide()) {
            return false;
        }
        LivingEntity target = this.zombie.getTarget();
        if (target == null || !target.isAlive()) {
            return false;
        }
        if (this.bridging) {
            return Config.SIEGE_BRIDGE_ENABLED.get() && this.zombie.distanceToSqr(target) < 144.0D;
        }
        // 叠到和目标差不多高就收手，把最后一小段交给近战
        return target.getY() - this.zombie.getY() >= 0.8D
                && horizontalDistanceTo(target) <= MAX_HORIZONTAL + 4.0D;
    }

    /**
     * 走不动 / 给不出路径 / 走到路径尽头却还够不着（目标在柱顶）。
     *
     * <p><b>为什么按 {@code tickCount} 的时间差而不是连续计数</b>：GoalSelector 只在
     * 「这个 Goal 能拿到旗子」的时候才调 {@code canUse}（{@code goalCanBeReplacedForAllFlags}
     * 在前、{@code canUse} 在后），近战/游荡 Goal 占着 MOVE 的那些 tick 里这里根本不会被问。
     * 用局部计数器攒 12 下，会被「问一拍、被别家占三拍」的节奏永远清零 —— 实测就是
     * 僵尸贴着柱子站着不叠。时间戳判定只要「第一次发现走不动」记下来，下次被问时时间差已经够了。</p>
     *
     * @param requireCounter true = 必须真的连续卡住 {@link #STUCK_TICKS} tick（叠柱用，
     *                       防止寻路重建的空档被误读成「上不去」）；
     *                       false = 「这一 tick 没有路径」就成立（搭桥用，桥洞判据本身已经足够具体）
     */
    private boolean stuck(LivingEntity target, boolean requireCounter) {
        boolean blocked = this.zombie.horizontalCollision
                || this.zombie.getNavigation().getPath() == null
                || (this.zombie.getNavigation().isDone() && this.zombie.distanceToSqr(target) < 16.0D);
        long now = this.zombie.tickCount;
        if (blocked) {
            if (this.stuckSince < 0L) {
                this.stuckSince = now;
            }
            if (now - this.stuckSince >= STUCK_TICKS) {
                return true;
            }
        } else {
            this.stuckSince = -1L;
        }
        return !requireCounter && this.zombie.getNavigation().getPath() == null;
    }

    @Override
    public void start() {
        this.zombie.getNavigation().stop();
        this.jumpTicks = 0;
        this.stuckSince = -1L;
        this.restTicks = 0;
    }

    @Override
    public void stop() {
        this.zombie.getNavigation().stop();
        this.zombie.setSiegeAction(SiegeZombie.ACTION_NONE);
        this.jumpTicks = 0;
        this.restTicks = 0;
        this.bridging = false;
        this.stuckSince = -1L;
    }

    @Override
    public void tick() {
        if (this.buildAnimTicks > 0) {
            this.buildAnimTicks--;
            if (this.buildAnimTicks == 0) {
                this.zombie.setSiegeAction(SiegeZombie.ACTION_NONE);
            }
        }
        LivingEntity target = this.zombie.getTarget();
        if (target == null) {
            return;
        }
        this.zombie.getLookControl().setLookAt(target, 30.0F, 30.0F);

        if (this.bridging) {
            tickBridge();
            return;
        }
        tickPillar();
    }

    /** 叠柱：落地就跳，顶点垫块。 */
    private void tickPillar() {
        if (this.restTicks > 0) {
            this.restTicks--;
            return;
        }
        if (this.zombie.onGround()) {
            if (this.jumpTicks > 0) {
                this.jumpTicks--;
                return;
            }
            this.zombie.getNavigation().stop();
            Vec3 motion = this.zombie.getDeltaMovement();
            this.zombie.setDeltaMovement(motion.x, 0.42D, motion.z);
            this.zombie.hasImpulse = true;
            this.jumpTicks = JUMP_INTERVAL;
            return;
        }
        // 顶点（上升转下降）时把方块垫到脚下空出来的那一格
        if (this.zombie.getDeltaMovement().y < 0.06D) {
            BlockPos under = this.zombie.blockPosition().below();
            if (canPlace(under)) {
                place(under);
            }
        }
    }

    /** 搭桥：把方块铺到正前方脚下一格。 */
    private void tickBridge() {
        this.zombie.getNavigation().stop();
        BlockPos spot = findGap();
        if (spot == null || !canPlace(spot)) {
            this.cooldown = 20;
            return;
        }
        place(spot);
    }

    /** 正前方两格可通行、而脚下一格没有地板 → 返回那一格；否则 null。 */
    private BlockPos findGap() {
        Direction dir = this.zombie.getDirection();
        BlockPos feet = this.zombie.blockPosition();
        BlockPos frontFeet = feet.relative(dir);
        Level level = this.zombie.level();
        if (!level.getBlockState(frontFeet).canBeReplaced()
                || !level.getBlockState(frontFeet.above()).canBeReplaced()) {
            return null;   // 前方是墙：那是拆墙的活
        }
        BlockPos spot = frontFeet.below();
        BlockState there = level.getBlockState(spot);
        boolean hasFloor = there.isSolid()
                && there.getFluidState().isEmpty()
                && !there.canBeReplaced();
        return hasFloor ? null : spot;
    }

    private boolean canPlace(BlockPos pos) {
        Level level = this.zombie.level();
        if (!level.getBlockState(pos).canBeReplaced()) {
            return false;
        }
        if (this.zombie.getBoundingBox().intersects(new AABB(pos))) {
            return false;
        }
        BlockState state = buildState();
        return state != null && state.canSurvive(level, pos);
    }

    private void place(BlockPos pos) {
        if (!(this.zombie.level() instanceof ServerLevel server)) {
            return;
        }
        BlockState state = buildState();
        if (state == null) {
            return;
        }
        server.setBlockAndUpdate(pos, state);
        server.playSound(null, pos, state.getSoundType().getPlaceSound(),
                SoundSource.BLOCKS, 1.0F, 0.7F);
        this.zombie.swing(InteractionHand.MAIN_HAND, true);
        this.zombie.setSiegeAction(SiegeZombie.ACTION_BUILD);
        this.buildAnimTicks = 6;
        // 落子后停顿：build 动画播完，两次落子之间也真的隔开 config 的冷却
        this.restTicks = Math.max(1, Config.SIEGE_BUILD_COOLDOWN.get());
        this.jumpTicks = 0;
    }

    /**
     * 落子用的方块：config 里的 id，取不到就退回本模组的尸壤块。
     *
     * <p>不做缓存：config 可能被 {@code /reload} 之外的方式改（游戏内配置界面写盘后重启），
     * 每次查一次注册表是哈希表查找，代价可以忽略。</p>
     */
    private static BlockState buildState() {
        try {
            ResourceLocation id = RLs.tryParse(Config.SIEGE_BUILD_BLOCK.get());
            if (id != null) {
                Block block = ForgeRegistries.BLOCKS.getValue(id);
                if (block != null) {
                    return block.defaultBlockState();
                }
            }
        } catch (RuntimeException ignored) {
            // 配置写坏了就退回默认方块，不让一只僵尸的配置错误把服务端 tick 干掉
        }
        return ModBlocks.CORPSE_SOIL.get().defaultBlockState();
    }

    private double horizontalDistanceTo(LivingEntity target) {
        double dx = target.getX() - this.zombie.getX();
        double dz = target.getZ() - this.zombie.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }
}
