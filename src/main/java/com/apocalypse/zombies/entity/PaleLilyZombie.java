package com.apocalypse.zombies.entity;

import java.util.List;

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
 * 苍白百合：GeckoLib 女僵尸，三招（交叉爪击 / 飞刃齐射 / 百花绽爆）。
 *
 * <p>模型与特效来自 AutoMods 出的包（{@code art/autopacks/pale_lily/}），动画剪辑名沿用源包
 * 裸名。技能表、每招的独立冷却、以及命中数值都在这个文件里；特效图层在
 * {@link com.apocalypse.zombies.client.renderer.SkillFxSpec} 的 {@code pale_lily} 表里按拍号对齐，
 * 由 {@code autopack_import.py --check} 和台账逐条核对。</p>
 *
 * <p>伤害刻意低于 {@code BrideZombie} 的收割技：她是随尸潮一起出现的精英，不是 Boss，
 * 三招 full hit 合计约 30 点，穿铁甲的玩家吃满也还能走掉。</p>
 */
public class PaleLilyZombie extends FxEliteZombie {

    /** 轮转顺序：贴脸爪击 → 中距飞刃 → 远距百花阵（距离条件见 {@link #slotReady(int)}）。 */
    private static final EliteAbility[] ROTATION = {
            EliteAbility.LILY_RAKE, EliteAbility.LILY_BLADES, EliteAbility.LILY_NOVA};

    /** 与 {@link #ROTATION} 一一对应的独立冷却（tick）。 */
    private static final int[] ROTATION_COOLDOWN = {34, 62, 170};

    private static final double RAKE_RANGE = 4.6D;
    private static final double RAKE_DAMAGE = 6.0D;
    private static final double RAKE_KNOCKBACK = 0.55D;

    private static final double BLADE_MIN_RANGE = 3.0D;
    private static final double BLADE_MAX_RANGE = 16.0D;
    private static final double BLADE_DAMAGE = 4.5D;
    private static final double BLADE_HALF_ANGLE = 26.0D;

    private static final double NOVA_RADIUS = 4.4D;
    private static final double NOVA_DAMAGE = 9.0D;

    /** 光环时长（tick）：都长于基类的 40t 周期，圈内不断档、出圈 1~1.5s 后自然掉。 */
    private static final int AURA_ALLY_DURATION = 70;
    private static final int AURA_FOE_DURATION = 60;

    public PaleLilyZombie(EntityType<? extends Zombie> type, Level level) {
        super(type, level);
        this.xpReward = 18;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return eliteAttributes()
                .add(Attributes.MAX_HEALTH, 62.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.30D)
                .add(Attributes.ATTACK_DAMAGE, 5.0D)
                .add(Attributes.ARMOR, 3.0D)
                .add(Attributes.FOLLOW_RANGE, 30.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.15D);
    }

    // ------------------------------------------------------------------ 表契约

    @Override
    public String fxKey() {
        return com.apocalypse.zombies.client.renderer.SkillFxSpec.PALE_LILY_KEY;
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
            // 爪击是近战：够不着就交给跳过逻辑，别让她对空气挥手
            case LILY_RAKE -> this.hasTargetInRange(1.0D, RAKE_RANGE);
            // 飞刃要拉开一点才看得出齐射的扇面
            case LILY_BLADES -> this.hasTargetInRange(BLADE_MIN_RANGE, BLADE_MAX_RANGE);
            // 百花阵是收尾的大招：有目标就铺阵，落点冻在目标脚下
            case LILY_NOVA -> this.hasTargetInRange(2.0D, 22.0D);
            default -> false;
        };
    }

    /**
     * 剪辑原生长度和技能时长对不上，用控制器速度把「动作最大那一帧」挪到命中点。
     * 数值是拿 {@code animations/pale_lily.animation.json} 的关键帧插值量出来的（峰值位置按
     * 全骨骼旋转+位移的累计偏差算）：
     * <ul>
     *   <li>double_rake 原长 19.2t、峰值在第 39%（7.5t）→ 0.85 倍速 = 峰值 8.8t，正对 LILY_RAKE
     *       的第 9t 命中；整段 22.6t，比 20t 的招式长 2.6t，切掉的是收势，看不出断。</li>
     *   <li>lunging_bite 原长 20t、峰值 54%（10.8t）→ 1.0 倍速正好压住 LILY_BLADES 的第 11t
     *       齐射点。它 21 根骨头、全身前扑，比只甩手的 swing_hand 更配「把刃甩出去」。</li>
     *   <li>overhead_slam 原长 24t、峰值 52%（12.5t）→ 0.42 倍速 = 峰值 29.8t，正好是百花阵
     *       引爆的第 30t；整段 57t 收在 66t 的招式里，剩下的时间接 idle 呼吸。</li>
     * </ul>
     * 三段剪辑的末帧都回到首帧（量过，偏差 0），所以接 idle 不会跳。
     */
    @Override
    protected String castClip(EliteAbility ability) {
        return switch (ability) {
            case LILY_RAKE -> "double_rake";
            case LILY_BLADES -> "lunging_bite";
            case LILY_NOVA -> "overhead_slam";
            default -> null;
        };
    }

    @Override
    protected float castSpeed(EliteAbility ability) {
        return switch (ability) {
            case LILY_RAKE -> 0.85F;
            case LILY_BLADES -> 1.0F;
            case LILY_NOVA -> 0.42F;
            default -> 1.0F;
        };
    }

    /** 普攻用 swing_hand：原长 7.6t、峰值 1.7t，正好是命中那一 tick 手上就有动作。 */
    @Override
    protected String meleeClip() {
        return "swing_hand";
    }

    @Override
    protected float meleeSpeed() {
        return 1.0F;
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
     * 花粉领域。她一站着不动就在给周围的僵尸上「护甲 + 腿脚」，同时把玩家泡在花粉里：
     * 缓慢 + 挖掘疲劳 —— 打不动、跑不快，正好逼玩家优先切掉她而不是先清小僵尸。
     *
     * <p>增益只给僵尸，不给她自己（{@code FxEliteZombie.auraPulse} 已经把本人和新娘的转化
     * 仆从剔掉），所以两只精英互相加成、但不会自己给自己套娃。</p>
     */
    @Override
    protected void aura(ServerLevel level, List<Zombie> allies, List<Player> victims) {
        for (Zombie member : allies) {
            member.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, AURA_ALLY_DURATION, 0, true, false));
            member.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, AURA_ALLY_DURATION, 0, true, false));
            level.sendParticles(ParticleTypes.CHERRY_LEAVES,
                    member.getX(), member.getEyeY() + 0.35D, member.getZ(),
                    2, 0.28D, 0.2D, 0.28D, 0.004D);
        }
        for (Player player : victims) {
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, AURA_FOE_DURATION, 0, true, true));
            player.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, AURA_FOE_DURATION, 0, true, true));
            level.sendParticles(ParticleTypes.ANGRY_VILLAGER,
                    player.getX(), player.getEyeY() + 0.2D, player.getZ(),
                    2, 0.24D, 0.16D, 0.24D, 0.0D);
        }
        // 她自己这一圈是给玩家的「谁在施法」提示，也是给队友的锚点
        level.sendParticles(ParticleTypes.CHERRY_LEAVES,
                this.getX(), this.getY() + 1.1D, this.getZ(),
                6, 0.55D, 0.35D, 0.55D, 0.006D);
    }

    // ------------------------------------------------------------------ 技能

    /** 起手音：三种不同的预警，玩家听得出接下来是扑脸、甩刃还是铺阵。 */
    @Override
    protected void onAbilityStart() {
        super.onAbilityStart();
        switch (this.getAbility()) {
            case LILY_RAKE -> this.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.3F, 1.5F);
            case LILY_BLADES -> this.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.4F, 1.9F);
            case LILY_NOVA -> this.playSound(SoundEvents.ELDER_GUARDIAN_CURSE, 1.2F, 1.5F);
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
            case LILY_RAKE -> this.castRake(level);
            case LILY_BLADES -> this.castBlades(level);
            case LILY_NOVA -> this.castNova(level);
            default -> {
            }
        }
    }

    /** 交叉爪击：身前 ±70°／4.6 格的扇面，双段爪痕用击退方向错开。 */
    private void castRake(ServerLevel level) {
        this.playSound(SoundEvents.PLAYER_ATTACK_CRIT, 1.4F, 1.4F);
        Vec3 flat = this.flatLook();
        double cosLimit = Math.cos(Math.toRadians(70.0D));
        for (LivingEntity victim : this.victimsIn(RAKE_RANGE)) {
            Vec3 to = new Vec3(victim.getX() - this.getX(), 0.0D, victim.getZ() - this.getZ());
            if (to.lengthSqr() > 1.0E-4D && flat.dot(to.normalize()) < cosLimit) {
                continue;
            }
            victim.hurt(this.damageSources().mobAttack(this), (float) RAKE_DAMAGE);
            victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
            Vec3 push = to.lengthSqr() > 1.0E-4D ? to.normalize() : flat;
            victim.push(push.x * RAKE_KNOCKBACK, 0.28D, push.z * RAKE_KNOCKBACK);
            victim.hurtMarked = true;
            // 两道爪痕错开半拍，视觉上才对得上「交叉」
            level.sendParticles(ParticleTypes.CRIT, victim.getX(), victim.getEyeY(), victim.getZ(),
                    8, 0.25D, 0.3D, 0.25D, 0.08D);
        }
        for (int step = -2; step <= 2; step++) {
            double rad = Math.toRadians(this.getYRot() + step * 32.0D);
            level.sendParticles(ParticleTypes.SWEEP_ATTACK,
                    this.getX() - Math.sin(rad) * 2.4D, this.getY() + 1.1D,
                    this.getZ() + Math.cos(rad) * 2.4D, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        }
    }

    /**
     * 飞刃齐射：七枚刃沿 ±26° 扇面飞出，服务端按「在扇面内 + 不超过 16 格」结算。
     *
     * <p>没有真投掷实体：这个模组里的投掷物（{@code BulletProjectile} / {@code AcidProjectile}）
     * 各有各的弹道与贴图，借来当晶刃只会看出「这是一颗子弹」。飞行的观感交给特效层的
     * {@code bladeFan / bladeTrails / bladeTips}，命中反馈用原版粒子。</p>
     */
    private void castBlades(ServerLevel level) {
        this.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.2F, 2.0F);
        Vec3 flat = this.flatLook();
        double cosLimit = Math.cos(Math.toRadians(BLADE_HALF_ANGLE));
        int hits = 0;
        for (LivingEntity victim : this.victimsIn(BLADE_MAX_RANGE)) {
            Vec3 to = new Vec3(victim.getX() - this.getX(), victim.getY() + 0.6D - this.getY() - 1.1D,
                    victim.getZ() - this.getZ());
            double reach = to.length();
            if (reach < 0.6D || reach > BLADE_MAX_RANGE || hits >= 7) {
                continue;
            }
            Vec3 dir = to.normalize();
            if (new Vec3(dir.x, 0.0D, dir.z).lengthSqr() > 1.0E-6D
                    && flat.dot(new Vec3(dir.x, 0.0D, dir.z).normalize()) < cosLimit) {
                continue;
            }
            victim.hurt(this.damageSources().mobAttack(this), (float) BLADE_DAMAGE);
            victim.push(dir.x * 0.35D, 0.12D, dir.z * 0.35D);
            victim.hurtMarked = true;
            hits++;
            level.sendParticles(ParticleTypes.EFFECT,
                    victim.getX(), victim.getEyeY(), victim.getZ(), 10, 0.3D, 0.35D, 0.3D, 0.02D);
        }
        // 沿途撒一道刃影，让人看得出这一排是从哪个方向扫过来的
        for (int step = 0; step < 7; step++) {
            double rad = Math.toRadians(this.getYRot() + (step - 3) * (BLADE_HALF_ANGLE / 3.0D));
            for (int d = 2; d <= 6; d += 2) {
                level.sendParticles(ParticleTypes.END_ROD,
                        this.getX() - Math.sin(rad) * d, this.getY() + 1.25D,
                        this.getZ() + Math.cos(rad) * d, 1, 0.05D, 0.05D, 0.05D, 0.0D);
            }
        }
    }

    /** 百花绽爆：冻结锚点处 4.4 格重击 + 上抛 + 枯萎，收尾一圈花瓣余韵。 */
    private void castNova(ServerLevel level) {
        this.playSound(SoundEvents.BEACON_ACTIVATE, 1.5F, 0.75F);
        this.playSound(SoundEvents.GENERIC_EXPLODE, 1.1F, 1.6F);
        Vec3 centre = this.fxCentre(level);
        for (LivingEntity victim : this.victimsIn(NOVA_RADIUS + 2.0D)) {
            double dx = victim.getX() - centre.x;
            double dy = victim.getY() + 0.5D - centre.y;
            double dz = victim.getZ() - centre.z;
            if (dx * dx + dz * dz > NOVA_RADIUS * NOVA_RADIUS || Math.abs(dy) > 3.2D) {
                continue;
            }
            victim.hurt(this.damageSources().mobAttack(this), (float) NOVA_DAMAGE);
            victim.addEffect(new MobEffectInstance(MobEffects.WITHER, 80, 0));
            victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 120, 2));
            double len = Math.sqrt(dx * dx + dz * dz);
            double nx = len > 1.0E-3D ? dx / len : 0.0D;
            double nz = len > 1.0E-3D ? dz / len : 0.0D;
            victim.push(nx * 0.5D, 0.85D, nz * 0.5D);
            victim.hurtMarked = true;
        }
        for (int ring = 0; ring < 3; ring++) {
            double radius = NOVA_RADIUS * (0.45D + ring * 0.3D);
            int points = 10 + ring * 6;
            for (int i = 0; i < points; i++) {
                double ang = i * Math.PI * 2.0D / points + ring * 0.4D;
                level.sendParticles(ring == 2 ? ParticleTypes.POOF : ParticleTypes.END_ROD,
                        centre.x + Math.cos(ang) * radius, centre.y + 0.12D + ring * 0.35D,
                        centre.z + Math.sin(ang) * radius, 1, 0.08D, 0.05D, 0.08D, 0.01D);
            }
        }
    }

    /** 特效层用的落点：冻结的锚点，没有就退回到身前 3 格。 */
    private Vec3 fxCentre(ServerLevel level) {
        return this.fxAnchorOrNone()
                .map(pos -> new Vec3(anchorX(pos), pos.getY() + 0.1D, anchorZ(pos)))
                .orElseGet(() -> {
                    Vec3 flat = this.flatLook();
                    return new Vec3(this.getX() + flat.x * 3.0D, this.getY(), this.getZ() + flat.z * 3.0D);
                });
    }

    /** 水平朝向（俯仰不影响扇面，模型的前向就是脸的朝向）。 */
    private Vec3 flatLook() {
        Vec3 look = this.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0.0D, look.z);
        return flat.lengthSqr() < 1.0E-4D ? new Vec3(0.0D, 0.0D, 1.0D) : flat.normalize();
    }

    /** 以自身为中心、radius 方框内的活物：队友（僵尸系）不吃自己的技能。 */
    private List<LivingEntity> victimsIn(double radius) {
        if (!(this.level() instanceof ServerLevel level)) {
            return List.of();
        }
        return level.getEntitiesOfClass(LivingEntity.class,
                new AABB(this.blockPosition()).inflate(radius, Math.max(2.0D, radius * 0.6D), radius),
                e -> e != this && e.isAlive() && !(e instanceof Monster));
    }

    /** 尸潮里她是精英，不该反过来咬僵尸同伴 —— 只认玩家和其它非僵尸活物。 */
    @Override
    public boolean canAttack(LivingEntity target) {
        if (target instanceof Zombie || target instanceof PaleLilyZombie
                || target instanceof MidnightBraidZombie) {
            return false;
        }
        return super.canAttack(target);
    }
}
