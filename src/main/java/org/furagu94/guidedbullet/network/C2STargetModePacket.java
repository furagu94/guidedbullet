package org.furagu94.guidedbullet.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.furagu94.guidedbullet.lockon.ServerLockManager;
import org.furagu94.guidedbullet.targeting.TargetClassifier;

import java.util.function.Supplier;

public record C2STargetModePacket(byte modeOrdinal) {

    public static void encode(C2STargetModePacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.modeOrdinal);
    }

    public static C2STargetModePacket decode(FriendlyByteBuf buf) {
        return new C2STargetModePacket(buf.readByte());
    }

    public static void handle(C2STargetModePacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sender = ctx.getSender();
            if (sender == null) return;

            TargetClassifier.TargetMode[] values = TargetClassifier.TargetMode.values();
            int ord = msg.modeOrdinal & 0xFF;
            TargetClassifier.TargetMode mode = (ord < values.length)
                    ? values[ord]
                    : TargetClassifier.TargetMode.HOSTILE_AND_NEUTRAL;
            ServerLockManager.setPlayerTargetMode(sender, mode);
        });
        ctx.setPacketHandled(true);
    }
}