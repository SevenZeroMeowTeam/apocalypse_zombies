package com.apocalypse.zombies.event;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import com.apocalypse.zombies.ApocalypseEscalation;
import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.entity.GunAttackGoal;
import com.apocalypse.zombies.entity.KeepDistanceGoal;
import com.apocalypse.zombies.entity.MarksmanSkeleton;
import com.apocalypse.zombies.entity.SiegeZombie;
import com.apocalypse.zombies.entity.ai.GiantArrowGoal;
import com.apocalypse.zombies.entity.ai.GolemGuardGoal;
import com.apocalypse.zombies.entity.ai.PreyTargetGoal;
import com.apocalypse.zombies.entity.ai.SharedAggroGoal;
import com.apocalypse.zombies.entity.ai.SkirmishGoal;
import com.apocalypse.zombies.entity.ai.SurroundGoal;
import com.apocalypse.zombies.entity.ai.VillagerChores;
import com.apocalypse.zombies.entity.ai.VillagerDefendGoal;
import com.apocalypse.zombies.moon.MoonEventManager;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.RangedAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * AI 增强的统一收口：敌对生物锁敌与围猎、骷髅重箭、村民呼救、铁傀儡护民。
 *
 * <p>为什么走事件而不是给每个实体类写一遍 {@code registerGoals}：目标里既有大量原版怪
 * （僵尸 / 骷髅 / 蜘蛛 / 苦力怕 …），也有别的模组注册的怪 —— 那些类根本不在本仓库里，
 * 挨个改是不可能的。事件层能一次覆盖，判据只有「它是不是 {@link Monster}」。</p>
 *
 * <p>三个钩子各管一段：</p>
 * <ol>
 *   <li>{@link EntityJoinLevelEvent} —— 实体进入世界时挂 Goal 与属性。<b>只做一次</b>：
 *       Goal 靠「目标类身份」判重、属性靠固定 UUID 判重，于是区块反复加载不会越挂越多。</li>
 *   <li>{@link MobSpawnEvent.FinalizeSpawn} —— 刷怪那一刻的随机抽取（破门能力），
 *       顺便能读当月月相（血月提高概率）。</li>
 *   <li>{@link LivingEvent.LivingTickEvent} —— 村民这一支。它必须走 tick：村民用的是
 *       <b>Brain/活动系统</b>，没有 {@code goalSelector}，加 Goal 等于没加。</li>
 * </ol>
 *
 * <p>性能纪律：怪物侧<b>没有任何每 tick 的全量扫描</b>（只在这个实体加入世界时做一次，以及
 * 各自 Goal 内部的抽样扫描）；村民侧的扫描按实体 id 打散相位并节流到
 * {@code ai_enhance.villager_interval} tick 一次。几百只怪同屏时这两条决定了它能不能用。</p>
 */
@Mod.EventBusSubscriber(modid = ApocalypseZombies.MOD_ID)
public final class MobAiEnhanced {

    /** 敌对生物追击范围的修饰符 UUID（固定值：用来判断这一只加过没有）。 */
    private static final UUID HOSTILE_RANGE_ID = UUID.fromString("6f1c0a94-4dbe-4f9c-9c1e-0f2a7c3b8d11");
    /** 末日肆虐档给僵尸加的索敌范围（固定值，同样用来判重）。 */
    private static final UUID ESCALATION_RANGE_ID = UUID.fromString("6f1c0a94-4dbe-4f9c-9c1e-0f2a7c3b8d21");
    /** 追击速度倍率（1.1.56 起）。 */
    private static final UUID HOSTILE_SPEED_ID = UUID.fromString("6f1c0a94-4dbe-4f9c-9c1e-0f2a7c3b8d14");

    /**
     * 武装村民每次挥击的伤害。
     *
     * <p>写在代码里而不是走属性，正是因为村民没有 {@code ATTACK_DAMAGE} 属性 —— 见
     * {@link VillagerDefendGoal}。数值取在铁剑（6）之下：村民是自卫，不该比僵尸更能打。</p>
     */
    private static final float VILLAGER_ATTACK_DAMAGE = 5.0F;

    /** 铁傀儡追击范围与击退的修饰符 UUID。 */
    private static final UUID GOLEM_RANGE_ID = UUID.fromString("6f1c0a94-4dbe-4f9c-9c1e-0f2a7c3b8d12");
    private static final UUID GOLEM_KNOCKBACK_ID = UUID.fromString("6f1c0a94-4dbe-4f9c-9c1e-0f2a7c3b8d13");
    /** 铁傀儡的移动速度与攻击伤害（1.1.56 起）。 */
    private static final UUID GOLEM_SPEED_ID = UUID.fromString("6f1c0a94-4dbe-4f9c-9c1e-0f2a7c3b8d15");
    private static final UUID GOLEM_DAMAGE_ID = UUID.fromString("6f1c0a94-4dbe-4f9c-9c1e-0f2a7c3b8d16");

    private MobAiEnhanced() {
    }

    // ------------------------------------------------------------------ 1. 进入世界

    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (event.getEntity() instanceof IronGolem golem) {
            enhanceGolem(golem);
            return;
        }
        if (event.getEntity() instanceof Villager villager) {
            armVillager(villager);
            return;
        }
        if (event.getEntity() instanceof Monster monster && eligible(monster)) {
            enhanceHostile(monster);
        }
    }

    /**
     * 15% 的村民出生时手里就有把铁剑，而且不再只会跑。
     *
     * <p>村民本体走 Brain 系统、没有攻击能力，所以这里给它补上原版那套 Goal：一个近战 Goal，
     * 加一个「把怪当敌人」的目标 Goal。两套系统挂在同一条实体上不算优雅，但这是零侵入的做法 ——
     * 不碰 {@code Villager} 的行为包，也就不会牵动原版那些职业与日程。</p>
     *
     * <p>掉率设 0：否则每杀一个武装村民就掉一把剑，村庄会变成剑的产地。</p>
     */
    private static void armVillager(Villager villager) {
        double chance = Config.AI_VILLAGER_ARM_CHANCE.get();
        if (chance <= 0.0D || villager.getRandom().nextDouble() >= chance) {
            return;
        }
        villager.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        villager.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
        // 近战用本模组自己的 Goal，**不是** MeleeAttackGoal：村民的 createAttributes() 里没有
        // ATTACK_DAMAGE，原版那条路（Mob.doHurtTarget 读属性）会抛 IllegalArgumentException，
        // 表现就是「放下武装村民 → 服务端 tick 到它 → 崩溃」。详见 VillagerDefendGoal 的类注释。
        addOnce(villager.goalSelector, 1, VillagerDefendGoal.class,
                () -> new VillagerDefendGoal(villager, 1.0D, VILLAGER_ATTACK_DAMAGE, 2.5D));
        addOnce(villager.targetSelector, 1, NearestAttackableTargetGoal.class,
                () -> new NearestAttackableTargetGoal<>(villager, Monster.class, true));
    }

    private static void enhanceHostile(Monster monster) {
        if (Config.AI_HOSTILE_ENABLED.get()) {
            addOnce(monster.targetSelector, 0, SharedAggroGoal.class,
                    () -> new SharedAggroGoal(monster, ApocalypseEscalation.aggroRadius(monster),
                            Config.AI_AGGRO_INTERVAL.get()));
            // 末日肆虐档：僵尸活得越久，索敌范围越远（不走进化天梯的怪拿到的仍是 follow_range）。
            escalateZombieRange(monster);
            // 优先级 1：夹在「同伴传仇恨」（0）之下、原版玩家（2）/ 村民（3）/ 铁傀儡（3）之上。
            // 原来的 ScentTargetGoal 挂在 0 且 mustSee / mustReach 全 false，会锁着「看得见
            // 够不着」的目标把整张表饿死（站在村民/铁傀儡旁边一动不动那个缺陷），已换成这条。
            addOnce(monster.targetSelector, 1, PreyTargetGoal.class, () -> new PreyTargetGoal(monster));
            applyModifier(monster, Attributes.FOLLOW_RANGE, HOSTILE_RANGE_ID, "apocalypse_ai_range",
                    Config.AI_FOLLOW_RANGE.get());
            // 追击速度：把原版速度乘一个倍率。写的是「属性基值 × 倍率」而不是一个绝对值，
            // 这样僵尸、骷髅、蜘蛛各自原本的快慢差别还在，只是一起变快。
            double speedMul = Config.AI_HOSTILE_SPEED.get();
            if (speedMul != 1.0D) {
                applyModifier(monster, Attributes.MOVEMENT_SPEED, HOSTILE_SPEED_ID, "apocalypse_ai_speed",
                        monster.getAttributeBaseValue(Attributes.MOVEMENT_SPEED) * speedMul);
            }
            if (Config.AI_SURROUND_ENABLED.get() && !hasRangedIdentity(monster)
                    && !(monster instanceof SiegeZombie)) {
                // 优先级 1：必须比原版近战 Goal（僵尸 2 / 蜘蛛 3）更优先，否则拿不到 MOVE。
                // 攻城僵尸除外：它的「拆墙 / 叠柱」也在 1 号位，而环形走位会一直占住 MOVE，
                // 把近战（2 号位）饿死 —— 实测表现是绕着目标转圈却一下不打。
                // 它自己的两个攻城 Goal 已经承担了走位，不需要外圈站位。
                addOnce(monster.goalSelector, 1, SurroundGoal.class,
                        () -> new SurroundGoal(monster, 1.0D, Config.AI_SURROUND_RANGE.get(), 2.0D));
            }
        }
        // 精英骸骨射手自己 registerGoals 里带重箭（概率与伤害另调一档），这里不重复挂
        if (Config.AI_SKELETON_ENABLED.get() && monster instanceof AbstractSkeleton skeleton
                && !(monster instanceof MarksmanSkeleton)) {
            addOnce(skeleton.goalSelector, 1, GiantArrowGoal.class,
                    () -> new GiantArrowGoal(skeleton, 6.0D, 32.0D,
                            Config.AI_SKELETON_GIANT_CHANCE.get().floatValue(),
                            Config.AI_SKELETON_GIANT_DAMAGE.get().floatValue(),
                            Config.AI_GIANT_ARROW_SPEED.get().floatValue(), 2,
                            Config.AI_GIANT_ARROW_TURN.get(), Config.AI_SKELETON_GIANT_COOLDOWN.get(),
                            Config.AI_GIANT_ARROW_WINDUP.get(), Config.AI_GIANT_ARROW_LIFE.get()));
            addOnce(skeleton.goalSelector, 3, SkirmishGoal.class,
                    () -> new SkirmishGoal(skeleton, 1.2D, 3.5D, 9.0D));
        }
    }

    /**
     * 僵尸的索敌范围随末日肆虐档上涨：在 {@code follow_range} 之上每档多几格
     * （数值见 {@code escalation.ai_follow_range_per_step}）。
     *
     * <p>固定 UUID 的加法修饰符，区块反复加载时数值没变就直接跳过 —— 与上面那把追击范围各管各的。</p>
     */
    private static void escalateZombieRange(Monster monster) {
        if (!(monster instanceof Zombie zombie)) {
            return;
        }
        double bonus = ApocalypseEscalation.followRangeBonus(zombie);
        if (bonus <= 0.0D) {
            return;
        }
        applyModifier(monster, Attributes.FOLLOW_RANGE, ESCALATION_RANGE_ID, "apocalypse_escalation_range",
                monster.getAttributeBaseValue(Attributes.FOLLOW_RANGE) + bonus);
    }

    private static void enhanceGolem(IronGolem golem) {
        if (!Config.AI_GOLEM_ENABLED.get()) {
            return;
        }
        addOnce(golem.targetSelector, 0, GolemGuardGoal.class,
                () -> new GolemGuardGoal(golem, Config.AI_GOLEM_GUARD_RADIUS.get(), 8.0D, 20));
        applyModifier(golem, Attributes.FOLLOW_RANGE, GOLEM_RANGE_ID, "apocalypse_golem_range",
                Config.AI_GOLEM_FOLLOW_RANGE.get());
        applyModifier(golem, Attributes.ATTACK_KNOCKBACK, GOLEM_KNOCKBACK_ID, "apocalypse_golem_knockback",
                Config.AI_GOLEM_KNOCKBACK.get());
        applyModifier(golem, Attributes.MOVEMENT_SPEED, GOLEM_SPEED_ID, "apocalypse_golem_speed",
                Config.AI_GOLEM_SPEED.get());
        applyModifier(golem, Attributes.ATTACK_DAMAGE, GOLEM_DAMAGE_ID, "apocalypse_golem_damage",
                Config.AI_GOLEM_DAMAGE.get());
    }

    // ------------------------------------------------------------------ 2. 刷怪那一刻

    @SubscribeEvent
    public static void onFinalizeSpawn(MobSpawnEvent.FinalizeSpawn event) {
        if (!Config.AI_HOSTILE_ENABLED.get()) {
            return;
        }
        if (!(event.getEntity() instanceof Zombie zombie) || !eligible(zombie)) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        boolean bloodMoon = MoonEventManager.getMoonEvent(level).isBloodMoon();
        // 平日 / 血月两档概率，再叠上末日肆虐档的加成（只有走进化天梯的僵尸吃）。
        double chance = ApocalypseEscalation.doorBreakChance(zombie, bloodMoon);
        if (chance <= 0.0D || zombie.getRandom().nextDouble() >= chance) {
            return;
        }
        zombie.setCanBreakDoors(true);
    }

    // ------------------------------------------------------------------ 3. 村民（Brain）

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        // 一个事件入口、两条互不相干的支线：村民的行为包，与敌对生物的必中判定。
        if (event.getEntity() instanceof Villager villager) {
            tickVillager(villager);
        } else if (event.getEntity() instanceof Mob mob
                && (mob instanceof Zombie || mob instanceof AbstractSkeleton)) {
            tickSureHit(mob);
        }
    }

    /**
     * 僵尸 / 骷髅的「必中」：按 {@code sure_hit_chance} 的概率把当前目标的受击无敌帧清掉。
     *
     * <p>原版近战几乎不会真的挥空 —— 「打了没伤害」绝大多数时候是受击冷却吃掉的：目标刚挨过一下，
     * {@code invulnerableTime > 10}，这一下就白挥（箭也一样会被弹开）。所以在攻击落地之前清掉那个冷却，
     * 效果就是这一下必中。判定按 {@code sure_hit_interval} 节流：每个 tick 都判的话无敌帧等于不存在。</p>
     *
     * <p>只在「马上要挨上」的距离内动手，否则远处一只骷髅会把玩家的受击冷却一直清零，
     * 让别的伤害也能连续命中 —— 那不是必中，那是把玩家变成靶子。</p>
     */
    private static void tickSureHit(Mob mob) {
        // 僵尸的必中率随末日肆虐档上涨；骷髅没有档位这一说，拿到的仍是 sure_hit_chance。
        float chance = (float) ApocalypseEscalation.sureHitChance(mob);
        if (chance <= 0.0F) {
            return;
        }
        int interval = Config.AI_SURE_HIT_INTERVAL.get();
        if ((mob.tickCount + mob.getId()) % interval != 0) {
            return;
        }
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive()) {
            return;
        }
        double reach = mob instanceof AbstractSkeleton ? 24.0D : 6.0D;
        if (mob.distanceToSqr(target) > reach * reach) {
            return;
        }
        if (mob.getRandom().nextFloat() >= chance) {
            return;
        }
        target.invulnerableTime = 0;
    }

    private static void tickVillager(Villager villager) {
        if (!Config.AI_VILLAGER_ENABLED.get()) {
            return;
        }
        // 拿了武器的村民不逃：它归战斗支线管，见 armVillager 挂上的那两个 Goal。
        if (isArmed(villager)) {
            return;
        }
        int interval = Config.AI_VILLAGER_INTERVAL.get();
        if ((villager.tickCount + villager.getId()) % interval != 0) {
            return;
        }
        // 日常杂活（随手关门 / 白天开门 / 收成熟庄稼并补种）挂在这一支上：同一个节流、同一次
        // 相位打散，而且都是「站在原地就能干完」的事，不必跟 Brain 的移动抢。恐慌那段照旧往下走。
        VillagerChores.run(villager, Config.AI_VILLAGER_CHORE_RADIUS.get(),
                Config.AI_VILLAGER_DOOR_ENABLED.get(), Config.AI_VILLAGER_FARM_ENABLED.get());
        Monster threat = nearestThreat(villager, Config.AI_VILLAGER_ALERT_RADIUS.get());
        if (threat == null) {
            return;
        }
        Brain<Villager> brain = villager.getBrain();
        if (!brain.isActive(Activity.PANIC)) {
            brain.setActiveActivityIfPossible(Activity.PANIC);
        }
        // 原版 panic 包会给「背向敌对生物」的落点，但它只认自己传感器探到的那几只；
        // 这里补一个明确的撤离落点，保证「看得见的那只怪」一定会被躲开。
        Vec3 away = villager.position().subtract(threat.position());
        Vec3 flat = new Vec3(away.x, 0.0D, away.z);
        if (flat.horizontalDistanceSqr() < 1.0E-4D) {
            flat = new Vec3(1.0D, 0.0D, 0.0D);
        }
        Vec3 escape = villager.position().add(flat.normalize().scale(8.0D));
        brain.setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(escape, 0.7F, 1));
        if (villager.hasLineOfSight(threat)) {
            callGolems(villager, threat);
        }
    }

    /** 这个村民是不是当年那 15% 之一。 */
    private static boolean isArmed(Villager villager) {
        return villager.getMainHandItem().getItem() instanceof SwordItem;
    }

    /** 村民呼救：把威胁交给附近还没进入战斗的铁傀儡。 */
    private static void callGolems(Villager villager, Monster threat) {
        List<IronGolem> golems = villager.level().getEntitiesOfClass(IronGolem.class,
                villager.getBoundingBox().inflate(Config.AI_VILLAGER_CALL_RADIUS.get()),
                IronGolem::isAlive);
        for (IronGolem golem : golems) {
            LivingEntity current = golem.getTarget();
            if (current == null || !current.isAlive()) {
                golem.setTarget(threat);
            }
        }
    }

    private static Monster nearestThreat(LivingEntity from, double radius) {
        List<Monster> monsters = from.level().getEntitiesOfClass(Monster.class,
                from.getBoundingBox().inflate(radius), Monster::isAlive);
        Monster best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Monster monster : monsters) {
            if (!monster.canAttack(from)) {
                continue;
            }
            double distance = from.distanceToSqr(monster);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = monster;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ 工具

    /**
     * 这只怪是不是「远程身份」。远程怪要拉开距离，不该被包抄 Goal 抢走移动通道：
     * 原版骷髅（弓）、溺尸（三叉戟）、女巫（药水）、掠夺者（弩）都算，
     * 本模组的持枪怪与骸骨射手（{@link KeepDistanceGoal}）也算。
     */
    private static boolean hasRangedIdentity(Mob mob) {
        for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
            Goal goal = wrapped.getGoal();
            if (goal instanceof RangedAttackGoal || goal instanceof RangedBowAttackGoal
                    || goal instanceof GunAttackGoal || goal instanceof KeepDistanceGoal) {
                return true;
            }
        }
        return false;
    }

    /**
     * 哪些怪值得增强。飞行怪与「无 AI」的怪一律跳过 —— 给它们挂走位 Goal 只会让它们原地抽搐
     * （幽灵、恶魂、幻翼、凋灵都属于这一类），这类怪由 {@code excluded_mobs} 兜底补充。
     */
    private static boolean eligible(Monster monster) {
        if (monster.isNoAi()) {
            return false;
        }
        if (monster.getNavigation() instanceof FlyingPathNavigation) {
            return false;
        }
        ResourceLocation key = EntityType.getKey(monster.getType());
        return key != null && !Config.AI_EXCLUDED_MOBS.get().contains(key.toString());
    }

    /** 同类 Goal 已经在了就不加第二遍 —— 区块反复加载时这一条是必须的。 */
    private static void addOnce(GoalSelector selector, int priority, Class<? extends Goal> type,
                                Supplier<Goal> factory) {
        for (WrappedGoal wrapped : selector.getAvailableGoals()) {
            if (type.isInstance(wrapped.getGoal())) {
                return;
            }
        }
        selector.addGoal(priority, factory.get());
    }

    /**
     * 把属性抬到 {@code target}（以「基础值 + 差额」的形式加，别模组的改动互不打架）。
     * 重复调用安全：UUID 已经在，且差额没变就直接返回。
     */
    private static void applyModifier(Mob mob, Attribute attribute, UUID id, String name, double target) {
        AttributeInstance instance = mob.getAttribute(attribute);
        if (instance == null) {
            return;
        }
        double delta = target - instance.getBaseValue();
        AttributeModifier existing = instance.getModifier(id);
        if (existing != null) {
            if (Math.abs(existing.getAmount() - delta) < 1.0E-4D) {
                return;
            }
            instance.removeModifier(id);
        }
        if (Math.abs(delta) < 1.0E-4D) {
            return;
        }
        instance.addTransientModifier(new AttributeModifier(id, name, delta, AttributeModifier.Operation.ADDITION));
    }
}
