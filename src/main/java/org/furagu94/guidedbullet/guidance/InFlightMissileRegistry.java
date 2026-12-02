package org.furagu94.guidedbullet.guidance;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;

public final class InFlightMissileRegistry {
    public static final InFlightMissileRegistry SERVER = new InFlightMissileRegistry();
    public static final InFlightMissileRegistry CLIENT = new InFlightMissileRegistry();

    public record MissileTrack(int bulletEntityId, UUID shooterUuid, int targetEntityId, float expectedDamage) {
    }

    private final Map<Integer, MissileTrack> tracksByBulletId = new ConcurrentHashMap<>();

    private InFlightMissileRegistry() {
    }

    public void trackBullet(int bulletEntityId, UUID shooterUuid, int targetEntityId, float expectedDamage) {
        if (bulletEntityId < 0 || targetEntityId < 0 || expectedDamage <= 0.0f) {
            return;
        }
        tracksByBulletId.put(bulletEntityId, new MissileTrack(bulletEntityId, shooterUuid, targetEntityId, expectedDamage));
    }

    public void untrackBullet(int bulletEntityId) {
        tracksByBulletId.remove(bulletEntityId);
    }

    public void clearShooter(UUID shooterUuid) {
        tracksByBulletId.values().removeIf(track -> track.shooterUuid().equals(shooterUuid));
    }

    public void clearAll() {
        tracksByBulletId.clear();
    }

    /**
     * 指定ターゲットへ向かって誘導飛翔中の、指定射撃者のミサイルの期待ダメージ合計を返します。
     */
    public float getIncomingDamage(Level level, UUID shooterUuid, int targetEntityId) {
        float sum = 0.0f;
        Iterator<Map.Entry<Integer, MissileTrack>> it = tracksByBulletId.entrySet().iterator();
        while (it.hasNext()) {
            MissileTrack track = it.next().getValue();
            Entity bullet = level.getEntity(track.bulletEntityId());
            if (bullet == null || !bullet.isAlive() || bullet.isRemoved()) {
                it.remove();
                continue;
            }
            if (track.shooterUuid().equals(shooterUuid) && track.targetEntityId() == targetEntityId) {
                sum += track.expectedDamage();
            }
        }
        return sum;
    }
    public void collectActiveTargets(Level level, Set<Integer> outTargetIds) {
        Iterator<Map.Entry<Integer, MissileTrack>> it = tracksByBulletId.entrySet().iterator();
        while (it.hasNext()) {
            MissileTrack track = it.next().getValue();
            Entity bullet = level.getEntity(track.bulletEntityId());
            if (bullet == null || !bullet.isAlive() || bullet.isRemoved()) {
                it.remove();
                continue;
            }
            if (bullet instanceof IGuidedBulletAccess access && !access.sono1$getGuidanceState().isActivelyControlled()) {
                it.remove();
                continue;
            }
            outTargetIds.add(track.targetEntityId());
        }
    }
}