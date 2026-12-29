package com.apocalypse.zombies;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;

/**
 * All tunables for Apocalypse Zombies. Server-side authoritative: the values are read on the
 * logical server (integrated server included) and synced to clients through gameplay packets.
 */
public final class Config {

    public static final ForgeConfigSpec SPEC;

    /**
     * 声明顺序里的全部配置项（客户端配置界面照着它列）。
     *
     * <p>用反射取静态字段而不是 {@code SPEC.getValues()}：后者是 nightconfig 的
     * {@code UnmodifiableConfig}，叶子到底是不是 {@code ConfigValue} 实例要看 Forge 内部实现，
     * 而这里要的就是「源码里的字段，按声明顺序」，反射是唯一确定拿得到的。</p>
     *
     * <p>顺序 = 源码声明顺序（HotSpot 返回 {@code getDeclaredFields()} 就是声明序），
     * 所以界面上 {@code mine_radius} 与 {@code mine_max_blocks} 会挨在一起，
     * 不用再排一遍。</p>
     */
    public static java.util.List<ForgeConfigSpec.ConfigValue<?>> values() {
        java.util.List<ForgeConfigSpec.ConfigValue<?>> out = new java.util.ArrayList<>();
        for (java.lang.reflect.Field field : Config.class.getDeclaredFields()) {
            if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            if (!ForgeConfigSpec.ConfigValue.class.isAssignableFrom(field.getType())) {
                continue;
            }
            try {
                out.add((ForgeConfigSpec.ConfigValue<?>) field.get(null));
            } catch (IllegalAccessException ignored) {
                // 公开静态字段，取不到就不列它 —— 不值得为一行配置把界面整个搞崩。
            }
        }
        return out;
    }

    /**
     * 月亮事件的触发方式。
     *
     * <p>{@code true}（默认）= 按 <b>Crafting Dead 的 28 天日历</b>触发（第 6/7 蓝月、13 血月、
     * 20/21 黄月、27 超级血月），玩家可以数着日子等；{@code false} = 每晚按下面那组权重独立掷骰。</p>
     */
    public static final ForgeConfigSpec.BooleanValue LUNAR_SCHEDULE_ENABLED;

    // ---- Lunar event probabilities (random mode only: rolled once per night, weights not required to sum to 1) ----
    public static final ForgeConfigSpec.DoubleValue BLOOD_MOON_CHANCE;
    public static final ForgeConfigSpec.DoubleValue SUPER_BLOOD_MOON_CHANCE;
    public static final ForgeConfigSpec.DoubleValue YELLOW_MOON_CHANCE;
    public static final ForgeConfigSpec.DoubleValue SUPER_YELLOW_MOON_CHANCE;
    public static final ForgeConfigSpec.DoubleValue BLUE_MOON_CHANCE;
    public static final ForgeConfigSpec.DoubleValue SUPER_BLUE_MOON_CHANCE;

    /** Blood moons (both kinds) make beds unusable for the whole night. */
    public static final ForgeConfigSpec.BooleanValue BLOOD_MOON_BLOCKS_SLEEP;
    /** 血月期间禁止苦力怕 / 蜘蛛 / 洞穴蜘蛛 / 女巫生成（与 Crafting Dead 同步：血月之夜只留僵尸潮）。 */
    public static final ForgeConfigSpec.BooleanValue BLOOD_MOON_BLOCKS_OTHER_MOBS;

    // ---- Zombie evolution ----
    /** In-game days required per global evolution level. */
    public static final ForgeConfigSpec.IntValue DAYS_PER_EVOLUTION_LEVEL;
    public static final ForgeConfigSpec.IntValue MAX_EVOLUTION_LEVEL;
    /** Per-tick (1 in N) chance for a single zombie to attempt an evolution step. */
    public static final ForgeConfigSpec.IntValue EVOLUTION_CHECK_INTERVAL;
    public static final ForgeConfigSpec.DoubleValue EVOLUTION_CHANCE;
    /** Extra evolution chance multiplier applied while a blood moon is up. */
    public static final ForgeConfigSpec.DoubleValue BLOOD_MOON_EVOLUTION_MULTIPLIER;
    /** Chance for a freshly spawned zombie to already carry the current global tier. */
    public static final ForgeConfigSpec.DoubleValue SPAWN_WITH_TIER_CHANCE;

    // ---- Hordes ----
    public static final ForgeConfigSpec.BooleanValue HORDES_ENABLED;
    /** A horde always breaks out on these nights (non-super blood moon included). */
    public static final ForgeConfigSpec.BooleanValue HORDE_ON_EVERY_BLOOD_MOON;
    /** Chance of a horde on any other lunar event night. */
    public static final ForgeConfigSpec.DoubleValue HORDE_ON_OTHER_MOON_CHANCE;
    public static final ForgeConfigSpec.IntValue HORDE_WAVES;
    /** 最后一波是否由尸潮之主（三阶段 Boss）领场。 */
    public static final ForgeConfigSpec.BooleanValue HORDE_BOSS_ON_FINAL_WAVE;
    public static final ForgeConfigSpec.IntValue WAVE_MIN_DELAY_TICKS;
    public static final ForgeConfigSpec.IntValue WAVE_MAX_DELAY_TICKS;
    public static final ForgeConfigSpec.IntValue HORDE_MIN_RADIUS;
    public static final ForgeConfigSpec.IntValue HORDE_MAX_RADIUS;
    /** Population multiplier per global evolution level, e.g. 0.15 -> +15% mobs per level. */
    public static final ForgeConfigSpec.DoubleValue HORDE_SCALE_PER_LEVEL;
    /** Head count the first wave rolls (inclusive band, before the growth and evolution multipliers). */
    public static final ForgeConfigSpec.IntValue HORDE_BASE_MIN;
    public static final ForgeConfigSpec.IntValue HORDE_BASE_MAX;
    /** Each wave's population relative to the one before it, e.g. 1.15 -> +15% per wave (compounds). */
    public static final ForgeConfigSpec.DoubleValue HORDE_WAVE_GROWTH;
    public static final ForgeConfigSpec.BooleanValue HORDE_BOSS_BAR;

    // ---- Apocalypse escalation（末日肆虐：存活越久，血月越凶、僵尸更强更聪明）----
    /** 每存活多少天，末日肆虐 +1 档（0 = 关掉整条成长线）。 */
    public static final ForgeConfigSpec.IntValue ESCALATION_DAYS;
    /** 肆虐档位的上限。 */
    public static final ForgeConfigSpec.IntValue ESCALATION_MAX_STEPS;

    /** 每档给血月尸潮加几波（总波数封顶 12）。 */
    public static final ForgeConfigSpec.IntValue ESCALATION_BLOOD_MOON_EXTRA_WAVES;
    /** 每档给血月刷出的怪加多少生命 / 攻击 / 移速（比例，0.05 = +5%）。 */
    public static final ForgeConfigSpec.DoubleValue ESCALATION_BLOOD_MOON_HEALTH;
    public static final ForgeConfigSpec.DoubleValue ESCALATION_BLOOD_MOON_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue ESCALATION_BLOOD_MOON_SPEED;

    /** 每档给所有敌方僵尸加多少生命 / 攻击 / 移速（比例）。 */
    public static final ForgeConfigSpec.DoubleValue ESCALATION_ZOMBIE_HEALTH;
    public static final ForgeConfigSpec.DoubleValue ESCALATION_ZOMBIE_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue ESCALATION_ZOMBIE_SPEED;

    /** 每多少档把进化上限在 max_evolution_level 之上再抬 1 阶（0 = 不抬，最高还是尸王）。 */
    public static final ForgeConfigSpec.IntValue ESCALATION_ZOMBIE_TIER_EVERY_STEPS;

    /** 每档给僵尸加多少破门率 / 索敌范围 / 共享仇恨范围 / 必中率。 */
    public static final ForgeConfigSpec.DoubleValue ESCALATION_AI_DOOR_BREAK;
    public static final ForgeConfigSpec.DoubleValue ESCALATION_AI_FOLLOW_RANGE;
    public static final ForgeConfigSpec.DoubleValue ESCALATION_AI_AGGRO_RADIUS;
    public static final ForgeConfigSpec.DoubleValue ESCALATION_AI_SURE_HIT;

    // ---- Special hostiles ----
    /** Master switch for the hand-tuned elites' natural overworld spawns. */
    public static final ForgeConfigSpec.BooleanValue ELITE_NATURAL_SPAWN;
    /** Spawn weight of each elite inside the monster category, where vanilla zombie / skeleton / creeper / spider are 100 each. */
    public static final ForgeConfigSpec.IntValue ELITE_SPAWN_WEIGHT;
    /**
     * Spawn weight of the soldier alone. It deliberately does not share {@link #ELITE_SPAWN_WEIGHT}:
     * the zombie soldier is meant to be met while crossing the map, not farmed.
     */
    public static final ForgeConfigSpec.IntValue SOLDIER_SPAWN_WEIGHT;
    /**
     * 精英（尖啸者 / 碎颅者）出厂就配枪的概率。
     *
     * <p>精英配枪是有意给得高的：它们是「值得先处理」的目标，配了枪之后这个定位更明确。</p>
     */
    public static final ForgeConfigSpec.DoubleValue ELITE_GUN_CHANCE;
    /**
     * 普通僵尸出厂配枪的概率。刻意远低于精英 —— 世界里每走几步就撞上一支枪队，
     * 会把「僵尸多但笨」这个基本盘换掉。
     */
    public static final ForgeConfigSpec.DoubleValue ZOMBIE_GUN_CHANCE;
    /**
     * 玩家的生命上限。
     *
     * <p>原版基础值是 20，这里做的是「基础值 + (本值-20)」的 ADDITION 修饰符 ——
     * 别的模组动基础值时两边互不打架，填 20 就等于关掉。</p>
     */
    public static final ForgeConfigSpec.IntValue PLAYER_MAX_HEALTH;
    /** How many soldiers may share a neighbourhood before further spawn attempts are refused. */
    public static final ForgeConfigSpec.IntValue SOLDIER_MAX_NEARBY;
    /** First wave index that brings elites along with the sieges (0 = the very first wave). */
    public static final ForgeConfigSpec.IntValue ELITE_HORDE_FROM_WAVE;
    /** Hard cap on how many elites a single siege wave may bring. */
    public static final ForgeConfigSpec.IntValue ELITE_HORDE_MAX_PER_WAVE;
    /**
     * 苍白百合 / 午夜辫的持续光环总开关：半径内的僵尸吃增益、玩家吃减益，每 2 秒铺一次。
     *
     * <p>关掉只去掉「她站着就在给全队上 buff」这一层，三招本身照放。</p>
     */
    public static final ForgeConfigSpec.BooleanValue ELITE_AURA_ENABLED;
    /** Radius in blocks of that passive aura (see {@link #ELITE_AURA_ENABLED}). */
    public static final ForgeConfigSpec.IntValue ELITE_AURA_RADIUS;

    // ---- Siege zombies（攻城僵尸：拆墙 / 叠柱 / 搭桥）----
    /** 攻城僵尸的自然生成开关（走 {@code SiegeSpawnBiomeModifier}）。 */
    public static final ForgeConfigSpec.BooleanValue SIEGE_NATURAL_SPAWN;
    /** 攻城僵尸在怪物刷新池里的权重（原版僵尸 = 100）。 */
    public static final ForgeConfigSpec.IntValue SIEGE_SPAWN_WEIGHT;
    /** 血月主动刷怪波里，攻城僵尸替代普通僵尸的比例。 */
    public static final ForgeConfigSpec.DoubleValue SIEGE_BLOOD_MOON_SHARE;
    /** 尸潮波次里，攻城僵尸替代普通僵尸的比例（随等级再加）。 */
    public static final ForgeConfigSpec.DoubleValue SIEGE_HORDE_SHARE;
    /** 从第几阶进化等级起解锁「拆墙」能力（0 = 出厂就会）。 */
    public static final ForgeConfigSpec.IntValue SIEGE_BREAK_FROM_TIER;
    /** 隔墙索敌半径（格）：攻城僵尸只按距离锁定目标，不看视线与可达性。 */
    public static final ForgeConfigSpec.IntValue SIEGE_SENSE_RANGE;
    /** 砸穿一格方块需要多少 tick（20 = 1 秒）。 */
    public static final ForgeConfigSpec.IntValue SIEGE_BREAK_TICKS;
    /** 砸穿一格之后的冷却（tick）。 */
    public static final ForgeConfigSpec.IntValue SIEGE_BREAK_COOLDOWN;
    /** 拆墙索敌半径（格）。 */
    public static final ForgeConfigSpec.IntValue SIEGE_BREAK_RADIUS;
    /** 从第几阶进化等级起解锁「叠柱攀爬 / 搭桥」能力。 */
    public static final ForgeConfigSpec.IntValue SIEGE_BUILD_FROM_TIER;
    /** 叠一层柱 / 铺一格桥之后的冷却（tick）。 */
    public static final ForgeConfigSpec.IntValue SIEGE_BUILD_COOLDOWN;
    /** 是否允许搭桥（关掉只保留垂直叠柱）。 */
    public static final ForgeConfigSpec.BooleanValue SIEGE_BRIDGE_ENABLED;
    /** 放置用的方块 id（默认本模组的尸壤块，硬度低、玩家一拍就掉）。 */
    public static final ForgeConfigSpec.ConfigValue<String> SIEGE_BUILD_BLOCK;

    // ---- Bomber zombies（自爆爆破者：血月 / 尸潮专属）----
    /** 从第几级全局进化等级起，血月波与尸潮开始带爆破者（低于它绝不出场）。 */
    public static final ForgeConfigSpec.IntValue BOMBER_FROM_EVOLUTION_LEVEL;
    /** 血月主动刷怪波里，每一只替换成爆破者的概率。 */
    public static final ForgeConfigSpec.DoubleValue BOMBER_BLOOD_MOON_CHANCE;
    /** 尸潮波次里每一只替换成爆破者的概率。 */
    public static final ForgeConfigSpec.DoubleValue BOMBER_HORDE_CHANCE;
    /** 起爆判定距离（格）：目标进这个圈就开始膨胀。 */
    public static final ForgeConfigSpec.DoubleValue BOMBER_TRIGGER_RANGE;
    /** 爆炸半径（格，原版 TNT = 4）。 */
    public static final ForgeConfigSpec.DoubleValue BOMBER_EXPLOSION_RADIUS;
    /** 爆炸是否破坏方块（关掉只伤人）。 */
    public static final ForgeConfigSpec.BooleanValue BOMBER_BREAKS_BLOCKS;

    // ---- AI enhancements (hostile mobs / skeleton giant arrow / villagers / iron golems) ----
    public static final ForgeConfigSpec.BooleanValue AI_HOSTILE_ENABLED;
    public static final ForgeConfigSpec.IntValue AI_FOLLOW_RANGE;
    public static final ForgeConfigSpec.DoubleValue AI_AGGRO_RADIUS;
    public static final ForgeConfigSpec.IntValue AI_AGGRO_INTERVAL;
    public static final ForgeConfigSpec.BooleanValue AI_SURROUND_ENABLED;
    public static final ForgeConfigSpec.DoubleValue AI_SURROUND_RANGE;
    public static final ForgeConfigSpec.DoubleValue AI_DOOR_BREAK_CHANCE;
    public static final ForgeConfigSpec.DoubleValue AI_DOOR_BREAK_BLOOD_MOON;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> AI_EXCLUDED_MOBS;
    public static final ForgeConfigSpec.BooleanValue AI_SKELETON_ENABLED;
    public static final ForgeConfigSpec.DoubleValue AI_SKELETON_GIANT_CHANCE;
    public static final ForgeConfigSpec.IntValue AI_SKELETON_GIANT_COOLDOWN;
    public static final ForgeConfigSpec.DoubleValue AI_SKELETON_GIANT_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue AI_MARKSMAN_GIANT_CHANCE;
    public static final ForgeConfigSpec.DoubleValue AI_MARKSMAN_GIANT_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue AI_GIANT_ARROW_SPEED;
    public static final ForgeConfigSpec.DoubleValue AI_GIANT_ARROW_TURN;
    public static final ForgeConfigSpec.DoubleValue AI_GIANT_ARROW_SCALE;
    public static final ForgeConfigSpec.IntValue AI_GIANT_ARROW_LIFE;
    public static final ForgeConfigSpec.IntValue AI_GIANT_ARROW_WINDUP;
    // ---- 骸骨射手「骨矢锁定」（骨骼化 + 必中骨矢）----
    public static final ForgeConfigSpec.DoubleValue AI_MARKSMAN_LOCK_RATIO;
    public static final ForgeConfigSpec.IntValue AI_MARKSMAN_LOCK_COOLDOWN;
    public static final ForgeConfigSpec.DoubleValue AI_MARKSMAN_LOCK_TURN;
    public static final ForgeConfigSpec.DoubleValue AI_MARKSMAN_LOCK_SPEED;
    public static final ForgeConfigSpec.IntValue AI_MARKSMAN_LOCK_LIFE;
    /**
     * 僵尸 / 骷髅「必中」的概率：这一下攻击无视目标的受击无敌帧，必定造成伤害。
     *
     * <p>原版近战很少真的打空，被"吃掉"的伤害大多来自受击冷却 —— 目标刚被打过、
     * {@code invulnerableTime > 10}，这一下就白挥了。所以这里的必中做成"攻击前先把目标的冷却清掉"。</p>
     */
    public static final ForgeConfigSpec.DoubleValue AI_SURE_HIT_CHANCE;
    /** 必中判定的间隔（tick）。判定太勤等于无敌帧形同虚设，太疏则几乎撞不上。 */
    public static final ForgeConfigSpec.IntValue AI_SURE_HIT_INTERVAL;
    /** 敌对生物的追击速度倍率（1.0 = 原版）。 */
    public static final ForgeConfigSpec.DoubleValue AI_HOSTILE_SPEED;
    public static final ForgeConfigSpec.BooleanValue AI_VILLAGER_ENABLED;
    public static final ForgeConfigSpec.IntValue AI_VILLAGER_INTERVAL;
    public static final ForgeConfigSpec.DoubleValue AI_VILLAGER_ALERT_RADIUS;
    public static final ForgeConfigSpec.DoubleValue AI_VILLAGER_CALL_RADIUS;
    /** 村民出生时拿起武器的概率。拿了的会反击，且不再一味逃跑。 */
    public static final ForgeConfigSpec.DoubleValue AI_VILLAGER_ARM_CHANCE;
    /** 村民随手管门：白天把门打开、夜里关上（铁门不碰）。 */
    public static final ForgeConfigSpec.BooleanValue AI_VILLAGER_DOOR_ENABLED;
    /** 村民收成熟的庄稼并补种（小麦 / 胡萝卜 / 马铃薯 / 甜菜）。 */
    public static final ForgeConfigSpec.BooleanValue AI_VILLAGER_FARM_ENABLED;
    /** 上面两件杂活的作用半径（格）。 */
    public static final ForgeConfigSpec.IntValue AI_VILLAGER_CHORE_RADIUS;
    public static final ForgeConfigSpec.BooleanValue AI_GOLEM_ENABLED;
    public static final ForgeConfigSpec.IntValue AI_GOLEM_FOLLOW_RANGE;
    public static final ForgeConfigSpec.DoubleValue AI_GOLEM_KNOCKBACK;
    public static final ForgeConfigSpec.DoubleValue AI_GOLEM_GUARD_RADIUS;
    /** 铁傀儡的移动速度（原版 0.25）。 */
    public static final ForgeConfigSpec.DoubleValue AI_GOLEM_SPEED;
    /** 铁傀儡的攻击伤害（原版 15）。 */
    public static final ForgeConfigSpec.DoubleValue AI_GOLEM_DAMAGE;
    /**
     * 敌对生物之间不互相攻击（本模组生效档）。
     *
     * <p>任一侧是本模组注册的怪时，双方之间的伤害直接取消：伤害不发生 ⇒ 原版
     * {@code HurtByTargetGoal} 不会记仇 ⇒ 不会互咬。别的模组/原版怪之间照旧。</p>
     */
    public static final ForgeConfigSpec.BooleanValue NO_INFIGHTING;
    /**
     * 敌对生物之间不互相攻击（全局档，默认关）。
     *
     * <p>连原版怪之间也不许互殴。会改到原版行为（凋灵、掠夺者与僵尸之类原本会打起来的
     * 组合也会安静下来），所以默认不开。</p>
     */
    public static final ForgeConfigSpec.BooleanValue NO_INFIGHTING_GLOBAL;

    // ---- 僵尸掉落 ----
    /** 僵尸掉落整段的开关。 */
    public static final ForgeConfigSpec.BooleanValue ZOMBIE_LOOT_ENABLED;
    /** crafting-dead 的僵尸保留自身掉落物的概率（它原本必掉）。 */
    public static final ForgeConfigSpec.DoubleValue ZOMBIE_LOOT_CRAFTINGDEAD_CHANCE;
    /** 是否额外补一套原版掉落（食物 / 工具 / 武器 / 装备 / 稀有枪械）。 */
    public static final ForgeConfigSpec.BooleanValue ZOMBIE_LOOT_EXTRA_ENABLED;
    public static final ForgeConfigSpec.DoubleValue ZOMBIE_LOOT_FOOD_CHANCE;
    public static final ForgeConfigSpec.DoubleValue ZOMBIE_LOOT_TOOL_CHANCE;
    public static final ForgeConfigSpec.DoubleValue ZOMBIE_LOOT_WEAPON_CHANCE;
    public static final ForgeConfigSpec.DoubleValue ZOMBIE_LOOT_GEAR_CHANCE;
    public static final ForgeConfigSpec.DoubleValue ZOMBIE_LOOT_RARE_CHANCE;

    // ---- 外家模组兼容 ----

    /**
     * 铜装备配方去重（兼容 [硬核生存] hcsurvival）。
     *
     * <p>默认开：hcsurvival 用同一套原版图案 + 同一材料注册了同名的九件铜装备，与本模组的
     * canonical 图案逐格等价；两条一模一样的配方在 1.20.1 里只有一条可能被合成台命中。
     * 打开时把「同形、且产物是<b>同名</b>铜装备」的那几条从配方表里剔除，摆对图案必定出本模组的
     * 产物；产物不同的同形配方只提示不删（那是整合包层面的撞形，不该由我们删别人的配方）。</p>
     */
    public static final ForgeConfigSpec.BooleanValue COPPER_RECIPE_DEDUP;

    // ---- 相同物品一键采集 ----
    public static final ForgeConfigSpec.BooleanValue COLLECT_ENABLED;
    /** 采集半径（格）。 */
    public static final ForgeConfigSpec.DoubleValue COLLECT_RADIUS;
    /** 一次最多收多少个物品实体。 */
    public static final ForgeConfigSpec.IntValue COLLECT_MAX;
    /** 只收与手上相同的物品；手上为空时一律收全部。 */
    public static final ForgeConfigSpec.BooleanValue COLLECT_MATCH_HAND;

    // ---- 玩家一键挖掘（左键破坏即连带，1.1.81）。声明顺序 = 图形配置界面里的顺序。 ----

    /** 总开关。默认开：一键挖掘本来就该是「点一下就整条矿脉下来」。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_MINE_ENABLED;
    /** 连带范围：0 = 只矿石（默认） / 1 = 矿石 + 自然方块 / 2 = 任何能挖的方块。 */
    public static final ForgeConfigSpec.IntValue PLAYER_MINE_TARGETS;
    /** 搜索半径（格）。 */
    public static final ForgeConfigSpec.IntValue PLAYER_MINE_RADIUS;
    /** 一次连带最多几块（含玩家自己砸的那一格，最高 64）。 */
    public static final ForgeConfigSpec.IntValue PLAYER_MINE_MAX_BLOCKS;
    /** true = 只连带与目标连通的矿脉；false = 半径内所有同类方块。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_MINE_VEIN_ONLY;
    /** 手上工具不对口时不连带（只砸点的那一格，与原版一致）。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_MINE_REQUIRE_TOOL;
    /** 连带出来的每一格都扣 1 点耐久（创造模式不扣）。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_MINE_DURABILITY;
    /** 潜行时只砸点的那一格（经典 veinminer 手感：想单挖就蹲下）。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_MINE_SNEAK_DISABLES;
    /** 产物直接进背包（塞不下就掉在脚下）；false = 留在原地。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_MINE_TO_INVENTORY;
    /** 追加保护名单（与 cat_girl.mine_protected 合并生效）。 */
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> PLAYER_MINE_PROTECTED;

    /** 瞄准会连带的方块时，在客户端把它们描边画出来（纯本地观感，不影响判定）。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_MINE_HIGHLIGHT;

    /** 瞄准时在准星下方显示「这次会连挖几格」（纯本地观感，与描边各管各的）。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_MINE_COUNT;

    // ---- 斧子一键砍伐（斧头砍倒一格原木，同一棵树跟着下来，6.3.0）。声明顺序 = 图形配置界面里的顺序。 ----

    /** 总开关。默认开：拿着斧头砍树本来就该整棵下来。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_FELL_ENABLED;
    /** 砍完原木连带清掉与树冠相连的树叶（树苗 / 苹果照常掉）。树叶不扣耐久。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_FELL_LEAVES;
    /** 一次最多砍多少格（含玩家自己砍的那一根，原木与树叶合计，最高 256）。 */
    public static final ForgeConfigSpec.IntValue PLAYER_FELL_MAX_BLOCKS;
    /** 连带出来的每根原木都扣 1 点耐久（创造模式不扣，工具用坏就停手）。树叶不扣。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_FELL_DURABILITY;
    /** 潜行时只砍你点的那一格（想单砍一根就蹲下）。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_FELL_SNEAK_DISABLES;
    /** 产物直接进背包（原木 / 树苗 / 苹果…都算，塞不下掉在脚下）；false = 全部留在原地。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_FELL_TO_INVENTORY;

    /** 瞄准会砍倒的方块时，把它们描边画出来（纯本地观感，不影响判定）。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_FELL_HIGHLIGHT;

    /** 瞄准时在准星下方显示「这棵会砍下多少格」（纯本地观感，与描边各管各的）。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_FELL_COUNT;

    /** 兼容开关：恢复被外家模组用「屏障假配方」禁用的原版工具配方（compat 段）。 */
    public static final ForgeConfigSpec.BooleanValue RESTORE_VANILLA_RECIPES;

    // ---- 持枪怪的贴身行为 + 死亡标记 ----
    /**
     * 枪手与目标贴到这么近时，把移动通道交还出去，由原版近战接手。
     *
     * <p>枪手占着 MOVE 就不可能被近战抢走执行权（原版近战 Goal 也在争同一个标记），
     * 所以「贴脸了还站在原地开枪」只能靠让位来修。填 0 就是关掉这条、退回旧行为。</p>
     */
    public static final ForgeConfigSpec.DoubleValue GUN_MELEE_HANDOFF_RANGE;
    /** 枪手在射程内是否走「游走射击」。false = 站桩开枪（旧行为）。 */
    public static final ForgeConfigSpec.BooleanValue GUN_STRAFE_ENABLED;
    /** 射程内连续看不到目标这么多 tick 就也让位，让它绕过去而不是顶着墙站着。 */
    public static final ForgeConfigSpec.IntValue GUN_BLIND_HANDOFF_TICKS;
    /** 死亡标记总开关。 */
    public static final ForgeConfigSpec.BooleanValue DEATH_MARK_ENABLED;
    /** 每层标记的增伤比例（0.20 = 每层 +20%）。 */
    public static final ForgeConfigSpec.DoubleValue DEATH_MARK_DAMAGE_BONUS;
    /** 标记最多叠几层（层数 = amplifier + 1，填 1 就是不叠）。 */
    public static final ForgeConfigSpec.IntValue DEATH_MARK_MAX_STACKS;
    /** 标记持续时间（tick），每次命中都会刷新。 */
    public static final ForgeConfigSpec.IntValue DEATH_MARK_DURATION;

    // ---- 子弹与方块 ----
    /** 子弹穿过树叶（不掉伤害、不减速）。 */
    public static final ForgeConfigSpec.BooleanValue BULLETS_PASS_LEAVES;
    /** 子弹打碎玻璃（玻璃 / 玻璃板 / 染色 / 遮光，认声音类型不认方块 id）。 */
    public static final ForgeConfigSpec.BooleanValue BULLETS_BREAK_GLASS;
    /** 打碎玻璃之后子弹继续往前飞（false = 碎在玻璃上停下，跟打墙一样）。 */
    public static final ForgeConfigSpec.BooleanValue BULLETS_PASS_GLASS;

    // ---- 猫耳娘随从 ----
    /** 伐木 / 挖矿的搜索半径（格）。 */
    /** 订做一件成品的手续费（爱心币）。0 = 不收。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_CRAFT_FEE;

    /** 她有个内部熔炉：有矿石 + 燃料就把矿石烧成锭。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_SMELT;

    /** 她的盔甲在模型上画出来（关掉只影响画面，装备本身照样生效）。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_ARMOR_RENDER;

    /** 血月期间主动在她/玩家附近刷怪。 */
    public static final ForgeConfigSpec.BooleanValue BLOOD_MOON_SPAWN_ENABLED;

    /** 血月刷怪间隔（tick）。 */
    public static final ForgeConfigSpec.IntValue BLOOD_MOON_SPAWN_INTERVAL;

    /** 血月每次刷怪数量（每名玩家）。 */
    public static final ForgeConfigSpec.IntValue BLOOD_MOON_SPAWN_COUNT;

    /** 她会捡地上的东西塞进自己库存（捡到的东西就是她的货架）。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_PICKUP;

    /** 她按工种自己换主手：伐木拿斧、挖矿拿镐、战斗拿剑（没剑就弓弩），并把库存里更好的盔甲穿上。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_AUTO_EQUIP;

    /** 她自己动手把库存材料做成装备（工具 / 武器 / 盔甲 / 箭）。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_AUTO_CRAFT;

    /** 她的装备不吃耐久（主手、盔甲、库存里的可损物品一律修满）。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_NO_DURABILITY;

    /** 无视原版工具等级限制：她砸的方块一律有产物（用最高等级工具兜底取掉落）。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_ALWAYS_DROPS;

    /** 全功能工具：按方块「该用的工具类型」取掉落 —— 斧砍树、锹挖土、剪刀剪叶，一律有产物。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_UNIVERSAL_TOOL;

    /** 什么都能挖：挖矿目标从「只有矿石」放开到所有非保护方块（基岩等仍不碰）。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_MINE_ALL;

    /** 挖矿保护名单（方块 id）：名单内一律不砸，默认是基岩 / 屏障 / 命令方块 / 传送门框这类。 */
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> CAT_GIRL_MINE_PROTECTED;

    /** 挖矿时以她为中心的搜索半径（格）。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_MINE_RADIUS;

    /** 一条 {@code /apocalypse catgirl mine} 指令最多挖多少块（一键挖掘的上限）。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_MINE_MAX_BLOCKS;

    /** 自主挖矿：目标最多比她的脚层低几格（0 = 只在脚下那层及以上找）。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_MINE_DEPTH;

    /** 一键挖掘订单：目标最多比她的脚层低几格（订单是主人点名的活）。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_MINE_ORDER_DEPTH;

    /** 探矿：附近一时找不到矿石时，她主动走到附近没探过的位置转一圈。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_PROSPECT;

    /** 一趟探矿最多连走几个探点。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_PROSPECT_TRIES;

    /** 每个探点大概走多远（格）。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_PROSPECT_STEP;

    /** 干活去找工作方块：合成去合成台、熔炼去熔炉（走过去再动手）。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_STATION_USE;

    /** 找工作方块的半径（格）。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_STATION_RADIUS;

    /** 就近没有工作方块时，她自己做出来并放在脚边（只限合成台 / 熔炉，只放在可替换的位置）。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_STATION_SELF_CRAFT;

    /** 全无敌：任何来源都不掉血、也不会死（敌对生物、玩家、爆炸、虚空都免）。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_INVULNERABLE;
    public static final ForgeConfigSpec.IntValue CAT_GIRL_WORK_RADIUS;
    /** 她能自己走出去找目标的半径（格）：比 work_radius 大，够她绕过一栋房子。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_AUTONOMY_RADIUS;
    /** 开路：导航走不通时砸掉挡路的自然方块。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_CLEAR_WAY;
    /** 搭桥：前方是坑时用她自己背包里的实心方块铺落脚点。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_BRIDGE;
    /** 她的跟随速度（原版跟班 1.15；主人冲刺时会被甩掉）。 */
    public static final ForgeConfigSpec.DoubleValue CAT_GIRL_FOLLOW_SPEED;
    /** 自主模式：她自己按需求挑活干（玩家手动切过工种就关掉）。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_AUTO_JOB;
    /** 用容器：把多余成品放进主人给她绑定的储物点，缺矿时从那里取。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_CHEST;
    /** 把自己用不上的成品朝主人扔过去（没绑储物点时的交付方式）。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_GIVE_BACK;
    /** 护卫：主人挨打时贴过去站位。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_ESCORT;

    /** 本地 AI 助理：用本机的 LM Studio 给她一张嘴（默认 Qwen3.5-4B 蒸馏版）。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_AI_ENABLED;
    /** 允许她把模型的话落地（切工种 / 下单做东西）。关掉就只剩聊天。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_AI_ACTIONS;
    /** LM Studio 的 OpenAI 兼容地址（默认本机 1234 口的 /v1）。 */
    public static final ForgeConfigSpec.ConfigValue<String> CAT_GIRL_AI_ENDPOINT;
    /** 模型名，写 LM Studio 里那个 id（`GET /v1/models` 里的一字不差）。 */
    public static final ForgeConfigSpec.ConfigValue<String> CAT_GIRL_AI_MODEL;
    /** 谁来当她这颗脑子：{@code lmstudio}（本机，默认）/ {@code launcher}（启动器自带的模型服务）。 */
    public static final ForgeConfigSpec.ConfigValue<String> CAT_GIRL_AI_BACKEND;
    /** launcher 后端的 OpenAI 兼容地址；留空 = 没配好，问她时直接回提示而不是干等超时。 */
    public static final ForgeConfigSpec.ConfigValue<String> CAT_GIRL_AI_LAUNCHER_ENDPOINT;
    /** launcher 后端的模型名；留空 = 沿用 {@code model} 那一项。 */
    public static final ForgeConfigSpec.ConfigValue<String> CAT_GIRL_AI_LAUNCHER_MODEL;
    /** 一轮最多等多久（毫秒）；超时不会崩游戏，只当她没听懂。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_AI_TIMEOUT_MS;
    /** 上下文长度：KV 缓存越大越吃显存，4096 够她记住你说过的话和现状。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_AI_NUM_CTX;
    /** 结构化输出：让服务端用 json_schema 把回包钉成五键 JSON。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_AI_JSON_SCHEMA;
    /** 一轮最多让她写多少 token（含思考过程）。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_AI_MAX_TOKENS;
    /** 先替她写好答案开头的「{」，逼思考型模型直接落笔。 */
    public static final ForgeConfigSpec.BooleanValue CAT_GIRL_AI_PREFILL;
    /** 破坏一根原木的基础耗时（tick），拿着斧头打折。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_CHOP_TICKS;
    /** 破坏一块矿石的基础耗时（tick），拿着镐打折。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_MINE_TICKS;
    /** 拿对工具时的耗时折扣（0.5 = 减半）。 */
    public static final ForgeConfigSpec.DoubleValue CAT_GIRL_TOOL_SPEEDUP;
    /** 交易价值表：没有单独指定的物品一律按这个价收（模组物品也走这条）。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_TRADE_DEFAULT;
    /** 工具 / 武器（含带攻击力属性的模组装备）的收购价。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_TRADE_TOOL_VALUE;
    /** 覆盖价目表，形如 {@code "minecraft:diamond=8"}；命中即用该值，不再走默认与工具价。 */
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> CAT_GIRL_TRADE_VALUES;
    /** 附魔一次的爱心币价格：在她的界面里给装备附魔时扣这么多。 */
    public static final ForgeConfigSpec.IntValue CAT_GIRL_ENCHANT_COST;

    // ---- 银铃（同一套干活大脑，另一条载体）----

    /** 银铃干活总开关：关掉只剩跟队与自卫，所有劳作目标立刻停。 */
    public static final ForgeConfigSpec.BooleanValue SILVER_BELL_WORKER;

    /** 缔约之后跟着人走（太远远超过 24 格会传送回身边）。 */
    public static final ForgeConfigSpec.BooleanValue SILVER_BELL_FOLLOW;

    /** 她自己按背包与周围环境挑活干（缺木头去砍、缺矿去挖、有怪先打）。 */
    public static final ForgeConfigSpec.BooleanValue SILVER_BELL_AUTO_JOB;

    /** 她会捡地上的掉落物收进自己背包。 */
    public static final ForgeConfigSpec.BooleanValue SILVER_BELL_PICKUP;

    /** 按工种自动换主手 + 穿库存里更好的盔甲。 */
    public static final ForgeConfigSpec.BooleanValue SILVER_BELL_AUTO_EQUIP;

    /** 她的装备不吃耐久。 */
    public static final ForgeConfigSpec.BooleanValue SILVER_BELL_NO_DURABILITY;

    /** 缺材料时她自己动手合成。 */
    public static final ForgeConfigSpec.BooleanValue SILVER_BELL_AUTO_CRAFT;

    /** 有矿石 + 有燃料就烧一炉。 */
    public static final ForgeConfigSpec.BooleanValue SILVER_BELL_SMELT;

    /** 把自己用不上的成品朝缔约的人扔过去（关掉就只堆在她自己背包里）。 */
    public static final ForgeConfigSpec.BooleanValue SILVER_BELL_GIVE_BACK;

    /** Q 弹（压扁回弹 + 自转）总开关。纯客户端，服务端不读。 */
    public static final ForgeConfigSpec.BooleanValue SQUASH_ENABLED;
    /**
     * 果冻律动的幅度倍率（1.0 = 曲线原样；调到 0 就只剩受击时弹一下）。
     *
     * <p>键名从 {@code intensity} 改成 {@code sway}：那个名字在语义变之前是"压扁 25%"的**绝对值**，
     * 老配置文件里存着 {@code 0.25}，而 Forge 对**已存在的键会原样保留** —— 于是新语义下它悄悄变成了
     * "只有 1/4 幅度"，实机表现就是"压扁回弹不明显"。换个键名等于让它取回新默认值 1.0。</p>
     */
    public static final ForgeConfigSpec.DoubleValue SQUASH_SWAY;
    /** 绕圈移动的半径（格）。0 = 只在原地压扁自转，身体不挪窝。 */
    public static final ForgeConfigSpec.DoubleValue SQUASH_ORBIT;
    /** 压到底时高度缩掉多少（50 = 矮一半）。曲线与幅度照「朋友的酒」的果冻效果。 */
    public static final ForgeConfigSpec.DoubleValue SQUASH_COMPRESSION;
    /** 压到底时横向鼓出多少（50 = 宽一半）。 */
    public static final ForgeConfigSpec.DoubleValue SQUASH_WIDTH;
    /** 是否一边压扁一边绕竖直轴自转（那个模组叫「逆时针绕圈」）。 */
    public static final ForgeConfigSpec.BooleanValue SQUASH_ROTATE;
    /** 自转速度倍率（1.0 = 一个律动周期正好转一整圈）。 */
    public static final ForgeConfigSpec.DoubleValue SQUASH_SPIN_SPEED;
    /** 受击冲击的抖动角频率（弧度/秒）：越大越「弹」。 */
    public static final ForgeConfigSpec.DoubleValue SQUASH_FREQUENCY;
    /** 冲击的阻尼系数：越大衰减越快。 */
    public static final ForgeConfigSpec.DoubleValue SQUASH_DAMPING;

    /** 「朋友的酒」常驻背景音乐总开关。纯客户端，服务端不读。 */
    public static final ForgeConfigSpec.BooleanValue FRIENDS_WINE_MUSIC;
    /** 音乐音量乘子（0~1）。最终音量还要乘玩家自己的「音乐」滑块，两者是相乘关系。 */
    public static final ForgeConfigSpec.DoubleValue FRIENDS_WINE_VOLUME;
    /** 是否在原版背景音乐要开播时把它压下去（不压就会两首歌重叠）。 */
    public static final ForgeConfigSpec.BooleanValue FRIENDS_WINE_SUPPRESS_VANILLA;

    /** 主菜单曲（The Last Known Meridian）开关。只影响标题界面，进世界后切回「朋友的酒」。 */
    public static final ForgeConfigSpec.BooleanValue MAIN_MENU_MUSIC;
    /** 主菜单曲音量乘子（0~1），与玩家自己的「音乐」滑块相乘。 */
    public static final ForgeConfigSpec.DoubleValue MAIN_MENU_MUSIC_VOLUME;

    /** 情境音乐总开关：世界内按场景（探索/矿洞/血月/蓝月）自动切曲。关掉则回到「朋友的酒」全局播放。 */
    public static final ForgeConfigSpec.BooleanValue CONTEXT_MUSIC;
    /** 情境音乐音量乘子（0~1）。 */
    public static final ForgeConfigSpec.DoubleValue CONTEXT_MUSIC_VOLUME;
    /** 地表探索曲（曲目名，见配置注释；默认 The Quiet Latitude）。 */
    public static final ForgeConfigSpec.ConfigValue<String> CONTEXT_EXPLORATION_TRACK;
    /** 矿洞探索曲（默认 The Last Known Meridian）。 */
    public static final ForgeConfigSpec.ConfigValue<String> CONTEXT_CAVE_TRACK;
    /** 血月升起曲（默认 Crimson Countdown）。 */
    public static final ForgeConfigSpec.ConfigValue<String> CONTEXT_BLOOD_MOON_TRACK;
    /** 蓝月升起曲（默认 The Last Known Meridian）。 */
    public static final ForgeConfigSpec.ConfigValue<String> CONTEXT_BLUE_MOON_TRACK;

    // ===== 轨道打击遥控器 =====
    /** 全局开关。关掉 = 物品右键 use 立刻 noop，描边也不再画。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_ENABLED;
    /** 选区边长的一半（半径），单位格。1..96。各模式再按自己的倍率缩放。 */
    public static final ForgeConfigSpec.IntValue ORBITAL_STRIKE_RADIUS;
    /** 落地后对中心 100% 伤害，边缘按 1 - 0.7 * (d/radius) 衰减。单位：半颗心。 */
    public static final ForgeConfigSpec.DoubleValue ORBITAL_STRIKE_DAMAGE;
    /** 每次命中时的秒杀几率（百分比 0~100）。命中判定通过后直接处死，绕过血量/护甲。 */
    public static final ForgeConfigSpec.IntValue ORBITAL_STRIKE_KILL_CHANCE;
    /** 是否对生物造成伤害（中心 100% / 边缘 30% 衰减 + 径向击退）。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_DAMAGE_MOBS;
    /** 蜂群 SWARM：每枚巢荚孵化的僵尸数量（0 = 只留巢荚，不刷怪）。 */
    public static final ForgeConfigSpec.IntValue ORBITAL_STRIKE_SWARM_BROOD;
    /** 蜂群 SWARM：是否允许巢荚孵出僵尸（关掉后巢荚只是地形/氛围）。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_SWARM_SPAWN;
    /** 黑雨 BLACK RAIN：毒雨持续 tick 数（20 = 1s）。 */
    public static final ForgeConfigSpec.IntValue ORBITAL_STRIKE_BLACK_RAIN_TICKS;
    /** 是否摧毁选区内方块（不掉落物）。关闭后只打生物 + 视觉。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_DESTROY_BLOCKS;
    /** 破坏模式：{@code layers}（逐层下削，默认）/ {@code cube}（整块立方体）/ {@code column}（整列挖穿）。 */
    public static final ForgeConfigSpec.ConfigValue<String> ORBITAL_STRIKE_DESTROY_MODE;
    /** 逐层下削时，每削完一层停顿多少 tick（≥1，层与层之间看得见）。 */
    public static final ForgeConfigSpec.IntValue ORBITAL_STRIKE_LAYER_TICKS;
    /** 下落阶段时长（tick）。默认 24 = 1.2 s，范围 6~60。 */
    public static final ForgeConfigSpec.IntValue ORBITAL_STRIKE_FALL_TICKS;
    /** 玩家两次右键之间的冷却（秒）。 */
    public static final ForgeConfigSpec.IntValue ORBITAL_STRIKE_COOLDOWN;
    /** 锁定阶段时长（tick）。默认 140 = 7 s；各模式再按倍率缩放。 */
    public static final ForgeConfigSpec.IntValue ORBITAL_STRIKE_LOCK_TICKS;
    /** 摧毁方块时的「硬度上限」。超过这个硬度的方块跳过（避免卡顿 / 误打黑曜石）。 */
    public static final ForgeConfigSpec.DoubleValue ORBITAL_STRIKE_MAX_HARDNESS;
    /** 额外保护名单（资源位置字符串，例：{@code ["minecraft:spawner"]}）。名单内的方块不会被摧毁。 */
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> ORBITAL_STRIKE_PROTECTED;
    /** 演出机位：锁定末段把镜头拉远看完整一击（关掉就全程跟在玩家眼里）。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_CINEMATIC;
    /** 4.0.1：太空段是否退回 3.11.0 的静态 2.5D 电影板（false = 程序化 3D 动态舞台）。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_STATIC_CARRIERS;
    /** 4.0.2：屏幕级演出强度（速度线/冲击帧/色差/光晕/调色），0~100，0 = 全关。 */
    public static final ForgeConfigSpec.IntValue ORBITAL_STRIKE_SCREEN_FX;
    /** v6.14：打击演出后处理（多 pass FBO：bloom 金字塔 / 冲击帧 / 变焦模糊 / 白闪 / 调色）。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_POST_FX;
    /** v6.14：打击配音（命中前抽气、命中当拍留白、爆炸按声速 17 格/tick 延迟到达）。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_AUDIO;
    /** v5.1：是否启用实体光柱 shader（移植参考包 star_beam 的四段体积渐变）。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_BEAM_ENABLED;
    /** v6.0：是否用全屏 raymarch 的太空全景（替代旧的公告板式三维舞台）。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_SPACE_PASS;
    /** v6.0：是否启用 bloom 金字塔（5 级降 + 4 级升）。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_BLOOM;
    /** 打击是否能把基岩一起抹掉（整列模式会一直挖到世界底层，注意可能出现虚空）。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_BREAK_BEDROCK;
    /** 新造/未选择的遥控器默认用哪种打击模式（cannon / lance / gravity / storm）。 */
    public static final ForgeConfigSpec.ConfigValue<String> ORBITAL_STRIKE_DEFAULT_MODE;
    /** 是否允许手持遥控器潜行右键切换打击模式。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_ALLOW_MODE_SWITCH;
    /** v4.0 P3：过场是否广播给打击点附近的玩家。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_BROADCAST_FILMS;
    /** v4.0 P3：广播半径（格）—— 只有这个距离内的玩家会收到过场。 */
    public static final ForgeConfigSpec.IntValue ORBITAL_STRIKE_BROADCAST_RADIUS;
    /** v4.0 P3：同时存在的打击上限。 */
    public static final ForgeConfigSpec.IntValue ORBITAL_STRIKE_MAX_CONCURRENT;
    /** v4.0 P3：每 tick 全局方块改动预算。 */
    public static final ForgeConfigSpec.IntValue ORBITAL_STRIKE_BLOCK_BUDGET;
    /** v5.2：地形改写是否用工作线程算形（关掉 = 主线程同步算，慢但行为一致）。 */
    public static final ForgeConfigSpec.BooleanValue ORBITAL_STRIKE_PARALLEL_CARVE;

    // ===== 天陨指挥终端（v4.0 P1/P2） =====
    /** 是否必须站在已授权的天陨终端附近才能呼叫打击（关掉 = 遥控器回到 3.x 的自由模式）。 */
    public static final ForgeConfigSpec.BooleanValue TERMINAL_REQUIRED;
    /** 遥控器判定「在终端附近」的最大距离（格）。 */
    public static final ForgeConfigSpec.IntValue TERMINAL_RANGE;
    /** 一次打击之后终端重新充能需要的秒数（0 = 无充能，仅按协议冷却）。 */
    public static final ForgeConfigSpec.IntValue TERMINAL_CHARGE_SECONDS;
    /** 是否只有终端主人（及 OP）能改参数 / 呼叫打击。 */
    public static final ForgeConfigSpec.BooleanValue TERMINAL_OWNER_ONLY;
    /** 终端半径滑条的上限（格）。默认 48，落在引擎 96 的上限之内。 */
    public static final ForgeConfigSpec.IntValue TERMINAL_RADIUS_MAX;
    /** v4.0 P3：拆掉终端时是否中止尚未结算的打击并退还充能。 */
    public static final ForgeConfigSpec.BooleanValue TERMINAL_CANCEL_ON_BREAK;
    /** 快速充能：是否允许用手持物品给终端加速冷却。 */
    public static final ForgeConfigSpec.BooleanValue TERMINAL_QUICK_CHARGE_ENABLED;
    /** 快速充能：每次缩短多少秒冷却。 */
    public static final ForgeConfigSpec.IntValue TERMINAL_QUICK_CHARGE_SECONDS;
    /** 快速充能：用哪个物品（默认红石块）。 */
    public static final ForgeConfigSpec.ConfigValue<String> TERMINAL_QUICK_CHARGE_ITEM;

    // ---- 实时光照系统（v6.7.0）----
    public static final ForgeConfigSpec.BooleanValue ENABLE_REALISTIC_LIGHTING;
    public static final ForgeConfigSpec.BooleanValue ENABLE_LIGHT_POLLUTION;
    public static final ForgeConfigSpec.BooleanValue ENHANCE_LIGHT_CONTRAST;

    // ---- 增强爆炸效果（v6.7.0）----
    public static final ForgeConfigSpec.BooleanValue ENABLE_ENHANCED_EXPLOSIONS;
    public static final ForgeConfigSpec.BooleanValue ENABLE_ENHANCED_PARTICLES;

    // ---- 纹理增强系统（v6.7.0）----
    public static final ForgeConfigSpec.BooleanValue ENABLE_TEXTURE_FILTERING;
    public static final ForgeConfigSpec.BooleanValue ENABLE_ANISOTROPIC_FILTERING;

    // ---- 神话品质工具拆「不可破坏」方块（v6.15.0）----
    public static final ForgeConfigSpec.BooleanValue MYTHIC_TOOL_ENABLED;
    /** {@code shatter}（右键一击）/ {@code mine}（按住左键钻）/ {@code both}。 */
    public static final ForgeConfigSpec.ConfigValue<String> MYTHIC_TOOL_MODE;
    public static final ForgeConfigSpec.ConfigValue<String> MYTHIC_QUALITY_KEY;
    public static final ForgeConfigSpec.ConfigValue<String> MYTHIC_QUALITY_VALUE;
    public static final ForgeConfigSpec.BooleanValue MYTHIC_ACCEPT_MODEL_DATA;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> MYTHIC_EXTRA_TOOLS;
    public static final ForgeConfigSpec.BooleanValue MYTHIC_BY_HARDNESS;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> MYTHIC_BLOCKS;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> MYTHIC_DENY;
    public static final ForgeConfigSpec.BooleanValue MYTHIC_BLOCK_ENTITIES;
    public static final ForgeConfigSpec.BooleanValue MYTHIC_DROP_SELF;
    public static final ForgeConfigSpec.IntValue MYTHIC_MINE_TICKS;
    public static final ForgeConfigSpec.IntValue MYTHIC_COOLDOWN;
    public static final ForgeConfigSpec.IntValue MYTHIC_RATE_LIMIT;
    public static final ForgeConfigSpec.DoubleValue MYTHIC_REACH;
    public static final ForgeConfigSpec.IntValue MYTHIC_EFFECTS;
    public static final ForgeConfigSpec.BooleanValue MYTHIC_SOUND;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.comment("Chances rolled once per night when dusk starts. 0.10 = 10%.",
                        "Whatever is left over after all six rolls is an ordinary night.")
                .push("lunar_events");
        LUNAR_SCHEDULE_ENABLED = b.comment("月亮事件按 Crafting Dead 的 28 天日历触发：",
                        "第 6/7 天蓝月、第 13 天血月、第 20/21 天黄月、第 27 天超级血月。",
                        "关掉则退回「每晚独立掷骰」的随机模式（用下面那组概率）。")
                .define("lunar_schedule", true);
        BLOOD_MOON_CHANCE = b.comment("Red moon, sky washed dark red, beds unusable.")
                .defineInRange("blood_moon_chance", 0.10D, 0.0D, 1.0D);
        SUPER_BLOOD_MOON_CHANCE = b.comment("Bigger, deeper red blood moon; harsher night.")
                .defineInRange("super_blood_moon_chance", 0.035D, 0.0D, 1.0D);
        YELLOW_MOON_CHANCE = b.comment("Bright yellow moon; crops grow all night long.")
                .defineInRange("yellow_moon_chance", 0.09D, 0.0D, 1.0D);
        SUPER_YELLOW_MOON_CHANCE = b.comment("Bigger yellow moon; crops grow much faster.")
                .defineInRange("super_yellow_moon_chance", 0.025D, 0.0D, 1.0D);
        BLUE_MOON_CHANCE = b.comment("Pale blue moon; grants Luck until dawn.")
                .defineInRange("blue_moon_chance", 0.08D, 0.0D, 1.0D);
        SUPER_BLUE_MOON_CHANCE = b.comment("Bigger pale blue moon; stronger Luck until dawn.")
                .defineInRange("super_blue_moon_chance", 0.02D, 0.0D, 1.0D);
        BLOOD_MOON_BLOCKS_SLEEP = b.comment("Players cannot sleep while a blood moon is up.")
                .define("blood_moon_blocks_sleep", true);
        BLOOD_MOON_BLOCKS_OTHER_MOBS = b.comment("血月期间禁止苦力怕 / 蜘蛛 / 洞穴蜘蛛 / 女巫生成。",
                        "与 Crafting Dead 同一条规则：血月之夜只留僵尸潮。")
                .define("blood_moon_blocks_other_mobs", true);
        b.pop();

        b.comment("Zombies level up over the in-game days and can evolve on the fly.")
                .push("evolution");
        DAYS_PER_EVOLUTION_LEVEL = b.comment("In-game days per global evolution level.")
                .defineInRange("days_per_evolution_level", 3, 1, 1000);
        MAX_EVOLUTION_LEVEL = b.comment("Global evolution level cap (0 = only plain zombies).")
                .defineInRange("max_evolution_level", 5, 0, 10);
        EVOLUTION_CHECK_INTERVAL = b.comment("A zombie rolls for evolution every N ticks.")
                .defineInRange("evolution_check_interval", 200, 20, 24000);
        EVOLUTION_CHANCE = b.comment("Chance per roll that the zombie evolves one tier.")
                .defineInRange("evolution_chance", 0.06D, 0.0D, 1.0D);
        BLOOD_MOON_EVOLUTION_MULTIPLIER = b.comment("Evolution chance multiplier during blood moons.")
                .defineInRange("blood_moon_evolution_multiplier", 3.0D, 1.0D, 100.0D);
        SPAWN_WITH_TIER_CHANCE = b.comment("Chance a newly spawned zombie already matches the global tier.")
                .defineInRange("spawn_with_tier_chance", 0.55D, 0.0D, 1.0D);
        b.pop();

        b.comment("Five-wave siege events that break out at night.",
                        "The last wave is led by the Horde Overlord (a three-phase, 2500 HP boss)")
                .push("hordes");
        HORDES_ENABLED = b.define("hordes_enabled", true);
        HORDE_ON_EVERY_BLOOD_MOON = b.comment("Guarantee a horde whenever a blood moon rises.")
                .define("horde_on_every_blood_moon", true);
        HORDE_ON_OTHER_MOON_CHANCE = b.comment("Chance of a horde on yellow / blue moon nights.")
                .defineInRange("horde_on_other_moon_chance", 0.35D, 0.0D, 1.0D);
        HORDE_WAVES = b.comment("How many waves a single horde consists of.")
                .defineInRange("horde_waves", 5, 1, 12);
        WAVE_MIN_DELAY_TICKS = b.comment("Shortest gap between waves, in ticks (20 = 1s).")
                .defineInRange("wave_min_delay_ticks", 600, 20, 72000);
        WAVE_MAX_DELAY_TICKS = b.comment("Longest gap between waves, in ticks.")
                .defineInRange("wave_max_delay_ticks", 1800, 20, 72000);
        HORDE_MIN_RADIUS = b.comment("Closest a horde mob may spawn to a player, in blocks.")
                .defineInRange("horde_min_radius", 24, 8, 128);
        HORDE_MAX_RADIUS = b.comment("Furthest a horde mob may spawn from a player, in blocks.")
                .defineInRange("horde_max_radius", 48, 16, 256);
        HORDE_SCALE_PER_LEVEL = b.comment("Extra horde population per global evolution level.")
                .defineInRange("horde_scale_per_level", 0.15D, 0.0D, 10.0D);
        HORDE_BASE_MIN = b.comment("Smallest head count the first wave rolls (before the per-wave growth",
                        "and the evolution multiplier).")
                .defineInRange("horde_base_min", 10, 1, 90);
        HORDE_BASE_MAX = b.comment("Largest head count the first wave rolls.")
                .defineInRange("horde_base_max", 16, 1, 200);
        HORDE_WAVE_GROWTH = b.comment("Each wave's population relative to the previous one.",
                        "1.15 = every wave is 15% bigger than the one before it.",
                        "It compounds: with 5 waves, wave 5 is 1.15^4 = 1.75x wave 1; with 12 waves,",
                        "wave 12 is 1.15^11 = 4.65x. Applied before the evolution multiplier, and the",
                        "usual +/-15% jitter is rolled on top.")
                .defineInRange("horde_wave_growth", 1.15D, 1.0D, 3.0D);
        HORDE_BOSS_BAR = b.comment("Show a boss bar tracking the current wave and remaining mobs.")
                .define("horde_boss_bar", true);
        HORDE_BOSS_ON_FINAL_WAVE = b.comment("Let the Horde Overlord lead the last wave.",
                        "It counts towards that wave's head count, so the siege only ends once it is dead.",
                        "Turn off to keep the sieges boss-free (the spawn egg and the command still work).")
                .define("horde_boss_on_final_wave", true);
        b.pop();

        b.comment("Apocalypse escalation: the longer the world survives, the harder everything gets.",
                        "Every `escalation_days` survived raises the escalation step by one (capped at",
                        "`escalation_max_steps`). Each step makes blood moons longer and fiercer, and every",
                        "enemy zombie - not only the blood moon's - stronger, higher on the evolution",
                        "ladder and smarter. Step 0 is the old behaviour, untouched.",
                        "Charmed zombies (the bride's minions, which fight for the player) and the",
                        "hand-tuned elites are left out on purpose.")
                .push("escalation");
        ESCALATION_DAYS = b.comment("In-game days survived per escalation step. 0 disables the whole ramp.")
                .defineInRange("escalation_days", 14, 0, 1000);
        ESCALATION_MAX_STEPS = b.comment("Highest escalation step the ramp can reach.")
                .defineInRange("escalation_max_steps", 7, 0, 100);
        ESCALATION_BLOOD_MOON_EXTRA_WAVES = b.comment("Horde waves a blood moon gains per step (12 waves at most).")
                .defineInRange("blood_moon_extra_waves_per_step", 1, 0, 11);
        ESCALATION_BLOOD_MOON_HEALTH = b.comment("Max health the blood moon's own spawns gain per step (0.05 = +5%).")
                .defineInRange("blood_moon_health_per_step", 0.05D, 0.0D, 10.0D);
        ESCALATION_BLOOD_MOON_DAMAGE = b.comment("Attack damage the blood moon's own spawns gain per step (0.04 = +4%).")
                .defineInRange("blood_moon_damage_per_step", 0.04D, 0.0D, 10.0D);
        ESCALATION_BLOOD_MOON_SPEED = b.comment("Movement speed the blood moon's own spawns gain per step (0.01 = +1%).")
                .defineInRange("blood_moon_speed_per_step", 0.01D, 0.0D, 2.0D);
        ESCALATION_ZOMBIE_HEALTH = b.comment("Max health every enemy zombie gains per step, blood moon or not (0.04 = +4%).")
                .defineInRange("zombie_health_per_step", 0.04D, 0.0D, 10.0D);
        ESCALATION_ZOMBIE_DAMAGE = b.comment("Attack damage every enemy zombie gains per step (0.03 = +3%).")
                .defineInRange("zombie_damage_per_step", 0.03D, 0.0D, 10.0D);
        ESCALATION_ZOMBIE_SPEED = b.comment("Movement speed every enemy zombie gains per step (0.005 = +0.5%).")
                .defineInRange("zombie_speed_per_step", 0.005D, 0.0D, 2.0D);
        ESCALATION_ZOMBIE_TIER_EVERY_STEPS = b.comment("Every N steps the evolution cap rises one tier above",
                        "`evolution.max_evolution_level`, unlocking emperor (tier 6) and then progenitor",
                        "(tier 7). 0 keeps the cap where it is.")
                .defineInRange("zombie_tier_every_steps", 3, 0, 100);
        ESCALATION_AI_DOOR_BREAK = b.comment("Door-breaking chance a zombie gains per step on top of the",
                        "ai_enhance roll (0.12 = +12 points; 0 ai_enhance chance stays 0).")
                .defineInRange("ai_door_break_per_step", 0.12D, 0.0D, 1.0D);
        ESCALATION_AI_FOLLOW_RANGE = b.comment("Follow range a zombie gains per step, in blocks.")
                .defineInRange("ai_follow_range_per_step", 3.0D, 0.0D, 80.0D);
        ESCALATION_AI_AGGRO_RADIUS = b.comment("How much farther a zombie shares an ally's target per step, in blocks.")
                .defineInRange("ai_aggro_radius_per_step", 2.0D, 0.0D, 48.0D);
        ESCALATION_AI_SURE_HIT = b.comment("Sure-hit chance a zombie gains per step on top of ai_enhance",
                        "(0.05 = +5 points; 0 ai_enhance chance stays 0).")
                .defineInRange("ai_sure_hit_per_step", 0.05D, 0.0D, 1.0D);
        b.pop();

        b.comment("Hand-tuned special hostiles. They stay outside the evolution ladder.")
                .push("specials");
        ELITE_NATURAL_SPAWN = b.comment("Allow the special hostiles to spawn naturally in the overworld.")
                .define("elite_natural_spawn", true);
        ELITE_SPAWN_WEIGHT = b.comment("Spawn weight of each special hostile inside the monster category.",
                        "Vanilla zombie / skeleton / creeper / spider are 100 each, so 3 is roughly",
                        "one elite per 170 natural monster spawns. 0 removes them from the spawn pool entirely.",
                        "Takes effect on world load; reload the world after changing it.")
                .defineInRange("elite_spawn_weight", 3, 0, 100);
        SOLDIER_SPAWN_WEIGHT = b.comment("Spawn weight of the soldier inside the monster category.",
                        "It has its own knob instead of sharing elite_spawn_weight: it is the one variant",
                        "meant to turn up on a normal walk, so it is tuned lower than the rest.",
                        "0 keeps it out of natural spawns; siege waves and the spawn egg still work.")
                .defineInRange("soldier_spawn_weight", 2, 0, 100);
        ELITE_GUN_CHANCE = b.comment("Chance for an elite (screamer / crusher) to spawn carrying a gun.",
                        "An armed mob keeps its distance and fires visible bullets instead of closing to melee;",
                        "the gun never drops, so this is not a source of free weapons for the player.",
                        "0 turns armed spawns off entirely. Takes effect on world load.")
                .defineInRange("elite_gun_chance", 0.35D, 0.0D, 1.0D);
        ZOMBIE_GUN_CHANCE = b.comment("Chance for an ordinary zombie to spawn carrying a gun.",
                        "Kept far below the elite figure on purpose: a gun behind every second zombie",
                        "trades away the whole 'many but dumb' baseline the horde is built on.")
                .defineInRange("zombie_gun_chance", 0.05D, 0.0D, 1.0D);
        PLAYER_MAX_HEALTH = b.comment("Maximum health for players.",
                        "Applied as an ADDITION modifier on top of the vanilla base of 20, so it coexists",
                        "with other mods that touch the base value; 20 disables the change.",
                        "Health is scaled proportionally the first time the new value takes effect.",
                        "Takes effect on world load.")
                .defineInRange("player_max_health", 100, 20, 1024);
        SOLDIER_MAX_NEARBY = b.comment("Cap on how many soldiers may stand within 48 blocks of a spawn attempt.",
                        "Keeps a lucky streak of spawn rolls from stacking a firing squad in one chunk.")
                .defineInRange("soldier_max_nearby", 2, 1, 16);
        ELITE_HORDE_FROM_WAVE = b.comment("First wave index that sends elites along with a siege (0 = the first wave).")
                .defineInRange("elite_horde_from_wave", 2, 0, 12);
        ELITE_HORDE_MAX_PER_WAVE = b.comment("Cap on elites per wave; later waves bring more until this caps out.")
                .defineInRange("elite_horde_max_per_wave", 3, 0, 12);
        ELITE_AURA_ENABLED = b.comment("Passive aura of the two female elites (pale lily / midnight braid).",
                        "Every 2 seconds the zombies inside the radius get a buff (speed + resistance, or",
                        "strength + absorption) and the players inside it get a debuff (slowness + mining",
                        "fatigue, or weakness + hunger). It runs whether or not she is casting.",
                        "Turning it off leaves the three skills alone; it only removes the standing aura.")
                .define("elite_aura_enabled", true);
        ELITE_AURA_RADIUS = b.comment("How many blocks around each of them that aura reaches.",
                        "Deliberately shorter than their follow range: the aura is the reason to kill her",
                        "first, not a way for her to power up the whole horde from the far side of the map.")
                .defineInRange("elite_aura_radius", 12, 2, 32);
        b.pop();

        b.comment("Siege zombies: they demolish walls, pillar up to raised targets and bridge gaps.",
                        "The abilities unlock by evolution tier, so a fresh one only chases and bites.")
                .push("siege");
        SIEGE_NATURAL_SPAWN = b.comment("Allow siege zombies to spawn naturally in the overworld.")
                .define("natural_spawn", true);
        SIEGE_SPAWN_WEIGHT = b.comment("Spawn weight inside the monster category (vanilla zombie = 100).",
                        "0 keeps them out of natural spawns; blood moon waves and the spawn egg still work.")
                .defineInRange("spawn_weight", 6, 0, 100);
        SIEGE_BLOOD_MOON_SHARE = b.comment("Share of the blood moon's active spawns that become siege zombies.")
                .defineInRange("blood_moon_share", 0.45D, 0.0D, 1.0D);
        SIEGE_HORDE_SHARE = b.comment("Share of a horde wave that becomes siege zombies.",
                        "Grows with the global evolution level, this is the base value at level 0.")
                .defineInRange("horde_share", 0.25D, 0.0D, 1.0D);
        SIEGE_BREAK_FROM_TIER = b.comment("Evolution tier that unlocks wall breaking (0 = from birth).",
                        "Tier 2 is the 'breaker' look, tier 4 the 'engineer' look.")
                .defineInRange("break_from_tier", 2, 0, 5);
        SIEGE_SENSE_RANGE = b.comment("How far a siege zombie senses prey through walls (blocks).",
                        "It deliberately ignores line of sight and pathing: breaking in and pillaring up",
                        "only ever happen against targets a normal zombie would give up on.")
                .defineInRange("sense_range", 24, 8, 64);
        SIEGE_BREAK_TICKS = b.comment("Ticks to smash one block (20 = 1 second). The zombie is stationary meanwhile.")
                .defineInRange("break_ticks", 36, 5, 600);
        SIEGE_BREAK_COOLDOWN = b.comment("Ticks between two blocks smashed by the same zombie.")
                .defineInRange("break_cooldown", 40, 0, 1200);
        SIEGE_BREAK_RADIUS = b.comment("How far a siege zombie looks for a breakable block (blocks).")
                .defineInRange("break_radius", 4, 2, 8);
        SIEGE_BUILD_FROM_TIER = b.comment("Evolution tier that unlocks pillaring up and bridging gaps.")
                .defineInRange("build_from_tier", 3, 0, 5);
        SIEGE_BUILD_COOLDOWN = b.comment("Ticks between two placed blocks.")
                .defineInRange("build_cooldown", 12, 4, 200);
        SIEGE_BRIDGE_ENABLED = b.comment("Let them bridge horizontal gaps as well as pillar straight up.",
                        "Turn off to keep them climbing only.")
                .define("bridge_enabled", true);
        SIEGE_BUILD_BLOCK = b.comment("Block id they place. Defaults to the mod's own corpse soil:",
                        "hardness 0.5, so a player can punch their ramp down in a second.")
                .define("build_block", "apocalypse_zombies:corpse_soil");
        b.pop();

        b.comment("Bomber zombies: bloated suicide units that only turn up once the apocalypse is well underway.")
                .push("bomber");
        BOMBER_FROM_EVOLUTION_LEVEL = b.comment("Global evolution level needed before bombers appear at all.")
                .defineInRange("from_evolution_level", 2, 0, 10);
        BOMBER_BLOOD_MOON_CHANCE = b.comment("Chance per blood moon spawn that the unit is a bomber instead.")
                .defineInRange("blood_moon_chance", 0.18D, 0.0D, 1.0D);
        BOMBER_HORDE_CHANCE = b.comment("Chance per horde wave mob that it is a bomber instead.")
                .defineInRange("horde_chance", 0.08D, 0.0D, 1.0D);
        BOMBER_TRIGGER_RANGE = b.comment("Distance at which a bomber lights its fuse (blocks).")
                .defineInRange("trigger_range", 3.2D, 1.0D, 8.0D);
        BOMBER_EXPLOSION_RADIUS = b.comment("Explosion radius in blocks (vanilla TNT is 4).",
                        "Its own body is destroyed but the blast does not chain other bombers.")
                .defineInRange("explosion_radius", 3.2D, 0.5D, 8.0D);
        BOMBER_BREAKS_BLOCKS = b.comment("Whether the blast destroys blocks. Off = damage only.")
                .define("breaks_blocks", true);
        b.pop();

        b.comment("AI enhancements. Every value here is read by event/MobAiEnhanced.java.",
                        "Set hostile_enabled / skeleton_enabled / villager_enabled / golem_enabled to false",
                        "to turn each branch off without touching the others.")
                .push("ai_enhance");
        AI_HOSTILE_ENABLED = b.comment("Auto-targeting, shared aggro and flanking for every ground-based Monster.",
                        "Applies to vanilla and modded hostiles alike; flying mobs are skipped by design.")
                .define("hostile_enabled", true);
        AI_FOLLOW_RANGE = b.comment("Follow range hostiles are raised to (vanilla zombie / skeleton = 35).",
                        "This is what lets them keep coming when the player breaks line of sight.")
                .defineInRange("follow_range", 48, 16, 128);
        AI_AGGRO_RADIUS = b.comment("How far a hostile shares an ally's target (metres). Aggro propagation.")
                .defineInRange("aggro_radius", 16.0D, 1.0D, 64.0D);
        AI_AGGRO_INTERVAL = b.comment("Ticks between aggro scans. The scan is the expensive part; keep it above 10.")
                .defineInRange("aggro_interval", 20, 5, 200);
        AI_SURROUND_ENABLED = b.comment("Hostiles fan out around the target instead of queueing up in a line.")
                .define("surround_enabled", true);
        AI_SURROUND_RANGE = b.comment("Distance at which the fan-out starts; melee takes over inside it.")
                .defineInRange("surround_range", 6.0D, 2.0D, 24.0D);
        AI_DOOR_BREAK_CHANCE = b.comment("Chance a newly spawned zombie can break wooden doors (vanilla is ~0.025).")
                .defineInRange("door_break_chance", 0.15D, 0.0D, 1.0D);
        AI_DOOR_BREAK_BLOOD_MOON = b.comment("Same roll on a blood moon night.")
                .defineInRange("door_break_blood_moon", 0.30D, 0.0D, 1.0D);
        AI_EXCLUDED_MOBS = b.comment("Entity ids that must never receive the hostile enhancements.",
                        "Flying mobs and no-AI mobs are skipped automatically; this is for special cases.",
                        "Example: [\"minecraft:wither\", \"othermod:boss\"]")
                .defineList("excluded_mobs", List.of("minecraft:wither"),
                        value -> value instanceof String);
        AI_SKELETON_ENABLED = b.comment("Skeleton skirmishing (back off when rushed) and the giant tracking arrow.")
                .define("skeleton_enabled", true);
        AI_SKELETON_GIANT_CHANCE = b.comment("Per attack roll: chance an ordinary skeleton fires the giant arrow.")
                .defineInRange("skeleton_giant_chance", 0.08D, 0.0D, 1.0D);
        AI_SKELETON_GIANT_COOLDOWN = b.comment("Ticks between giant-arrow attempts for ordinary skeletons.")
                .defineInRange("skeleton_giant_cooldown", 200, 20, 6000);
        AI_SKELETON_GIANT_DAMAGE = b.comment("Giant arrow base damage (a normal arrow is about 2).")
                .defineInRange("skeleton_giant_damage", 10.0D, 1.0D, 100.0D);
        AI_MARKSMAN_GIANT_CHANCE = b.comment("Same roll for the elite marksman skeleton; it is meant to be the threat.")
                .defineInRange("marksman_giant_chance", 0.20D, 0.0D, 1.0D);
        AI_MARKSMAN_GIANT_DAMAGE = b.comment("Giant arrow base damage for the elite marksman.")
                .defineInRange("marksman_giant_damage", 14.0D, 1.0D, 100.0D);
        AI_GIANT_ARROW_SPEED = b.comment("Giant arrow launch speed (blocks / tick).")
                .defineInRange("giant_arrow_speed", 3.0D, 0.5D, 10.0D);
        AI_GIANT_ARROW_TURN = b.comment("Homing rate in degrees per tick.",
                        "6 deg/tick tracks a straight runner but can be shaken by hard strafing or cover;",
                        "15 is near-unavoidable and 3 only catches people who run in a straight line.")
                .defineInRange("giant_arrow_turn", 6.0D, 0.0D, 30.0D);
        AI_GIANT_ARROW_SCALE = b.comment("Render size multiplier (client side only, 1 = vanilla arrow size).")
                .defineInRange("giant_arrow_scale", 2.5D, 1.0D, 6.0D);
        AI_GIANT_ARROW_LIFE = b.comment("Ticks before an arrow that never hit gives up and vanishes.")
                .defineInRange("giant_arrow_life", 120, 20, 1200);
        AI_GIANT_ARROW_WINDUP = b.comment("Ticks the skeleton stands still and draws before loosing it.",
                        "This is the telegraph: 0 makes the hit feel like it came out of nowhere.")
                .defineInRange("giant_arrow_windup", 20, 0, 100);
        AI_MARKSMAN_LOCK_RATIO = b.comment("Bone lock damage = target max health x this ratio.",
                        "0.25 = a quarter of the bar whoever it lands on; armour, resistance potions",
                        "and i-frames are bypassed by the damage type, so this number is the hit.",
                        "伤害 = 目标最大血量 × 该比例。")
                .defineInRange("marksman_lock_ratio", 0.25D, 0.0D, 1.0D);
        AI_MARKSMAN_LOCK_COOLDOWN = b.comment("Ticks the elite marksman waits between bone lock casts.",
                        "The shot is unavoidable, so the cooldown IS the counter-play window.",
                        "技能冷却（tick）：必中所以冷却就是玩家的操作窗口。")
                .defineInRange("marksman_lock_cooldown", 160, 20, 6000);
        AI_MARKSMAN_LOCK_TURN = b.comment("Bone lock homing rate in degrees per tick.",
                        "60 deg/tick is 3600 deg/s: strafing, pillar hugging and doorways do not shake it,",
                        "which is the point of a guaranteed hit. Lower it only to soften the fantasy.",
                        "转向速率（度 / tick）：默认 60 ≈ 每秒转 10 圈，甩不掉。")
                .defineInRange("marksman_lock_turn", 60.0D, 5.0D, 180.0D);
        AI_MARKSMAN_LOCK_SPEED = b.comment("Bone lock flight speed (blocks / tick).")
                .defineInRange("marksman_lock_speed", 1.6D, 0.5D, 4.0D);
        AI_MARKSMAN_LOCK_LIFE = b.comment("Ticks a bone lock arrow lives before it gives up.",
                        "Keep it long enough to cross the arena but short enough that a missing arrow",
                        "does not keep circling behind the player.")
                .defineInRange("marksman_lock_life", 100, 20, 400);
        AI_VILLAGER_ENABLED = b.comment("Villagers panic when hostiles close in, and call the nearest golem.")
                .define("villager_enabled", true);
        AI_VILLAGER_INTERVAL = b.comment("Ticks between villager threat scans.")
                .defineInRange("villager_interval", 20, 5, 200);
        AI_VILLAGER_ALERT_RADIUS = b.comment("A hostile inside this radius sends the villager into panic.")
                .defineInRange("villager_alert_radius", 16.0D, 4.0D, 48.0D);
        AI_VILLAGER_CALL_RADIUS = b.comment("How far a villager calls for an iron golem (needs line of sight).")
                .defineInRange("villager_call_radius", 16.0D, 4.0D, 64.0D);
        AI_VILLAGER_ARM_CHANCE = b.comment("Chance a villager spawns armed with an iron sword.",
                        "An armed villager stops fleeing and fights back instead: it gets a melee goal",
                        "and a monster target goal, and the panic branch is skipped for it.",
                        "0 disables the whole feature (and unarmed villagers behave as before).")
                .defineInRange("villager_arm_chance", 0.15D, 0.0D, 1.0D);
        AI_VILLAGER_DOOR_ENABLED = b.comment("Villagers mind the doors around them: open by day, shut by night.",
                        "Iron doors are left alone (those are the player's lock), and a door with a living",
                        "thing within 1.5 blocks is not touched, so nobody gets shut into one.")
                .define("villager_door_enabled", true);
        AI_VILLAGER_FARM_ENABLED = b.comment("Villagers harvest ripe crops nearby and replant them.",
                        "Wheat / carrots / potatoes / beetroot. One harvested item is used as the seed,",
                        "the rest goes into the villager's own inventory (dropped at its feet when full).")
                .define("villager_farm_enabled", true);
        AI_VILLAGER_CHORE_RADIUS = b.comment("Radius (blocks) for the two chores above.",
                        "Scanned once per villager_interval ticks and phase-spread across villagers, so",
                        "the cost is (villagers / interval) scans per tick, ~845 blocks each at radius 6.")
                .defineInRange("villager_chore_radius", 6, 2, 24);
        AI_SURE_HIT_CHANCE = b.comment("Chance that a zombie's or skeleton's attack counts as a sure hit:",
                        "the target's hurt cooldown is cleared first, so the blow cannot be eaten by",
                        "invulnerability frames. 0 restores vanilla behaviour.")
                .defineInRange("sure_hit_chance", 0.35D, 0.0D, 1.0D);
        AI_SURE_HIT_INTERVAL = b.comment("Ticks between sure-hit rolls. Rolling every tick would make",
                        "invulnerability frames meaningless.")
                .defineInRange("sure_hit_interval", 10, 1, 200);
        AI_HOSTILE_SPEED = b.comment("Chase speed multiplier for hostile mobs (1.0 = vanilla).",
                        "Applies to this mod's mobs and vanilla zombies/skeletons alike.")
                .defineInRange("hostile_speed", 1.1D, 0.5D, 3.0D);
        AI_GOLEM_ENABLED = b.comment("Iron golems prioritise whatever is threatening a villager, and hit harder.")
                .define("golem_enabled", true);
        AI_GOLEM_FOLLOW_RANGE = b.comment("Follow range iron golems are raised to (vanilla is 35).")
                .defineInRange("golem_follow_range", 48, 16, 128);
        AI_GOLEM_KNOCKBACK = b.comment("Attack knockback added to iron golems (vanilla is 1.0).")
                .defineInRange("golem_knockback", 2.0D, 0.0D, 10.0D);
        AI_GOLEM_GUARD_RADIUS = b.comment("Radius in which golems look for monsters threatening villagers.")
                .defineInRange("golem_guard_radius", 24.0D, 4.0D, 64.0D);
        AI_GOLEM_SPEED = b.comment("Iron golem movement speed (vanilla is 0.25).")
                .defineInRange("golem_speed", 0.28D, 0.1D, 1.0D);
        AI_GOLEM_DAMAGE = b.comment("Iron golem attack damage (vanilla is 15).")
                .defineInRange("golem_damage", 18.0D, 1.0D, 100.0D);
        NO_INFIGHTING = b.comment("Hostile mobs do not hurt or fight each other. Any exchange where one",
                        "side is one of this mod's mobs is cancelled outright, so the vanilla",
                        "retaliation goal never records a grudge. Other mods' and vanilla mobs",
                        "still behave normally.",
                        "Charmed minions of the bride are exempt: they exist to fight zombies.")
                .define("no_infighting", true);
        NO_INFIGHTING_GLOBAL = b.comment("Extends no_infighting to vanilla mobs too. Off by default:",
                        "it changes vanilla behaviour (a wither, pillagers and zombies that would",
                        "normally tear into each other go quiet as well).")
                .define("no_infighting_global", false);
        b.pop();

        b.comment("僵尸掉落：压制 crafting-dead 那份掉落，并按档次补上食物 / 武器 / 装备 / 工具。")
                .push("zombie_loot");
        ZOMBIE_LOOT_ENABLED = b.comment("Master switch for everything in this section.")
                .define("enabled", true);
        ZOMBIE_LOOT_CRAFTINGDEAD_CHANCE = b.comment("crafting-dead 的僵尸（craftingdeadsurvival:*）保留自身掉落物的概率。",
                        "它原本是必掉，0.02 就是「只有 2% 的僵尸会掉东西」。")
                .defineInRange("craftingdead_drop_chance", 0.02D, 0.0D, 1.0D);
        ZOMBIE_LOOT_EXTRA_ENABLED = b.comment("是否给僵尸额外补掉落（下面五档的总开关）。",
                        "补的都是原版物品，各档概率独立判定：一只僵尸可能同时掉好几样，也可能什么都不掉。")
                .define("extra_drops_enabled", true);
        ZOMBIE_LOOT_FOOD_CHANCE = b.comment("掉食物的概率（面包 / 熟肉 / 苹果这类原版食物）。")
                .defineInRange("food_chance", 0.12D, 0.0D, 1.0D);
        ZOMBIE_LOOT_TOOL_CHANCE = b.comment("掉工具的概率（铁锹 / 镐 / 斧 / 锄）。")
                .defineInRange("tool_chance", 0.05D, 0.0D, 1.0D);
        ZOMBIE_LOOT_WEAPON_CHANCE = b.comment("掉武器的概率（剑 / 弓 / 弩）。")
                .defineInRange("weapon_chance", 0.04D, 0.0D, 1.0D);
        ZOMBIE_LOOT_GEAR_CHANCE = b.comment("掉装备的概率（皮革 / 锁链护甲的一个部件）。")
                .defineInRange("gear_chance", 0.06D, 0.0D, 1.0D);
        ZOMBIE_LOOT_RARE_CHANCE = b.comment("掉本模组枪械的概率。默认极低 —— 枪是稀罕物，",
                        "不该变成打僵尸的常规产出。")
                .defineInRange("rare_gun_chance", 0.002D, 0.0D, 1.0D);
        b.pop();

        b.comment("外家模组兼容：把「与本模组同形、产物却不是本模组」的重复配方让开，避免配方被顶掉。")
                .push("compat");
        COPPER_RECIPE_DEDUP = b.comment("铜装备配方去重（[硬核生存] hcsurvival）。",
                        "hcsurvival 用同一套原版图案、同一材料（minecraft:copper_ingot）注册了同名的九件铜装备，",
                        "两条一模一样的配方在 1.20.1 里只有一条可能被合成台命中（同为 findFirst，顺序随机），",
                        "另一条等于不存在。打开时：配方加载完成后，把「与本模组铜装备配方逐格等价、且产物是",
                        "<同名>铜装备（<某mod>:copper_helmet 这种）」的配方从配方表里剔除，摆对图案必定出本模组",
                        "的产物。产物不是那九件的同形配方一概不碰（只记一行 warn）—— 删了就是别人的东西做不出来。",
                        "关掉就完全回到原样（两套同名配方并列，谁被命中看运气）。")
                .define("copper_recipe_dedup", true);
        RESTORE_VANILLA_RECIPES = b.comment("恢复被「屏障假配方」禁用的原版工具配方（[硬核生存] hcsurvival）。",
                        "hcsurvival 把原版石质全套 5 件、木斧 / 木镐 / 木锄 3 件的原版配方整个换成「1 个屏障」",
                        "—— 一辈子合不出来的假配方，把玩家推向它自己的燧石工具链；配方书 / REI 里看着",
                        "能合成、实际上永远没有产物。打开时：配方加载完成后，把 minecraft 命名空间下",
                        "「每个非空材料格都只认屏障（生存里拿不到 = 这条配方永远合不出来）」的假配方",
                        "换成真正的原版配方（木 / 石 / 铁 × 剑 / 镐 / 斧 / 锹 / 锄，图案与材料逐格照抄原版）。",
                        "假配方若不是这 15 件工具之一则原样保留、只在日志里点名（删掉只会让配方书更空）。",
                        "关掉就完全回到原样（假配方留着，石制 / 木制工具依旧合不出来）。")
                .define("restore_vanilla_recipes", true);
        b.pop();

        b.comment("相同物品一键采集。")
                .push("collect");
        COLLECT_ENABLED = b.comment("Master switch.")
                .define("enabled", true);
        COLLECT_RADIUS = b.comment("采集半径（格）。")
                .defineInRange("radius", 6.0D, 1.0D, 32.0D);
        COLLECT_MAX = b.comment("一次最多收多少个物品实体。")
                .defineInRange("max_items", 64, 1, 512);
        COLLECT_MATCH_HAND = b.comment("true = 只收与手上物品相同的；false = 收范围内所有掉落物。",
                        "手上是空的时候一律收全部。")
                .define("match_hand_only", true);
        b.pop();

        b.comment("玩家一键挖掘：左键砸掉一格，同一种方块跟着一起下来。",
                        "没有按键、没有命令 —— 触发方式就是原版的「破坏方块」，行为全部只认这份配置。",
                        "安全边界与她那边共用一套：容器 / 方块实体 / 保护名单 / 流体 / 火 一律不碰。")
                .push("player_mine");
        PLAYER_MINE_ENABLED = b.comment("总开关（默认开）。")
                .define("enabled", true);
        PLAYER_MINE_TARGETS = b.comment("连带哪些方块：",
                        "0 = 只矿石（煤 / 铁 / 金 / 钻石…，默认）",
                        "1 = 矿石 + 自然方块（土 / 沙 / 石 / 木 / 叶 / 花）",
                        "2 = 任何能挖的方块（自己盖的房子也会被连带，慎用）")
                .defineInRange("targets", 0, 0, 2);
        PLAYER_MINE_RADIUS = b.comment("搜索半径（格）。")
                .defineInRange("radius", 16, 4, 64);
        PLAYER_MINE_MAX_BLOCKS = b.comment("一次连带最多几块（含你自己砸的那一格，最高 64）。")
                .defineInRange("max_blocks", 64, 1, 64);
        PLAYER_MINE_VEIN_ONLY = b.comment("true = 只连带与目标连通的矿脉；false = 半径内所有同类方块（散落的也算）。")
                .define("vein_only", true);
        PLAYER_MINE_REQUIRE_TOOL = b.comment("手上工具不对口时不连带，只砸你点的那一格（与原版手感一致）。")
                .define("require_correct_tool", true);
        PLAYER_MINE_DURABILITY = b.comment("连带出来的每一格都扣 1 点耐久（创造模式不扣，工具用坏就停手）。")
                .define("consume_durability", true);
        PLAYER_MINE_SNEAK_DISABLES = b.comment("潜行时只砸你点的那一格（经典 veinminer 手感：想单挖就蹲下）。")
                .define("sneak_disables", true);
        PLAYER_MINE_TO_INVENTORY = b.comment("产物直接进背包（连着砸下来的那几格 + 你自己砸的那一格都算）。",
                        "背包塞不下就掉在你脚下；false = 全部留在原地。")
                .define("to_inventory", true);
        PLAYER_MINE_PROTECTED = b.comment("追加保护名单（方块 id，带不带 minecraft: 都行）。",
                        "挖矿那份 cat_girl.mine_protected 同样生效，两份合并。")
                .defineList("protected", List.of(),
                        o -> o instanceof String);
        PLAYER_MINE_HIGHLIGHT = b.comment("瞄准会连带的方块时，把它们描边画出来（只会画真的会砸的那些）。",
                        "纯客户端观感，改它不影响服务端判定；联机时以你自己这份配置为准。")
                .define("highlight", true);
        PLAYER_MINE_COUNT = b.comment("瞄准时在准星下方显示这次会连挖几格（含你瞄的那一格）。",
                        "只显示 2 格以上 —— 只砸一格的时候原版本来就是这样，不啰嗦。",
                        "与 highlight 各管各的：只想要数字就关 highlight，只想要框就关这个。")
                .define("count", true);
        b.pop();

        b.comment("斧子一键砍伐：拿着斧头砍倒一格原木，同一棵树（同类原木连成的那一棵）跟着整棵下来。",
                        "触发方式就是原版的「破坏方块」，没有按键没有命令；安全边界与一键挖掘共用一套：",
                        "容器 / 方块实体 / 保护名单 / 流体 / 火 一律不碰。原木目标归砍树管，一键挖掘自动让路。")
                .push("player_fell");
        PLAYER_FELL_ENABLED = b.comment("总开关（默认开）。")
                .define("enabled", true);
        PLAYER_FELL_LEAVES = b.comment("砍完原木连带清掉与树冠相连的树叶（任何树种的叶子都算，树苗 / 苹果照常掉）。",
                        "false = 只砍原木，树叶留给原版慢慢枯萎。树叶不扣耐久。")
                .define("take_leaves", true);
        PLAYER_FELL_MAX_BLOCKS = b.comment("一次最多砍多少格（含你自己砍的那一根，原木与树叶合计，最高 256）。",
                        "黑森林大云杉 / 丛林巨型树那种上百格的，砍到上限就停手，剩下的自己动手。")
                .defineInRange("max_blocks", 128, 1, 256);
        PLAYER_FELL_DURABILITY = b.comment("连带下来的每根原木都扣 1 点耐久（创造模式不扣，工具用坏就停手）。",
                        "树叶不扣 —— 树冠动辄几十格，都扣的话一把斧头撑不完整棵树。")
                .define("consume_durability", true);
        PLAYER_FELL_SNEAK_DISABLES = b.comment("潜行时只砍你点的那一格（想单砍一根原木就蹲下）。")
                .define("sneak_disables", true);
        PLAYER_FELL_TO_INVENTORY = b.comment("产物直接进背包（原木 / 树苗 / 苹果…都算，塞不下掉在脚下）。",
                        "false = 全部留在原地（你自己砍的那一格照常按原版掉落）。")
                .define("to_inventory", true);
        PLAYER_FELL_HIGHLIGHT = b.comment("瞄准一棵树时，把「这斧头下去会跟着下来」的方块描边画出来。",
                        "纯客户端观感，改它不影响服务端判定；联机时以你自己这份配置为准。")
                .define("highlight", true);
        PLAYER_FELL_COUNT = b.comment("瞄准时在准星下方显示这棵树会砍下多少格（含你瞄的那一格）。",
                        "只显示 2 格以上；与 highlight 各管各的。")
                .define("count", true);
        b.pop();

        b.comment("Gun-armed mobs up close, and the mark they leave on you.")
                .push("gun_and_mark");
        GUN_MELEE_HANDOFF_RANGE = b.comment("Distance at which a gunner hands the movement channel back to melee.",
                        "Inside this the vanilla melee goal takes over, so a gunner stops firing into your face",
                        "and starts swinging. 0 disables the hand-off (the gunner never switches to melee).")
                .defineInRange("melee_handoff_range", 3.0D, 0.0D, 12.0D);
        GUN_STRAFE_ENABLED = b.comment("Gunners walk sideways while firing instead of standing still.",
                        "They still hold the firing distance, they just stop being statues.")
                .define("mobile_fire", true);
        GUN_BLIND_HANDOFF_TICKS = b.comment("In range but without line of sight for this many ticks, the gunner",
                        "hands the channel over so vanilla pathing can walk it around the obstacle.")
                .defineInRange("blind_handoff_ticks", 40, 5, 400);
        DEATH_MARK_ENABLED = b.comment("Ranged monsters mark whoever they hit; a marked target takes extra",
                        "damage from every monster while the mark lasts.")
                .define("death_mark_enabled", true);
        DEATH_MARK_DAMAGE_BONUS = b.comment("Damage bonus per mark stack (0.20 = +20% per stack).")
                .defineInRange("death_mark_damage_bonus", 0.20D, 0.0D, 2.0D);
        DEATH_MARK_MAX_STACKS = b.comment("How many times the mark stacks; 1 turns stacking off.")
                .defineInRange("death_mark_max_stacks", 3, 1, 10);
        DEATH_MARK_DURATION = b.comment("Mark duration in ticks (200 = 10 seconds). Every hit refreshes it.")
                .defineInRange("death_mark_duration", 200, 20, 6000);
        b.pop();

        b.comment("子弹打方块：树叶放行、玻璃打碎，其余照旧挡住。",
                        "How bullets treat blocks: leaves let them through, glass gets shattered.",
                        "玩家 8 把枪的射线与怪物的实体子弹共用这一份口径。")
                .push("bullets");
        BULLETS_PASS_LEAVES = b.comment("子弹穿过树叶：不掉伤害、不减速，不再被路上一片叶子挡下来。",
                        "叶子上会蹭出一小撮绿粒子。只认原版 leaves 标签，模组树叶带这个标签一样生效。")
                .define("pass_leaves", true);
        BULLETS_BREAK_GLASS = b.comment("子弹打碎玻璃（玻璃板、染色玻璃、遮光玻璃都算）。",
                        "碎法走原版掉落表 —— 原版玻璃本来就什么都不掉，等于「碎了但不掉东西」。")
                .define("break_glass", true);
        BULLETS_PASS_GLASS = b.comment("打碎玻璃之后子弹继续飞（默认 false：碎在玻璃上，跟打墙一样停下）。",
                        "只在 break_glass=true 时有意义。")
                .define("pass_glass", false);
        b.pop();

        b.comment("猫耳娘随从：喂鱼驯服，空手右键切任务，潜行右键交易。",
                        "Cat girl companion: tame with fish, right-click bare-handed to cycle jobs,",
                        "sneak-right-click to open the barter menu.")
                .push("cat_girl");
        CAT_GIRL_CRAFT_FEE = b.comment("订做一件成品的手续费（爱心币）。")
                .defineInRange("craft_fee", 2, 0, 64);
        CAT_GIRL_SMELT = b.comment("她有个内部熔炉：有矿石 + 燃料就把矿石烧成锭（矿石/生铁 → 锭）。")
                .define("smelt", true);
        CAT_GIRL_ARMOR_RENDER = b.comment("把她的盔甲画在模型上（只影响画面）。")
                .define("armor_render", true);
        BLOOD_MOON_SPAWN_ENABLED = b.comment("血月期间主动刷怪。")
                .define("blood_moon_spawn", true);
        BLOOD_MOON_SPAWN_INTERVAL = b.comment("血月刷怪间隔（tick）。")
                .defineInRange("blood_moon_spawn_interval", 200, 20, 12000);
        BLOOD_MOON_SPAWN_COUNT = b.comment("血月每次刷怪数量（每名玩家）。")
                .defineInRange("blood_moon_spawn_count", 2, 1, 20);
        CAT_GIRL_PICKUP = b.comment("她会捡地上的东西收进自己库存（捡到的就是她的货架）。")
                .define("pickup", true);
        CAT_GIRL_AUTO_EQUIP = b.comment("她按工种自己换装备：伐木拿斧、挖矿拿镐、战斗拿剑（没剑用弓弩），顺手穿库存里更好的盔甲。")
                .define("auto_equip", true);
        CAT_GIRL_AUTO_CRAFT = b.comment("她自己把库存材料做成装备（工具 / 武器 / 盔甲 / 箭）。")
                .define("auto_craft", true);
        CAT_GIRL_NO_DURABILITY = b.comment("她的装备不吃耐久。")
                .define("no_durability", true);
        CAT_GIRL_ALWAYS_DROPS = b.comment("无视原版工具等级限制：她砸什么都有产物。")
                .define("always_drops", true);
        CAT_GIRL_UNIVERSAL_TOOL = b.comment("全功能工具：按方块「该用的工具类型」取掉落（斧砍树 / 锹挖土 / 剪刀剪叶 / 镐挖石），",
                        "除保护名单里的方块外，她砸什么都掉产物 —— 一根木镐也能挖下树来。")
                .define("universal_tool", true);
        CAT_GIRL_MINE_ALL = b.comment("什么都能挖：挖矿目标从「只有矿石」放开到所有非保护方块（土 / 沙 / 树叶都算）。")
                .define("mine_all", true);
        CAT_GIRL_MINE_PROTECTED = b.comment("挖矿保护名单（方块 id，带不带 minecraft: 都行）。名单内一律不砸。",
                        "默认：基岩 / 屏障 / 命令方块 / 结构方块 / 传送门与传送门框 / 刷怪笼 / 紫水晶母岩。",
                        "想让她连刷怪笼也挖掉，就把 minecraft:spawner 从名单里删掉。")
                .defineList("mine_protected", List.of(
                                "minecraft:bedrock",
                                "minecraft:barrier",
                                "minecraft:light",
                                "minecraft:structure_void",
                                "minecraft:command_block",
                                "minecraft:chain_command_block",
                                "minecraft:repeating_command_block",
                                "minecraft:structure_block",
                                "minecraft:jigsaw",
                                "minecraft:end_portal",
                                "minecraft:end_portal_frame",
                                "minecraft:end_gateway",
                                "minecraft:nether_portal",
                                "minecraft:reinforced_deepslate",
                                "minecraft:budding_amethyst",
                                "minecraft:spawner"),
                        o -> o instanceof String);
        CAT_GIRL_MINE_RADIUS = b.comment("挖矿时以她为中心的搜索半径（格）。一键挖掘也按这个半径找目标。")
                .defineInRange("mine_radius", 24, 4, 64);
        CAT_GIRL_MINE_MAX_BLOCKS = b.comment("一条 /apocalypse catgirl mine 指令最多挖多少块（一键挖掘的数量上限，最高 64）。")
                .defineInRange("mine_max_blocks", 64, 1, 64);
        CAT_GIRL_MINE_DEPTH = b.comment("自主挖矿：目标最多比她脚层低几格（0 = 只在脚下那层及以上找）。",
                        "默认 1：脚边浅层矿顺手捡，但绝不挖穿自己站着的地板 —— 她不会再垂直往下打洞、掉进自挖竖井。",
                        "她站着的那一格正下方永远不动（不管这个值多大）。想恢复老行为（一路往下挖）就把这里设成 8。")
                .defineInRange("mine_depth", 1, 0, 8);
        CAT_GIRL_MINE_ORDER_DEPTH = b.comment("一键挖掘订单：目标最多比她脚层低几格（订单是主人点名的活，允许往下挖一点）。",
                        "与 mine_depth 分开：自主挖矿不许下挖，你点名的矿脉在脚下也照样给你挖上来。")
                .defineInRange("mine_order_depth", 6, 0, 16);
        CAT_GIRL_PROSPECT = b.comment("探矿：附近一时找不到矿石时，她自己走到附近没探过的位置转一圈（而不是原地刨地 / 往下打洞）。",
                        "只在「她自己的挖矿工种 + 没订单」时生效；连着几个探点都空手就回主人身边待命。")
                .define("prospect", true);
        CAT_GIRL_PROSPECT_TRIES = b.comment("一趟探矿最多连走几个探点；连着空手这么多次就回主人身边待命。")
                .defineInRange("prospect_tries", 6, 1, 32);
        CAT_GIRL_PROSPECT_STEP = b.comment("每个探点大概走多远（格）。探点在 mine_radius 内随机取，且不会走离主人超过 autonomy_radius。")
                .defineInRange("prospect_step", 8, 2, 32);
        CAT_GIRL_STATION_USE = b.comment("干活去工作方块：合成去最近的合成台、熔炼去最近的熔炉，走过去再动手。",
                        "关掉 = 像以前一样就地空手做（她的 3×3 一手就能摆）。")
                .define("station_use", true);
        CAT_GIRL_STATION_RADIUS = b.comment("找工作方块的半径（格）。")
                .defineInRange("station_radius", 16, 2, 64);
        CAT_GIRL_STATION_SELF_CRAFT = b.comment("就近没有工作方块时，她自己把合成台 / 熔炉做出来并放在脚边用。",
                        "只限这两个方块，只放在空气/草/雪这类可替换的位置，绝不覆盖任何已有方块。")
                .define("station_self_craft", true);
        CAT_GIRL_INVULNERABLE = b.comment("全无敌：任何来源都不掉血、也不会死（连 /kill 也伤不到她）。")
                .define("invulnerable", true);
        CAT_GIRL_WORK_RADIUS = b.comment("伐木 / 挖矿时以她为中心的搜索半径（格）。")
                .defineInRange("work_radius", 12, 4, 32);
        CAT_GIRL_AUTONOMY_RADIUS = b.comment("她能自己走出去找目标的半径（格）—— 实际取它与 work_radius 的较大值，",
                        "所以老存档里的 12 不会把她关在院子里。")
                .defineInRange("autonomy_radius", 32, 8, 64);
        CAT_GIRL_CLEAR_WAY = b.comment("开路：导航走不通时砸掉挡路的自然方块（原木/树叶/土/沙/圆石类，绝不碰箱子·熔炉·门）。")
                .define("clear_way", true);
        CAT_GIRL_BRIDGE = b.comment("搭桥：正前方是坑（深谷/水/岩浆）时，用她自己背包里的实心方块铺一格落脚点。")
                .define("bridge", true);
        CAT_GIRL_FOLLOW_SPEED = b.comment("她的跟随速度（原版跟班是 1.15，主人冲刺时会被甩掉）。注册期读一次，改完要重进世界。")
                .defineInRange("follow_speed", 1.3D, 0.5D, 2.0D);
        CAT_GIRL_AUTO_JOB = b.comment("自主模式：她自己按需求挑活干（缺木→伐木、缺矿→挖矿、有敌人在主人身边→打）。",
                        "你一旦手动给她切过工种，自动模式对这个个体就关掉了；/apocalypse catgirl auto 可以再打开。")
                .define("auto_job", true);
        CAT_GIRL_CHEST = b.comment("用容器：把多余成品（工具/武器/盔甲，每种留一件）放进你给她绑定的储物点，",
                        "背包里缺矿石时再从那里取一组。储物点用 /apocalypse catgirl chest 绑定；没绑她一个箱子都不碰。")
                .define("chest", true);
        CAT_GIRL_GIVE_BACK = b.comment("交付：她自己用不上的成品（同类里更差的那件）直接朝你扔过来，",
                        "而不是越攒越多把背包塞死。绑了储物点时多余成品归储物点管，这条就不插手。")
                .define("give_back", true);
        CAT_GIRL_ESCORT = b.comment("护卫：主人被攻击时她会贴到主人与攻击者之间站住（打谁仍由目标选择器决定）。")
                .define("escort", true);

        b.comment("本地 AI 助理：用你机器上的 LM Studio 让她听懂人话（/apocalypse catgirl ai <一句话>）。",
                        "不联网、不花钱、离线也能用；连不上就当她没听懂，绝不会因此崩游戏。")
                .push("ai");
        CAT_GIRL_AI_ENABLED = b.comment("总开关。关掉后这个命令只会回一句「脑子关着」。")
                .define("enabled", true);
        CAT_GIRL_AI_ACTIONS = b.comment("允许她动手：把模型的提议落成「切工种 / 用她的材料下单做东西」。",
                        "关掉 = 只能陪你说话，游戏状态一点不改（想先看看她怎么说话就关这个）。")
                .define("actions", true);
        CAT_GIRL_AI_ENDPOINT = b.comment("LM Studio 的 OpenAI 兼容地址（本机默认 1234 口的 /v1）。",
                        "就是 LM Studio 里 Developer → Server 那一栏显示的地址；",
                        "指向别的机器前想清楚那是谁在替你算。",
                        "写法随意：结尾是主机、/v1、还是整条 /v1/chat/completions 都认。")
                .define("endpoint", "http://127.0.0.1:1234/v1");
        CAT_GIRL_AI_MODEL = b.comment("模型名，和 `GET /v1/models` 返回的 id 一字不差。",
                        "默认是 Qwen3.5-4B-Claude-4.6-Opus-Reasoning-Distilled（GGUF，Q4_K_S）。",
                        "不用先在 LM Studio 里手动加载：它会按需把模型拉起来（首次多等几秒）。")
                .define("model", "qwen3.5-4b-claude-4.6-opus-reasoning-distilled");
        CAT_GIRL_AI_BACKEND = b.comment("谁来当她这颗脑子。两条都走 OpenAI 兼容的 /v1/chat/completions，",
                        "所以换后端只是换个地址和模型名，她的说话方式与能做的动作完全一样。",
                        "lmstudio = 本机 LM Studio（默认：离线、不花钱、模型你来挑）。",
                        "launcher = 启动器自带的模型服务（端点填 launcher_endpoint）。",
                        "改完要重启服务端：Forge 只在启动时读一次这份配置（实测手改文件与 /reload 都不生效）。",
                        "进游戏后用 `/apocalypse catgirl ai status` 或 `/apocalypse bell ai status` 确认她接的是哪一路。")
                .define("backend", "lmstudio");
        CAT_GIRL_AI_LAUNCHER_ENDPOINT = b.comment("launcher 后端的地址，形如 http://127.0.0.1:<口>/v1。",
                        "留空 = 没配：backend 选 launcher 时她会立刻回一句「启动器的地址还没填」，",
                        "不会让玩家对着一个不存在的端口等满超时。写法随意，结尾是主机、/v1、",
                        "或整条 /v1/chat/completions 都认（和 endpoint 同一套解析）。")
                .define("launcher_endpoint", "");
        CAT_GIRL_AI_LAUNCHER_MODEL = b.comment("launcher 后端的模型名（那边 /v1/models 返回什么就写什么）。",
                        "留空 = 沿用上面 model 的值 —— 两边的模型 id 通常不一样，默认不猜。")
                .define("launcher_model", "");
        CAT_GIRL_AI_TIMEOUT_MS = b.comment("一轮最多等多久（毫秒）。4B 模型冷启动那一次可能要好几秒；等太久说明机器忙。",
                        "思考型模型（DeepSeek-R1 蒸馏那些）一轮能想十几秒，别卡太紧。")
                .defineInRange("timeout_ms", 60000, 1000, 300000);
        CAT_GIRL_AI_NUM_CTX = b.comment("上下文长度（KV 缓存）。4096 够用；显存紧就调小，别指望它能读完你的书。")
                .defineInRange("num_ctx", 4096, 512, 32768);
        CAT_GIRL_AI_JSON_SCHEMA = b.comment("结构化输出：让 LM Studio 用 json_schema 把回包钉成那五个键（推荐开着）。",
                        "极少数版本/模型不收 json_schema（会回 HTTP 400）—— 那种情况把它关掉，",
                        "退回「提示词约束 + 容错解析」，她照样能说话，只是格式偶尔要返工。")
                .define("json_schema", true);
        CAT_GIRL_AI_MAX_TOKENS = b.comment("一轮最多让她写多少 token（思考过程也算在里面）。",
                        "思考型模型（DeepSeek-R1 蒸馏那类）不认「别思考」那个开关：给 300，它能全用来想，",
                        "正文一个字不写，屏幕上就只剩「……我又想不明白了（没有 JSON）」。默认 512。")
                .defineInRange("max_tokens", 512, 64, 4096);
        CAT_GIRL_AI_PREFILL = b.comment("先替她把答案的第一个字符「{」写好，逼她直接落笔（推荐开着）。",
                        "在 llama.cpp / LM Studio 上实测：同一句话从「299 token / 14 秒 / 空答案」变成",
                        "「36 token / 1.6 秒 / 合法 JSON」，思考一个字都不吐。",
                        "个别服务端不收这种「以助手开头收尾」的请求（HTTP 400）——",
                        "那种情况模组会自动去掉这一条重来一次，不必手动关。")
                .define("prefill_json", true);
        b.pop();
        CAT_GIRL_CHOP_TICKS = b.comment("破坏一根原木的基础耗时（tick，20 = 1 秒）。")
                .defineInRange("chop_ticks", 40, 4, 400);
        CAT_GIRL_MINE_TICKS = b.comment("破坏一块矿石的基础耗时（tick）。")
                .defineInRange("mine_ticks", 60, 4, 400);
        CAT_GIRL_TOOL_SPEEDUP = b.comment("手里拿着对口工具（斧砍树 / 镐挖矿）时的耗时倍率。")
                .defineInRange("tool_speedup", 0.5D, 0.05D, 1.0D);
        CAT_GIRL_TRADE_DEFAULT = b.comment("默认收购价：没有单独指定、也不是工具/武器的物品都按它折算爱心币。",
                        "模组物品天然走这一条，所以「任意物品包括模组物品」无需逐个登记。")
                .defineInRange("trade_default_value", 1, 0, 64);
        CAT_GIRL_TRADE_TOOL_VALUE = b.comment("工具 / 武器（含带攻击力属性的模组装备）的收购价。")
                .defineInRange("trade_tool_value", 3, 0, 64);
        CAT_GIRL_TRADE_VALUES = b.comment("覆盖价目表，格式 \"命名空间:物品=价格\"，例如：",
                        "[\"minecraft:diamond=8\", \"minecraft:netherite_ingot=16\"]",
                        "命中的物品用表里的价，未命中走默认价 / 工具价。")
                .defineList("trade_values", List.of("minecraft:diamond=8", "minecraft:emerald=4",
                                "minecraft:netherite_ingot=16", "minecraft:gold_ingot=3",
                                "minecraft:iron_ingot=2"),
                        value -> value instanceof String);
        CAT_GIRL_ENCHANT_COST = b.comment("附魔一次的爱心币价格：在她的界面里给装备附魔时扣这么多。")
                .defineInRange("enchant_cost", 8, 0, 64);
        b.pop();

        // 银铃接的是猫耳娘同一套大脑（entity/worker/WorkerBrain），所以「怎么干」的数值参数
        // （work_radius / chop_ticks / mine_radius / prospect / bridge / clear_way / chest …）
        // 两条载体共用 cat_girl 那一份；这里只放「这条线开不开」的开关，各自能独立关。
        b.comment("Silver Bell: the neutral maid runs the same worker brain as the cat girl.",
                        "银铃（中立女仆）：干活行为与猫耳娘共用同一套大脑，所以砍/挖耗时、工作半径、",
                        "探矿、搭桥、清路、容器这些**数值**都读上面 cat_girl 段（改一处两边一起变）。",
                        "这一段只管「银铃这条线开不开」，关掉她不影响猫耳娘，反之也一样。")
                .push("silver_bell");
        SILVER_BELL_WORKER = b.comment("干活总开关：关掉后她只跟队、自卫、发补给，不再砍树挖矿做东西。")
                .define("worker", true);
        SILVER_BELL_FOLLOW = b.comment("缔约之后跟着人走（落后 24 格以上直接传送到身边）。")
                .define("follow", true);
        SILVER_BELL_AUTO_JOB = b.comment("自主挑活：看自己背包和周围环境决定砍树 / 挖矿 / 打怪。",
                        "玩家亲手切过工种（给工具、空手右键、命令）就自动让位。")
                .define("auto_job", true);
        SILVER_BELL_PICKUP = b.comment("她会捡地上的掉落物收进自己背包。")
                .define("pickup", true);
        SILVER_BELL_AUTO_EQUIP = b.comment("按工种自动换手与穿甲：伐木拿斧、挖矿拿镐、打怪拿剑（没剑用弓弩）。")
                .define("auto_equip", true);
        SILVER_BELL_NO_DURABILITY = b.comment("她的装备不吃耐久（主手、盔甲、背包里的可损物品一律修满）。")
                .define("no_durability", true);
        SILVER_BELL_AUTO_CRAFT = b.comment("缺工具 / 缺箭时她自己动手合成（材料从她背包里出）。")
                .define("auto_craft", true);
        SILVER_BELL_SMELT = b.comment("有矿石 + 有燃料就烧一炉（生铁 → 铁锭这类）。")
                .define("smelt", true);
        SILVER_BELL_GIVE_BACK = b.comment("她自己用不上的成品（同类里更差的那件工具/盔甲）朝缔约的人扔过去，",
                        "而不是全堆在自己包里；材料仍然留下干活用。")
                .define("give_back", true);
        b.pop();

        // 纯客户端效果：像 AI_GIANT_ARROW_SCALE 一样只被渲染代码读取，不参与任何服务端判定，
        // 所以不需要同步包，也不会在专用服务器上被求值。
        b.comment("Squash & stretch: mobs compress and wobble back like jelly, and can spin.",
                        "Q 弹：生物压扁、回弹、绕竖直轴自转。曲线与幅度照「朋友的酒」的果冻效果",
                        "（周期 0.91667 s，一个周期 0→1→0→1→0，只压宽度与高度，Z 轴不动）。纯客户端。")
                .push("squash_stretch");
        SQUASH_ENABLED = b.comment("Master switch for the client-side squash & stretch effect.")
                .define("enabled", true);
        SQUASH_SWAY = b.comment("Amplitude multiplier on the idle jelly wobble (1.0 = the curve as authored).",
                        "0 turns the idle wobble off and leaves only the impact kick.",
                        "Renamed from 'intensity': that key meant '25% flatter' in an earlier take, and Forge",
                        "keeps an existing key's old value, which quietly quartered the wobble.")
                .defineInRange("sway", 1.0D, 0.0D, 1.5D);
        SQUASH_ORBIT = b.comment("Radius, in blocks, of the little circle a mob walks while it wobbles.",
                        "0 keeps it in place; 0.25 is a visible orbit that still reads as 'roughly here'.",
                        "It laps once per wobble period, same rate as the spin.")
                .defineInRange("orbit_radius", 0.25D, 0.0D, 2.0D);
        SQUASH_COMPRESSION = b.comment("How much shorter the body gets at full squash (50 = half height).")
                .defineInRange("compression", 50.0D, 0.0D, 90.0D);
        SQUASH_WIDTH = b.comment("How much wider it gets at full squash (50 = half again as wide).",
                        "Z (thickness) is never scaled — this is a face-on squash, not a volume-preserving one.")
                .defineInRange("width", 50.0D, 0.0D, 90.0D);
        SQUASH_ROTATE = b.comment("Spin about the vertical axis while squashing.")
                .define("rotate", true);
        SQUASH_SPIN_SPEED = b.comment("Spin speed multiplier (1.0 = one full turn per wobble period).")
                .defineInRange("spin_speed", 1.0D, 0.0D, 5.0D);
        SQUASH_FREQUENCY = b.comment("Impact kick: wobble frequency in radians per second; higher = snappier.")
                .defineInRange("wobble_frequency", 13.0D, 4.0D, 40.0D);
        SQUASH_DAMPING = b.comment("Impact kick: how fast it dies out. 3 = about three visible bounces.")
                .defineInRange("damping", 3.0D, 0.5D, 12.0D);
        b.pop();

        // 同样是纯客户端表现：只有客户端的音乐控制器读它，专用服务器上不会被求值。
        b.comment("The player's own background track (\"朋友的酒\"), looped globally (menus and worlds).",
                        "玩家自备的全局背景音乐：主菜单、暂停、世界里一直循环；可按 F10 或关掉 enabled 即停。纯客户端。")
                .push("friends_wine_music");
        FRIENDS_WINE_MUSIC = b.comment("Play it at all. F10 toggles this at runtime and writes it back.")
                .define("enabled", true);
        FRIENDS_WINE_VOLUME = b.comment("Volume multiplier (0~1). Multiplied with your own Music slider, not replacing it.")
                .defineInRange("volume", 1.0D, 0.0D, 1.0D);
        FRIENDS_WINE_SUPPRESS_VANILLA = b.comment("Keep vanilla background music from starting underneath it.",
                        "Off means you may hear both at once.")
                .define("suppress_vanilla", true);
        b.pop();

        b.comment("Main-menu track (\"The Last Known Meridian\"). Plays on the title screen only;",
                        "the in-world track is friends_wine_music. Client-side only.",
                        "主菜单专属曲：只在标题界面循环，进世界后换回「朋友的酒」。",
                        "总开关 F10（friends_wine_music.enabled）关掉时它也会静音。")
                .push("main_menu_music");
        MAIN_MENU_MUSIC = b.comment("Play the menu track on the title screen.")
                .define("enabled", true);
        MAIN_MENU_MUSIC_VOLUME = b.comment("Volume multiplier (0~1). Multiplied with your own Music slider.")
                .defineInRange("volume", 1.0D, 0.0D, 1.0D);
        b.pop();

        b.comment("Context music: the in-world soundtrack switches with the situation.",
                        "Priority: blood/blue moon > cave (no sky overhead, overworld) > surface exploration.",
                        "Track values are sound names: 'the_quiet_latitude', 'the_weight_of_stone',",
                        "'the_last_known_meridian', 'crimson_countdown' (or the full",
                        "apocalypse_zombies:music_* id). Unknown names fall back to the default.",
                        "情境音乐：地表探索 / 矿洞 / 血月 / 蓝月自动切曲；关掉则回到「朋友的酒」全局播放。")
                .push("context_music");
        CONTEXT_MUSIC = b.comment("Enable contextual in-world music. Off = friends_wine plays everywhere again.")
                .define("enabled", true);
        CONTEXT_MUSIC_VOLUME = b.comment("Volume multiplier (0~1). Multiplied with your own Music slider.")
                .defineInRange("volume", 1.0D, 0.0D, 1.0D);
        CONTEXT_EXPLORATION_TRACK = b.comment("Surface exploration track (default The Quiet Latitude).")
                .define("exploration_track", "the_quiet_latitude");
        CONTEXT_CAVE_TRACK = b.comment("Cave / underground track (cave = can't see the sky, overworld only).",
                        "The Weight Of Stone is also shipped: set 'the_weight_of_stone' to use it here.")
                .define("cave_track", "the_last_known_meridian");
        CONTEXT_BLOOD_MOON_TRACK = b.comment("Blood moon (incl. super blood moon) track.")
                .define("blood_moon_track", "crimson_countdown");
        CONTEXT_BLUE_MOON_TRACK = b.comment("Blue moon (incl. super blue moon) track.")
                .define("blue_moon_track", "the_last_known_meridian");
        b.pop();

        // 「轨道打击」总开关。锁定阶段、Y=320 下落、方块摧毁、伤害生物全在这一个段里。
        b.comment("Orbital Strike Remote: a sci-fi handheld switch. Aim at a spot, right-click to lock,",
                        "and a beam fires from above (Y=320) and razes the surrounding blocks. The lock",
                        "phase + falling beam + impact add up to about 1.8 s before any terrain is touched.")
                .push("orbital_strike");
        ORBITAL_STRIKE_ENABLED = b.comment("Master switch. False = the remote is inert, no outline is drawn.")
                .define("enabled", true);
        ORBITAL_STRIKE_RADIUS = b.comment("Half edge of the targeted cube, in blocks. 1..96. The default 24",
                        "is a 49x49x49 strike; anything above ~32 is crushed in batches over several",
                        "ticks so the game stays playable while the ground is being erased.")
                .defineInRange("radius", 24, 1, 96);
        ORBITAL_STRIKE_DAMAGE = b.comment("Damage at the centre. Falls linearly to 30% at the edge of the",
                        "cube. Half-hearts: 20 = 10 hearts, 100 = 50 hearts (enough to one-shot an",
                        "iron golem).")
                .defineInRange("damage", 100.0D, 0.0D, 200.0D);
        ORBITAL_STRIKE_KILL_CHANCE = b.comment("Per-hit execute chance, in percent (0~100). A successful",
                        "roll kills the target outright, ignoring health, armour and damage caps.",
                        "This is the 'instant kill' that makes the strike feel like a weapon from orbit.")
                .defineInRange("kill_chance", 40, 0, 100);
        ORBITAL_STRIKE_DAMAGE_MOBS = b.comment("Apply the AOE damage to living entities (including the",
                        "caller and their allies if the crosshair is on top of them).")
                .define("damage_mobs", true);
        ORBITAL_STRIKE_SWARM_BROOD = b.comment("SWARM protocol: zombies hatched from each brood pod (0~8).",
                        "Seven pods: 7 x this number. Default 3 = 21 zombies; lower it if your",
                        "server/PC struggles with a sudden horde.")
                .defineInRange("swarm_brood", 3, 0, 8);
        ORBITAL_STRIKE_SWARM_SPAWN = b.comment("SWARM protocol: allow the pods to hatch zombies. False =",
                        "the pods/sculk stay as a terrain signature but no horde is spawned.")
                .define("swarm_spawn", true);
        ORBITAL_STRIKE_BLACK_RAIN_TICKS = b.comment("BLACK RAIN protocol: how long the toxic rain lasts, in",
                        "ticks. 600 = 30s. The rain poisons/withers living things inside the zone and",
                        "extinguishes burning entities; set damage_mobs=false to make it visual only.")
                .defineInRange("black_rain_ticks", 600, 100, 2400);
        ORBITAL_STRIKE_DESTROY_BLOCKS = b.comment("Destroy the blocks inside the cube. Block-entity tiles",
                        "(chests, furnaces, spawners, signs) are NEVER destroyed regardless; barriers,",
                        "command blocks and hardness > max_hardness are also skipped.",
                        "Bedrock is governed by break_bedrock.")
                .define("destroy_blocks", true);
        ORBITAL_STRIKE_DESTROY_MODE = b.comment("How the ground is removed:",
                        "'layers' (default) — shaves the crater one horizontal slab at a time, top to",
                        "bottom, with a short pause between slabs: the beam visibly grinds downward",
                        "instead of punching straight to the bottom;",
                        "'cube' — deletes the whole box as fast as the per-tick budget allows;",
                        "'column' — the whole column from build limit down to the void.",
                        "The cannon and the lance ALWAYS pierce: they ignore this setting and dig a",
                        "column to the world floor (bedrock included when break_bedrock is on).",
                        "This setting only decides what gravity / storm / the satellite do.",
                        "Column mode is much heavier: radius 32 is ~1.6M positions, so it drops at the",
                        "same per-tick budget and takes ~20s to finish.")
                .define("destroy_mode", "layers");
        ORBITAL_STRIKE_LAYER_TICKS = b.comment("In 'layers' mode: ticks to pause after each horizontal slab is",
                        "removed (minimum 1). Default 2 lets you see the beam shaving down layer by layer.")
                .defineInRange("layer_ticks", 2, 0, 20);
        ORBITAL_STRIKE_FALL_TICKS = b.comment("Falling-beam length in ticks (20 = 1 s). 24 = 1.2 s by default;",
                        "shorter feels like a snap, longer lets you watch the beam crawl down from Y=320.")
                .defineInRange("fall_ticks", 24, 6, 60);
        ORBITAL_STRIKE_COOLDOWN = b.comment("Cooldown between strikes, in seconds. 0 = no cooldown at all",
                        "(spam the remote as fast as you can click it).")
                .defineInRange("cooldown", 0, 0, 600);
        ORBITAL_STRIKE_LOCK_TICKS = b.comment("Lock phase length in ticks (20 = 1 s). The beam then falls",
                        "for fall_ticks. Default 140 = 7 s of charge-up before the beam starts moving --",
                        "long enough to read the charge animation and to run for cover. Each strike",
                        "mode scales this (lance x1.35, singularity x1.25, storm x1.10).")
                .defineInRange("lock_ticks", 140, 20, 400);
        ORBITAL_STRIKE_MAX_HARDNESS = b.comment("Hardness ceiling for blocks that the strike may destroy.",
                        "Anything tougher is skipped (e.g. obsidian=50, ancient debris=50, end stone=3).")
                .defineInRange("max_hardness", 50.0D, 1.0D, 100.0D);
        ORBITAL_STRIKE_PROTECTED = b.comment("Extra block-id whitelist that the strike will NEVER destroy,",
                        "on top of the hard-coded bedrock / barrier / command-block / block-entity rules.",
                        "Format: \"modid:block_id\" (no '#').")
                .defineList("protected", List.<String>of(),
                        value -> value instanceof String);
        ORBITAL_STRIKE_CINEMATIC = b.comment("Pull the camera away from your eyes during the last second of the",
                        "lock phase, hold it far above the impact through the beam fall and the",
                        "collapsing crater (with a slow pan), then ease it back. Set false to keep",
                        "the camera on the player the whole time.")
                .define("cinematic_camera", true);
        ORBITAL_STRIKE_STATIC_CARRIERS = b.comment("[4.0.1] Use the old static 2.5D carrier plates instead of the",
                        "procedural 3D stage. False (default) = all six strikes use the animated 3D",
                        "ships (charging barrels, spinning radar, recoil, unfolding wings, flying",
                        "projectiles). Set true only on very weak clients or to bring the plates back.")
                .define("static_carrier_plates", false);
        ORBITAL_STRIKE_SCREEN_FX = b.comment("[4.0.2] Screen-space cinematic layer strength, in percent (0~100).",
                        "Drives radial speed lines, impact ink frames, chromatic edge split, lens flare",
                        "and colour grading; 0 disables the whole layer (useful for motion sickness).")
                .defineInRange("screen_fx", 100, 0, 100);
        ORBITAL_STRIKE_POST_FX = b.comment("[6.14] Multi-pass FBO post chain for the strike cinema:",
                        "bloom pyramid (5 down + 4 up), comic impact frames, zoom blur, chromatic split,",
                        "auto-exposure and colour grading. ON by default from 6.14 — it used to hide behind",
                        "post_shader_experimental=false, so the whole layered look never reached the screen.",
                        "It switches itself off permanently if the driver reports a GL error (watch the log for",
                        "[天陨] 后处理), and /orbitpost off is the instant runtime kill switch.",
                        "Set false to fall back to the 4.0.2 GUI-approximation layer (never goes black).")
                .define("post_cinema", true);
        ORBITAL_STRIKE_AUDIO = b.comment("[6.14] Strike sound design, sequenced like the reference pack:",
                        "the air is sucked out ~13 ticks before touchdown, the impact tick itself stays SILENT,",
                        "and the blast arrives late -- at 17 blocks/tick (the real speed of sound), so a far",
                        "strike flashes first and roars a second later. Uses vanilla recordings only.",
                        "Set false for a silent strike; the volume follows the Weather slider.")
                .define("strike_audio", true);
        ORBITAL_STRIKE_BEAM_ENABLED = b.comment("[5.1] Entity beam shader: the strike column drawn as a world-space",
                        "cylinder with the reference pack's four-band volumetric gradient (heart / hot / body /",
                        "deep), energy streaks, skin and haze. Applies to cinder / quarantine / black_rain.",
                        "Falls back to the old line-and-ring beam automatically if the driver cannot compile it.")
                .define("beam_shader", true);
        ORBITAL_STRIKE_SPACE_PASS = b.comment("[v6.0] Draw the space backdrop with a fullscreen raymarch pass",
                        "(galaxy panorama + lit planet + atmosphere) instead of the old billboard stage.",
                        "Turn it off if your GPU struggles; the old 3D stage comes back automatically.")
                .define("space_pass", true);
        ORBITAL_STRIKE_BLOOM = b.comment("[v6.0] Bloom pyramid over the strike post-processing",
                        "(5 downsample + 4 upsample levels, like the reference pack).",
                        "Turn it off if you see flicker or the picture washes out.")
                .define("bloom", true);
        ORBITAL_STRIKE_BREAK_BEDROCK = b.comment("Allow the strike to destroy bedrock (and only bedrock --",
                        "barriers, command blocks and block entities stay protected).",
                        "In column mode the beam digs all the way to the world floor, so this can",
                        "open a hole into the void. Set false to keep the old 'bedrock is forever' rule.")
                .define("break_bedrock", true);
        ORBITAL_STRIKE_DEFAULT_MODE = b.comment("Default strike mode for a remote that has never been switched:",
                        "cannon / lance / gravity / storm. Players cycle modes with sneak + right click")
                .define("default_mode", "cannon");
        ORBITAL_STRIKE_ALLOW_MODE_SWITCH = b.comment("Allow cycling strike modes with sneak + right click.",
                        "False = every remote stays on default_mode.")
                .define("allow_mode_switch", true);
        ORBITAL_STRIKE_BROADCAST_FILMS = b.comment("[v4.0 P3] Broadcast the cutscene to players near the impact",
                        "point. False = only the caster sees the film; everyone still sees the world effects.")
                .define("broadcast_films", true);
        ORBITAL_STRIKE_BROADCAST_RADIUS = b.comment("[v4.0 P3] How far from the impact point the cutscene is broadcast,",
                        "in blocks. Since 6.14 the camera window scales with the strike's own radius",
                        "(10x, 160 minimum), so this must be at least as large or distant players get the",
                        "world effects without the film that explains them.")
                .defineInRange("broadcast_radius", 900, 32, 2048);
        ORBITAL_STRIKE_MAX_CONCURRENT = b.comment("[v4.0 P3] How many strikes may be in flight at the same time.",
                        "Extra requests are refused (and told so) instead of stacking up.")
                .defineInRange("max_concurrent_strikes", 2, 1, 8);
        ORBITAL_STRIKE_BLOCK_BUDGET = b.comment("[v4.0 P3] Global block-change budget per tick across all strikes.",
                        "Lower it on weak servers; the crater then takes longer to finish.")
                .defineInRange("strike_block_budget", 4000, 500, 20000);
        ORBITAL_STRIKE_PARALLEL_CARVE = b.comment("[v5.2] Compute the crater's shape on worker threads.",
                        "The block writes still happen on the server thread, so this only changes who does the maths.",
                        "Turn it off if your server has very few CPU cores or you see chunk-loading stutter.")
                .define("parallel_carve", true);
        b.pop();

        // 「天陨指挥终端」：v4.0 的玩法闭环 —— 建造终端、装协议核心、充能、再用遥控器呼叫。
        b.comment("Skyfall Terminal (v4.0): the block that authorises and tunes orbital strikes.",
                        "Craft the terminal, place it, insert a protocol core (e.g. cinder), then stand",
                        "within terminal_range with the remote and right-click to call the strike down.")
                .push("skyfall_terminal");
        TERMINAL_REQUIRED = b.comment("Require a charged, unlocked terminal within terminal_range before a",
                        "strike can be called. False = the remote keeps the old 3.x behaviour (free-fire).")
                .define("terminal_required", true);
        TERMINAL_RANGE = b.comment("How close the player must stand to the terminal to call a strike, in blocks.",
                        "The terminal also has to be in the same dimension and loaded.")
                .defineInRange("terminal_range", 64, 8, 128);
        TERMINAL_CHARGE_SECONDS = b.comment("Seconds the terminal needs to recharge after each strike (0 = no",
                        "extra charge, only the protocol's own cooldown multiplier applies).")
                .defineInRange("terminal_charge_seconds", 60, 0, 600);
        TERMINAL_OWNER_ONLY = b.comment("Only the player who placed the terminal (and ops) may change its",
                        "settings or call strikes through it. False = anyone nearby may use it.")
                .define("terminal_owner_only", false);
        TERMINAL_RADIUS_MAX = b.comment("Upper limit of the terminal's radius slider, in blocks. The engine",
                        "caps radius at 96; the terminal intentionally stops lower by default.")
                .defineInRange("terminal_radius_max", 48, 4, 96);
        TERMINAL_CANCEL_ON_BREAK = b.comment("[v4.0 P3] Breaking a terminal aborts its pending strike (before the",
                        "FIRE phase) and refunds the terminal's charge. False = let the strike finish.")
                .define("cancel_on_break", true);
        TERMINAL_QUICK_CHARGE_ENABLED = b.comment("[v4.0 P3] Quick charge: right-click the terminal with the item below",
                        "to cut its cooldown short. Each use consumes one item.")
                .define("quick_charge_enabled", true);
        TERMINAL_QUICK_CHARGE_SECONDS = b.comment("[v4.0 P3] How many seconds of cooldown one quick-charge item removes.")
                .defineInRange("quick_charge_seconds", 15, 1, 120);
        TERMINAL_QUICK_CHARGE_ITEM = b.comment("[v4.0 P3] Item id used for quick charge (default: redstone block).",
                        "Example: \"minecraft:redstone_block\", \"minecraft:amethyst_shard\".")
                .define("quick_charge_item", "minecraft:redstone_block");
        b.pop();

        // v6.7.0：实时光照 / 增强爆炸 / 纹理增强（见类尾段同名注释）。
        b.comment("Realistic presentation (v6.7.0): lighting, explosions, textures. Client-visible,",
                        "server-authoritative toggles: the server decides, clients just render.")
                .push("realistic_fx");
        ENABLE_REALISTIC_LIGHTING = b.comment("Master switch for the lighting enhancements (light pollution tint,",
                        "light sampling). False = nothing below in lighting applies.")
                .define("lighting_enabled", true);
        ENABLE_LIGHT_POLLUTION = b.comment("Light pollution: at night, artificial light around you (torches,",
                        "bases) bleeds a faint warm haze into the fog and sky, the way a lit town",
                        "glows over dark countryside. Sampled from block light above the player,",
                        "fades in with night and out with dawn. Purely visual.")
                .define("light_pollution", true);
        ENHANCE_LIGHT_CONTRAST = b.comment("Slightly widen the day/night brightness curve so lit areas and",
                        "shadows read further apart. Only affects the mod's own ambient grading")
                .define("enhance_contrast", true);
        ENABLE_ENHANCED_EXPLOSIONS = b.comment("Enhanced explosions: an expanding shockwave ring, a bright",
                        "centre flash and camera shake for every explosion (TNT, creepers,",
                        "bomber zombies). The destruction itself stays vanilla.")
                .define("enhanced_explosions", true);
        ENABLE_ENHANCED_PARTICLES = b.comment("Explosion debris: smoke, flames and block-chip particles from",
                        "the blocks the blast actually destroyed. Needs enhanced_explosions.")
                .define("explosion_particles", true);
        ENABLE_TEXTURE_FILTERING = b.comment("Bilinear filtering on the mod's generated textures (scorch marks)",
                        "instead of nearest-neighbour. Vanilla textures are untouched.")
                .define("texture_filtering", true);
        ENABLE_ANISOTROPIC_FILTERING = b.comment("Placeholder: reserved for per-texture anisotropic filtering of",
                        "mod-generated textures. Currently a no-op (vanilla does not expose it).")
                .define("anisotropic_filtering", false);
        b.pop();

        b.comment("神话品质工具（Crafting Dead 的「神话」升级产物，本质是带着 cd_quality=mythic 的原版下界合金镐）",
                        "允许拆掉原版根本挖不动的方块 —— 基岩 / 屏障 / 命令方块 / 结构方块 / 末地传送门框架 ——",
                        "并把方块本体掉出来。CD 那句「Ignores game rules」只是 tooltip 文案，它自己没有任何",
                        "拆方块逻辑（已逐 class 核对过），所以这条完全由本模组实现。默认关闭的东西一个都不碰。")
                .push("mythic_tool");
        MYTHIC_TOOL_ENABLED = b.comment("总开关（默认开）。关掉之后神话镐与原版完全一致：基岩挖不动、不掉东西。")
                .define("enabled", true);
        MYTHIC_TOOL_MODE = b.comment("触发手感：",
                        "shatter = 对着目标方块右键一下，整块「星碎」炸开（默认；按住右键会走原版使用中，",
                        "所以带界面的方块 —— 命令方块 / 结构方块 —— 请用潜行+右键，免得抢了它的 GUI）。",
                        "mine = 按住左键钻，进度条由本模组自己算（1.20.1 的 Forge 没有开放「自定义破坏进度」，",
                        "原版 BlockState#getDestroyProgress 见到硬度 -1 直接返回 0，所以改挖掘速度这条路走不通），",
                        "钻满 mine_ticks 就碎，观感接近真挖矿。",
                        "both = 两种都开。")
                .define("mode", "shatter");
        MYTHIC_QUALITY_KEY = b.comment("判断「是不是神话品质」时读的 NBT 键名。CD 用的是 cd_quality",
                        "（QualityHelper.QUALITY_KEY）。换/加模组时改这里即可，不必等本模组更新。")
                .define("quality_key", "cd_quality");
        MYTHIC_QUALITY_VALUE = b.comment("该键等于此值（忽略大小写）时算神话品质。留空 = 只看键是否存在。")
                .define("quality_value", "mythic");
        MYTHIC_ACCEPT_MODEL_DATA = b.comment("也认 CustomModelData=15001（CD 的 applyMythicUpgrade 同时会写这个，",
                        "用来切神话模型）。关掉则只认上面的 NBT 键。")
                .define("accept_model_data", true);
        MYTHIC_EXTRA_TOOLS = b.comment("额外的「就算它是神话工具」物品 id（带不带 minecraft: 都行）。",
                        "给没有品质系统的模组用，例如 mythologicalbaltic 的镐子。")
                .defineList("extra_tools", List.of(), o -> o instanceof String);
        MYTHIC_BY_HARDNESS = b.comment("自动把所有「硬度为 -1」的方块纳入目标（默认开）。",
                        "这条就是「连其它模组的同类不可破坏方块也一起拆」的实现方式 —— 按硬度判定，",
                        "不用逐个方块登记。关掉则只认下面的 blocks 名单。")
                .define("by_hardness", true);
        MYTHIC_BLOCKS = b.comment("显式目标名单（与 by_hardness 取并集）。默认是原版那些「生存拿不到」的方块：",
                        "基岩 / 屏障 / 三种命令方块 / 结构方块 / 结构空位 / 拼图方块 / 光源 / 下界合金强化岩 /",
                        "终末传送门框架，外加 6.15.0 起按要求列入的终末传送门与折跃门。",
                        "信标不在名单里 —— 它硬度 3、生存本来就能做出来也本来就能挖，不需要这条特权。")
                .defineList("blocks", List.of("minecraft:bedrock", "minecraft:barrier",
                        "minecraft:command_block", "minecraft:chain_command_block",
                        "minecraft:repeating_command_block", "minecraft:structure_block",
                        "minecraft:structure_void", "minecraft:jigsaw", "minecraft:light",
                        "minecraft:reinforced_deepslate", "minecraft:end_portal_frame",
                        "minecraft:end_portal", "minecraft:end_gateway"),
                        o -> o instanceof String);
        MYTHIC_DENY = b.comment("永远不碰的黑名单（优先级最高，压过上面两条）。默认**空** ——",
                        "这两格末地门户以前在黑名单里（怕一次误触把回程路右键掉），6.15.0 起按维护者的要求",
                        "挪进上面的目标名单了，所以「哪些方块绝对不能拆」要自己往这里写。",
                        "提醒一句：终末传送门与折跃门在物品注册表里根本没有对应物品，拆掉就是消失、不掉任何东西；",
                        "而拆掉终末传送门之后，回家的那扇门要等下一次末影龙死亡才会重新生成。")
                .defineList("deny", List.of(),
                        o -> o instanceof String);
        MYTHIC_BLOCK_ENTITIES = b.comment("允许拆「带方块实体」的方块（命令方块、结构方块、信标……默认开）。",
                        "关掉的后果是这些一个都拆不动 —— 它们全是 EntityBlock。")
                .define("block_entities", true);
        MYTHIC_DROP_SELF = b.comment("战利品表什么都没给时，直接掉方块本体（基岩 / 屏障就是没有战利品表）。",
                        "关掉之后这些方块会「无声消失」，看着像 bug，所以默认开。容器类方块实体走战利品表，",
                        "内容物会被原样抄进掉出来的那份本体 NBT 里（潜影盒同款行为），所以不需要单独的开关。")
                .define("drop_self", true);
        MYTHIC_MINE_TICKS = b.comment("mine 模式钻一格要按住多少 tick（20 = 1 秒）。默认 24 tick。")
                .defineInRange("mine_ticks", 24, 2, 200);
        MYTHIC_COOLDOWN = b.comment("同一玩家两次破坏之间的最短间隔（tick）。默认 6 = 0.3 秒，",
                        "既是手感也是限速：shatter 模式下没有它，右键连点就能秒切一整层基岩。")
                .defineInRange("cooldown_ticks", 6, 0, 100);
        MYTHIC_RATE_LIMIT = b.comment("滑动限速：每 20 tick 最多拆几格（默认 8）。与冷却各管各的，",
                        "防的是「宏连点」和 mine 模式下的连续高速破坏。")
                .defineInRange("rate_limit", 8, 1, 64);
        MYTHIC_REACH = b.comment("服务端校验距离：目标方块中心超过这个距离就拒绝（默认 6.0，",
                        "原版生存挖掘距离约 4.5，这里给神话工具一点余量）。")
                .defineInRange("reach", 6.0D, 1.0D, 16.0D);
        MYTHIC_EFFECTS = b.comment("演出强度（0~200，默认 100）：碎屑数量、镜头震动、余烬与闪光都按它缩放。",
                        "0 = 只掉东西不放特效（眩晕/低配友好）。")
                .defineInRange("effects", 100, 0, 200);
        MYTHIC_SOUND = b.comment("拆成功时叠一层「崩裂」音（原版碎裂音照常播，这里加的是低频爆点与金属余响）。")
                .define("sound", true);
        b.pop();

        SPEC = b.build();
    }

    /**
     * 一次性配置迁移（2.0.0）：把轨道打击的前摇默认值从 80 tick（4 s）抬到 140 tick（7 s）。
     *
     * <p>同样的老问题：Forge 只写默认值、从不覆盖已存在的值。老实例的 toml 里写着
     * {@code lock_ticks = 80}，代码里改默认值对它们一点用都没有 —— 前摇还是 4 秒，
     * 而 2.0.0 的打击模式（长矛 ×1.35 等）本该建立在更长的前摇上。</p>
     *
     * <p>判定故意收窄：<b>只有恰好等于旧默认值 80</b> 才改。玩家自己填的 60 / 120 / 200 一律不动。</p>
     *
     * @return 改了什么（给日志用）；没改则 {@code null}
     */
    public static String migrateLegacyOrbitalLock() {
        if (ORBITAL_STRIKE_LOCK_TICKS.get() != 80) {
            return null;
        }
        ORBITAL_STRIKE_LOCK_TICKS.set(140);
        SPEC.save();
        return "orbital_strike.lock_ticks 80 → 140";
    }

    /**
     * 一次性配置迁移：把 1.1.76~1.1.83 那套 <b>Ollama 口径</b>写进磁盘的旧值换成 LM Studio 口径。
     *
     * <p>为什么非做不可：Forge 的配置文件<b>只写默认值、从不覆盖已经存在的值</b>（连越界值都只在
     * 读取时校正，文件里照旧写着越界的数）。所以从 1.1.84 把接线换成 LM Studio（1234/v1）之后，
     * 老实例的 {@code apocalypse_zombies-common.toml} 里仍然躺着
     * {@code endpoint = "http://127.0.0.1:11434"} 和 Ollama 形状的模型名
     * （{@code fableforge-ai/nexus-coder:q4_k_m}）—— 代码里改默认值对它们一点用都没有，
     * 表现就是「注释是新的、值是旧的」，她每次都回「连不上本地模型 http://127.0.0.1:11434」。</p>
     *
     * <p>判定故意收窄：只有<b>确实是那套旧默认值</b>才改写。用户自己填的地址（哪怕也带 11434、
     * 或是别人机器的 Ollama）形状对不上就不碰；模型名只认「旧默认那个」或「Ollama 的 {@code :量化标签}
     * 尾巴」，LM Studio 的 {@code 作者/模型} 名字一律不动。</p>
     *
     * <p>调用点：{@code ApocalypseZombies#onConfigLoaded} —— 配置读进内存之后才读得出值，
     * 在构造阶段读会抛 {@code Cannot get config value before config is loaded}。</p>
     *
     * @return 改了什么（给日志用的一行描述）；什么都没改则返回 {@code null}
     */
    public static String migrateLegacyAiConfig() {
        StringBuilder done = new StringBuilder();

        String raw = CAT_GIRL_AI_ENDPOINT.get();
        String norm = raw == null ? "" : raw.trim().toLowerCase(java.util.Locale.ROOT);
        while (norm.endsWith("/")) {
            norm = norm.substring(0, norm.length() - 1);
        }
        if (norm.equals("http://127.0.0.1:11434") || norm.equals("http://localhost:11434")
                || norm.equals("http://127.0.0.1:11434/api/chat") || norm.equals("http://localhost:11434/api/chat")
                || norm.equals("http://127.0.0.1:11434/api/generate") || norm.equals("http://localhost:11434/api/generate")) {
            CAT_GIRL_AI_ENDPOINT.set("http://127.0.0.1:1234/v1");
            done.append("endpoint ").append(raw).append(" → http://127.0.0.1:1234/v1");
        }

        String model = CAT_GIRL_AI_MODEL.get();
        if (model != null && isOllamaShapedModel(model.trim())) {
            CAT_GIRL_AI_MODEL.set("qwen3.5-4b-claude-4.6-opus-reasoning-distilled");
            if (done.length() > 0) {
                done.append("; ");
            }
            done.append("model ").append(model).append(" → qwen3.5-4b-claude-4.6-opus-reasoning-distilled");
        }

        if (done.length() == 0) {
            return null;
        }
        // 值改在内存里还不够：得让 Forge 把这份文件按新值重写，否则下次启动又是旧的。
        SPEC.save();
        return done.toString();
    }

    /** 旧默认模型名，以及 Ollama 惯用的量化标签尾巴（LM Studio 的 id 不长这样）。 */
    private static boolean isOllamaShapedModel(String model) {
        if (model.equals("fableforge-ai/nexus-coder:q4_k_m")) {
            return true;
        }
        int colon = model.lastIndexOf(':');
        if (colon < 0 || colon == model.length() - 1) {
            return false;
        }
        String tag = model.substring(colon + 1);
        return java.util.List.of("q4_k_m", "q4_k_s", "q4_0", "q4_1", "q5_k_m", "q5_k_s", "q5_0",
                "q6_k", "q8_0", "q3_k_m", "q3_k_s", "q2_k", "fp16", "f16", "latest").contains(tag);
    }

    private Config() {
    }
}
