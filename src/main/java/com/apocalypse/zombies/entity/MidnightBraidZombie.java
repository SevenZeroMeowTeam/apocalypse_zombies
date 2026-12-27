package com.apocalypse.zombies.entity;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 午夜辫：GeckoLib 女僵尸，三招（苍蓝贯拳 / 绯丝结网 / 星陨裁枪）。
 *
 * <p>模型与特效来自 AutoMods 出的包（{@code art/autopacks/midnight_braid/}）。她比
 * {@link PaleLilyZombie} 硬一档、慢半拍：三招都有前摇长的预警，代价换成更高的单击伤害，
 * 「贴身才危险」的手感也和苍白百合区分开。</p>
 *
 * <p>命中的落点统一读 {@link FxEliteZombie#fxAnchorOrNone()}（起手瞬间冻结的目标脚下），
 * 和客户端特效层看的是同一个坐标 —— 玩家躲开就同时躲开伤害与演出，不会出现「没打到却炸了」。</p>
 */
public class MidnightBraidZombie extends FxEliteZombie {

    private static final EliteAbility[] ROTATION = {
            EliteAbility.BRAID_JAB, EliteAbility.BRAID_WEB, EliteAbility.BRAID_LANCES};

    private static final int[] ROTATION_COOLDOWN = {40, 96, 184};

    private static final double JAB_RANGE = 4.4D;
    private static final double JAB_DAMAGE = 8.0D;
    private static final double JAB_CHAIN_RADIUS = 3.2D;
    private static final double JAB_CHAIN_DAMAGE = 3.0D;

    private static final double WEB_MIN_RANGE = 2.5D;
    private static final double WEB_MAX_RANGE = 20.0D;
    private static final double WEB_DAMAGE = 6.0D;
    private static final double WEB_RADIUS = 3.0D;

    private static final double LANCE_MIN_RANGE = 2.0D;
    private static final double LANCE_MAX_RANGE = 24.0D;
    private static final double LANCE_RING_RADIUS = 2.7D;
    private static final double LANCE_HIT_RADIUS = 1.7D;
    private static final double LANCE_DAMAGE = 5.5D;
    private static final int LANCE_COUNT = 7;

    /** 光环时长（tick）：都长于基类的 40t 周期，圈内不断档、出圈 1~1.5s 后自然掉。 */
    private static final int AURA_ALLY_DURATION = 70;
    private static final int AURA_FOE_DURATION = 60;

    public MidnightBraidZombie(EntityType<? extends Zombie> type, Level level) {
        super(type, level);
        this.xpReward = 22;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return eliteAttributes()
                .add(Attributes.MAX_HEALTH, 70.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.28D)
                .add(Attributes.ATTACK_DAMAGE, 6.0D)
                .add(Attributes.ARMOR, 4.0D)
                .add(Attributes.FOLLOW_RANGE, 32.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.25D);
    }

    // ------------------------------------------------------------------ 表契约

    @Override
    public String fxKey() {
        return com.apocalypse.zombies.client.renderer.SkillFxSpec.MIDNIGHT_BRAID_KEY;
    }

    @Override
    protected EliteAbility[] rotation() {
        return ROTATION;
    }

    @Override
    protected int[] rotationGaps() {
        return ROTATION_COOLDOWN;
    }

    @Override
    protected boolean slotReady(int index) {
        return switch (ROTATION[index]) {
            case BRAID_JAB -> this.hasTargetInRange(1.0D, JAB_RANGE);
            case BRAID_WEB -> this.hasTargetInRange(WEB_MIN_RANGE, WEB_MAX_RANGE);
            case BRAID_LANCES -> this.hasTargetInRange(LANCE_MIN_RANGE, LANCE_MAX_RANGE);
            default -> false;
        };
    }

    /**
     * 速度是拿 {@code animations/midnight_braid.animation.json} 的关键帧插值量出来的（峰值 = 全骨骼
     * 旋转+位移累计偏差最大的那一帧），目标是让最大动作压在命中点上：
     * <ul>
     *   <li>JabCross 原长 22t、峰值在第 64%（14.2t）。贯拳的命中点是 10t → 1.4 倍速（峰值 10.1t，
     *       整段 15.7t 收在 22t 里）。</li>
     *   <li>结网改用 FrontKick：原长 20t、峰值 33%（6.7t），0.6 倍速 = 峰值 11.2t，网在第 15t
     *       落到冻住的锚点，中间那 4t 正好是「甩出去」的飞行距离。原来的 Portrait 是段立绘，
     *       全片累计动作量只有 18（JabCross 是 514），播起来等于站着不动。</li>
     *   <li>裁枪阵（命中点 30t）用同一段 JabCross 放慢到 0.47 倍速：峰值 30.2t、整段 47t 收在
     *       58t 的招式里，剩下的时间交回 idle。快放的直拳和慢放的双手横扫看着是两回事，
     *       而且中间还隔着一记 FrontKick，不会读成同一个技能。</li>
     * </ul>
     */
    @Override
    protected String castClip(EliteAbility ability) {
        return switch (ability) {
            case BRAID_JAB -> "JabCross";
            case BRAID_WEB -> "FrontKick";
            case BRAID_LANCES -> "JabCross";
            default -> null;
        };
    }

    @Override
    protected float castSpeed(EliteAbility ability) {
        return switch (ability) {
            case BRAID_JAB -> 1.4F;
            case BRAID_WEB -> 0.6F;
            case BRAID_LANCES -> 0.47F;
            default -> 1.0F;
        };
    }

    /** 普攻借甩手：原长 8t、峰值 2.5t，命中那一 tick 手上正有动作。 */
    @Override
    protected String meleeClip() {
        return "swing_hand";
    }

    @Override
    protected String walkClip(boolean running) {
        return running ? "run" : "walk";
    }

    @Override
    protected String idleClip() {
        return "idle";
    }

    // ------------------------------------------------------------------ 光环

    /**
     * 弹匣领域。她和苍白百合分得很开：百合给的是「跑得快 + 挨得打」，她给的是「打得疼 + 有盾」
     * —— 力量 I + 吸收 I，僵尸跳上来一刀比一刀重，头上还顶着四颗临时的金心。
     *
     * <p>给玩家的是虚弱 I + 饥饿 I：近战被砍一半。这个减益是躲得开的 —— 她的半径只有
     * {@code elite_aura_radius}，被贴住才吃亏，正好对上「贴身才危险」的定位。头上的灰烟取自
     * 她自己那套枪口烟（{@code POOF}），玩家看见烟就知道自己被压住了。</p>
     */
    @Override
    protected void aura(ServerLevel level, List<Zombie> allies, List<Player> victims) {
        for (Zombie member : allies) {
            member.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, AURA_ALLY_DURATION, 0, true, false));
            member.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, AURA_ALLY_DURATION, 0, true, true));
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    member.getX(), member.getEyeY() + 0.35D, member.getZ(),
                    2, 0.28D, 0.2D, 0.28D, 0.0D);
        }
        for (Player player : victims) {
            player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, AURA_FOE_DURATION, 0, true, true));
            player.addEffect(new MobEffectInstance(MobEffects.HUNGER, AURA_FOE_DURATION, 0, true, false));
            level.sendParticles(ParticleTypes.POOF,
                    player.getX(), player.getEyeY() + 0.2D, player.getZ(),
                    2, 0.3D, 0.22D, 0.3D, 0.02D);
        }
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                this.getX(), this.getY() + 1.1D, this.getZ(),
                5, 0.5D, 0.3D, 0.5D, 0.0D);
    }

    // ------------------------------------------------------------------ 技能

    @Override
    protected void onAbilityStart() {
        super.onAbilityStart();
        switch (this.getAbility()) {
            // 蓄电的滋滋声：出拳前 0.5 秒就该听见
            case BRAID_JAB -> this.playSound(SoundEvents.BLAZE_AMBIENT, 1.3F, 1.8F);
            // 拉丝的黏响：网收起来之前玩家有 0.75 秒可以脱身
            case BRAID_WEB -> this.playSound(SoundEvents.SPIDER_AMBIENT, 1.5F, 1.6F);
            case BRAID_LANCES -> this.playSound(SoundEvents.BEACON_ACTIVATE, 1.3F, 1.9F);
            default -> {
            }
        }
    }

    @Override
    protected void onAbilityImpact() {
        if (!(this.level() instanceof ServerLevel level)) {
            return;
        }
        switch (this.getAbility()) {
            case BRAID_JAB -> this.castJab(level);
            case BRAID_WEB -> this.castWeb(level);
            case BRAID_LANCES -> this.castLances(level);
            default -> {
            }
        }
    }

    /** 苍蓝贯拳：单体重击 + 点燃，再往目标身后岔一道贯穿弧电（3 点、只炸一次）。 */
    private void castJab(ServerLevel level) {
        this.playSound(SoundEvents.PLAYER_ATTACK_CRIT, 1.5F, 1.9F);
        LivingEntity target = this.getTarget();
        if (target == null || !target.isAlive()) {
            return;
        }
        target.hurt(this.damageSources().mobAttack(this), (float) JAB_DAMAGE);
        target.setSecondsOnFire(5);
        Vec3 look = this.flatLook();
        target.push(look.x * 0.8D, 0.3D, look.z * 0.8D);
        target.hurtMarked = true;
        for (int i = 0; i < 26; i++) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    target.getX() + (this.random.nextDouble() - 0.5D) * 0.9D,
                    target.getY() + this.random.nextDouble() * target.getBbHeight(),
                    target.getZ() + (this.random.nextDouble() - 0.5D) * 0.9D,
                    1, 0.0D, 0.0D, 0.0D, 0.06D);
        }
        // 贯穿：目标身后 3.2 格内最多再带走两个
        Vec3 beyond = new Vec3(target.getX() + look.x * 1.8D, target.getY() + 0.6D,
                target.getZ() + look.z * 1.8D);
        for (LivingEntity chain : this.livingNear(beyond, JAB_CHAIN_RADIUS)) {
            if (chain == target || chain == this) {
                continue;
            }
            chain.hurt(this.damageSources().mobAttack(this), (float) JAB_CHAIN_DAMAGE);
            chain.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 0));
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, chain.getX(), chain.getEyeY(),
                    chain.getZ(), 8, 0.25D, 0.3D, 0.25D, 0.05D);
        }
    }

    /** 绯丝结网：锚点处 3 格重伤 + 深度减速（4 级，基本走不动）+ 虚弱，并往她身边拽一把。 */
    private void castWeb(ServerLevel level) {
        this.playSound(SoundEvents.SPIDER_STEP, 1.7F, 0.6F);
        this.playSound(SoundEvents.SPIDER_HURT, 1.3F, 1.7F);
        Vec3 centre = this.anchorCentre();
        for (LivingEntity victim : this.livingNear(centre, WEB_RADIUS)) {
            double dx = victim.getX() - centre.x;
            double dz = victim.getZ() - centre.z;
            if (dx * dx + dz * dz > WEB_RADIUS * WEB_RADIUS) {
                continue;
            }
            victim.hurt(this.damageSources().mobAttack(this), (float) WEB_DAMAGE);
            victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 160, 4));
            victim.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 200, 1));
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len > 0.4D) {
                // 收网：把人往阵眼拽，而不是推开 —— 减速才有意义
                victim.push(-dx / len * 0.45D, 0.08D, -dz / len * 0.45D);
                victim.hurtMarked = true;
            }
            level.sendParticles(ParticleTypes.WITCH, victim.getX(), victim.getEyeY(), victim.getZ(),
                    12, 0.3D, 0.35D, 0.3D, 0.04D);
        }
        for (int i = 0; i < 12; i++) {
            double ang = i * Math.PI / 6.0D;
            level.sendParticles(ParticleTypes.CRIT,
                    centre.x + Math.cos(ang) * WEB_RADIUS * 0.8D, centre.y + 0.6D,
                    centre.z + Math.sin(ang) * WEB_RADIUS * 0.8D, 1, 0.1D, 0.1D, 0.1D, 0.02D);
        }
    }

    /** 星陨裁枪：锚点周围 7 个落点（中心 + 六边环），每根 1.7 格、5.5 点。 */
    private void castLances(ServerLevel level) {
        this.playSound(SoundEvents.ANVIL_LAND, 1.1F, 1.7F);
        Vec3 centre = this.anchorCentre();
        List<Vec3> points = this.lancePoints(centre);
        for (Vec3 point : points) {
            for (LivingEntity victim : this.livingNear(point, LANCE_HIT_RADIUS)) {
                double dx = victim.getX() - point.x;
                double dz = victim.getZ() - point.z;
                if (dx * dx + dz * dz > LANCE_HIT_RADIUS * LANCE_HIT_RADIUS) {
                    continue;
                }
                victim.hurt(this.damageSources().mobAttack(this), (float) LANCE_DAMAGE);
                victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
                double len = Math.sqrt(dx * dx + dz * dz);
                victim.push(len > 1.0E-3D ? dx / len * 0.3D : 0.0D, 0.42D,
                        len > 1.0E-3D ? dz / len * 0.3D : 0.0D);
                victim.hurtMarked = true;
            }
            // 落点的粒子比伤害晚半拍发也看不出来，这里同帧发就够了：枪是「插进地里」的
            for (int i = 0; i < 9; i++) {
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                        point.x + (this.random.nextDouble() - 0.5D) * 1.2D,
                        point.y + this.random.nextDouble() * 3.2D,
                        point.z + (this.random.nextDouble() - 0.5D) * 1.2D,
                        1, 0.0D, 0.0D, 0.0D, 0.08D);
            }
            level.sendParticles(ParticleTypes.POOF, point.x, point.y + 0.3D, point.z,
                    6, 0.25D, 0.15D, 0.25D, 0.06D);
        }
    }

    /** 落点：中心一根 + 半径 2.7 的环上六根（和特效层 lanceWings 的六翼对得上）。 */
    private List<Vec3> lancePoints(Vec3 centre) {
        List<Vec3> points = new ArrayList<>(LANCE_COUNT);
        points.add(centre);
        for (int i = 0; i < LANCE_COUNT - 1; i++) {
            double ang = i * Math.PI * 2.0D / (LANCE_COUNT - 1) + Math.toRadians(15.0D);
            points.add(new Vec3(centre.x + Math.cos(ang) * LANCE_RING_RADIUS, centre.y,
                    centre.z + Math.sin(ang) * LANCE_RING_RADIUS));
        }
        return points;
    }

    /** 特效层同一份落点基准：冻结的锚点，没有就退回到身前 3 格。 */
    private Vec3 anchorCentre() {
        return this.fxAnchorOrNone()
                .map(pos -> new Vec3(anchorX(pos), pos.getY() + 0.1D, anchorZ(pos)))
                .orElseGet(() -> {
                    Vec3 flat = this.flatLook();
                    return new Vec3(this.getX() + flat.x * 3.0D, this.getY(), this.getZ() + flat.z * 3.0D);
                });
    }

    private Vec3 flatLook() {
        Vec3 look = this.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0.0D, look.z);
        return flat.lengthSqr() < 1.0E-4D ? new Vec3(0.0D, 0.0D, 1.0D) : flat.normalize();
    }

    /** 以某个点为中心的方框内的活物（僵尸同伴除外）。 */
    private List<LivingEntity> livingNear(Vec3 centre, double radius) {
        if (!(this.level() instanceof ServerLevel level)) {
            return List.of();
        }
        AABB box = new AABB(BlockPos.containing(centre.x, centre.y, centre.z))
                .inflate(radius, Math.max(2.0D, radius * 0.8D), radius);
        return level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e != this && e.isAlive() && !(e instanceof Monster));
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        if (target instanceof Zombie || target instanceof PaleLilyZombie
                || target instanceof MidnightBraidZombie) {
            return false;
        }
        return super.canAttack(target);
    }
}
