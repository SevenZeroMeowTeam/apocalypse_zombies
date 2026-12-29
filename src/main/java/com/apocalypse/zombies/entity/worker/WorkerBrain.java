package com.apocalypse.zombies.entity.worker;

import com.apocalypse.zombies.entity.CatGirlCrafting;
import com.apocalypse.zombies.entity.CatGirlHarvest;
import com.apocalypse.zombies.entity.CatGirlStation;
import com.apocalypse.zombies.util.RLs;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TieredItem;
import net.minecraft.tags.ItemTags;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Predicate;

/**
 * 干活同伴的共用「身体记忆」—— 库存、换装、拾取、储物点、一键挖掘订单、工作方块认定。
 *
 * <p>为什么是组合而不是父类：猫耳娘是 {@code TamableAnimal}（要占玩家宠物栏），银铃是
 * {@code PathfinderMob}（刻意不占，见 {@code SilverBellEntity} 的类注释）。Java 单继承，
 * 两边共用的实现只能放进一个被两边持有的对象里 —— 和本模组
 * {@code EliteAbilityDriver.Hooks} 是同一个套路。</p>
 *
 * <p>状态归属划分：<b>工种与动作</b>留在实体自己身上（它们是同步数据
 * {@code EntityDataAccessor}，{@code defineId} 必须按实体类注册，搬不进普通对象）；
 * <b>库存与装备维护、订单、储物点、站台认定</b>全在这里（纯服务端逻辑，没有同步需求）。
 * 于是 {@link WorkerHost} 的 {@code getJob/setJob/getAction/setAction} 仍然由实体实现，
 * 本类只通过 {@code host} 读它们。</p>
 *
 * <p>存档兼容：NBT 键名由 {@link Keys} 给。猫耳娘沿用 {@code CatGirlGoods} 那一套原名，
 * 老档读出来一模一样；银铃用自己的前缀，互不干扰。</p>
 *
 * @param <W> 宿主类型，需要同时是 {@code Mob}（导航、掉落、挥手的）和 {@link WorkerHost}
 */
public final class WorkerBrain<W extends Mob & WorkerHost> {

    /** 盔甲四个槽（她自己穿）。 */
    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    /** 日常维护（换装 / 修耐久 / 自制品）的节拍。 */
    private static final int MAINTAIN_PERIOD = 20;

    /** 拾取扫描的节拍（比维护快得多：掉落物会在几 tick 内被刷走）。 */
    private static final int PICKUP_PERIOD = 5;

    /**
     * 交付节拍（tick）。一件一次、隔两秒 —— 连着扔会像把背包倒扣在玩家头上，
     * 也容易被抛物线甩到方块缝里捡不回来。
     */
    private static final int GIVE_BACK_PERIOD = 40;

    /** 够不着就别扔了（她扔的是抛物线，不是制导）。 */
    private static final double GIVE_BACK_DIST_SQ =
            (double) WorkerHost.THROW_MAX_DIST * WorkerHost.THROW_MAX_DIST;

    /**
     * 主手成品按类比对：同类只留最趁手的一件，其余算多余。
     *
     * <p>按「类」而不是按「物品」比：她手里那把钻石斧和库存里的木斧是同一件事的两档，
     * 递出去的应该是木斧；两把一模一样的石镐则递第二把。</p>
     */
    private static final List<Predicate<ItemStack>> TOOL_KINDS = List.of(
            s -> s.is(ItemTags.AXES),
            s -> s.is(ItemTags.PICKAXES),
            s -> s.is(ItemTags.SWORDS),
            s -> s.is(Items.BOW) || s.is(Items.CROSSBOW));

    /** 站台扫描缓存的有效期：Goal 的 canUse 每 tick 都可能问一遍，不能每次都扫方块。 */
    private static final long STATION_SCAN_TTL = 60L;

    /**
     * NBT 键名与前缀。
     *
     * @param nbt NBT 键前缀（{@code "CatGirl"} → {@code CatGirlGoods}）
     * @param lang 语言键命名空间（{@code "cat_girl"} → {@code cat_girl.mine.done}）
     */
    public record Keys(String nbt, String lang) {

        public String job() {
            return this.nbt + "Job";
        }

        public String goods() {
            return this.nbt + "Goods";
        }

        public String autoJob() {
            return this.nbt + "AutoJob";
        }

        public String chest() {
            return this.nbt + "Chest";
        }

        public String mineBlock() {
            return this.nbt + "MineBlock";
        }

        public String mineLeft() {
            return this.nbt + "MineLeft";
        }

        /** 工种名键，如 {@code cat_girl.job.lumber}。 */
        public String jobKey(WorkerHost.Job job) {
            return job.langKey(this.lang);
        }
    }

    private final W host;
    private final Keys keys;
    private final SimpleContainer goods = new SimpleContainer(WorkerHost.GOODS_SIZE);

    private int maintenanceTicks = MAINTAIN_PERIOD;
    private int pickupTicks = PICKUP_PERIOD;
    /** 交付倒计时。 */
    private int giveBackTicks = GIVE_BACK_PERIOD;

    /** 当前动作还剩多少 tick；服务端倒计时，到点回 NONE。 */
    private int actionTicks;

    /** 自主模式：按背包与周围环境自己挑活干。玩家手动切过就关。 */
    private boolean autoJob = true;

    /** 储物点（主人绑定的容器）；null = 没绑，一个容器都不碰。 */
    private BlockPos storage;

    /** 一键挖掘的目标方块（null = 没订单）。 */
    private Block mineOrderBlock;
    /** 一键挖掘还差几块。 */
    private int mineOrderLeft;

    /** 当前认定的工作方块（走过去或自己放好之后写进来）。 */
    private BlockPos stationPos;
    private int stationTicksLeft;
    /** 就近找站台的扫描缓存。 */
    private CatGirlStation.Kind stationScanKind;
    private long stationScanAt = -1000L;
    private BlockPos stationScanHit;

    /**
     * @param host 宿主实体（构造期只存引用，不回叫宿主 —— 宿主的字段这时还没初始化完）
     * @param keys NBT 键前缀与语言键命名空间
     */
    public WorkerBrain(W host, Keys keys) {
        this.host = host;
        this.keys = keys;
    }

    // ------------------------------------------------------------ action 通道计时

    /** 实体 {@code tick()} 里调：动作倒计时到点回 {@link WorkerHost#ACTION_NONE}。 */
    public void tickAction() {
        if (this.actionTicks > 0) {
            this.actionTicks--;
            if (this.actionTicks == 0 && this.host.getAction() != WorkerHost.ACTION_NONE) {
                this.host.setAction(WorkerHost.ACTION_NONE, 0);
            }
        }
    }

    /** 服务端设置动作时同步倒计时（实体的 {@code setAction} 实现里调）。 */
    public void noteActionSet(int ticks) {
        this.actionTicks = Math.max(0, ticks);
    }

    /** 劳作循环续期用（实体的 {@code holdAction} 实现里调）。 */
    public void noteActionHeld() {
        this.actionTicks = 5;
    }

    // ------------------------------------------------------------ 一次 aiStep 的共用维护

    /**
     * 拾取 + 交付 + 每 {@value #MAINTAIN_PERIOD} tick 一轮的换装 / 修耐久 / 自己造。
     *
     * <p>开关全部现问宿主（猫耳娘读 {@code cat_girl.*}，银铃读 {@code silver_bell.*}），
     * 本类不碰 {@code Config}，免得两边的配置互相串味；「怎么干」的数值参数则两条线共用，
     * 见 {@link WorkerHost#workerEnabled()} 的说明。
     * 顺序照旧：拾取每 tick 有机会跑，交付每 {@value #GIVE_BACK_PERIOD} tick 递一件，维护到点才跑，
     * 制作排在维护之后 —— 也就是每 20 tick 才试一次自制。</p>
     */
    public void aiStep() {
        if (this.host.pickupEnabled()) {
            this.pickupNearby();
        }
        if (--this.giveBackTicks <= 0) {
            this.giveBackTicks = GIVE_BACK_PERIOD;
            this.giveBackSurplus();
        }
        if (--this.maintenanceTicks > 0) {
            return;
        }
        this.maintenanceTicks = MAINTAIN_PERIOD;
        if (this.host.noDurabilityEnabled()) {
            this.keepGearPristine();
        }
        if (this.host.autoEquipEnabled()) {
            this.ensureMainHand(this.host.getJob());
            this.ensureArmor();
        }
        if (this.host.level() instanceof ServerLevel server) {
            CatGirlCrafting.tick(this.host, server);
        }
    }

    // ------------------------------------------------------------ 库存

    public SimpleContainer getGoods() {
        return this.goods;
    }

    /** 按条件从库存里取走一件（真扣掉）；放工作方块用。 */
    public boolean consumeOneMatching(Predicate<ItemStack> want) {
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack s = this.goods.getItem(i);
            if (!s.isEmpty() && want.test(s)) {
                this.goods.removeItem(i, 1);
                return true;
            }
        }
        return false;
    }

    /** 按条件从库存里取出一件（真取走，取最合适的那件）；换工具用。 */
    public ItemStack takeBestFor(Predicate<ItemStack> want) {
        int bestIdx = -1;
        int best = -1;
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack s = this.goods.getItem(i);
            if (s.isEmpty() || !want.test(s)) {
                continue;
            }
            int rank = gearRank(s);
            if (rank > best) {
                best = rank;
                bestIdx = i;
            }
        }
        return bestIdx < 0 ? ItemStack.EMPTY : this.goods.removeItem(bestIdx, 1);
    }

    /** 库存里有没有符合条件的（只看不动）。 */
    public boolean hasGoodsMatching(Predicate<ItemStack> want) {
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack s = this.goods.getItem(i);
            if (!s.isEmpty() && want.test(s)) {
                return true;
            }
        }
        return false;
    }

    /** 库存里同类物品的剩余容量（空槽按整组计）。 */
    public int freeSpaceFor(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        int free = 0;
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack s = this.goods.getItem(i);
            if (s.isEmpty()) {
                free += stack.getMaxStackSize();
            } else if (ItemStack.isSameItemSameTags(s, stack)) {
                free += Math.max(0, s.getMaxStackSize() - s.getCount());
            }
        }
        return free;
    }

    /** 塞得下多少收多少，返回没塞进去的部分（调用方决定是掉地上还是留在原地）。 */
    public ItemStack absorb(ItemStack stack) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack leftover = this.goods.addItem(stack.copy());
        this.goods.setChanged();
        return leftover;
    }

    /** 从库存里取出某物品最多 {@code count} 件（真扣掉）；给玩家补料、往容器放回都用它。 */
    public ItemStack takeItem(net.minecraft.world.item.Item item, int count) {
        if (item == null || count <= 0) {
            return ItemStack.EMPTY;
        }
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack s = this.goods.getItem(i);
            if (s.isEmpty() || !s.is(item)) {
                continue;
            }
            return this.goods.removeItem(i, Math.min(count, s.getCount()));
        }
        return ItemStack.EMPTY;
    }

    /** 库存里有多少件这种东西（按物品本身计，不看 NBT）。 */
    public int countItem(net.minecraft.world.item.Item item) {
        if (item == null) {
            return 0;
        }
        int total = 0;
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack s = this.goods.getItem(i);
            if (s.is(item)) {
                total += s.getCount();
            }
        }
        return total;
    }

    /** 她库存里有多少支箭（放箭与「箭袋空了」提示都用它）。 */
    public int countArrows() {
        int n = 0;
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack s = this.goods.getItem(i);
            if (s.is(Items.ARROW) || s.is(Items.SPECTRAL_ARROW) || s.is(Items.TIPPED_ARROW)) {
                n += s.getCount();
            }
        }
        return n;
    }

    /** 手里有没有东西（决定 idle/walk 还是 idle_hold/walk_hold）。 */
    public boolean isHoldingAnything() {
        return !this.host.getMainHandItem().isEmpty();
    }

    // ------------------------------------------------------------ 拾取

    /** 不用原版那套（它要 mobGriefing 开着）：自己扫身边 1.5 格捡。 */
    private void pickupNearby() {
        if (--this.pickupTicks > 0) {
            return;
        }
        this.pickupTicks = PICKUP_PERIOD;
        AABB box = this.host.getBoundingBox().inflate(1.5D, 0.5D, 1.5D);
        for (ItemEntity item : this.host.level().getEntitiesOfClass(ItemEntity.class, box)) {
            if (item.isRemoved() || item.hasPickUpDelay() || item.getItem().isEmpty()) {
                continue;
            }
            if (this.goodsAccepts(item.getItem())) {
                this.pickUp(item);
            }
        }
    }

    /** 库存里有没有这格位置收得下这件东西。 */
    public boolean goodsAccepts(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack s = this.goods.getItem(i);
            if (s.isEmpty()) {
                return true;
            }
            if (ItemStack.isSameItemSameTags(s, stack) && s.getCount() < s.getMaxStackSize()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把掉落物收进库存。
     *
     * <p>{@code setPickUpDelay} 之后原版不会再自动吸，所以这里自己决定收几件；
     * 一件也塞不下就整个不动它 —— 半收半留会让那堆物品在原地抖动个没完。</p>
     *
     * <p>{@link Mob#take} 是 protected，本类叫不到，所以「扣几件」由宿主实体自己做完，
     * 这里只负责塞进库存并返回剩余。</p>
     */
    public void pickUp(ItemEntity entity) {
        ItemStack stack = entity.getItem();
        int before = stack.getCount();
        ItemStack leftover = this.absorb(stack);
        if (leftover.getCount() == before) {
            return; // 一点也塞不进去，别动它
        }
        // take() 里带原版那声拾取音，并且它自己会 shrink，所以下面 setCount 只是兜住边界
        this.host.takeFromGround(entity, leftover.getCount());
        stack.setCount(leftover.getCount());
        if (stack.isEmpty()) {
            entity.discard();
        }
    }

    // ------------------------------------------------------------ 按工种换装

    /** 工具打分：先看材质等级（木/金 0 < 石 1 < 铁 2 < 钻 3 < 下界 4），再看耐久上限。 */
    private static int gearRank(ItemStack stack) {
        int tier = stack.getItem() instanceof TieredItem tiered ? tiered.getTier().getLevel() : 0;
        return tier * 10000 + stack.getMaxDamage();
    }

    /** 从库存里取出一件指定物品（真取走）。 */
    private ItemStack takeFirst(net.minecraft.world.item.Item... items) {
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack s = this.goods.getItem(i);
            if (s.isEmpty()) {
                continue;
            }
            for (net.minecraft.world.item.Item item : items) {
                if (s.is(item)) {
                    return this.goods.removeItem(i, 1);
                }
            }
        }
        return ItemStack.EMPTY;
    }

    /** 从库存里取出一把最合适的（真取走，不是复制）。 */
    private ItemStack takeBest(Predicate<ItemStack> isKind) {
        int bestIdx = -1;
        int best = -1;
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack s = this.goods.getItem(i);
            if (s.isEmpty() || !isKind.test(s)) {
                continue;
            }
            int rank = gearRank(s);
            if (rank > best) {
                best = rank;
                bestIdx = i;
            }
        }
        return bestIdx < 0 ? ItemStack.EMPTY : this.goods.removeItem(bestIdx, 1);
    }

    /**
     * 工具即指令：给她什么工具，她就干什么活（两条载体共用这套判据）。
     *
     * <p>斧子 → 伐木、镐子 → 挖矿、剑/弓/弩 → 打怪。其它工具（锹/锄）与自定义武器只换装不换工种，
     * 返回 {@code null} 表示「保持她现在的活」。</p>
     *
     * <p>判断走原版物品标签，所以模组里带相应标签的斧/镐同样认；剑/弓则按物品本身认。</p>
     */
    public static WorkerHost.Job jobForTool(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        if (stack.is(ItemTags.AXES)) {
            return WorkerHost.Job.LUMBER;
        }
        if (stack.is(ItemTags.PICKAXES)) {
            return WorkerHost.Job.MINE;
        }
        if (stack.is(ItemTags.SWORDS) || stack.is(Items.BOW) || stack.is(Items.CROSSBOW)) {
            return WorkerHost.Job.FIGHT;
        }
        return null;
    }

    /** 工具或武器：原版四大工具 + 剑的标签，外加「带攻击伤害属性」的自定义物品（模组武器）。 */
    public static boolean isToolOrWeapon(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.PICKAXES)
                || stack.is(ItemTags.SHOVELS) || stack.is(ItemTags.HOES)) {
            return true;
        }
        return stack.getAttributeModifiers(EquipmentSlot.MAINHAND)
                .containsKey(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
    }

    /**
     * 按工种换手：伐木拿斧、挖矿拿镐、打怪先剑后弓弩，跟随就空手。
     *
     * <p>手上已经是对的就不动 —— 玩家刚塞给她的斧子比库存里的石斧还旧也得认，
     * 不然玩家给的东西会被她换回库存，等于抢玩家的活。</p>
     */
    public void ensureMainHand(WorkerHost.Job job) {
        ItemStack held = this.host.getMainHandItem();
        ItemStack want;
        switch (job) {
            case LUMBER -> {
                if (held.is(ItemTags.AXES)) {
                    return; // 手上就是斧子（比如玩家刚给她的），别动
                }
                want = this.takeBest(s -> s.is(ItemTags.AXES));
            }
            case MINE -> {
                if (held.is(ItemTags.PICKAXES)) {
                    return;
                }
                want = this.takeBest(s -> s.is(ItemTags.PICKAXES));
            }
            case FIGHT -> {
                if (held.is(ItemTags.SWORDS)) {
                    return;
                }
                want = this.takeBest(s -> s.is(ItemTags.SWORDS));
                if (want.isEmpty()) {
                    if ((held.is(Items.BOW) || held.is(Items.CROSSBOW)) && this.countArrows() > 0) {
                        return; // 没剑但有弓且有箭，就这么打
                    }
                    want = this.takeFirst(Items.BOW, Items.CROSSBOW);
                }
            }
            default -> want = ItemStack.EMPTY; // 跟随 / 没事干：收起工具
        }
        this.equipMainHand(held, want);
    }

    /** 换手落地：换下来的收回库存，不丢。 */
    private void equipMainHand(ItemStack held, ItemStack want) {
        if (ItemStack.isSameItemSameTags(held, want)) {
            return;
        }
        if (!held.isEmpty()) {
            this.goods.addItem(held.copy()); // 换下来的收回库存，不丢
        }
        this.host.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        if (!want.isEmpty()) {
            this.host.setItemSlot(EquipmentSlot.MAINHAND, want);
        }
    }

    /** 手上放一件东西（给工具 / 交订单产物），原来的收回库存。 */
    public void holdInMainHand(ItemStack stack) {
        ItemStack held = this.host.getMainHandItem();
        if (!held.isEmpty()) {
            this.goods.addItem(held.copy());
        }
        this.host.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        if (!stack.isEmpty()) {
            this.host.setItemSlot(EquipmentSlot.MAINHAND, stack);
        }
    }

    private static int armorValue(ItemStack stack) {
        return stack.getItem() instanceof ArmorItem armor ? armor.getDefense() : -1;
    }

    /** 库存里有更好的盔甲就换上（换下来的回库存）。 */
    public void ensureArmor() {
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack worn = this.host.getItemBySlot(slot);
            int bestIdx = -1;
            int best = armorValue(worn);
            for (int i = 0; i < this.goods.getContainerSize(); i++) {
                ItemStack s = this.goods.getItem(i);
                if (s.isEmpty() || !(s.getItem() instanceof ArmorItem armor)) {
                    continue;
                }
                if (armor.getEquipmentSlot() != slot) {
                    continue;
                }
                if (armorValue(s) > best) {
                    best = armorValue(s);
                    bestIdx = i;
                }
            }
            if (bestIdx < 0) {
                continue;
            }
            ItemStack take = this.goods.removeItem(bestIdx, 1);
            if (!worn.isEmpty()) {
                this.goods.addItem(worn.copy());
            }
            this.host.setItemSlot(slot, take);
        }
    }

    /** 装备不吃耐久：主手、盔甲、库存里的可损物品一律修满。 */
    public void keepGearPristine() {
        ItemStack held = this.host.getMainHandItem();
        if (held.isDamageableItem() && held.getDamageValue() > 0) {
            held.setDamageValue(0);
        }
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack s = this.host.getItemBySlot(slot);
            if (s.isDamageableItem() && s.getDamageValue() > 0) {
                s.setDamageValue(0);
            }
        }
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack s = this.goods.getItem(i);
            if (s.isDamageableItem() && s.getDamageValue() > 0) {
                s.setDamageValue(0);
            }
        }
    }

    // ------------------------------------------------------------ 自主 / 储物点

    public boolean isAutoJob() {
        return this.autoJob;
    }

    public void setAutoJob(boolean auto) {
        this.autoJob = auto;
    }

    public BlockPos getStorage() {
        return this.storage;
    }

    public void setStorage(BlockPos pos) {
        this.storage = pos == null ? null : pos.immutable();
    }

    // ------------------------------------------------------------ 一键挖掘订单

    public boolean hasMineOrder() {
        return this.mineOrderLeft > 0 && this.mineOrderBlock != null;
    }

    public Block getMineOrderBlock() {
        return this.mineOrderBlock;
    }

    public int getMineOrderLeft() {
        return this.mineOrderLeft;
    }

    /**
     * 下单：去挖 {@code count} 块 {@code block}。
     *
     * <p>数量由调用方按配置夹好，这里只记账。下单同时切到挖矿工种 —— 不然她还在伐木，
     * 永远不会去碰这个目标。</p>
     */
    public void orderMine(Block block, int count) {
        this.mineOrderBlock = block;
        this.mineOrderLeft = Math.max(1, count);
        this.host.setJob(WorkerHost.Job.MINE);
    }

    public void clearMineOrder() {
        this.mineOrderBlock = null;
        this.mineOrderLeft = 0;
    }

    public boolean matchesMineOrder(BlockState state) {
        return this.mineOrderBlock != null && state.is(this.mineOrderBlock);
    }

    /**
     * 记一块订单产出。挖满时清掉订单并回主人一句 —— 免得她挖完还在原地转圈，
     * 主人也不知道该不该等她。
     */
    public void minedOne(BlockState state) {
        if (!this.matchesMineOrder(state)) {
            return;
        }
        if (--this.mineOrderLeft > 0) {
            return;
        }
        String done = this.mineOrderBlock.getName().getString();
        this.clearMineOrder();
        LivingEntity owner = this.host.workerOwner();
        if (owner instanceof Player player) {
            player.displayClientMessage(
                    Component.translatable(this.keys.lang + ".mine.done", done), false);
        }
    }

    // ------------------------------------------------------------ 工作方块认定

    public void setStation(BlockPos pos, int ticks) {
        this.stationPos = pos;
        this.stationTicksLeft = ticks;
    }

    /** 是不是正站在这一类工作方块边上（4 格内，且那个方块还在）。 */
    public boolean isAtStation(CatGirlStation.Kind kind) {
        if (this.stationTicksLeft <= 0 || this.stationPos == null) {
            return false;
        }
        if (!CatGirlStation.matches(this.host.level(), this.stationPos, kind)) {
            return false;
        }
        return this.host.blockPosition().distSqr(this.stationPos) <= 16;
    }

    /** 就近找工作方块（{@value #STATION_SCAN_TTL} tick 缓存，一次扫描同时服务 Goal 与制作门槛）。 */
    public BlockPos stationNear(CatGirlStation.Kind kind, int radius) {
        long now = this.host.level().getGameTime();
        if (this.stationScanKind == kind && now - this.stationScanAt < STATION_SCAN_TTL) {
            return this.stationScanHit;
        }
        this.stationScanKind = kind;
        this.stationScanAt = now;
        this.stationScanHit = CatGirlStation.findNear(this.host, kind, radius);
        return this.stationScanHit;
    }

    /** tick() 里调：认定有效期递减。 */
    public void tickStation() {
        if (this.stationTicksLeft > 0) {
            this.stationTicksLeft--;
        }
    }

    // ------------------------------------------------------------ 破坏与交付

    /** 砸开挡路的方块，产物按该方块该用的工具决定，回收进库存。 */
    public void harvestBlockHard(BlockPos pos) {
        CatGirlHarvest.breakAndCollect(this.host, pos, state -> true);
    }

    /** 工资产出：优先塞进库存，塞不下才掉在地上。 */
    public void storeOrDrop(List<ItemStack> stacks, BlockPos where) {
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) {
                continue;
            }
            ItemStack leftover = this.goods.addItem(stack);
            if (!leftover.isEmpty()) {
                Block.popResource(this.host.level(), where, leftover);
            }
        }
    }

    /**
     * 把自己用不上的成品递给缔约的人：做装备是这条线的产出端，攒着不发就变成一背包废铁。
     *
     * <p>只递<b>成品</b>（工具 / 武器 / 盔甲），材料一件不动 —— 矿石、锭、木棍是下一条配方的输入，
     * 递出去等于拆自己的台；储物点那条路（{@code CatGirlContainerGoal}）已经管着余料，
     * 所以绑了储物点就完全不插手，免得同一件东西在箱子和玩家脚边来回跑。</p>
     *
     * <p>扔之前先扣掉库存，再走 {@link #throwToPlayer}：抛物线落地前那几 tick 东西在实体身上，
     * 不扣就会复制一份。</p>
     */
    private void giveBackSurplus() {
        if (!this.host.giveBackEnabled() || !this.host.isBonded() || this.storage != null) {
            return;
        }
        if (!(this.host.workerOwner() instanceof Player player) || !player.isAlive()
                || player.isSpectator() || this.host.distanceToSqr(player) > GIVE_BACK_DIST_SQ) {
            return;
        }
        ItemStack surplus = this.takeSurplus();
        if (surplus.isEmpty()) {
            return;
        }
        this.throwToPlayer(player, surplus);
        this.host.playSound(net.minecraft.sounds.SoundEvents.ITEM_PICKUP, 0.6F, 1.4F);
        player.displayClientMessage(
                Component.translatable(this.keys.lang + ".gave_back", surplus.getHoverName()), false);
    }

    /**
     * 取走一件「她已经有更好的」的成品：先看主手四类，再看四件盔甲。
     *
     * @return 取到的堆（原版工具盔甲都是单件堆）；没有可递的返回空堆
     */
    private ItemStack takeSurplus() {
        for (Predicate<ItemStack> kind : TOOL_KINDS) {
            ItemStack worse = this.takeWorseGoods(kind, this.host.getMainHandItem(), true);
            if (!worse.isEmpty()) {
                return worse;
            }
        }
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack worse = this.takeWorseGoods(
                    s -> s.getItem() instanceof ArmorItem armor && armor.getEquipmentSlot() == slot,
                    this.host.getItemBySlot(slot), false);
            if (!worse.isEmpty()) {
                return worse;
            }
        }
        return ItemStack.EMPTY;
    }

    /**
     * 在一个「类」里挑该递出去的那件：身上那件与库存最好的那件都要留下，剩下的取最差的一件。
     *
     * @param kind   这一类的判据（斧 / 镐 / 剑 / 远程 / 某个盔甲槽）
     * @param wornOrHeld 她现在这一类上正用的那件（可能是空堆）
     * @param tool   true 用 {@link #gearRank}（材质 + 耐久上限）比，false 用防御值比
     * @return 从库存取走的那件；这一类只剩一件或全无返回空堆
     */
    private ItemStack takeWorseGoods(Predicate<ItemStack> kind, ItemStack wornOrHeld, boolean tool) {
        int bestRank = usable(wornOrHeld, kind) ? rankOf(wornOrHeld, tool) : Integer.MIN_VALUE;
        int bestIdx = -1;
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            ItemStack s = this.goods.getItem(i);
            if (s.isEmpty() || !kind.test(s)) {
                continue;
            }
            int rank = rankOf(s, tool);
            if (rank > bestRank) {
                bestRank = rank;
                bestIdx = i;
            }
        }
        int worstRank = Integer.MAX_VALUE;
        int worstIdx = -1;
        for (int i = 0; i < this.goods.getContainerSize(); i++) {
            if (i == bestIdx) {
                continue;
            }
            ItemStack s = this.goods.getItem(i);
            if (s.isEmpty() || !kind.test(s)) {
                continue;
            }
            int rank = rankOf(s, tool);
            if (rank <= worstRank) {
                worstRank = rank;
                worstIdx = i;
            }
        }
        return worstIdx < 0 ? ItemStack.EMPTY : this.goods.removeItem(worstIdx, 1);
    }

    /** 手上/身上那件算不算这一类（空堆、或不属于这一类就不算，等于「这一类她没在用」）。 */
    private static boolean usable(ItemStack stack, Predicate<ItemStack> kind) {
        return !stack.isEmpty() && kind.test(stack);
    }

    private static int rankOf(ItemStack stack, boolean tool) {
        return tool ? gearRank(stack) : armorValue(stack);
    }

    /**
     * 把东西朝某人扔过去 —— 交付不走「瞬移进玩家背包」，走实体抛物线：
     * 玩家看得见东西从她手里飞过来，接不住会掉在脚边，仍然能捡。
     *
     * <p>抛物线用固定初速 + 抬角，不按距离解方程：她要的是「递过去」的手感，不是精准制导。
     * 超过 {@link WorkerHost#THROW_MAX_DIST} 由调用方先挡掉，免得东西飞半个屏幕。</p>
     *
     * <p>{@code setPickUpDelay(30)}：她自己的拾取扫描每 {@value #PICKUP_PERIOD} tick 跑一轮，
     * 不给延迟的话刚扔出去就被她自己吸回库存，等于没交付。</p>
     */
    public void throwToPlayer(Player target, ItemStack stack) {
        if (this.host.level().isClientSide || stack.isEmpty()) {
            return;
        }
        ItemEntity item = new ItemEntity(this.host.level(), this.host.getX(),
                this.host.getEyeY() - 0.3D, this.host.getZ(), stack);
        item.setPickUpDelay(30);
        Vec3 aim = target == null
                ? this.host.getLookAngle()
                : target.getEyePosition().subtract(this.host.getEyePosition());
        double dist = Math.max(1.0D, aim.length());
        double speed = Mth.clamp(dist * 0.24D, 0.45D, 1.15D);
        Vec3 dir = aim.normalize();
        item.setDeltaMovement(dir.x * speed, dir.y * speed + 0.18D, dir.z * speed);
        this.host.level().addFreshEntity(item);
        this.host.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
    }

    /** 交易菜单用的催肥粒子（钱不够时的反馈）。 */
    public void angryParticles() {
        if (this.host.level() instanceof ServerLevel server) {
            server.sendParticles(net.minecraft.core.particles.ParticleTypes.ANGRY_VILLAGER,
                    this.host.getX(), this.host.getEyeY() + 0.4D, this.host.getZ(),
                    3, 0.2D, 0.2D, 0.2D, 0.0D);
        }
    }

    // ------------------------------------------------------------ 存档

    /**
     * 写库存与干活状态。调用方的 {@code addAdditionalSaveData} 里先 {@code super.} 再调这个。
     *
     * <p>工种不落这里（它是同步数据，实体自己的 {@code putInt} 负责），本方法只写不落同步的那些。</p>
     */
    public void write(CompoundTag tag) {
        tag.put(this.keys.goods(), this.goods.createTag());
        tag.putBoolean(this.keys.autoJob(), this.autoJob);
        if (this.storage != null) {
            tag.putLong(this.keys.chest(), this.storage.asLong());
        }
        if (this.mineOrderBlock != null && this.mineOrderLeft > 0) {
            tag.putString(this.keys.mineBlock(),
                    BuiltInRegistries.BLOCK.getKey(this.mineOrderBlock).toString());
            tag.putInt(this.keys.mineLeft(), this.mineOrderLeft);
        }
    }

    /** 读库存与干活状态；缺键时全部回默认（自动 + 没绑储物点 + 没订单）。 */
    public void read(CompoundTag tag) {
        if (tag.contains(this.keys.goods())) {
            this.goods.fromTag(tag.getList(this.keys.goods(), Tag.TAG_COMPOUND));
        }
        // 老存档没有这两个键：默认「自动 + 没绑储物点」，正好是安全的那一侧
        this.autoJob = !tag.contains(this.keys.autoJob()) || tag.getBoolean(this.keys.autoJob());
        this.storage = tag.contains(this.keys.chest())
                ? BlockPos.of(tag.getLong(this.keys.chest())) : null;
        if (tag.contains(this.keys.mineBlock())) {
            // 两参构造器 / RLs 而非 tryParse：网易端运行时没有 1.19.3 的便捷静态（见 util/RLs）
            ResourceLocation rl = RLs.tryParse(tag.getString(this.keys.mineBlock()));
            this.mineOrderBlock = rl == null ? null
                    : BuiltInRegistries.BLOCK.getOptional(rl).orElse(null);
            this.mineOrderLeft = this.mineOrderBlock == null ? 0 : tag.getInt(this.keys.mineLeft());
        } else {
            this.clearMineOrder();
        }
    }
}