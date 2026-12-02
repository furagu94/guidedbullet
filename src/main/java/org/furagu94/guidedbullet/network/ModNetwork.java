package org.furagu94.guidedbullet.network;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

public final class ModNetwork {
    private static final String PROTOCOL_VERSION = "2";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("guidedbullet", "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    private static int packetId = 0;
    private static boolean registered = false;

    private ModNetwork() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;

        CHANNEL.messageBuilder(C2SLockStatePacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2SLockStatePacket::encode)
                .decoder(C2SLockStatePacket::decode)
                .consumerMainThread(C2SLockStatePacket::handle)
                .add();

        CHANNEL.messageBuilder(S2CBulletGuidanceSyncPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CBulletGuidanceSyncPacket::encode)
                .decoder(S2CBulletGuidanceSyncPacket::decode)
                .consumerMainThread(S2CBulletGuidanceSyncPacket::handle)
                .add();

        CHANNEL.messageBuilder(S2CAngryTargetsPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CAngryTargetsPacket::encode)
                .decoder(S2CAngryTargetsPacket::decode)
                .consumerMainThread(S2CAngryTargetsPacket::handle)
                .add();

        CHANNEL.messageBuilder(C2STargetModePacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(C2STargetModePacket::encode)
                .decoder(C2STargetModePacket::decode)
                .consumerMainThread(C2STargetModePacket::handle)
                .add();

        CHANNEL.messageBuilder(S2CLockWarningPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(S2CLockWarningPacket::encode)
                .decoder(S2CLockWarningPacket::decode)
                .consumerMainThread(S2CLockWarningPacket::handle)
                .add();
    }

    public static void sendToServer(Object msg) {
        CHANNEL.send(PacketDistributor.SERVER.noArg(), msg);
    }

    public static void sendToPlayer(ServerPlayer player, Object msg) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), msg);
    }

    public static void sendToTracking(Entity entity, Object msg) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> entity), msg);
    }
}