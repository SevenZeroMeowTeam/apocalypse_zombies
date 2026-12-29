package com.apocalypse.zombies.entity.worker;

import com.apocalypse.zombies.entity.CatGirlStation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.function.Predicate;

/**
 * 「会干活的人形同伴」的公共契约。
 *
 * <p>为什么要抽这一层：猫耳娘（{@code CatGirlEntity extends TamableAnimal}）和银铃
 * （{@code SilverBellEntity extends PathfinderMob}）没有共同的父类可以挂逻辑 —— 一个要占
 * 玩家的宠物栏、一个刻意不占。所以走组合：{@code entity/ai/} 下那批干活的目标、制作引擎
 * {@link com.apocalypse.zombies.entity.CatGirlCrafting}、掉落回收
 * {@link com.apocalypse.zombies.entity.CatGirlHarvest}、工作方块查找
 * {@link com.apocalypse.zombies.entity.CatGirlStation} 全部只认这个接口，
 * 谁想干活就实现它。和 {@code EliteAbilityDriver.Hooks} 是同一个路子
 * （僵尸线和骷髅线也共用不了父类）。</p>
 *
 * <p>泛型写法统一为 {@code <T extends Mob & WorkerHost>}：目标类既要本接口的干活状态，
 * 也要原版 {@code Mob} 的导航 / 感知 / 位置，Java 只能用类型参数的交叉边界表达这一点
 * （原版 {@code RangedBowAttackGoal<T>} 同理）。</p>
 *
 * <p>常量与 {@link Job} 枚举声明在这里，实现类会**继承**成员类型与常量，
 * 因此老代码里的 {@code CatGirlEntity.Job.MINE}、{@code CatGirlEntity.ACTION_CHOP}
 * 这类写法照旧编译，不需要逐站点改写。</p>
 *
 * <p>存档兼容：每个实现类自己决定 NBT 键名（猫耳娘沿用 {@code CatGirlJob} /
 * {@code CatGirlGoods} 那一套），本接口不参与序列化。</p>
 */
public interface WorkerHost {

    // ------------------------------------------------------------ 库存容量

    /** 快捷栏性质的那几格：界面里最下面一行，存档里槽位 0–8。 */
    public static final int GOODS_HOTBAR = 9;

    /** 背包格数：界面上面三行，存档里槽位 9–35。 */
    public static final int GOODS_BACKPACK = 27;

    /**
     * 自带库存总格数（{@code GOODS_HOTBAR + GOODS_BACKPACK}）。
     *
     * <p>老存档只有下面那 9 格有内容，多出来的 27 格读档时自然是空的，不需要迁移。</p>
     */
    public static final int GOODS_SIZE = GOODS_HOTBAR + GOODS_BACKPACK;

    // ------------------------------------------------------------ action 通道取值

    int ACTION_NONE = 0;
    int ACTION_EQUIP = 1;
    int ACTION_ATTACK = 2;
    int ACTION_CHOP = 3;
    int ACTION_MINE = 4;
    int ACTION_HURT = 5;

    // ------------------------------------------------------------ 工种

    /** 玩家下达的任务。空手右键循环切换。 */
    enum Job {
        FOLLOW,
        LUMBER,
        MINE,
        FIGHT;

        public Job next() {
            return values()[(this.ordinal() + 1) % values().length];
        }

        /** 语言文件里的模式名键，如 {@code cat_girl.job.lumber}。 */
        public String langKey() {
            return "cat_girl.job." + this.name().toLowerCase(java.util.Locale.ROOT);
        }

        /** 换载体时命名空间不同（银铃是 {@code silver_bell.job.mine}），前缀由调用方给。 */
        public String langKey(String namespace) {
            return namespace + ".job." + this.name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    // ------------------------------------------------------------ 干活状态

    Job getJob();

    void setJob(Job job);

    /**
     * 玩家亲自切的工种（给工具 / 右键 / 命令）：自主决策立刻让位。
     *
     * <p>不做这个「玩家说了算就停自动」的处理，刚指派完的活会被自主目标在两秒内改回去。</p>
     */
    void applyPlayerJob(Job job);

    /** 自主挑活是否还开着（关掉之后只听玩家的）。 */
    boolean isAutoJob();

    /** 开 / 关自主挑活（{@code /apocalypse catgirl auto} 走这条）。 */
    void setAutoJob(boolean auto);

    /** 当前动作（{@link #ACTION_NONE} … {@link #ACTION_HURT}），客户端靠它选剪辑。 */
    int getAction();

    /** 服务端设置动作，ticks 到点自动回 {@link #ACTION_NONE}。 */
    void setAction(int action, int ticks);

    /** 劳作循环用：只要还在干活就每 tick 续上，不写结束时间。 */
    void holdAction(int action);

    // ------------------------------------------------------------ 干活开关（各读各的配置段）

    /**
     * 这条线的载体要不要干活。关掉＝劳作目标全部立刻停，只剩跟队与自卫。
     *
     * <p>为什么要这么一层：{@code cat_girl.*} 里有三十多个「怎么干」的数值参数
     * （工作半径、砍/挖耗时、探矿、搭桥、清路、容器……），两条载体<b>共用同一套</b>；
     * 而「这条线开不开」必须各自能关，否则玩家想停掉银铃就得把猫耳娘的功能一起关掉。</p>
     */
    boolean workerEnabled();

    /** 缔约之后要不要跟着人走（银铃用 {@code WorkerFollowGoal}，猫耳娘走原版跟班那条）。 */
    boolean followEnabled();

    /** 自主挑活（{@code CatGirlNeedGoal}）：按背包和周围环境自己决定干什么。 */
    boolean autoJobEnabled();

    /** 捡地上的掉落物进自己库存。 */
    boolean pickupEnabled();

    /** 按工种自动换主手工具 + 自动穿盔甲。 */
    boolean autoEquipEnabled();

    /** 装备不吃耐久（每 20 tick 修满）。 */
    boolean noDurabilityEnabled();

    /** 缺材料时她自己动手合成。 */
    boolean autoCraftEnabled();

    /** 有矿石 + 有燃料就烧一炉。 */
    boolean smeltEnabled();

    /**
     * 把自己用不上的成品朝缔约的人扔过去（{@code WorkerBrain#giveBackSurplus}）。
     *
     * <p>只递「同类里更差的那件」，材料一律不动 —— 她做装备要靠材料，递出去就是拆自己的台。
     * 绑了储物点时这条不生效，多余成品归 {@code CatGirlContainerGoal} 管。</p>
     */
    boolean giveBackEnabled();

    /** 已经认定、当前正在用的工作方块是否还在（4 格内且方块没被拆走）。 */
    boolean isAtStation(CatGirlStation.Kind kind);

    /** 认定一个工作方块，ticks 内有效（走开 / 到期作废）。 */
    void setStation(BlockPos pos, int ticks);

    /** 就近找工作方块（带扫描缓存，一次查询同时服务 Goal 与制作门槛）。 */
    BlockPos stationNear(CatGirlStation.Kind kind, int radius);

    // ------------------------------------------------------------ 主人 / 羁绊

    /**
     * 她在服务的人；没绑返回 null（未绑定时不跟队、不干活、不交付）。
     *
     * <p>为什么不叫 getOwner()：猫耳娘那边 {@code TamableAnimal#getOwner()} 已经占了这个
     * 名字，接口再声明一个同名方法，覆写关系在 1.20.1 的映射下判不成（javac 报
     * 「CatGirlEntity 不是抽象的，未覆盖 WorkerHost 中的抽象方法 getOwner()」），
     * 还会把调用方的 {@code getOwner() instanceof Player} 看成多余向下转型。换个名字，
     * 两个载体各自转给自己的主人来源，猫耳娘一行原有逻辑都不用动。</p>
     */
    LivingEntity workerOwner();

    /**
     * 从地上那堆物品里扣掉 {@code count} 件（顺带走原版那声拾取音）。
     *
     * <p>为什么要经这一手：{@code Mob#take(Entity, int)} 是 protected 的，
     * {@link WorkerBrain} 不在 {@code net.minecraft.world.entity} 包里，叫不到它。
     * 实体自己实现成 {@code this.take(entity, count)} 就行。</p>
     */
    void takeFromGround(net.minecraft.world.entity.item.ItemEntity entity, int count);

    /** 是否已经和某个玩家绑定。猫耳娘＝原版驯服，银铃＝喂出契约。 */
    boolean isBonded();

    // ------------------------------------------------------------ 库存读写

    SimpleContainer getGoods();

    /** 按条件从库存里取走一件（真扣掉）；放工作方块用。 */
    boolean consumeOneMatching(Predicate<ItemStack> want);

    /** 按条件从库存里取出一件（真取走，取最合适的那件）；换工具用。 */
    ItemStack takeBestFor(Predicate<ItemStack> want);

    /** 库存里有没有符合条件的（只看不动）。 */
    boolean hasGoodsMatching(Predicate<ItemStack> want);

    /** 手里有没有东西（决定 idle/walk 还是 idle_hold/walk_hold）。 */
    boolean isHoldingAnything();

    /** 库存里有多少支箭（放箭与「箭袋空了」提示都用它）。 */
    int countArrows();

    // ------------------------------------------------------------ 储物点 / 挖掘订单

    /** 绑定的储物容器（没绑返回 null；未绑定时一个容器都不碰）。 */
    BlockPos getStorage();

    void setStorage(BlockPos pos);

    boolean hasMineOrder();

    Block getMineOrderBlock();

    int getMineOrderLeft();

    /** 下单：去挖 {@code count} 块 {@code block}，同时切到挖矿工种。 */
    void orderMine(Block block, int count);

    void clearMineOrder();

    boolean matchesMineOrder(BlockState state);

    /** 记一块订单产出；挖满清订单并回主人一句。 */
    void minedOne(BlockState state);

    // ------------------------------------------------------------ 破坏与交付

    /** 超过这个距离就别朝人扔了（东西会飞半个屏幕），调用方回玩家一句「太远了」。 */
    int THROW_MAX_DIST = 16;

    /** 砸开挡路的方块，产物按该方块该用的工具决定，回收进库存。 */
    void harvestBlockHard(BlockPos pos, boolean axeLike);

    /** 工资产出：优先塞进库存，塞不下才掉在 {@code where}。 */
    void storeOrDrop(List<ItemStack> stacks, BlockPos where);

    /**
     * 把成品朝某人扔过去（制作完交付给玩家、或者远程投递）。
     *
     * @param target 接东西的人；null 表示扔在脚下
     * @param stack  要扔的成品（内部不扣耐久，调用方负责已从库存扣除）
     */
    void throwToPlayer(Player target, ItemStack stack);

    /** 交易菜单用的催肥粒子（钱不够时的反馈）。 */
    void angryParticles();

    /**
     * 语言键命名空间（{@code "cat_girl"} / {@code "silver_bell"}）。
     *
     * <p>工作台界面、下单提示、工种名都按载体命名空间取词条 —— 同一张菜单两边共用，
     * 提示语却得说「银铃」而不是「猫耳娘」，所以这个值必须由宿主给。</p>
     */
    String langNamespace();

    // ------------------------------------------------------------ 原版透传（给命令层 / AI 层）

    /**
     * 下面这几个本来就是 {@code Mob} / {@code LivingEntity} 上的公开方法，声明在这里
     * 不需要任何实现 —— 两个载体都从原版继承到了。
     *
     * <p>为什么要显式声明：命令层（{@code ApocalypseCommand}）和 AI 层要在<b>非泛型</b>位置
     * 上拿「最近的那位」，而 Java 不允许把 {@code Mob & WorkerHost} 写成字段或参数类型
     * （只能写成类型参数的边界）。有这几个透传，命令就能用一个 {@code WorkerHost} 变量
     * 问出她的位置和血量，不必为每条命令再套一层泛型方法。</p>
     */
    Level level();

    BlockPos blockPosition();

    float getHealth();

    float getMaxHealth();

    /**
     * 她在游戏里叫什么（{@code [猫耳娘] / [银铃]} 这类聊天前缀用）。
     *
     * <p>不用 {@code getDisplayName().getString()}：那是个 translatable 组件，服务端上
     * {@code getString()} 取回的是语言键本身（服务端没有客户端那套语言表），聊天前缀会变成
     * {@code entity.apocalypse_zombies.silver_bell}。AI 层这几句话本来就是硬编码中文，名字照旧写死。</p>
     */
    String workerName();

    /**
     * 背包塞不塞得下（往库存收东西前先问一句）。
     *
     * @param stack 想收的东西
     * @return 塞得下（含部分塞得下）返回 true
     */
    default boolean goodsHasRoomFor(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return !this.getGoods().canAddItem(stack);
    }

    /**
     * 库存里同类物品的剩余空间（用于「还能捡多少」）。
     *
     * @param stack 参照物
     * @return 还能塞进几件
     */
    default int goodsFreeSpaceFor(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        int free = 0;
        SimpleContainer goods = this.getGoods();
        for (int i = 0; i < goods.getContainerSize(); i++) {
            ItemStack slot = goods.getItem(i);
            if (slot.isEmpty()) {
                free += stack.getMaxStackSize();
            } else if (ItemStack.isSameItemSameTags(slot, stack)) {
                free += Math.max(0, slot.getMaxStackSize() - slot.getCount());
            }
        }
        return free;
    }

    /**
     * 从库存里取出 {@code count} 件同类物品（真扣掉），用于给玩家补料 / 往容器放回。
     *
     * @param item 目标物品（按物品本身比对，不看 NBT）
     * @param count 想取几件
     * @return 取出的堆（可能少于 {@code count}，一件都没有时为空堆）
     */
    default ItemStack takeFromGoods(Item item, int count) {
        if (item == null || count <= 0) {
            return ItemStack.EMPTY;
        }
        SimpleContainer goods = this.getGoods();
        for (int i = 0; i < goods.getContainerSize(); i++) {
            ItemStack slot = goods.getItem(i);
            if (slot.isEmpty() || !slot.is(item)) {
                continue;
            }
            return goods.removeItem(i, Math.min(count, slot.getCount()));
        }
        return ItemStack.EMPTY;
    }
}
