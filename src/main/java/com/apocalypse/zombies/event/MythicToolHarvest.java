package com.apocalypse.zombies.event;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.network.MythicBreakPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.GameMasterBlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import com.apocalypse.zombies.network.NetworkHandler;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 神话品质工具拆「不可破坏」方块（v6.15.0）。
 *
 * <p>目标物品不是某个模组的镐子 id：Crafting Dead 的神话升级（{@code craftingdead:mythic_upgrade}
 * 工作台）产物是<b>原版下界合金镐本体</b>，只是额外写了 NBT {@code cd_quality="mythic"} 与
 * {@code CustomModelData=15001}。已逐 class 核对过 CD 的字节码：它那句 tooltip 文案
 * 「Ignores game rules」<b>没有任何实现</b> —— 品质只参与伤害倍率与 tooltip，挖掘速度走的是
 * {@code cd_tool_material}，四个 CD jar 里连 {@code bedrock} / {@code command_block} 字符串都没出现。
 * 所以这条能力完全由本模组实现，且用 NBT 键名配置化（{@code quality_key}），不必硬绑定 CD。</p>
 *
 * <p><b>为什么不是「改挖掘速度」。</b>1.20.1 Forge 的 {@code PlayerEvent.BreakSpeed} 只有
 * {@code setNewSpeed}，没有高版本的「自定义破坏进度」标志；而原版
 * {@code BlockState#getDestroyProgress} 一看到硬度 -1 就直接返回 0，玩家的挖掘速度根本不会被乘进去。
 * 也就是说这条路在服务端和客户端都走不通。于是两种手感都自己算：{@code shatter} 走右键一击，
 * {@code mine} 由客户端累计按住左键的 tick 数（{@link com.apocalypse.zombies.client.renderer.MythicToolFx}）
 * 钻满后发一个 C2S 包，服务端校验后落地。破坏本身走 {@code level.destroyBlock(pos, false, player)}
 * + 手动 {@code Block.getDrops}，与 {@link PlayerVeinMine} 同一套路 —— 掉落表什么都没有给的方块
 * （基岩、屏障就没有战利品表）再兜底掉本体。</p>
 */
@Mod.EventBusSubscriber(modid = ApocalypseZombies.MOD_ID)
public final class MythicToolHarvest {

    /** {@code QualityHelper.MYTHIC_CUSTOM_MODEL_DATA}：CD 用来切神话模型的标记。 */
    private static final int MYTHIC_MODEL_DATA = 15001;
    /** 限速窗口的宽度（tick）。 */
    private static final long RATE_WINDOW = 20L;
    /** 超过这么多人就清一次表（防止玩家退服后留下永久条目）。 */
    private static final int MAP_PRUNE_SIZE = 256;

    private static final Map<UUID, Long> LAST_BREAK = new HashMap<>();
    private static final Map<UUID, long[]> RATE = new HashMap<>();

    private MythicToolHarvest() {
    }

    /** {@code mode} 配置：shatter / mine / both（无法识别时按 shatter 处理）。 */
    public static boolean shatterMode() {
        String mode = configMode();
        return mode.equals("shatter") || mode.equals("both");
    }

    public static boolean mineMode() {
        String mode = configMode();
        return mode.equals("mine") || mode.equals("both");
    }

    private static String configMode() {
        String mode = Config.MYTHIC_TOOL_MODE.get();
        return mode == null ? "shatter" : mode.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /** 手里（主手优先，其次副手）有没有够格的神话工具；没有则返回空。 */
    public static ItemStack mythicToolInHand(Player player) {
        if (player == null) {
            return ItemStack.EMPTY;
        }
        ItemStack main = player.getMainHandItem();
        if (isMythicStack(main)) {
            return main;
        }
        ItemStack off = player.getOffhandItem();
        return isMythicStack(off) ? off : ItemStack.EMPTY;
    }

    /** 这个物品栈算不算「神话品质工具」。 */
    public static boolean isMythicStack(ItemStack stack) {
        if (stack.isEmpty() || !Config.MYTHIC_TOOL_ENABLED.get()) {
            return false;
        }
        CompoundTag tag = stack.getTag();
        String key = Config.MYTHIC_QUALITY_KEY.get();
        String want = Config.MYTHIC_QUALITY_VALUE.get();
        if (tag != null && key != null && !key.isBlank() && tag.contains(key)) {
            if (want == null || want.isBlank() || want.equalsIgnoreCase(tag.getString(key))) {
                return true;
            }
        }
        if (tag != null && Config.MYTHIC_ACCEPT_MODEL_DATA.get()
                && tag.getInt("CustomModelData") == MYTHIC_MODEL_DATA) {
            return true;
        }
        List<? extends String> extra = Config.MYTHIC_EXTRA_TOOLS.get();
        if (extra != null && !extra.isEmpty()) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            String full = id.toString();
            for (String want2 : extra) {
                if (matches(full, id.getPath(), want2)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 这个方块在不在「可以拆」的范围内。判定顺序：黑名单 → 方块实体闸门 → 硬度/名单。
     *
     * <p>黑名单压过一切，默认是空的：终末传送门与折跃门也一起纳入目标（它们同为硬度 -1，
     * 6.15.0 起不再排除）—— 代价见配置注释。硬度闸门（{@code by_hardness}）按
     * {@code getDestroySpeed < 0} 认，所以其它模组自造的不可破坏方块不用登记就跟着生效。</p>
     */
    public static boolean qualifies(LevelReader level, BlockPos pos, BlockState state) {
        if (!Config.MYTHIC_TOOL_ENABLED.get() || state.isAir()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        String full = id.toString();
        String path = id.getPath();
        List<? extends String> deny = Config.MYTHIC_DENY.get();
        if (deny != null) {
            for (String entry : deny) {
                if (matches(full, path, entry)) {
                    return false;
                }
            }
        }
        if (!Config.MYTHIC_BLOCK_ENTITIES.get() && state.getBlock() instanceof EntityBlock) {
            return false;
        }
        if (Config.MYTHIC_BY_HARDNESS.get() && state.getDestroySpeed(level, pos) < 0.0F) {
            return true;
        }
        List<? extends String> blocks = Config.MYTHIC_BLOCKS.get();
        if (blocks != null) {
            for (String entry : blocks) {
                if (matches(full, path, entry)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 兼容写 {@code minecraft:bedrock} 也只写 {@code bedrock} 的配置项。 */
    private static boolean matches(String fullId, String path, String entry) {
        if (entry == null || entry.isBlank()) {
            return false;
        }
        String want = entry.trim().toLowerCase(java.util.Locale.ROOT);
        return want.equals(fullId) || want.equals(path);
    }

    /**
     * 右键一击（{@code mode=shatter}）。服务端侧执行：取消原版的「使用方块」，再拆。
     *
     * <p>命令方块 / 结构方块这类 {@link EntityBlock} 右键是要开界面的，所以只有潜行时才接管 ——
     * 潜行右键在原版里本来什么都不做，正好留给这条。</p>
     */
    @SubscribeEvent
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getSide().isServer() || !Config.MYTHIC_TOOL_ENABLED.get() || !shatterMode()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (mythicToolInHand(player).isEmpty()) {
            return;
        }
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (!qualifies(level, pos, state)) {
            return;
        }
        if (state.getBlock() instanceof EntityBlock && !player.isShiftKeyDown()) {
            return;
        }
        event.setCanceled(true);
        player.swing(event.getHand(), true);
        tryBreak(level, player, pos);
    }

    /**
     * 落地一次破坏：距离 / 冷却 / 限速三重校验，然后拆方块并把手工取的掉落物吐在地上。
     *
     * @return 真的拆掉了才为 true（任何一道闸门没过都是 no-op）
     */
    public static boolean tryBreak(ServerLevel level, ServerPlayer player, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        ItemStack tool = mythicToolInHand(player);
        if (tool.isEmpty() || !qualifies(level, pos, state)) {
            return false;
        }
        double reach = Config.MYTHIC_REACH.get();
        if (player.position().distanceTo(Vec3.atCenterOf(pos)) > reach + 1.5D) {
            return false;   // 客户端包可以伪造距离，这里按方块中心多给 1.5 格容差
        }
        UUID uuid = player.getUUID();
        long now = level.getGameTime();
        Long last = LAST_BREAK.get(uuid);
        if (last != null && now - last < Config.MYTHIC_COOLDOWN.get()) {
            return false;
        }
        if (!rateAllows(uuid, now)) {
            return false;
        }
        prune();

        BlockEntity blockEntity = level.getBlockEntity(pos);
        List<ItemStack> drops = Block.getDrops(state, level, pos, blockEntity, player, tool);
        if (drops.isEmpty() && Config.MYTHIC_DROP_SELF.get()) {
            // getCloneItemStack 而不是 asItem()：这是原版「取这个方块」那条路，自己会抄方块实体数据的
            // 方块（潜影盒）内容跟着走。但它对「有物品形态、却没人负责抄 BE」的方块只给个空壳 ——
            // 命令方块 / 结构方块 / 拼图方块用的 GameMasterBlockItem 读的是物品的 BlockEntityTag，
            // 不补这一步就会掉出一块「指令被洗掉」的命令方块。这里按原版 pickBlock 的做法补抄。
            ItemStack self = state.getBlock().getCloneItemStack(level, pos, state);
            if (blockEntity != null && self.getItem() instanceof GameMasterBlockItem) {
                CompoundTag data = blockEntity.saveWithoutMetadata();
                if (!data.isEmpty()) {
                    self.getOrCreateTag().put("BlockEntityTag", data);
                }
            }
            if (!self.isEmpty()) {
                drops = List.of(self);
            }
        }
        int stateId = Block.getId(state);

        // dropBlock=false：原版一份掉落都不发，掉落物由上面 getDrops 的结果手工给 —— 避免翻倍。
        // destroyBlock 自己会 playEvent(2001)，原版的碎裂粒子与碎裂音因此照旧。
        if (!level.destroyBlock(pos, false, player)) {
            return false;
        }
        LAST_BREAK.put(uuid, now);
        player.awardStat(Stats.BLOCK_MINED.get(state.getBlock()));
        // 创造模式下原版什么都不掉，这里也跟着不掉，免得刷出一地基岩
        if (!player.isCreative()) {
            for (ItemStack drop : drops) {
                if (!drop.isEmpty()) {
                    Block.popResource(level, pos, drop);
                }
            }
        }
        int effects = Config.MYTHIC_EFFECTS.get();
        if (effects > 0) {
            float strength = effects / 100.0F;
            NetworkHandler.CHANNEL.send(PacketDistributor.NEAR.with(() ->
                    new PacketDistributor.TargetPoint(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                            64.0D * 64.0D, level.dimension())),
                    new MythicBreakPacket(pos, stateId, strength));
        }
        if (Config.MYTHIC_SOUND.get()) {
            // 原版碎裂音之外再叠一层「现实裂开」：低频闷响 + 一串金属余响，音量给得很小，只为了那口质感
            level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.35F, 1.85F);
            level.playSound(null, pos, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.5F, 1.9F);
        }
        return true;
    }

    /** 滑动窗口限速：每 {@code RATE_WINDOW} tick 最多 {@code rate_limit} 次。 */
    private static boolean rateAllows(UUID uuid, long now) {
        int limit = Config.MYTHIC_RATE_LIMIT.get();
        long[] entry = RATE.get(uuid);
        if (entry == null || now - entry[0] >= RATE_WINDOW) {
            RATE.put(uuid, new long[]{now, 1});
            return true;
        }
        if (entry[1] >= limit) {
            return false;
        }
        entry[1]++;
        return true;
    }

    private static void prune() {
        if (LAST_BREAK.size() <= MAP_PRUNE_SIZE && RATE.size() <= MAP_PRUNE_SIZE) {
            return;
        }
        // 退服玩家没有对应的清理事件可挂（不想为这个再动总线登记表），所以按最久未见直接整表复位
        LAST_BREAK.clear();
        RATE.clear();
    }
}
