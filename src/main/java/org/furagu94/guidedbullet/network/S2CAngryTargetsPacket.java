package org.furagu94.guidedbullet.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.furagu94.guidedbullet.lockon.ClientLockManager;

import java.util.function.Supplier;

public record S2CAngryTargetsPacket(int[] entityIds) {

    public static void encode(S2CAngryTargetsPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.entityIds.length);
        for (int id : msg.entityIds) {
            buf.writeInt(id);
        }
    }

    public static S2CAngryTargetsPacket decode(FriendlyByteBuf buf) {
        int count = Math.min(Math.max(0, buf.readInt()), 512);
        int[] ids = new int[count];
        for (int i = 0; i < count; i++) {
            ids[i] = buf.readInt();
        }
        return new S2CAngryTargetsPacket(ids);
    }

    public static void handle(S2CAngryTargetsPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            ClientLockManager.handleAngryTargetsSync(msg);
        }));
        ctx.setPacketHandled(true);
    }
}