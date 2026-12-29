package com.apocalypse.zombies.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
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
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.entity.ai.AllyJudge;
import com.apocalypse.zombies.entity.ai.CatGirlBowGoal;
import com.apocalypse.zombies.entity.ai.CatGirlBridgeGoal;
import com.apocalypse.zombies.entity.ai.CatGirlClearWayGoal;
import com.apocalypse.zombies.entity.ai.CatGirlContainerGoal;
import com.apocalypse.zombies.entity.ai.CatGirlEscortGoal;
import com.apocalypse.zombies.entity.ai.CatGirlNavigation;
import com.apocalypse.zombies.entity.ai.CatGirlNeedGoal;
import com.apocalypse.zombies.entity.ai.CatGirlStationGoal;
import com.apocalypse.zombies.entity.ai.WorkBlockGoal;
import com.apocalypse.zombies.entity.ai.WorkerFollowGoal;
import com.apocalypse.zombies.entity.menu.CatGirlTradeMenu;
import com.apocalypse.zombies.entity.worker.WorkerBrain;
import com.apocalypse.zombies.entity.worker.WorkerHost;

/**
 * 银铃 —— 中立的女仆型帮手。
 *
 * <p><b>为什么是「中立」而不是驯服宠物</b>：她不占玩家的宠物栏（不是 {@code TamableAnimal}），
 * 对玩家完全被动（只有挨打才还手，原版 {@link HurtByTargetGoal}），但会主动清理附近的
 * 敌对生物（{@link AllyJudge#isHorde}，与猫耳娘的索敌判据同一套）——
 * 玩家在尸潮里遇见她，她会自己抄起手里的家伙帮忙，打完继续做家务。</p>
 *
 * <p><b>干活这一套是从猫耳娘那边搬来的同一个大脑</b>：本类实现 {@link WorkerHost}，
 * 状态与逻辑都在 {@link WorkerBrain}（27+9 格库存、按工种换斧/镐/剑、自动穿盔甲、
 * 自主找合成台与熔炉、砍树挖矿、拾取掉落物、一键挖掘订单、把成品丢给玩家）。
 * 之所以不能共父类：猫耳娘要占宠物栏、银铃刻意不占，Java 单继承只能走组合
 * （和 {@code EliteAbilityDriver.Hooks} 一个路子）。</p>
 *
 * <p><b>「怎么干」的数值参数读 {@code cat_girl.*}，「这条线开不开」读 {@code silver_bell.*}。</b>
 * 工作半径、砍/挖耗时、探矿、搭桥、清路、容器这些两边共用一份；两边的开关互不影响，
 * 想停掉银铃不必把猫耳娘的功能一起关掉。</p>
 *
 * <p><b>缔约</b>：拿蛋糕右键她（{@link WorkerHost#isBonded()}）——她答应之后才开始跟队、
 * 干活、交付成品；没缔约就只是个会打僵尸的路人。补给（右键要食物）与工种切换见
 * {@link #mobInteract}。</p>
 *
 * <p><b>动画为什么分三条控制器</b>：模型只提供了五段循环剪辑 —— 走路 / 跑步 / 采矿 / 敲打 /
 * 浇水，没有 idle，也没有攻击。movement 负责 walk / run（追击时跑、平时走）；chore 负责家务，
 * 空闲时由服务端按随机间隔挑一段播一次；攻击没有专门剪辑，落地伤害时借用「敲打」的一记挥锤。
 * 劳作动作（砍树 / 挖矿 / 换手）由 {@code action} 通道翻译成剪辑，走的是同一条 chore 通道，
 * 见 {@link #clipForAction}。</p>
 */
public class SilverBellEntity extends PathfinderMob implements GeoEntity, WorkerHost {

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

    /** 缔约用的东西：一整个蛋糕 = 「请你来家里帮忙」。 */
    private static final net.minecraft.world.item.Item BOND_ITEM = Items.CAKE;

    private static final EntityDataAccessor<Integer> DATA_WORK =
            SynchedEntityData.defineId(SilverBellEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_JOB =
            SynchedEntityData.defineId(SilverBellEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_ACTION =
            SynchedEntityData.defineId(SilverBellEntity.class, EntityDataSerializers.INT);

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    /**
     * 干活状态本体（库存 / 换装 / 拾取 / 站台 / 挖掘订单 / 交付），与猫耳娘共用同一个实现。
     *
     * <p>{@code Keys("SilverBell", "silver_bell")} 决定 NBT 键名（{@code SilverBellGoods} …）
     * 与语言键命名空间，和猫耳娘的存档互不干扰。</p>
     */
    private final WorkerBrain<SilverBellEntity> brain =
            new WorkerBrain<>(this, new WorkerBrain.Keys("SilverBell", "silver_bell"));

    private int workEndTick;
    private int nextChoreTick = 80;
    private long giftReadyAt;

    /** 缔约对象；null = 没缔约（不跟队、不干活、不交付）。 */
    private UUID ownerUUID;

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

    // ------------------------------------------------------------ 干活状态（转发给 brain）

    @Override
    public SimpleContainer getGoods() {
        return this.brain.getGoods();
    }

    @Override
    public boolean consumeOneMatching(Predicate<ItemStack> want) {
        return this.brain.consumeOneMatching(want);
    }

    @Override
    public ItemStack takeBestFor(Predicate<ItemStack> want) {
        return this.brain.takeBestFor(want);
    }

    @Override
    public boolean hasGoodsMatching(Predicate<ItemStack> want) {
        return this.brain.hasGoodsMatching(want);
    }

    @Override
    public boolean isHoldingAnything() {
        return !this.getMainHandItem().isEmpty();
    }

    @Override
    public int countArrows() {
        return this.brain.countArrows();
    }

    @Override
    public boolean isAutoJob() {
        return this.brain.isAutoJob();
    }

    public void setAutoJob(boolean auto) {
        this.brain.setAutoJob(auto);
    }

    @Override
    public void applyPlayerJob(Job job) {
        this.brain.setAutoJob(false);
        this.setJob(job);
    }

    @Override
    public BlockPos getStorage() {
        return this.brain.getStorage();
    }

    @Override
    public void setStorage(BlockPos pos) {
        this.brain.setStorage(pos);
    }

    @Override
    public void setStation(BlockPos pos, int ticks) {
        this.brain.setStation(pos, ticks);
    }

    @Override
    public boolean isAtStation(CatGirlStation.Kind kind) {
        return this.brain.isAtStation(kind);
    }

    @Override
    public BlockPos stationNear(CatGirlStation.Kind kind, int radius) {
        return this.brain.stationNear(kind, radius);
    }

    @Override
    public boolean hasMineOrder() {
        return this.brain.hasMineOrder();
    }

    @Override
    public net.minecraft.world.level.block.Block getMineOrderBlock() {
        return this.brain.getMineOrderBlock();
    }

    @Override
    public int getMineOrderLeft() {
        return this.brain.getMineOrderLeft();
    }

    @Override
    public void orderMine(net.minecraft.world.level.block.Block block, int count) {
        this.brain.orderMine(block, count);
    }

    @Override
    public void clearMineOrder() {
        this.brain.clearMineOrder();
    }

    @Override
    public boolean matchesMineOrder(BlockState state) {
        return this.brain.matchesMineOrder(state);
    }

    @Override
    public void minedOne(BlockState state) {
        this.brain.minedOne(state);
    }

    @Override
    public void harvestBlockHard(BlockPos pos, boolean axeLike) {
        this.brain.harvestBlockHard(pos);
    }

    @Override
    public void storeOrDrop(List<ItemStack> stacks, BlockPos where) {
        this.brain.storeOrDrop(stacks, where);
    }

    @Override
    public void throwToPlayer(Player target, ItemStack stack) {
        this.brain.throwToPlayer(target, stack);
    }

    @Override
    public void angryParticles() {
        this.brain.angryParticles();
    }

    /** {@code Mob#take} 是 protected，brain 在别的包里叫不到，由这里代它扣地上那堆。 */
    @Override
    public void takeFromGround(ItemEntity entity, int count) {
        this.take(entity, count);
    }

    // ------------------------------------------------------------ 开关（读 silver_bell 段）

    @Override
    public boolean workerEnabled() {
        return Config.SILVER_BELL_WORKER.get();
    }

    @Override
    public boolean followEnabled() {
        return Config.SILVER_BELL_FOLLOW.get();
    }

    @Override
    public boolean autoJobEnabled() {
        return Config.SILVER_BELL_AUTO_JOB.get();
    }

    @Override
    public boolean pickupEnabled() {
        return Config.SILVER_BELL_PICKUP.get();
    }

    @Override
    public boolean autoEquipEnabled() {
        return Config.SILVER_BELL_AUTO_EQUIP.get();
    }

    @Override
    public boolean noDurabilityEnabled() {
        return Config.SILVER_BELL_NO_DURABILITY.get();
    }

    @Override
    public boolean autoCraftEnabled() {
        return Config.SILVER_BELL_AUTO_CRAFT.get();
    }

    @Override
    public boolean smeltEnabled() {
        return Config.SILVER_BELL_SMELT.get();
    }

    @Override
    public boolean giveBackEnabled() {
        return Config.SILVER_BELL_GIVE_BACK.get();
    }

    @Override
    public String langNamespace() {
        return "silver_bell";
    }

    @Override
    public String workerName() {
        return "银铃";
    }

    // ------------------------------------------------------------ 缔约

    @Override
    public boolean isBonded() {
        return this.ownerUUID != null;
    }

    /** 缔约的人（下线 / 不在同一维度时返回 null，她就不跟也不交付）。 */
    @Override
    public LivingEntity workerOwner() {
        if (this.ownerUUID == null) {
            return null;
        }
        Player player = this.level().getPlayerByUUID(this.ownerUUID);
        return player != null && player.isAlive() ? player : null;
    }

    /** 请她缔约（吃掉蛋糕、爱心粒子、bell 一声）。 */
    private void bond(Player player) {
        this.ownerUUID = player.getUUID();
        this.setJob(Job.FOLLOW);
        this.navigation.stop();
        this.setTarget(null);
        this.level().broadcastEntityEvent(this, (byte) 7); // 爱心粒子
        this.playSound(SoundEvents.BELL_BLOCK, 1.0F, 1.4F);
        player.displayClientMessage(
                Component.translatable("silver_bell.bond.done", this.getDisplayName()), false);
    }

    // ------------------------------------------------------------ 工种 / 动作通道

    @Override
    public Job getJob() {
        Job[] all = Job.values();
        return all[Mth.clamp(this.entityData.get(DATA_JOB), 0, all.length - 1)];
    }

    @Override
    public void setJob(Job job) {
        if (this.level().isClientSide) {
            return;
        }
        this.entityData.set(DATA_JOB, job.ordinal());
    }

    @Override
    public int getAction() {
        return this.entityData.get(DATA_ACTION);
    }

    /**
     * 服务端设置动作，同时把它翻译成剪辑。
     *
     * <p>{@code action} 通道是目标与大脑用的语义（我在砍树 / 在挖矿），她的模型只有
     * 「敲打 / 采矿 / 浇水」三段家务 —— 中间这一步翻译放在这里，模型那边就不必知道工种。</p>
     */
    @Override
    public void setAction(int action, int ticks) {
        if (this.level().isClientSide) {
            return;
        }
        this.entityData.set(DATA_ACTION, action);
        this.brain.noteActionSet(ticks);
        int clip = clipForAction(action);
        if (clip == WORK_NONE) {
            this.setWork(WORK_NONE);
        } else {
            this.playWork(clip, Math.max(ticks, WORK_TICKS[clip]));
        }
    }

    @Override
    public void holdAction(int action) {
        if (this.level().isClientSide) {
            return;
        }
        this.entityData.set(DATA_ACTION, action);
        this.brain.noteActionHeld();
        int clip = clipForAction(action);
        if (clip != WORK_NONE) {
            this.playWork(clip, WORK_TICKS[clip]);
        }
    }

    /** action 通道 → 剪辑通道（模型只有五段，劳作借家务那几段）。 */
    private static int clipForAction(int action) {
        return switch (action) {
            case ACTION_CHOP, ACTION_EQUIP -> WORK_HAMMER; // 换手与砍树都是「抡一下」
            case ACTION_MINE -> WORK_MINE;
            case ACTION_ATTACK, ACTION_HURT -> WORK_ATTACK;
            default -> WORK_NONE;
        };
    }

    public int getWork() {
        return this.entityData.get(DATA_WORK);
    }

    private void setWork(int work) {
        this.entityData.set(DATA_WORK, work);
    }

    /** 播一段剪辑，占住 {@code ticks} 个 tick。 */
    private void playWork(int work, int ticks) {
        this.setWork(work);
        this.workEndTick = this.tickCount + Math.max(1, ticks);
    }

    // ------------------------------------------------------------ 注册

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        // 只做决策、不占执行权：按需求挑工种（silver_bell.auto_job 可关）
        this.goalSelector.addGoal(0, new CatGirlNeedGoal<>(this));
        // 跟随排在劳作之上：缔约的人走出去十格，她先跟上再继续干活
        this.goalSelector.addGoal(1, new WorkerFollowGoal<>(this, 1.25D, 10.0F, 2.5F));
        // 弓排在近战之前（同优先级先注册者优先）：够远 + 有箭 + 有视线时放箭，贴脸自动轮到近战
        this.goalSelector.addGoal(2, new CatGirlBowGoal<>(this));
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2D, true));
        this.goalSelector.addGoal(2, new CatGirlEscortGoal<>(this));
        // 开路 / 搭桥：只在「正在导航且卡住」时接管
        this.goalSelector.addGoal(3, new CatGirlClearWayGoal<>(this));
        this.goalSelector.addGoal(3, new CatGirlBridgeGoal<>(this));
        this.goalSelector.addGoal(4, WorkBlockGoal.forOrder(this, this::isMineOrderTarget, ACTION_MINE));
        this.goalSelector.addGoal(5, new WorkBlockGoal<>(this, Job.LUMBER, this::isLog, ACTION_CHOP));
        this.goalSelector.addGoal(6, new WorkBlockGoal<>(this, Job.MINE, this::isMineTarget, ACTION_MINE));
        this.goalSelector.addGoal(7, new CatGirlStationGoal<>(this));
        this.goalSelector.addGoal(7, new CatGirlContainerGoal<>(this));
        this.goalSelector.addGoal(7, new WaterAvoidingRandomStrollGoal(this, 0.8D));
        this.goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(9, new RandomLookAroundGoal(this));

        // 中立：谁打她她打谁；没人惹她也主动清怪（玩家阵营除外）
        this.targetSelector.addGoal(0, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(1,
                new NearestAttackableTargetGoal<>(this, LivingEntity.class, 10,
                        true, false, AllyJudge::isHorde));
    }

    /** 伐木目标（判据与猫耳娘共用一份，见 {@link CatGirlHarvest#isLogAt}）。 */
    private boolean isLog(BlockPos pos) {
        return CatGirlHarvest.isLogAt(this.level(), pos);
    }

    /** 自主挖矿目标（判据见 {@link CatGirlHarvest#isMineTargetAt}）。 */
    private boolean isMineTarget(BlockPos pos) {
        return CatGirlHarvest.isMineTargetAt(this.level(), pos);
    }

    /** 一键挖掘订单的目标（判据见 {@link CatGirlHarvest#isOrderTargetAt}）。 */
    private boolean isMineOrderTarget(BlockPos pos) {
        return CatGirlHarvest.isOrderTargetAt(this, this.level(), pos);
    }

    /** 换成会开门 / 会浮水的导航（和猫耳娘同一条 —— 否则「走过去砍那棵树」会变成在门口抽搐）。 */
    @Override
    protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level) {
        return new CatGirlNavigation(this, level);
    }

    // ------------------------------------------------------------ 数据同步

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_WORK, WORK_NONE);
        this.entityData.define(DATA_JOB, Job.FOLLOW.ordinal());
        this.entityData.define(DATA_ACTION, ACTION_NONE);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putLong("SilverBellGift", this.giftReadyAt);
        tag.putInt("SilverBellJob", this.getJob().ordinal());
        if (this.ownerUUID != null) {
            tag.putUUID("SilverBellOwner", this.ownerUUID);
        }
        // 库存 / 自主开关 / 储物点 / 挖掘订单由 brain 按 Keys("SilverBell", …) 落盘
        this.brain.write(tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.giftReadyAt = tag.getLong("SilverBellGift");
        if (tag.hasUUID("SilverBellOwner")) {
            this.ownerUUID = tag.getUUID("SilverBellOwner");
        }
        if (tag.contains("SilverBellJob")) {
            Job[] all = Job.values();
            this.setJob(all[Mth.clamp(tag.getInt("SilverBellJob"), 0, all.length - 1)]);
        }
        this.brain.read(tag);
    }

    // ------------------------------------------------------------ tick

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide) {
            return;
        }
        this.brain.tickStation();
        this.brain.tickAction(); // 动作倒计时到点回 NONE（顺带把剪辑放回静态）
        int work = this.getWork();
        if (this.getAction() == ACTION_ATTACK) {
            // 挥锤不因追击中断，否则每 tick 都被导航清掉，等于没有攻击动作
            if (this.tickCount >= this.workEndTick) {
                this.setWork(WORK_NONE);
            }
        } else if (this.getAction() != ACTION_NONE) {
            // 正在干活：剪辑由 action 通道续期，只在真的走起来时让位给步态
            if (work != WORK_NONE && this.getNavigation().isInProgress()) {
                this.setWork(WORK_NONE);
            }
        } else if (work != WORK_NONE) {
            // 家务到点收手
            if (this.tickCount >= this.workEndTick) {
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
    public void aiStep() {
        super.aiStep();
        if (this.level().isClientSide) {
            return;
        }
        this.brain.aiStep();
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hurt = super.doHurtTarget(target);
        if (hurt && !this.level().isClientSide) {
            this.setAction(ACTION_ATTACK, WORK_TICKS[WORK_ATTACK]);
        }
        return hurt;
    }

    // ------------------------------------------------------------ 拾取

    @Override
    public boolean canPickUpLoot() {
        return false; // 走自己的扫描，不受 mobGriefing 影响
    }

    @Override
    public boolean wantsToPickUp(ItemStack stack) {
        return this.brain.goodsAccepts(stack);
    }

    @Override
    protected void pickUpItem(ItemEntity entity) {
        this.brain.pickUp(entity);
    }

    // ------------------------------------------------------------ 交互

    /**
     * 右键矩阵（与猫耳娘同一套手感）：
     *
     * <ol>
     *   <li><b>潜行右键</b> —— 打开她的背包 / 工作台界面（卖东西、附魔、下单、买她的库存）。</li>
     *   <li><b>蛋糕</b> —— 没缔约时＝请她来帮忙；缔约之后＝要一份补给（冷却 2 分钟）。</li>
     *   <li><b>工具 / 武器 / 弓弩</b> —— 交到她手上，<b>工具即指令</b>：给斧子就砍树、给镐子就挖矿、给剑弓就打怪。</li>
     *   <li><b>箭</b> —— 直接进她背包（放箭要用的消耗品）。</li>
     *   <li><b>空手</b> —— 循环切换工种。</li>
     *   <li><b>其它物品</b> —— 投喂：收进她背包，塞不下的掉回脚边。</li>
     * </ol>
     *
     * <p>刻意把「潜行右键」放在所有分支最前面：蹲下点击是明确下达的指令，不该被
     * 「手里正好拿着把斧子」或「正好拿着蛋糕」吃掉。</p>
     */
    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (this.level().isClientSide) {
            return InteractionResult.SUCCESS; // 挥手；实际发放只在服务端做
        }
        ItemStack stack = player.getItemInHand(hand);

        // 潜行右键：打开她的 27+9 格界面（和猫耳娘同一张菜单，注册名也共用）
        if (player.isShiftKeyDown()) {
            if (!this.isBonded()) {
                player.displayClientMessage(Component.translatable("silver_bell.bond.hint"), true);
                return InteractionResult.CONSUME;
            }
            if (player instanceof ServerPlayer serverPlayer) {
                net.minecraftforge.network.NetworkHooks.openScreen(serverPlayer,
                        new SimpleMenuProvider(
                                (id, inv, p) -> new CatGirlTradeMenu(id, inv, this.getId()),
                                this.getDisplayName()),
                        buf -> buf.writeVarInt(this.getId()));
            }
            return InteractionResult.CONSUME;
        }

        if (!this.isBonded()) {
            if (stack.is(BOND_ITEM)) {
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
                this.bond(player);
                return InteractionResult.CONSUME;
            }
            player.displayClientMessage(Component.translatable("silver_bell.bond.hint"), true);
            return InteractionResult.CONSUME;
        }

        // 蛋糕在缔约之后换成「要一份补给」的暗号：同一样东西，缔约前后两种含义
        if (stack.is(BOND_ITEM)) {
            return this.giveSupplies(player);
        }

        if (stack.is(Items.ARROW) || stack.is(Items.SPECTRAL_ARROW) || stack.is(Items.TIPPED_ARROW)) {
            return this.stowFor(player, stack, "silver_bell.gave_arrows");
        }

        if (WorkerBrain.isToolOrWeapon(stack) || stack.is(Items.BOW) || stack.is(Items.CROSSBOW)) {
            ItemStack old = this.getMainHandItem().copy();
            this.setItemSlot(EquipmentSlot.MAINHAND, stack.split(1));
            if (!old.isEmpty() && !player.getInventory().add(old)) {
                player.drop(old, false); // 换下来的还回玩家背包（满了就掉脚边）
            }
            this.setAction(ACTION_EQUIP, 12);
            this.playSound(SoundEvents.ARMOR_EQUIP_LEATHER, 0.8F, 1.4F);

            Job toolJob = WorkerBrain.jobForTool(this.getMainHandItem());
            if (toolJob != null && toolJob != this.getJob()) {
                this.applyPlayerJob(toolJob);
                player.displayClientMessage(Component.translatable("silver_bell.job.from_tool",
                        this.getDisplayName(),
                        this.getMainHandItem().getHoverName(),
                        Component.translatable(toolJob.langKey("silver_bell"))), false);
            }
            if (this.getMainHandItem().is(Items.BOW) || this.getMainHandItem().is(Items.CROSSBOW)) {
                if (this.countArrows() == 0) {
                    player.displayClientMessage(
                            Component.translatable("silver_bell.bow.need_arrows"), false);
                }
            }
            return InteractionResult.CONSUME;
        }

        if (stack.isEmpty()) {
            Job next = this.getJob().next();
            this.applyPlayerJob(next);
            player.displayClientMessage(Component.translatable("silver_bell.job.switched",
                    this.getDisplayName(),
                    Component.translatable(next.langKey("silver_bell"))), true);
            this.playSound(SoundEvents.PLAYER_LEVELUP, 0.25F, 1.8F);
            return InteractionResult.CONSUME;
        }

        // 其它物品：投喂进背包（材料来源之一就是玩家随手给）
        return this.stowFor(player, stack, "silver_bell.gave_items");
    }

    /** 把玩家手上这一堆收进她背包：收多少扣多少，剩下的还回去。 */
    private InteractionResult stowFor(Player player, ItemStack stack, String langKey) {
        ItemStack leftover = this.brain.getGoods().addItem(stack.copy());
        int moved = stack.getCount() - leftover.getCount();
        if (moved <= 0) {
            player.displayClientMessage(Component.translatable("silver_bell.bag_full"), true);
            this.angryParticles();
            return InteractionResult.CONSUME;
        }
        stack.shrink(moved);
        if (!leftover.isEmpty()) {
            player.drop(leftover, false); // 她装不下的掉在脚边
        }
        player.displayClientMessage(Component.translatable(langKey,
                this.getDisplayName(), stack.getHoverName(), moved), true);
        this.playSound(SoundEvents.ITEM_PICKUP, 0.6F, 1.4F);
        return InteractionResult.CONSUME;
    }

    /** 右键要补给：随机食物 + 生命恢复；冷却中只提示不发放。 */
    private InteractionResult giveSupplies(Player player) {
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

    /** 刷怪蛋 / 指令放出来的个体也不该悄悄消失（她不是刷怪表里的怪）。 */
    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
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

    /** 家务三选一 + 攻击借「敲打」的一记挥锤；劳作（砍 / 挖 / 换手）由 action 通道翻成同一段。 */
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
