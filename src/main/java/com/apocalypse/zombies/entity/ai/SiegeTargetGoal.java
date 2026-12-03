package com.apocalypse.zombies.entity.ai;

import com.apocalypse.zombies.entity.SiegeZombie;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * 攻城僵尸的索敌：<b>只按距离，不问可达性与视线</b>。
 *
 * <p><b>为什么必须单开一条</b>：模组现有的 {@link PreyTargetGoal}（优先级 1）会在目标「走不到」
 * 时主动放弃（占住 TARGET 但把目标置空）——那是为了修近战怪锁着柱顶村民不动的死锁。
 * 但对攻城僵尸来说，「走不到」恰恰是它的工作起点：玩家把自己砌在屋子里、站在柱顶上，
 * 正是它要拆墙和叠柱的时刻。少了这条，它的两个攻城 Goal 永远拿不到目标，整套设计等于没接上
 * （开发服实测：村民关在石板密室里，攻城僵尸只会原地游荡）。</p>
 *
 * <p><b>为什么放在优先级 0</b>：必须压过 {@link PreyTargetGoal} 的「空转不放权」，
 * 否则每次扫描都会被判成「够不着 ⇒ 置空」。代价是它会隔墙锁定视野内的玩家 ——
 * 这是刻意保留的「尸潮嗅到活人」的体感，且只作用于这一种僵尸。</p>
 *
 * <p><b>不锁天边的人</b>：范围是 config 的 {@code siege.sense_range}（默认 24 格），
 * 而不是追随距离 48。隔墙感知 48 格会让它从半张地图外来堵门，观感上像开了挂。</p>
 */
public class SiegeTargetGoal extends Goal {

    /** 扫描间隔（tick）：全量找最近玩家不贵，但没必要每 tick 一次。 */
    private static final int SCAN_INTERVAL = 10;

    private final SiegeZombie mob;
    private final double range;

    @Nullable
    private LivingEntity candidate;
    private int cooldown;

    public SiegeTargetGoal(SiegeZombie mob, double range) {
        this.mob = mob;
        this.range = Math.max(4.0D, range);
        this.setFlags(EnumSet.of(Goal.Flag.TARGET));
    }

    @Override
    public boolean canUse() {
        if (this.mob.level().isClientSide()) {
            return false;
        }
        if (this.cooldown > 0) {
            this.cooldown--;
            return false;
        }
        this.cooldown = SCAN_INTERVAL;

        // 已经有能用的目标就不抢：把机会留给还击 / 仇恨传播那几条
        LivingEntity current = this.mob.getTarget();
        if (current != null && usable(current)) {
            return false;
        }
        this.candidate = findNearest();
        return this.candidate != null;
    }

    @Override
    public void start() {
        if (this.candidate != null) {
            this.mob.setTarget(this.candidate);
        }
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity target = this.mob.getTarget();
        return target != null && usable(target);
    }

    @Override
    public void stop() {
        this.candidate = null;
    }

    private boolean usable(LivingEntity target) {
        return target.isAlive()
                && this.mob.canAttack(target)
                && this.mob.distanceToSqr(target) <= this.range * this.range;
    }

    /**
     * 最近的玩家优先；附近没有玩家才轮到村民。
     *
     * <p>不要求视线，也不问路径 —— 这两条正是它区别于此前的索敌的地方。</p>
     */
    @Nullable
    private LivingEntity findNearest() {
        AABB box = this.mob.getBoundingBox().inflate(this.range, 8.0D, this.range);
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;

        for (Player player : this.mob.level().getEntitiesOfClass(Player.class, box, this::isHuntablePlayer)) {
            double distance = this.mob.distanceToSqr(player);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = player;
            }
        }
        if (best != null) {
            return best;
        }
        for (AbstractVillager villager : this.mob.level().getEntitiesOfClass(
                AbstractVillager.class, box, entity -> entity.isAlive() && !entity.isBaby())) {
            double distance = this.mob.distanceToSqr(villager);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = villager;
            }
        }
        return best;
    }

    private boolean isHuntablePlayer(Player player) {
        return player.isAlive() && !player.isCreative() && !player.isSpectator()
                && this.mob.canAttack(player);
    }
}
