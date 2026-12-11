package com.apocalypse.zombies.entity;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import com.apocalypse.zombies.entity.ai.AllyJudge;

/**
 * 银铃 —— 中立的女仆型帮手。
 *
 * <p><b>为什么是「中立」而不是驯服宠物</b>：她不认主人、不跟队、不占玩家的宠物栏。
 * 对玩家完全被动（只有挨打才还手，原版 {@link HurtByTargetGoal}），但会主动清理
 * 附近的敌对生物（{@link AllyJudge#isHorde}，与猫耳娘的索敌判据同一套）——
 * 玩家在尸潮里遇见她，她会自己抄起手里的家伙帮忙，打完继续做家务。</p>
 *
 * <p><b>「帮忙」的两条线</b>：战斗上是一只合格的近战（40 血、4 攻、铁甲 2）；
 * 生活上右键可以要一份补给（面包 / 烤土豆 / 甜浆果 + 10 秒生命恢复），
 * 每次给完冷却 2 分钟，冷却时间存进 NBT，不因重载刷新。</p>
 *
 * <p><b>动画为什么分三条控制器</b>：模型只提供了五段循环剪辑 —— 走路 / 跑步 /
 * 采矿 / 敲打 / 浇水，没有 idle，也没有攻击。movement 负责 walk / run（追击时跑、
 * 平时走）；chore 负责三段家务，空闲时由服务端按随机间隔挑一段播一次，让她看起来
 * 一直在做事；攻击没有专门剪辑，落地伤害时借用「敲打」的一记挥锤（WORK_ATTACK），
 * 动作与近战节奏刚好对得上。工作状态是同步数据，服务端决定、客户端播，
 * 否则专用服务器上所有动画都不会出现。</p>
 *
 * <p><b>为什么家务要做成服务端计时</b>：用客户端随机数会在多人联机里各播各的；
 * 服务端用实体自己的 {@code tickCount} 与 {@code random} 决定动作和时长，
 * 再通过 {@link #DATA_WORK} 同步，所有人的画面一致。</p>
 */
public class SilverBellEntity extends PathfinderMob implements GeoEntity {

    // 与 silver_bell.animation.json 一一对应（动画名在生成脚本里定死为 ASCII）
    public static final String ANIM_WALK = "walk";
    public static final String ANIM_RUN = "run";
    public static final String ANIM_WATER = "water";
    public static final String ANIM_HAMMER = "hammer";
    public static final String ANIM_MINE = "mine";

    // chore 通道取值：0 = 没有动作，1..3 = 家务，4 = 攻击挥锤
    public static final int WORK_NONE = 0;
    public static final int WORK_WATER = 1;
    public static final int WORK_HAMMER = 2;
    public static final int WORK_MINE = 3;
    public static final int WORK_ATTACK = 4;

    /** 每段动作要占的 tick 数（动画时长向上取整 + 收尾；攻击取敲打的一记）。 */
    private static final int[] WORK_TICKS = {0, 61, 32, 35, 32};

    /** 补给冷却：2 分钟（原版一天的 1/10 不到，够用又不至于刷物品）。 */
    private static final long GIFT_COOLDOWN = 2400L;

    private static final EntityDataAccessor<Integer> DATA_WORK =
            SynchedEntityData.defineId(SilverBellEntity.class, EntityDataSerializers.INT);

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    private int workEndTick;
    private int nextChoreTick = 80;
    private long giftReadyAt;

    public SilverBellEntity(EntityType<? extends SilverBellEntity> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 40.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.30D)
                .add(Attributes.ATTACK_DAMAGE, 4.0D)
                .add(Attributes.ARMOR, 2.0D)
                .add(Attributes.FOLLOW_RANGE, 24.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.15D);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_WORK, WORK_NONE);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2D, true));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8D));
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));

        // 中立：谁打她她打谁；没人惹她就主动清怪（CharmedZombie / 玩家阵营除外）
        this.targetSelector.addGoal(0, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(1,
                new NearestAttackableTargetGoal<>(this, LivingEntity.class, 10,
                        true, false, AllyJudge::isHorde));
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide) {
            return;
        }
        int work = this.getWork();
        if (work == WORK_ATTACK) {
            // 挥锤不因追击中断，否则每 tick 都被导航清掉，等于没有攻击动作
            if (this.tickCount >= this.workEndTick) {
                this.setWork(WORK_NONE);
            }
        } else if (work != WORK_NONE) {
            // 被打了 / 开始赶路就放下手里的活
            if (this.tickCount >= this.workEndTick || this.getTarget() != null
                    || this.getNavigation().isInProgress()) {
                this.setWork(WORK_NONE);
            }
        } else if (this.getTarget() == null && !this.getNavigation().isInProgress()
                && this.tickCount >= this.nextChoreTick) {
            int chore = WORK_WATER + this.random.nextInt(3);
            this.setWork(chore);
            this.workEndTick = this.tickCount + WORK_TICKS[chore];
            this.nextChoreTick = this.workEndTick + 80 + this.random.nextInt(140);
        }
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hurt = super.doHurtTarget(target);
        if (hurt && !this.level().isClientSide) {
            this.setWork(WORK_ATTACK);
            this.workEndTick = this.tickCount + WORK_TICKS[WORK_ATTACK];
        }
        return hurt;
    }

    /**
     * 右键要补给：随机食物 + 生命恢复，冷却中只提示不发放。
     * 客户端直接 SUCCESS（挥手），实际发放只在服务端做。
     */
    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (this.level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        long now = this.level().getGameTime();
        if (now < this.giftReadyAt) {
            long seconds = (this.giftReadyAt - now + 19L) / 20L;
            player.displayClientMessage(
                    Component.translatable("silver_bell.gift.cooling", seconds), true);
            return InteractionResult.CONSUME;
        }
        this.giftReadyAt = now + GIFT_COOLDOWN;
        ItemStack gift = switch (this.random.nextInt(3)) {
            case 0 -> new ItemStack(Items.BREAD, 2);
            case 1 -> new ItemStack(Items.BAKED_POTATO, 2);
            default -> new ItemStack(Items.SWEET_BERRIES, 4);
        };
        if (!player.getInventory().add(gift)) {
            player.drop(gift, false);
        }
        player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 0));

        this.level().playSound(null, this.blockPosition(), SoundEvents.BELL_BLOCK,
                SoundSource.NEUTRAL, 0.8F, 1.6F);
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.HEART,
                    this.getX(), this.getY() + 1.9D, this.getZ(),
                    5, 0.35D, 0.4D, 0.35D, 0.01D);
        }
        return InteractionResult.CONSUME;
    }

    public int getWork() {
        return this.entityData.get(DATA_WORK);
    }

    private void setWork(int work) {
        this.entityData.set(DATA_WORK, work);
    }

    /** 刷怪蛋 / 指令放出来的个体也不该悄悄消失（她不是刷怪表里的怪）。 */
    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putLong("SilverBellGift", this.giftReadyAt);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.giftReadyAt = tag.getLong("SilverBellGift");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.geoCache;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "movement", 4, SilverBellEntity::movementAnimation));
        controllers.add(new AnimationController<>(this, "chore", 3, SilverBellEntity::choreAnimation));
    }

    /** 走路 / 跑步；家务期间让位（挥锤时保留步态，锤的全身姿势由后注册的 chore 覆盖）。 */
    private static PlayState movementAnimation(AnimationState<SilverBellEntity> state) {
        SilverBellEntity bell = state.getAnimatable();
        if (!bell.isAlive()) {
            return PlayState.STOP;
        }
        int work = bell.getWork();
        if (work != WORK_NONE && work != WORK_ATTACK) {
            return PlayState.STOP;
        }
        if (state.isMoving()) {
            // 追击且还没贴脸 = 跑；其余路上一律走（模型的两段步态刚好对应）
            boolean run = bell.getTarget() != null && bell.distanceToSqr(bell.getTarget()) > 9.0D;
            state.setControllerSpeed(run ? 1.15F : 1.0F);
            return state.setAndContinue(RawAnimation.begin().thenLoop(run ? ANIM_RUN : ANIM_WALK));
        }
        return PlayState.STOP;
    }

    /** 家务三选一 + 攻击借「敲打」的一记挥锤。 */
    private static PlayState choreAnimation(AnimationState<SilverBellEntity> state) {
        return switch (state.getAnimatable().getWork()) {
            case WORK_WATER -> state.setAndContinue(RawAnimation.begin().thenPlay(ANIM_WATER));
            case WORK_HAMMER -> state.setAndContinue(RawAnimation.begin().thenPlay(ANIM_HAMMER));
            case WORK_MINE -> state.setAndContinue(RawAnimation.begin().thenPlay(ANIM_MINE));
            case WORK_ATTACK -> state.setAndContinue(RawAnimation.begin().thenPlay(ANIM_HAMMER));
            default -> PlayState.STOP;
        };
    }
}
