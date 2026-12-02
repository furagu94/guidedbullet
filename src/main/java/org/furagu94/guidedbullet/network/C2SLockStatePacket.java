package org.furagu94.guidedbullet.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.furagu94.guidedbullet.lockon.ServerLockManager;

import java.util.function.Supplier;

public record C2SLockStatePacket(int[] lockedTargetIds) {

    public static void encode(C2SLockStatePacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.lockedTargetIds.length);
        for (int id : msg.lockedTargetIds) {
            buf.writeInt(id);
        }
    }

    public static C2SLockStatePacket decode(FriendlyByteBuf buf) {
        int count = Math.min(Math.max(0, buf.readInt()), 64);
        int[] ids = new int[count];
        for (int i = 0; i < count; i++) {
            ids[i] = buf.readInt();
        }
        return new C2SLockStatePacket(ids);
    }

    public static void handle(C2SLockStatePacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sender = ctx.getSender();
            if (sender == null) {
                return;
            }
            ServerLockManager.handleClientPacket(sender, msg);
        });
        ctx.setPacketHandled(true);
    }
}