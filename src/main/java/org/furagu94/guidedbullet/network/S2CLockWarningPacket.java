package org.furagu94.guidedbullet.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.furagu94.guidedbullet.client.ClientSoundHandler;

import java.util.function.Supplier;

public record S2CLockWarningPacket(byte warningLevel, int ttlTicks) {

    public static void encode(S2CLockWarningPacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.warningLevel);
        buf.writeInt(msg.ttlTicks);
    }

    public static S2CLockWarningPacket decode(FriendlyByteBuf buf) {
        return new S2CLockWarningPacket(buf.readByte(), buf.readInt());
    }

    public static void handle(S2CLockWarningPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            ClientSoundHandler.handleWarningPacket(msg);
        }));
        ctx.setPacketHandled(true);
    }
}