package com.apocalypse.zombies.network;

import com.apocalypse.zombies.client.explosion.ExplosionEffects;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server -&gt; client: an explosion just went off, play the enhanced visuals.
 *
 * <p>The vanilla explosion sound/particles arrive on their own; what the client cannot know is the
 * blast's real radius and <b>which blocks it actually destroyed</b> (by the time this packet lands
 * the block-update packets have usually already cleared them to air). So the server snapshots the
 * pre-explosion block states in {@code ExplosionEvent.Start} and pairs the exact
 * {@code getToBlow()} positions with those state ids here — the client turns them into
 * block-chip debris particles. This is also why the visuals are packet-driven rather than
 * re-derived client-side: {@code ExplosionEvent} never fires on the client, so there is nothing to
 * listen to locally.</p>
 *
 * <p>Capped at {@code ExplosionFxEvents#MAX_DEBRIS} entries: a 96-radius orbital strike destroys
 * thousands of blocks, and the debris effect reads fine on a few dozen chips.</p>
 */
public class ExplosionFxPacket {

    private final double x;
    private final double y;
    private final double z;
    private final float radius;
    /** 与 positions 一一对应的方块状态 id（{@link net.minecraft.world.level.block.Block#stateById}）。 */
    private final List<Integer> stateIds;
    private final List<Long> positions;

    public ExplosionFxPacket(double x, double y, double z, float radius,
                             List<Integer> stateIds, List<Long> positions) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
        this.stateIds = stateIds;
        this.positions = positions;
    }

    public static void encode(ExplosionFxPacket packet, FriendlyByteBuf buf) {
        buf.writeDouble(packet.x);
        buf.writeDouble(packet.y);
        buf.writeDouble(packet.z);
        buf.writeFloat(packet.radius);
        buf.writeVarInt(packet.positions.size());
        for (int i = 0; i < packet.positions.size(); i++) {
            buf.writeLong(packet.positions.get(i));
            buf.writeVarInt(packet.stateIds.get(i));
        }
    }

    public static ExplosionFxPacket decode(FriendlyByteBuf buf) {
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        float radius = buf.readFloat();
        int count = buf.readVarInt();
        List<Long> positions = new ArrayList<>(count);
        List<Integer> stateIds = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            positions.add(buf.readLong());
            stateIds.add(buf.readVarInt());
        }
        return new ExplosionFxPacket(x, y, z, radius, stateIds, positions);
    }

    public static void handle(ExplosionFxPacket packet, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.enqueueWork(() -> ExplosionEffects.spawnFromPacket(
                packet.x, packet.y, packet.z, packet.radius, packet.stateIds, packet.positions));
        ctx.setPacketHandled(true);
    }
}
