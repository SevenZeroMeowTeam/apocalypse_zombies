package com.apocalypse.zombies.entity;

import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.entity.ai.SiegeBreakGoal;
import com.apocalypse.zombies.entity.ai.SiegePillarGoal;
import com.apocalypse.zombies.entity.ai.SiegeTargetGoal;
import com.apocalypse.zombies.zombie.ZombieEvolution;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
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
 * 攻城僵尸 —— 尸潮里负责「突破工事」的那一类。
 *
 * <p><b>它走的是模组现成的进化天梯</b>：不继承 {@link AbstractEliteZombie}，于是自动被
 * {@code CommonEvents} 的出生定阶 / 血月加成 / 重载 refresh / {@code ZombieTierPacket}
 * 全套管线接管，同时 {@code ZombieRenderEvents} 会按 tier 把它整体放大。它的三副外形
 * （游荡者 / 掘墙者 / 攻城工兵）由客户端按 {@code ClientZombieTiers} 的 tier 切模型，
 * 服务端不需要任何额外同步字段 —— 外形是 tier 的函数。</p>
 *
 * <p><b>能力按 tier 解锁</b>（都是 config 可调）：</p>
 * <ul>
 *   <li>追击强化（常驻）—— 基础属性高于原版僵尸，无视日光，索敌范围更大；</li>
 *   <li>{@link SiegeBreakGoal}（默认 tier ≥ 2）—— 被挡住时砸穿白名单方块；</li>
 *   <li>{@link SiegePillarGoal}（默认 tier ≥ 3）—— 目标在高处就叠柱爬上去，前方是坑就搭桥。</li>
 * </ul>
 *
 * <p>三个动作通道（{@link #ACTION_SMASH} / {@link #ACTION_BUILD}）是同步字段，
 * 客户端动画控制器照它播 {@code smash / build} 剪辑 —— 与 {@code SoldierZombie} 的
 * 投掷通道同一套做法，存盘不需要（动作是瞬时的，重载后按 idle 起重来）。</p>
 */
public class SiegeZombie extends Zombie implements GeoEntity {

    // ------------------------------------------------------------ 动画剪辑名（与四个 animation JSON 一一对应）
    public static final String ANIM_IDLE = "idle";
    public static final String ANIM_WALK = "walk";
    public static final String ANIM_ATTACK = "attack";
    public static final String ANIM_SMASH = "smash";
    public static final String ANIM_BUILD = "build";

    /** 动作通道：无 / 砸方块 / 放方块。 */
    public static final byte ACTION_NONE = 0;
    public static final byte ACTION_SMASH = 1;
    public static final byte ACTION_BUILD = 2;

    private static final EntityDataAccessor<Byte> DATA_ACTION =
            SynchedEntityData.defineId(SiegeZombie.class, EntityDataSerializers.BYTE);

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public SiegeZombie(EntityType<? extends Zombie> type, Level level) {
        super(type, level);
        this.xpReward = 9;
        // 拆门是攻城僵尸的本分。原版那条 2.5% 的掷骰在 MobAiEnhanced 里也会补，这里直接给死。
        this.setCanBreakDoors(true);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Zombie.createAttributes()
                .add(Attributes.MAX_HEALTH, 32.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.25D)
                .add(Attributes.ATTACK_DAMAGE, 5.0D)
                .add(Attributes.ARMOR, 4.0D)
                .add(Attributes.FOLLOW_RANGE, 48.0D);
    }

    @Override
    protected void registerGoals() {
        super.registerGoals();
        // 索敌放在 0 号位：必须压过模组的 PreyTargetGoal（1 号位会主动放弃「走不到」的目标），
        // 否则玩家把自己砌进屋子之后，攻城目标就永远拿不到目标、拆墙叠柱全都不会发生。
        this.targetSelector.addGoal(0,
                new SiegeTargetGoal(this, Config.SIEGE_SENSE_RANGE.get()));
        // 两个攻城目标都挂在 1 号位（压过原版近战 2 号）：它们各自的 canUse 只在「确实走不过去」
        // 的时候才成立，贴脸能砍到的距离一律让给近战。
        this.goalSelector.addGoal(1, new SiegePillarGoal(this));
        this.goalSelector.addGoal(1, new SiegeBreakGoal(this));
    }

    // ------------------------------------------------------------------ 进化门控

    /** 当前 tier 是否已经解锁某项能力。 */
    public boolean hasSiegeAbility(int fromTier) {
        return ZombieEvolution.getTierIndex(this) >= fromTier;
    }

    // ------------------------------------------------------------------ 动作通道

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_ACTION, ACTION_NONE);
    }

    public byte getSiegeAction() {
        return this.entityData.get(DATA_ACTION);
    }

    public void setSiegeAction(byte action) {
        this.entityData.set(DATA_ACTION, action);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        // 动作本身是瞬时状态，不存盘；这里只保留 override，方便以后加自有的存盘字段。
    }

    // ------------------------------------------------------------------ 追击强化

    /** 攻城僵尸不怕太阳：它们是在血月里被赶出来的，天亮也不会自己烧回去。 */
    @Override
    public boolean isSunSensitive() {
        return false;
    }

    /** 日光判定第二道门一起关掉（理由见 SoldierZombie 同名方法）。 */
    @Override
    protected boolean isSunBurnTick() {
        return false;
    }

    /** 不在水里变溺尸 —— 攻城僵尸掉进护城河不该直接换一种怪。 */
    @Override
    protected boolean convertsInWater() {
        return false;
    }

    // ------------------------------------------------------------------ 音效（沿用僵尸系）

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
        // 顺序有意义：后注册的控制器后写同一根骨头。动作控制器在砸/放方块时接管全身。
        controllers.add(new AnimationController<>(this, "movement", 4, SiegeZombie::movementAnimation));
        controllers.add(new AnimationController<>(this, "action", 0, SiegeZombie::actionAnimation));
    }

    private static PlayState movementAnimation(AnimationState<SiegeZombie> state) {
        if (state.getAnimatable().getSiegeAction() != ACTION_NONE) {
            return PlayState.STOP;
        }
        state.setControllerSpeed(Mth.clamp(0.6F + 0.9F * state.getLimbSwingAmount(), 0.6F, 2.0F));
        return state.setAndContinue(state.isMoving()
                ? RawAnimation.begin().thenLoop(ANIM_WALK)
                : RawAnimation.begin().thenLoop(ANIM_IDLE));
    }

    private static PlayState actionAnimation(AnimationState<SiegeZombie> state) {
        SiegeZombie mob = state.getAnimatable();
        byte action = mob.getSiegeAction();
        if (action == ACTION_SMASH) {
            return state.setAndContinue(RawAnimation.begin().thenLoop(ANIM_SMASH));
        }
        if (action == ACTION_BUILD) {
            return state.setAndContinue(RawAnimation.begin().thenLoop(ANIM_BUILD));
        }
        // 普通近战走原版同步的挥臂标志，不需要额外的网络字段
        if (mob.swinging) {
            return state.setAndContinue(RawAnimation.begin().thenPlay(ANIM_ATTACK));
        }
        return PlayState.STOP;
    }
}
