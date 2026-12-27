package com.apocalypse.zombies.network;

import com.apocalypse.zombies.ApocalypseZombies;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Single channel carrying everything the client and server have to tell each other: night-sky state,
 * zombie tiers, and the player's request to reload a weapon.
 */
public final class NetworkHandler {

    /**
     * v4.0 P3：新增相位/取消包，协议号从 1 升到 2；v6.7.0 新增爆炸观感包，升到 3；
     * v6.15.0 新增神话拆方块两个包，升到 4。新旧客户端不允许混连 —— 不升号的话，旧客户端
     * 收到它没注册的消息 id 会直接把连接打断，报出来还是一句看不懂的解码异常。
     */
    private static final String PROTOCOL = "4";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(ApocalypseZombies.MOD_ID, "main"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals);

    private NetworkHandler() {
    }

    public static void register() {
        int id = 0;
        CHANNEL.registerMessage(id++, MoonSyncPacket.class,
                MoonSyncPacket::encode, MoonSyncPacket::decode, MoonSyncPacket::handle);
        CHANNEL.registerMessage(id++, ZombieTierPacket.class,
                ZombieTierPacket::encode, ZombieTierPacket::decode, ZombieTierPacket::handle);
        CHANNEL.registerMessage(id++, ReloadPacket.class,
                ReloadPacket::encode, ReloadPacket::decode, ReloadPacket::handle);
        CHANNEL.registerMessage(id++, FirePacket.class,
                FirePacket::encode, FirePacket::decode, FirePacket::handle);
        CHANNEL.registerMessage(id++, CollectPacket.class,
                CollectPacket::encode, CollectPacket::decode, CollectPacket::handle);
        CHANNEL.registerMessage(id++, OrbitalStrikePacket.class,
                OrbitalStrikePacket::encode, OrbitalStrikePacket::decode, OrbitalStrikePacket::handle);
        // v4.0 天陨指挥终端：S2C 状态快照 + C2S 操作
        CHANNEL.registerMessage(id++, TerminalSyncPacket.class,
                TerminalSyncPacket::encode, TerminalSyncPacket::decode, TerminalSyncPacket::handle);
        CHANNEL.registerMessage(id++, TerminalActionPacket.class,
                TerminalActionPacket::encode, TerminalActionPacket::decode, TerminalActionPacket::handle);
        // v4.0 P3：相位同步 + 中止
        CHANNEL.registerMessage(id++, StrikePhasePacket.class,
                StrikePhasePacket::encode, StrikePhasePacket::decode, StrikePhasePacket::handle);
        CHANNEL.registerMessage(id++, StrikeCancelPacket.class,
                StrikeCancelPacket::encode, StrikeCancelPacket::decode, StrikeCancelPacket::handle);
        // v6.7.0：爆炸观感广播（爆心/半径/被毁方块快照）
        CHANNEL.registerMessage(id++, ExplosionFxPacket.class,
                ExplosionFxPacket::encode, ExplosionFxPacket::decode, ExplosionFxPacket::handle);
        // v6.15.0：神话工具拆不可破坏方块（C2S 钻孔请求 + S2C 演出广播）
        CHANNEL.registerMessage(id++, MythicMineRequestPacket.class,
                MythicMineRequestPacket::encode, MythicMineRequestPacket::decode, MythicMineRequestPacket::handle);
        CHANNEL.registerMessage(id++, MythicBreakPacket.class,
                MythicBreakPacket::encode, MythicBreakPacket::decode, MythicBreakPacket::handle);
    }
}
