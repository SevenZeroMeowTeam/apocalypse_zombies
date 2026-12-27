package com.apocalypse.zombies.network;

import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.event.MythicToolHarvest;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Client -&gt; server: 「我用神话镐把这格不可破坏的方块钻满了」，请落地。
 *
 * <p>按住左键钻{@code mythic_tool.mine_ticks}格这件事只能在客户端计时（原版对硬度 -1 的方块
 * 根本不会产生挖掘进度，服务端也就没有「快挖完了」这个概念可以借）。所以客户端只负责报「哪一格」，
 * 真正的判定全在 {@link MythicToolHarvest#tryBreak}：手里是不是神话工具、这格够不够格、距离、
 * 冷却、限速，一项不过就是 no-op —— 与 {@code CollectPacket} 同一条规矩，按键只是请求。</p>
 *
 * <p>被拒绝时服务端不回包（成功的那次会由 {@code MythicBreakPacket} 反证），客户端只是把进度条清零，
 * 不会留下卡住的视觉效果。</p>
 */
public class MythicMineRequestPacket {

    private final BlockPos pos;

    public MythicMineRequestPacket(BlockPos pos) {
        this.pos = pos.immutable();
    }

    public BlockPos pos() {
        return pos;
    }

    public static void encode(MythicMineRequestPacket packet, FriendlyByteBuf buf) {
        buf.writeBlockPos(packet.pos);
    }

    public static MythicMineRequestPacket decode(FriendlyByteBuf buf) {
        return new MythicMineRequestPacket(buf.readBlockPos());
    }

    public static void handle(MythicMineRequestPacket packet, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player == null || !Config.MYTHIC_TOOL_ENABLED.get() || !MythicToolHarvest.mineMode()) {
                return;
            }
            if (player.level() instanceof net.minecraft.server.level.ServerLevel level) {
                MythicToolHarvest.tryBreak(level, player, packet.pos);
            }
        });
        ctx.setPacketHandled(true);
    }
}
