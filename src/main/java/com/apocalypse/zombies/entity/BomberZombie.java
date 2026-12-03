package com.apocalypse.zombies.entity;

import com.apocalypse.zombies.Config;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * 爆破者 —— 膨胀后自爆的攻城精英。
 *
 * <p>它继承 {@link AbstractEliteZombie}，因此<b>不走进化天梯</b>（{@code CommonEvents}
 * 明确把精英排除在外）：数值是手调的，出场靠血月波与尸潮的事件投放，不会在野外刷怪表里出现。
 * 技能就是 {@link EliteAbility#SELF_DESTRUCT} —— 前摇 1.2 秒（原地膨胀、嘶声），命中那一 tick
 * 引爆自己；驱动器在施法期间会钉住移动，所以点燃之后它是跑不掉的（玩家有 1.2 秒撤离）。</p>
 *
 * <p><b>为什么用技能驱动器而不是自己写 Goal</b>：定身、前摇/命中/收招的时序、客户端动画进度
 * 全都有现成协议（{@code EliteMob#getAbility} / {@code getAbilityTick}），爆破者和精英们
 * 共用同一套，客户端只要读同一个同步字段就能播膨胀动画。</p>
 *
 * <p>爆炸走原版 {@code ServerLevel#explode}（模组里第一个真实爆炸实例）：破块用
 * {@code ExplosionInteraction.MOB}，半径与破块开关都在 config 的 {@code bomber} 段。</p>
 */
public class BomberZombie extends AbstractEliteZombie implements GeoEntity {

    // ------------------------------------------------------------ 动画剪辑名
    public static final String ANIM_IDLE = "idle";
    public static final String ANIM_WALK = "walk";
    public static final String ANIM_ATTACK = "attack";
    public static final String ANIM_SWELL = "swell";

    /** 两次自爆尝试之间的冷却。它通常活不到用上第二次，留着是为了「被取消后重新点」。 */
    private static final int ABILITY_COOLDOWN = 200;

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public BomberZombie(EntityType<? extends Zombie> type, Level level) {
        super(type, level);
        this.xpReward = 10;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return AbstractEliteZombie.eliteAttributes()
                .add(Attributes.MAX_HEALTH, 22.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.27D)
                .add(Attributes.ATTACK_DAMAGE, 3.0D)
                .add(Attributes.ARMOR, 0.0D)
                .add(Attributes.FOLLOW_RANGE, 40.0D);
    }

    // ------------------------------------------------------------------ 技能契约

    @Override
    protected EliteAbility ability() {
        return EliteAbility.SELF_DESTRUCT;
    }

    @Override
    protected int abilityCooldownTicks() {
        return ABILITY_COOLDOWN;
    }

    /** 目标进圈就点火；hasTargetInRange 自带视线判定，隔墙不会隔空自爆。 */
    @Override
    protected boolean canStartAbility() {
        return this.hasTargetInRange(0.0D, Config.BOMBER_TRIGGER_RANGE.get());
    }

    @Override
    protected void onAbilityStart() {
        this.level().playSound(null, this.blockPosition(), SoundEvents.CREEPER_PRIMED,
                SoundSource.HOSTILE, 1.4F, 0.6F);
    }

    @Override
    protected void onAbilityImpact() {
        if (!(this.level() instanceof ServerLevel server)) {
            return;
        }
        float radius = Config.BOMBER_EXPLOSION_RADIUS.get().floatValue();
        Level.ExplosionInteraction interaction = Config.BOMBER_BREAKS_BLOCKS.get()
                ? Level.ExplosionInteraction.MOB
                : Level.ExplosionInteraction.NONE;
        server.explode(this, this.getX(), this.getY(0.5D), this.getZ(), radius, interaction);
        // 引爆即销毁：本体不留下尸体，也不掉经验（玩家没打死它，不该白拿击杀奖励）。
        this.discard();
    }

    // ------------------------------------------------------------------ 音效

    @Override
    public SoundEvent getAmbientSound() {
        return SoundEvents.ZOMBIE_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(net.minecraft.world.damagesource.DamageSource source) {
        return SoundEvents.ZOMBIE_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.ZOMBIE_DEATH;
    }

    // ------------------------------------------------------------------ GeckoLib

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.geoCache;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "movement", 4, BomberZombie::movementAnimation));
        controllers.add(new AnimationController<>(this, "action", 0, BomberZombie::actionAnimation));
    }

    private static PlayState movementAnimation(AnimationState<BomberZombie> state) {
        if (state.getAnimatable().getAbility() == EliteAbility.SELF_DESTRUCT) {
            return PlayState.STOP;   // 膨胀剪辑自己管全身
        }
        state.setControllerSpeed(Mth.clamp(0.6F + 0.9F * state.getLimbSwingAmount(), 0.6F, 2.0F));
        return state.setAndContinue(state.isMoving()
                ? RawAnimation.begin().thenLoop(ANIM_WALK)
                : RawAnimation.begin().thenLoop(ANIM_IDLE));
    }

    private static PlayState actionAnimation(AnimationState<BomberZombie> state) {
        BomberZombie mob = state.getAnimatable();
        if (mob.getAbility() == EliteAbility.SELF_DESTRUCT) {
            return state.setAndContinue(RawAnimation.begin().thenPlay(ANIM_SWELL));
        }
        if (mob.swinging) {
            return state.setAndContinue(RawAnimation.begin().thenPlay(ANIM_ATTACK));
        }
        return PlayState.STOP;
    }
}
