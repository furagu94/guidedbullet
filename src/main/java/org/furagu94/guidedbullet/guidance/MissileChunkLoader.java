package org.furagu94.guidedbullet.guidance;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.world.ForgeChunkManager;
import org.furagu94.guidedbullet.config.ModConfigs;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class MissileChunkLoader {

    private static final int HARD_MAX_TOTAL_MISSILES = 64;

    private static class TicketRecord {
        final UUID ownerUuid;
        final ServerLevel level;
        final Set<ChunkPos> forcedChunks = new HashSet<>();

        TicketRecord(UUID ownerUuid, ServerLevel level) {
            this.ownerUuid = ownerUuid;
            this.level = level;
        }
    }

    private static final Map<UUID, TicketRecord> ACTIVE_TICKETS = new ConcurrentHashMap<>();
    private static boolean callbackRegistered = false;

    private MissileChunkLoader() {
    }

    public static void registerCallback() {
        if (callbackRegistered) return;
        callbackRegistered = true;
        ForgeChunkManager.setForcedChunkLoadingCallback("guidedbullet", (level, ticketHelper) -> {
            // 誘導弾はワールド保存されない一時エンティティのため、再起動時に孤立チケットを全解放する
            for (UUID owner : new HashSet<>(ticketHelper.getEntityTickets().keySet())) {
                ticketHelper.removeAllTickets(owner);
            }
        });
    }

    public static void updateTicket(Entity bullet, @Nullable UUID ownerUuid, Vec3 curDir) {
        if (!(bullet.level() instanceof ServerLevel serverLevel) || ownerUuid == null) {
            return;
        }
        UUID bulletUuid = bullet.getUUID();

        if (!ModConfigs.SERVER.enableChunkForceLoading.get()) {
            release(bulletUuid);
            return;
        }

        TicketRecord record = ACTIVE_TICKETS.get(bulletUuid);
        if (record == null) {
            if (ACTIVE_TICKETS.size() >= HARD_MAX_TOTAL_MISSILES) {
                return;
            }
            int playerLimit = ModConfigs.SERVER.maxGuidedMissilesPerPlayer.get();
            long playerCount = ACTIVE_TICKETS.values().stream()
                    .filter(r -> r.ownerUuid.equals(ownerUuid))
                    .count();
            if (playerCount >= playerLimit) {
                return;
            }
            record = new TicketRecord(ownerUuid, serverLevel);
            ACTIVE_TICKETS.put(bulletUuid, record);
        } else if (record.level != serverLevel) {
            releaseChunks(record, bulletUuid);
            record = new TicketRecord(ownerUuid, serverLevel);
            ACTIVE_TICKETS.put(bulletUuid, record);
        }

        ChunkPos currentChunk = new ChunkPos(bullet.blockPosition());
        Vec3 aheadPos = bullet.position().add(curDir.normalize().scale(16.0));
        ChunkPos aheadChunk = new ChunkPos((int) Math.floor(aheadPos.x) >> 4, (int) Math.floor(aheadPos.z) >> 4);

        Set<ChunkPos> desired = new HashSet<>(2);
        desired.add(currentChunk);
        desired.add(aheadChunk);

        if (desired.equals(record.forcedChunks)) {
            return;
        }

        Iterator<ChunkPos> it = record.forcedChunks.iterator();
        while (it.hasNext()) {
            ChunkPos oldPos = it.next();
            if (!desired.contains(oldPos)) {
                ForgeChunkManager.forceChunk(serverLevel, "guidedbullet", bulletUuid, oldPos.x, oldPos.z, false, true);
                it.remove();
            }
        }

        for (ChunkPos newPos : desired) {
            if (!record.forcedChunks.contains(newPos)) {
                ForgeChunkManager.forceChunk(serverLevel, "guidedbullet", bulletUuid, newPos.x, newPos.z, true, true);
                record.forcedChunks.add(newPos);
            }
        }
    }

    public static void release(UUID bulletUuid) {
        TicketRecord record = ACTIVE_TICKETS.remove(bulletUuid);
        if (record != null) {
            releaseChunks(record, bulletUuid);
        }
    }

    public static void releaseAll() {
        for (Map.Entry<UUID, TicketRecord> entry : ACTIVE_TICKETS.entrySet()) {
            releaseChunks(entry.getValue(), entry.getKey());
        }
        ACTIVE_TICKETS.clear();
    }

    private static void releaseChunks(TicketRecord record, UUID bulletUuid) {
        for (ChunkPos pos : record.forcedChunks) {
            ForgeChunkManager.forceChunk(record.level, "guidedbullet", bulletUuid, pos.x, pos.z, false, true);
        }
        record.forcedChunks.clear();
    }
}