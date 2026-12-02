package org.furagu94.guidedbullet.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.furagu94.guidedbullet.lockon.ClientLockManager;

import java.util.function.Supplier;

public record S2CBulletGuidanceSyncPacket(
        int bulletEntityId,
        byte phaseOrdinal,
        int targetEntityId,
        double x,
        double y,
        double z,
        double vx,
        double vy,
        double vz
) {
    public static void encode(S2CBulletGuidanceSyncPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.bulletEntityId);
        buf.writeByte(msg.phaseOrdinal);
        buf.writeInt(msg.targetEntityId);
        buf.writeDouble(msg.x);
        buf.writeDouble(msg.y);
        buf.writeDouble(msg.z);
        buf.writeDouble(msg.vx);
        buf.writeDouble(msg.vy);
        buf.writeDouble(msg.vz);
    }

    public static S2CBulletGuidanceSyncPacket decode(FriendlyByteBuf buf) {
        return new S2CBulletGuidanceSyncPacket(
                buf.readInt(),
                buf.readByte(),
                buf.readInt(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble(),
                buf.readDouble()
        );
    }

    public static void handle(S2CBulletGuidanceSyncPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            ClientLockManager.handleBulletSync(msg);
        }));
        ctx.setPacketHandled(true);
    }
}