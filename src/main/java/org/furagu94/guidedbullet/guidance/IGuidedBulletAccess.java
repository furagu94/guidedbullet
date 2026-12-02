package org.furagu94.guidedbullet.guidance;

import net.minecraft.world.phys.Vec3;
import org.furagu94.guidedbullet.data.HomingGunConfig;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public interface IGuidedBulletAccess {
    GuidedBulletState sono1$getGuidanceState();

    void sono1$initGuidedMissile(HomingGunConfig config, @Nullable UUID ownerUuid, int targetEntityId, Vec3 initialVel, float expectedPelletDamage);

    void sono1$syncFromServer(byte phaseOrdinal, int targetEntityId, double x, double y, double z, double vx, double vy, double vz);
}