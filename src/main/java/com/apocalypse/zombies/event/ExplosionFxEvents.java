package com.apocalypse.zombies.event;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.network.ExplosionFxPacket;
import com.apocalypse.zombies.network.NetworkHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.Explosion;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 爆炸观感的服务端半边（v6.7.0）：在 {@code ExplosionEvent.Start} 快照待炸方块的状态，
 * 在 {@code ExplosionEvent.Detonate} 把「爆心 + 半径 + 实际被炸掉的方块（带原状态 id）」
 * 打包广播给附近玩家，客户端拿它放冲击波 / 闪光 / 碎屑。
 *
 * <p><b>为什么必须在 Start 快照</b>：Detonate 触发时方块已经被清成空气，再读就是一片 AIR；
 * 而 Detonate 的 {@code getToBlow()} 只给坐标不给状态。两条事件夹在一起才凑得出
 * 「哪个位置原来是什么方块」—— 碎屑粒子要用原方块的贴图，不然砖头爆出来飞的是泥土屑。</p>
 *
 * <p><b>为什么不反射读 {@code Explosion.radius}</b>：开发环境是 official 映射（字段叫
 * {@code radius}），生产环境跑 SRG 名（{@code f_46xxx}），同一行反射代码两边只能活一边。
 * 快照固定扫爆心周围 ±8 格（本模组最大的常规爆炸：超充苦力怕 6、床 5、爆破者默认 4，
 * 都在罩内），Detonate 时按 {@code getToBlow()} 的实际命中去快照里查状态，
 * 查不到（超范围爆炸）就少几粒碎屑，不影响其它效果。</p>
 *
 * <p>单机逻辑服务端上 Start/Detonate 在同一次 {@code Explosion.explode()} 调用里先后触发，
 * 按 Explosion 实例做键的表不会有并发问题；爆完即取走，泄漏窗口只有一次爆炸周期。</p>
 */
@Mod.EventBusSubscriber(modid = ApocalypseZombies.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ExplosionFxEvents {

    /** 快照扫描半径（爆心 ±8 格，罩住本模组所有常规爆炸）。 */
    private static final int SNAPSHOT_RADIUS = 8;
    /** 一发爆炸最多带多少粒碎屑（轨道打击那种几千格的场面按比例抽样）。 */
    private static final int MAX_DEBRIS = 24;
    /** 广播半径（格）：之外的距离太远，原版的爆炸声都听不见，没必要发。 */
    private static final double BROADCAST_RANGE = 128.0D;
    /** 广播半径的平方（{@code PacketDistributor.TargetPoint} 的 r2 按平方比较）。 */
    private static final double BROADCAST_RANGE_SQR = BROADCAST_RANGE * BROADCAST_RANGE;

    /** 每次进行中的爆炸 → 它的待炸方块状态快照（packedPos → stateId）。 */
    private static final Map<Explosion, Map<Long, Integer>> PENDING = new HashMap<>();

    private ExplosionFxEvents() {
    }

    @SubscribeEvent
    public static void onStart(ExplosionEvent.Start event) {
        if (event.getLevel().isClientSide() || !Config.ENABLE_ENHANCED_EXPLOSIONS.get()) {
            return;
        }
        PENDING.put(event.getExplosion(), snapshotCandidates(event.getLevel(),
                event.getExplosion().getPosition()));
    }

    @SubscribeEvent
    public static void onDetonate(ExplosionEvent.Detonate event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        Explosion explosion = event.getExplosion();
        Map<Long, Integer> snapshot = PENDING.remove(explosion);
        if (snapshot == null || snapshot.isEmpty()) {
            return;
        }
        List<BlockPos> destroyed = event.getAffectedBlocks();
        if (destroyed.isEmpty()) {
            return;
        }
        // 按实际被炸的方块抽碎屑：均摊抽样，几千格里也只带 MAX_DEBRIS 条。
        List<Long> positions = new ArrayList<>();
        List<Integer> stateIds = new ArrayList<>();
        double stride = Math.max(1.0D, (double) destroyed.size() / MAX_DEBRIS);
        for (double i = 0.0D; i < destroyed.size() && positions.size() < MAX_DEBRIS; i += stride) {
            BlockPos pos = destroyed.get((int) i);
            int stateId = snapshot.getOrDefault(pos.asLong(), -1);
            if (stateId < 0) {
                continue;   // 快照范围外（超大半径爆炸），这粒碎屑放弃
            }
            positions.add(pos.asLong());
            stateIds.add(stateId);
        }
        if (positions.isEmpty()) {
            return;
        }

        float radius = effectiveRadius(explosion, destroyed);
        ExplosionFxPacket packet = new ExplosionFxPacket(
                explosion.getPosition().x, explosion.getPosition().y, explosion.getPosition().z,
                radius, stateIds, positions);
        Level level = event.getLevel();
        NetworkHandler.CHANNEL.send(
                PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(
                        explosion.getPosition().x, explosion.getPosition().y,
                        explosion.getPosition().z, BROADCAST_RANGE_SQR, level.dimension())),
                packet);
    }

    /** 客户端收包后已把快照消费掉，中断 / 异常路径上的残余也要清，别带到下一发。 */
    public static void clear() {
        PENDING.clear();
    }

    /**
     * 待炸候选快照：爆心 ±8 格的立方体里所有非空气、非流体方块。
     *
     * <p>纵向用该列的 heightmap 底作下界 —— 悬空爆炸（打在桥上、树上）时被炸方块在爆心下方
     * 也有几格；再和「爆心 − 8」取更近的一端，扫描体积钉死在 17³ 以内。</p>
     */
    private static Map<Long, Integer> snapshotCandidates(Level level, net.minecraft.world.phys.Vec3 centre) {
        Map<Long, Integer> snapshot = new HashMap<>();
        int cx = (int) Math.floor(centre.x);
        int cy = (int) Math.floor(centre.y);
        int cz = (int) Math.floor(centre.z);
        for (int dx = -SNAPSHOT_RADIUS; dx <= SNAPSHOT_RADIUS; dx++) {
            for (int dz = -SNAPSHOT_RADIUS; dz <= SNAPSHOT_RADIUS; dz++) {
                int x = cx + dx;
                int z = cz + dz;
                int columnFloor = Math.max(level.getMinBuildHeight(),
                        level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1);
                int floor = Math.max(columnFloor, cy - SNAPSHOT_RADIUS);
                int top = Math.min(level.getMaxBuildHeight() - 1, cy + SNAPSHOT_RADIUS);
                for (int y = floor; y <= top; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (level.getBlockState(pos).isAir() || !level.getFluidState(pos).isEmpty()) {
                        continue;
                    }
                    snapshot.put(pos.asLong(), Block.getId(level.getBlockState(pos)));
                }
            }
        }
        return snapshot;
    }

    /**
     * 爆炸半径：优先用被炸方块包络盒的最大水平半径（这是「实际影响范围」的真值，
     * 比反射读字段还准），包络盒为空时退回常规值 4。
     */
    private static float effectiveRadius(Explosion explosion, List<BlockPos> destroyed) {
        double maxDistSqr = 0.0D;
        for (BlockPos pos : destroyed) {
            double dx = pos.getX() + 0.5D - explosion.getPosition().x;
            double dz = pos.getZ() + 0.5D - explosion.getPosition().z;
            maxDistSqr = Math.max(maxDistSqr, dx * dx + dz * dz);
        }
        if (maxDistSqr <= 0.0D) {
            return 4.0F;
        }
        return Math.max(2.0F, (float) Math.sqrt(maxDistSqr) + 1.0F);
    }
}
