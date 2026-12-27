package com.apocalypse.zombies.network;

import com.apocalypse.zombies.client.renderer.MythicToolFx;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server -&gt; client: a mythic tool just shattered an unbreakable block, play the show.
 *
 * <p>服务端已经 {@code destroyBlock} 了，原版碎裂音与默认粒子会跟着方块更新自己到；这个包只带
 * 「哪一格、原来是什么方块、多用力」三样 —— 状态 id 必须在方块还在的时候快照（{@code Block.getId}），
 * 因为包到客户端时那一格早就是空气了，客户端拿不到原状态就画不出「从这块方块上崩下来」的碎屑。</p>
 */
public class MythicBreakPacket {

    private final BlockPos pos;
    private final int stateId;
    /** 演出强度（0~2），来自 {@code mythic_tool.effects / 100}，超出范围由客户端自己夹。 */
    private final float strength;

    public MythicBreakPacket(BlockPos pos, int stateId, float strength) {
        this.pos = pos.immutable();
        this.stateId = stateId;
        this.strength = strength;
    }

    public static void encode(MythicBreakPacket packet, FriendlyByteBuf buf) {
        buf.writeBlockPos(packet.pos);
        buf.writeVarInt(packet.stateId);
        buf.writeFloat(packet.strength);
    }

    public static MythicBreakPacket decode(FriendlyByteBuf buf) {
        return new MythicBreakPacket(buf.readBlockPos(), buf.readVarInt(), buf.readFloat());
    }

    public static void handle(MythicBreakPacket packet, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.enqueueWork(() -> {
            BlockState state = Block.stateById(packet.stateId);
            MythicToolFx.onBreak(packet.pos, state, packet.strength);
        });
        ctx.setPacketHandled(true);
    }
}
