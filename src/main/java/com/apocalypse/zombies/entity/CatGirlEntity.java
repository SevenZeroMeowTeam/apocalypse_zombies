package com.apocalypse.zombies.entity;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import com.apocalypse.zombies.entity.ai.CatGirlBowGoal;
import com.apocalypse.zombies.entity.ai.CatGirlBridgeGoal;
import com.apocalypse.zombies.entity.ai.CatGirlContainerGoal;
import com.apocalypse.zombies.entity.ai.CatGirlEscortGoal;
import com.apocalypse.zombies.entity.ai.CatGirlNeedGoal;
import com.apocalypse.zombies.entity.ai.CatGirlClearWayGoal;
import com.apocalypse.zombies.entity.ai.CatGirlNavigation;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.FollowOwnerGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.goal.target.OwnerHurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.OwnerHurtTargetGoal;
import net.minecraft.world.entity.TamableAnimal;   // 1.20.1：不在 .animal 子包（写成 .animal 会让整类变未知类型并级联炸掉菜单/渲染器）
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.Tags;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.entity.ai.AllyJudge;
import com.apocalypse.zombies.entity.ai.CatGirlStationGoal;
import com.apocalypse.zombies.entity.ai.WorkBlockGoal;
import com.apocalypse.zombies.entity.menu.CatGirlTradeMenu;
import com.apocalypse.zombies.entity.worker.WorkerBrain;
import com.apocalypse.zombies.entity.worker.WorkerHost;

/**
 * 猫耳娘 —— 可驯服的随从。
 *
 * <p>玩法闭环：喂鱼驯服 → 空手右键循环切换任务（跟随 / 伐木 / 挖矿 / 战斗）→
 * 把工具武器交到她手里（播「拿取」动画，之后静置/行走换成持物姿态）→
 * 潜行右键打开以物易物菜单（任意物品——含模组物品——都能折算成爱心币，
 * 也能用爱心币买下她伐木挖矿攒下的库存）。</p>
 *
 * <p><b>为什么继承 {@link TamableAnimal}</b>：本模组的阵营判据
 * （{@link AllyJudge#isPlayerSide}）认得「已驯服的 TamableAnimal」，
 * 于是 {@code NoInfighting}、{@code AllySafeHurtByTargetGoal} 这些
 * 友军逻辑一条都不用改 —— 她天生不会和玩家阵营互殴。</p>
 *
 * <p><b>无敌的范围</b>（按需求确认）：只对<b>敌对生物</b>（{@link AllyJudge#isHorde}，
 * 含它们射出的箭、炸弹、酸液等）完全免伤；玩家、摔落、岩浆照常结算。
 * 判定放在 {@link #isInvulnerableTo}，而不是改血量或抗性，
 * 免伤是「伤害不发生」，连击退和仇恨都一并消失。</p>
 *
 * <p><b>动画分两条控制器</b>：movement 负责 idle/walk（持物时换 idle_hold/walk_hold），
 * action 负责 equip / attack / chop / mine / hurt / death，两者互斥
 * （action 激活时 movement 返回 STOP）—— 与美女僵尸的技能做法一致，
 * 免得两条控制器抢同一根骨骼把姿势搅成四不像。</p>
 */
public class CatGirlEntity extends TamableAnimal implements GeoEntity, WorkerHost {

    // ------------------------------------------------------------ 动画剪辑名（与 animation.json 一一对应）
    public static final String ANIM_IDLE = "idle";
    public static final String ANIM_WALK = "walk";
    public static final String ANIM_IDLE_HOLD = "idle_hold";
    public static final String ANIM_WALK_HOLD = "walk_hold";
    public static final String ANIM_EQUIP = "equip";
    public static final String ANIM_ATTACK = "attack";
    public static final String ANIM_CHOP = "chop";
    public static final String ANIM_MINE = "mine";
    public static final String ANIM_HURT = "hurt";
    public static final String ANIM_DEATH = "death";

    // ------------------------------------------------------------ action 通道取值 / 库存容量
    // 数值与格数现在声明在 WorkerHost（银铃共用同一套）。实现类会继承接口常量，
    // 所以 CatGirlEntity.ACTION_CHOP、CatGirlEntity.GOODS_SIZE 这些老写法照旧可用。

    private static final EntityDataAccessor<Integer> DATA_JOB =
            SynchedEntityData.defineId(CatGirlEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_ACTION =
            SynchedEntityData.defineId(CatGirlEntity.class, EntityDataSerializers.INT);

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    /**
     * 干活状态本体：库存、换装、修耐久、拾取、储物点、一键挖掘订单、工作方块认定。
     * 与银铃共用同一个实现（{@link WorkerBrain}），本类只留同步数据与原版钩子。
     *
     * <p>{@code Keys("CatGirl", "cat_girl")} 就是原来的 NBT 键名与语言键命名空间，
     * 老存档读出来一模一样。</p>
     */
    private final WorkerBrain<CatGirlEntity> brain =
            new WorkerBrain<>(this, new WorkerBrain.Keys("CatGirl", "cat_girl"));

    /** 同一个库存对象的别名：类里三十多处 {@code this.goods} 因此原样可用。 */
    private final SimpleContainer goods = this.brain.getGoods();

    public CatGirlEntity(EntityType<? extends CatGirlEntity> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
    }

    // ------------------------------------------------------------ 属性

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 40.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.24D)
                .add(Attributes.ATTACK_DAMAGE, 4.0D)
                .add(Attributes.ARMOR, 2.0D)
                .add(Attributes.FOLLOW_RANGE, 32.0D);
    }

    // 自主模式开关、储物点、一键挖掘订单的字段都在 WorkerBrain 里（银铃共用）

    // ------------------------------------------------------------ 任务模式

    // Job 枚举本体在 WorkerHost（两个载体共用同一套工种）；成员类型会被实现类继承，
    // 所以 CatGirlEntity.Job.MINE 仍然可用，存档里写的还是 ordinal()，老档无需迁移。

    public Job getJob() {
        int raw = this.entityData.get(DATA_JOB);
        Job[] all = Job.values();
        return all[Mth.clamp(raw, 0, all.length - 1)];
    }

    public void setJob(Job job) {
        this.entityData.set(DATA_JOB, job.ordinal());
    }

    // ------------------------------------------------------------ 自主 / 储物点

    /** 自主模式：她按背包与周围环境自己挑活干（CatGirlNeedGoal）。玩家手动切过就关。 */
    public boolean isAutoJob() {
        return this.brain.isAutoJob();
    }

    public void setAutoJob(boolean auto) {
        this.brain.setAutoJob(auto);
    }

    /**
     * 玩家自己切工种（给工具 / 空手右键 / 命令）：自动决策立刻让位。
     *
     * <p>不这么做的话，你刚让它去砍树，两秒后它自己又跑去挖矿了。</p>
     */
    public void applyPlayerJob(Job job) {
        this.brain.setAutoJob(false);
        this.setJob(job);
    }

    /** 她的储物点（/apocalypse catgirl chest 绑定）；没绑返回 null。 */
    public BlockPos getStorage() {
        return this.brain.getStorage();
    }

    public void setStorage(BlockPos pos) {
        this.brain.setStorage(pos);
    }

    // ------------------------------------------------------------ action 通道

    public int getAction() {
        return this.entityData.get(DATA_ACTION);
    }

    /** 服务端设置动作（带持续时长，tick 到点自动回 NONE）；倒计时记在 brain 里。 */
    public void setAction(int action, int ticks) {
        if (this.level().isClientSide) {
            return;
        }
        this.entityData.set(DATA_ACTION, action);
        this.brain.noteActionSet(ticks);
    }

    /** 劳作循环用：只要还在干活就每 tick 续上，不写结束时间。 */
    public void holdAction(int action) {
        if (this.level().isClientSide) {
            return;
        }
        this.entityData.set(DATA_ACTION, action);
        this.brain.noteActionHeld();
    }

    // ------------------------------------------------------------ 干活开关（本线读 cat_girl.*）

    /** 猫耳娘没有「总开关」：她的每件事都有独立键，这里恒真，好让目标类只问一处。 */
    @Override
    public boolean workerEnabled() {
        return true;
    }

    /** 跟队没有独立键（她本来就有原版跟班目标），恒真。 */
    @Override
    public boolean followEnabled() {
        return true;
    }

    @Override
    public boolean autoJobEnabled() {
        return Config.CAT_GIRL_AUTO_JOB.get();
    }

    @Override
    public boolean pickupEnabled() {
        return Config.CAT_GIRL_PICKUP.get();
    }

    @Override
    public boolean autoEquipEnabled() {
        return Config.CAT_GIRL_AUTO_EQUIP.get();
    }

    @Override
    public boolean noDurabilityEnabled() {
        return Config.CAT_GIRL_NO_DURABILITY.get();
    }

    @Override
    public boolean autoCraftEnabled() {
        return Config.CAT_GIRL_AUTO_CRAFT.get();
    }

    @Override
    public boolean smeltEnabled() {
        return Config.CAT_GIRL_SMELT.get();
    }

    @Override
    public boolean giveBackEnabled() {
        return Config.CAT_GIRL_GIVE_BACK.get();
    }

    // ------------------------------------------------------------ 一键挖掘订单

    // 订单实现都在 WorkerBrain（下单会顺手把工种切到 MINE，那边写的）。

    public boolean hasMineOrder() {
        return this.brain.hasMineOrder();
    }

    public Block getMineOrderBlock() {
        return this.brain.getMineOrderBlock();
    }

    public int getMineOrderLeft() {
        return this.brain.getMineOrderLeft();
    }

    public void orderMine(Block block, int count) {
        this.brain.orderMine(block, count);
    }

    public void clearMineOrder() {
        this.brain.clearMineOrder();
    }

    public boolean matchesMineOrder(BlockState state) {
        return this.brain.matchesMineOrder(state);
    }

    /** 记一块订单产出；挖满由 brain 清订单并回主人一句。 */
    public void minedOne(BlockState state) {
        this.brain.minedOne(state);
    }

    // ------------------------------------------------------------ 工作方块（合成台 / 熔炉）与库存读写

    // 实现都在 WorkerBrain，这里只留转发 —— 银铃用同一个 brain 就有同一套行为。

    public void setStation(BlockPos pos, int ticks) {
        this.brain.setStation(pos, ticks);
    }

    public boolean isAtStation(CatGirlStation.Kind kind) {
        return this.brain.isAtStation(kind);
    }

    public BlockPos stationNear(CatGirlStation.Kind kind, int radius) {
        return this.brain.stationNear(kind, radius);
    }

    public boolean consumeOneMatching(java.util.function.Predicate<ItemStack> want) {
        return this.brain.consumeOneMatching(want);
    }

    public ItemStack takeBestFor(java.util.function.Predicate<ItemStack> want) {
        return this.brain.takeBestFor(want);
    }

    public boolean hasGoodsMatching(java.util.function.Predicate<ItemStack> want) {
        return this.brain.hasGoodsMatching(want);
    }

    public SimpleContainer getGoods() {
        return this.goods;
    }

    /** 手里有没有东西（决定 idle/walk 还是 idle_hold/walk_hold）。 */
    public boolean isHoldingAnything() {
        return !this.getMainHandItem().isEmpty();
    }

    // ------------------------------------------------------------ 注册

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        // 只做决策、不占执行权：按需求给她挑工种（可以关，关了就只听玩家的）
        this.goalSelector.addGoal(0, new CatGirlNeedGoal<>(this));
        // 走路优先级放在劳作之上：主人走出去十格，她会先跟上再继续干活
        // 速度走 Config.CAT_GIRL_FOLLOW_SPEED（默认 1.3）：原版跟班的 1.15 在主人冲刺时会被稳稳甩掉。
        // 注册期读一次，所以改完这个值要重进世界。
        this.goalSelector.addGoal(1,
                new FollowOwnerGoal(this, Config.CAT_GIRL_FOLLOW_SPEED.get(), 10.0F, 2.5F, false));
        // 弓排在近战之前（同优先级先注册者优先）：够远 + 有箭 + 有视线时她放箭，
        // 贴脸（<=3 格）弓的 canUse 不成立，自动轮到下面的近战 —— 不需要另设优先级数字。
        this.goalSelector.addGoal(2, new CatGirlBowGoal<>(this));
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2D, true));
        // 护卫排在近战之后：手里有仇人先打，站位的活等它打完再说
        this.goalSelector.addGoal(2, new CatGirlEscortGoal<>(this));
        // 开路 / 搭桥：只在「正在导航且卡住」时接管，所以排在战斗之后、劳作之前。
        this.goalSelector.addGoal(3, new CatGirlClearWayGoal<>(this));
        this.goalSelector.addGoal(3, new CatGirlBridgeGoal<>(this));
        this.goalSelector.addGoal(4, WorkBlockGoal.forOrder(this, this::isMineOrderTarget, ACTION_MINE));
        this.goalSelector.addGoal(5, new WorkBlockGoal<>(this, Job.LUMBER, this::isLog, ACTION_CHOP));
        this.goalSelector.addGoal(6, new WorkBlockGoal<>(this, Job.MINE, this::isMineTarget, ACTION_MINE));
        // 用容器排在劳作之后：先干活，多余的成品才收进箱子
        this.goalSelector.addGoal(7, new CatGirlStationGoal<>(this));
        this.goalSelector.addGoal(7, new CatGirlContainerGoal<>(this));
        this.goalSelector.addGoal(7, new WaterAvoidingRandomStrollGoal(this, 1.0D));
        this.goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(9, new RandomLookAroundGoal(this));

        // 保护主人：这两种目标不分模式都会接（被打了总得还手）
        this.targetSelector.addGoal(1, new OwnerHurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new OwnerHurtTargetGoal(this));
        // 「打怪」模式：主动索敌（只认敌对生物，且她驯服后算玩家阵营，不会误伤友军）
        this.targetSelector.addGoal(3, new NearestAttackableTargetGoal<LivingEntity>(this, LivingEntity.class, 10,
                true, false, target -> AllyJudge.isHorde(target)) {
            @Override
            public boolean canUse() {
                return CatGirlEntity.this.getJob() == Job.FIGHT && super.canUse();
            }
        });
    }

    /** 伐木目标（判据与银铃共用一份，见 {@link CatGirlHarvest#isLogAt}）。 */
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

    /**
     * 换成会开门 / 会浮水的导航（{@link CatGirlNavigation}）。
     *
     * <p>原版 {@code Mob} 的默认导航把她当僵尸用：门就是墙、水就是死路，
     * 于是「走过去砍那棵树」经常变成站在门口原地抽搐。</p>
     */
    @Override
    protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(
            net.minecraft.world.level.Level level) {
        return new CatGirlNavigation(this, level);
    }

    // ------------------------------------------------------------ 数据同步

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_JOB, Job.FOLLOW.ordinal());
        this.entityData.define(DATA_ACTION, ACTION_NONE);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("CatGirlJob", this.getJob().ordinal());
        // 其余（库存 / 自主开关 / 储物点 / 挖掘订单）由 brain 按 Keys("CatGirl", …) 落盘
        this.brain.write(tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("CatGirlJob")) {
            int raw = tag.getInt("CatGirlJob");
            Job[] all = Job.values();
            this.setJob(all[Mth.clamp(raw, 0, all.length - 1)]);
        }
        this.brain.read(tag); // 缺键时 brain 自己回默认「自动 + 没绑储物点 + 没订单」
    }

    // ------------------------------------------------------------ tick

    @Override
    public void tick() {
        super.tick();
        this.brain.tickStation();
        this.brain.tickAction();
    }

    // ------------------------------------------------------------ 全无敌 / 不死

    @Override
    public void aiStep() {
        super.aiStep();
        if (this.level().isClientSide) {
            return;
        }
        this.guardImmortal();
        this.brain.aiStep();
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
    protected void pickUpItem(net.minecraft.world.entity.item.ItemEntity entity) {
        this.brain.pickUp(entity);
    }

    /** {@code Mob#take} 是 protected，brain 在别的包里叫不到，由这里代它扣地上那堆。 */
    @Override
    public void takeFromGround(net.minecraft.world.entity.item.ItemEntity entity, int count) {
        this.take(entity, count);
    }

    // ------------------------------------------------------------ 按工种换装 / 修耐久

    // 换工具、穿盔甲、修耐久、维护节拍全部搬进 WorkerBrain（ensureMainHand / ensureArmor /
    // keepGearPristine / gearRank / takeFirst / takeBest / armorValue），银铃共用同一套。
    // 下面的 kill() / guardImmortal() 是原版钩子，留在实体里。

    /** 全无敌时不许死：/kill、虚空都不行。 */
    @Override
    public void kill() {
        if (!Config.CAT_GIRL_INVULNERABLE.get()) {
            super.kill();
        }
    }

    /**
     * 全无敌兜底：血线永远满格；掉出世界（虚空）就拉回主人身边。
     *
     * <p>虚空伤害（{@code OUT_OF_WORLD}）在原版里绕开无敌判定，所以要单独兜一次 ——
     * 不然「全无敌」会被一条 void 打脸。同理 {@code /kill} 也不看无敌，见 {@link #kill()}。</p>
     */
    private void guardImmortal() {
        if (this.level().isClientSide || !Config.CAT_GIRL_INVULNERABLE.get()) {
            return;
        }
        if (this.getHealth() < this.getMaxHealth()) {
            this.setHealth(this.getMaxHealth());
        }
        if (this.getY() < this.level().getMinBuildHeight() - 8.0D) {
            LivingEntity owner = this.getOwner();
            if (owner != null) {
                this.teleportTo(owner.getX(), owner.getY() + 1.0D, owner.getZ());
            } else {
                this.teleportTo(this.getX(), this.level().getMinBuildHeight() + 80.0D, this.getZ());
            }
            this.fallDistance = 0.0F;
        }
    }

    // ------------------------------------------------------------ 无敌（敌对生物无效）

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        // 全无敌（config，默认开）：敌对生物、玩家、爆炸、火、虚空……一律免
        if (Config.CAT_GIRL_INVULNERABLE.get()) {
            return true;
        }
        // 直接凶手是敌对生物（近战、僵尸的枪、骷髅的箭、苦力怕爆炸都走这条）
        if (source.getEntity() instanceof LivingEntity attacker && AllyJudge.isHorde(attacker)) {
            return true;
        }
        // 无主的投射物也算：僵尸射出的箭在命中瞬间 getEntity 可能是箭本身
        if (source.getDirectEntity() instanceof LivingEntity direct && AllyJudge.isHorde(direct)) {
            return true;
        }
        // 敌对生物造成的爆炸 / 火焰等环境型来源：凶手是怪就免掉
        if (source.is(DamageTypeTags.IS_EXPLOSION) && source.getEntity() == null && source.getDirectEntity() == null) {
            return super.isInvulnerableTo(source);
        }
        return super.isInvulnerableTo(source);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        // 全无敌：连伤害事件都不产生（不会红屏、不会被击退、不会掉血）
        if (Config.CAT_GIRL_INVULNERABLE.get()) {
            return false;
        }
        boolean hurt = super.hurt(source, amount);
        if (hurt && !this.level().isClientSide) {
            // 只有玩家/环境真的造成伤害时才会走到这（敌对生物在上一步就被挡了）
            this.setAction(ACTION_HURT, 7);
        }
        return hurt;
    }

    /** 宠物定位：不产经验、不掉装备（手里的东西自己还，见 {@link #dropCustomDeathLoot}）。 */
    @Override
    public boolean shouldDropExperience() {
        return false;
    }

    @Override
    protected void dropCustomDeathLoot(DamageSource source, int looting, boolean recentlyHit) {
        super.dropCustomDeathLoot(source, looting, recentlyHit);
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack stack = this.goods.getItem(i);
            if (!stack.isEmpty()) {
                this.spawnAtLocation(stack);
            }
        }
        this.goods.clearContent();
    }

    @Override
    public float getEquipmentDropChance(EquipmentSlot slot) {
        return 1.0F;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        if (target instanceof Player || target instanceof CatGirlEntity) {
            return false;
        }
        return super.canAttack(target);
    }

    @Override
    public boolean doHurtTarget(net.minecraft.world.entity.Entity target) {
        this.setAction(ACTION_ATTACK, 9);
        return super.doHurtTarget(target);
    }

    // ------------------------------------------------------------ 交互

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (this.level().isClientSide) {
            return InteractionResult.SUCCESS;
        }

        // ---- 潜行右键：打开她自己的界面。刻意放在所有分支最前面 ----
        // 「蹲下点击」是玩家明确下达的指令，不该被「手里正好拿着把斧子」（交工具）或
        // 「正好拿着鱼」（喂食）吃掉；而且 shift 状态是每 tick 同步的，服务端有一两 tick 滞后，
        // 分支越靠前越不容易被抢 —— 这是「蹲下点击没反应 / 反而切了工种」的根因。
        if (player.isShiftKeyDown()) {
            if (!this.isTame()) {
                player.displayClientMessage(Component.translatable("cat_girl.not_tame"), true);
                return InteractionResult.CONSUME;
            }
            if (!this.isOwnedBy(player)) {
                player.displayClientMessage(Component.translatable("cat_girl.not_owner"), true);
                return InteractionResult.CONSUME;
            }
            if (player instanceof ServerPlayer serverPlayer) {
                // 1.20.1 的 ServerPlayer 只有 openMenu(MenuProvider)，没有带额外数据的 2 参重载；
                // 要把 entityId 同步给客户端菜单，得走 Forge 的 NetworkHooks.openScreen。
                net.minecraftforge.network.NetworkHooks.openScreen(serverPlayer,
                        new SimpleMenuProvider(
                                (id, inv, p) -> new CatGirlTradeMenu(id, inv, this.getId()),
                                this.getDisplayName()),
                        buf -> buf.writeVarInt(this.getId()));
            }
            return InteractionResult.CONSUME;
        }

        // ---- 未驯服：喂鱼即认主；拿别的东西点她也给一句话，不再静默无反应 ----
        if (!this.isTame()) {
            if (stack.is(ItemTags.FISHES)) {
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
                this.tame(player);
                this.navigation.stop();
                this.setTarget(null);
                this.level().broadcastEntityEvent(this, (byte) 7); // 爱心粒子
                this.playSound(SoundEvents.CAT_EAT, 1.0F, 1.0F);
                return InteractionResult.CONSUME;
            }
            player.displayClientMessage(Component.translatable("cat_girl.not_tame"), true);
            return InteractionResult.CONSUME;
        }

        // ---- 已驯服：只认主人（别人点她也要说明白）----
        if (!this.isOwnedBy(player)) {
            player.displayClientMessage(Component.translatable("cat_girl.not_owner"), true);
            return InteractionResult.CONSUME;
        }

        // 手里拿鱼：加餐回血（顺手当个治疗手段）
        if (stack.is(ItemTags.FISHES) && this.getHealth() < this.getMaxHealth()) {
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            this.heal(6.0F);
            this.playSound(SoundEvents.CAT_EAT, 1.0F, 1.0F);
            this.level().broadcastEntityEvent(this, (byte) 7);
            return InteractionResult.CONSUME;
        }

        // 箭：她放箭要用，直接进她自己的库存（砍伐/挖矿的产出也存这里）
        if (stack.is(Items.ARROW) || stack.is(Items.SPECTRAL_ARROW) || stack.is(Items.TIPPED_ARROW)) {
            ItemStack leftover = this.goods.addItem(stack.copy());
            int moved = stack.getCount() - leftover.getCount();
            if (moved > 0) {
                stack.shrink(moved);
                player.displayClientMessage(Component.translatable("cat_girl.gave_arrows",
                        Component.translatable("cat_girl.arrows"), moved), true);
                this.playSound(SoundEvents.ITEM_PICKUP, 0.6F, 1.4F);
            }
            if (!leftover.isEmpty()) {
                player.drop(leftover, false); // 她装不下的掉在脚边
            }
            return InteractionResult.CONSUME;
        }

        // 手里拿工具 / 武器：交给她。**工具即指令** —— 交什么工具就干什么活。
        if (isToolOrWeapon(stack) || stack.is(Items.BOW) || stack.is(Items.CROSSBOW)) {
            ItemStack old = this.getMainHandItem().copy();
            this.setItemSlot(EquipmentSlot.MAINHAND, stack.split(1));
            if (!old.isEmpty()) {
                // 换下来的还回玩家背包（背包满了就掉在脚边）
                if (!player.getInventory().add(old)) {
                    player.drop(old, false);
                }
            }
            this.setAction(ACTION_EQUIP, 12);
            this.playSound(SoundEvents.ARMOR_EQUIP_LEATHER, 0.8F, 1.4F);

            Job toolJob = jobForTool(this.getMainHandItem());
            if (toolJob != null && toolJob != this.getJob()) {
                this.applyPlayerJob(toolJob);
                player.displayClientMessage(Component.translatable("cat_girl.job.from_tool",
                        this.getDisplayName(),
                        this.getMainHandItem().getHoverName(),
                        Component.translatable(toolJob.langKey())), false);
            }
            // 弓：先看她箭袋里有没有箭，没有就提醒一句（不然给了弓她只能贴脸抡）
            if (this.getMainHandItem().is(Items.BOW) || this.getMainHandItem().is(Items.CROSSBOW)) {
                if (countArrows() == 0) {
                    player.displayClientMessage(Component.translatable("cat_girl.bow.need_arrows"), false);
                }
            }
            return InteractionResult.CONSUME;
        }

        if (stack.isEmpty()) {
            // 空手右键：循环切换任务模式
            Job next = this.getJob().next();
            this.applyPlayerJob(next);
            player.displayClientMessage(Component.translatable("cat_girl.job.switched",
                    this.getDisplayName(),
                    Component.translatable(next.langKey())), true);
            this.playSound(SoundEvents.CAT_PURR, 0.8F, 1.2F);
            return InteractionResult.CONSUME;
        }

        return InteractionResult.PASS;
    }

    /**
     * 工具即指令：给她什么工具，她就干什么活。判据已搬到 {@link WorkerBrain#jobForTool}
     * （银铃共用同一套），这里保留原名是为了不动老调用点。
     */
    public static Job jobForTool(ItemStack stack) {
        return WorkerBrain.jobForTool(stack);
    }

    /** 她库存里有多少支箭（放箭与「箭袋空了」提示都用它）。 */
    public int countArrows() {
        return this.brain.countArrows();
    }

    /** 工具或武器判据，本体在 {@link WorkerBrain#isToolOrWeapon}（两条载体共用）。 */
    public static boolean isToolOrWeapon(ItemStack stack) {
        return WorkerBrain.isToolOrWeapon(stack);
    }

    // ------------------------------------------------------------ 其它原版钩子

    /** 不产仔：宠物定位，繁殖这条线整个关掉。 */
    @Override
    public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob otherParent) {
        return null;
    }

    @Override
    public boolean isFood(ItemStack stack) {
        return false;
    }

    @Override
    public boolean canFallInLove() {
        return false;
    }

    /** 她不需要床/睡，也不要中午变怪这类东西 —— TamableAnimal 默认已足够，这里只保留声音。 */
    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.CAT_PURR;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.CAT_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.CAT_DEATH;
    }

    // ------------------------------------------------------------ GeckoLib 控制器

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.geoCache;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "movement", 4, CatGirlEntity::movementAnimation));
        controllers.add(new AnimationController<>(this, "action", 0, CatGirlEntity::actionAnimation));
    }

    /** 静置 / 行走；手里有东西就换成持物姿态。动作播放期间让位（返回 STOP）。 */
    private static PlayState movementAnimation(AnimationState<CatGirlEntity> state) {
        CatGirlEntity cat = state.getAnimatable();
        if (cat.getAction() != ACTION_NONE || !cat.isAlive()) {
            return PlayState.STOP;
        }
        state.setControllerSpeed(Mth.clamp(0.6F + 0.9F * state.getLimbSwingAmount(), 0.5F, 2.0F));
        boolean hold = cat.isHoldingAnything();
        if (state.isMoving()) {
            return state.setAndContinue(RawAnimation.begin().thenLoop(hold ? ANIM_WALK_HOLD : ANIM_WALK));
        }
        return state.setAndContinue(RawAnimation.begin().thenLoop(hold ? ANIM_IDLE_HOLD : ANIM_IDLE));
    }

    /** 动作通道：拿取 / 攻击 / 伐木 / 挖矿 / 受击 / 死亡。 */
    private static PlayState actionAnimation(AnimationState<CatGirlEntity> state) {
        CatGirlEntity cat = state.getAnimatable();
        if (!cat.isAlive()) {
            return state.setAndContinue(RawAnimation.begin().thenPlay(ANIM_DEATH));
        }
        return switch (cat.getAction()) {
            case ACTION_EQUIP -> state.setAndContinue(RawAnimation.begin().thenPlay(ANIM_EQUIP));
            case ACTION_ATTACK -> state.setAndContinue(RawAnimation.begin().thenPlay(ANIM_ATTACK));
            case ACTION_CHOP -> state.setAndContinue(RawAnimation.begin().thenLoop(ANIM_CHOP));
            case ACTION_MINE -> state.setAndContinue(RawAnimation.begin().thenLoop(ANIM_MINE));
            case ACTION_HURT -> state.setAndContinue(RawAnimation.begin().thenPlay(ANIM_HURT));
            default -> PlayState.STOP;
        };
    }

    // ------------------------------------------------------------ 交易工具

    /** 玩家给她一个爱心币价格：按价值表折算物品的售价。 */
    public static int coinValue(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        for (String entry : Config.CAT_GIRL_TRADE_VALUES.get()) {
            int eq = entry.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            if (entry.substring(0, eq).trim().equals(id)) {
                try {
                    return Math.max(0, Integer.parseInt(entry.substring(eq + 1).trim()));
                } catch (NumberFormatException ignored) {
                    return Config.CAT_GIRL_TRADE_DEFAULT.get();
                }
            }
        }
        if (isToolOrWeapon(stack)) {
            return Config.CAT_GIRL_TRADE_TOOL_VALUE.get();
        }
        return Config.CAT_GIRL_TRADE_DEFAULT.get();
    }

    /** 工资产出：优先塞进她的库存，塞不下才掉在地上。 */
    public void storeOrDrop(List<ItemStack> stacks, BlockPos where) {
        this.brain.storeOrDrop(stacks, where);
    }

    /**
     * 「砸开挡路的」通用实现：和伐木/挖矿同一套掉落规则（含全功能工具 / always_drops），
     * 破坏后收进她的库存 —— 开路行为不能把「她砸什么都有产物」这条绕过去。
     *
     * @param axeLike 老参数：现在掉落统一由 {@link CatGirlHarvest#breakAndCollect} 按方块
     *                该用的工具决定，这个标志已经不参与判断，只为不动调用方而留着。
     */
    public void harvestBlockHard(BlockPos pos, boolean axeLike) {
        this.brain.harvestBlockHard(pos); // 掉落规则见 CatGirlHarvest.breakAndCollect
    }

    @Override
    public String langNamespace() {
        return "cat_girl";
    }

    @Override
    public String workerName() {
        return "猫耳娘";
    }

    /** 羁绊判定：猫耳娘用原版驯服态（喂鱼），所以直接转给 {@link #isTame()}。 */
    @Override
    public boolean isBonded() {
        return this.isTame();
    }

    /** 服务对象＝原版驯服主人（{@link TamableAnimal#getOwner()}）。 */
    @Override
    public net.minecraft.world.entity.LivingEntity workerOwner() {
        return this.getOwner();
    }

    /** 把成品朝玩家扔过去，实现见 {@link WorkerBrain#throwToPlayer}。 */
    @Override
    public void throwToPlayer(Player target, ItemStack stack) {
        this.brain.throwToPlayer(target, stack);
    }

    /** 交易菜单用的催肥粒子（钱不够时的反馈）。 */
    public void angryParticles() {
        this.brain.angryParticles();
    }
}
