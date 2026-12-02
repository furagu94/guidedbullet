package org.furagu94.guidedbullet.guidance;

import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.fml.DistExecutor;
import org.furagu94.guidedbullet.data.HomingGunConfig;
import org.furagu94.guidedbullet.integration.TaczBridge;
import org.furagu94.guidedbullet.lockon.ClientLockManager;
import org.furagu94.guidedbullet.lockon.ServerLockManager;
import org.furagu94.guidedbullet.network.ModNetwork;
import org.furagu94.guidedbullet.network.S2CBulletGuidanceSyncPacket;
import org.furagu94.guidedbullet.targeting.TargetClassifier;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public class GuidedBulletState {

    public enum Phase {
        NONE,
        BOOSTER_DELAY,
        MIDCOURSE,
        TERMINAL_SEEKER,
        BALLISTIC;

        public static Phase fromOrdinal(byte ord) {
            Phase[] values = values();
            return (ord >= 0 && ord < values.length) ? values[ord] : BALLISTIC;
        }
    }

    public enum TickAction {
        NONE,
        CONTINUE_GUIDED,
        PROXIMITY_DETONATE,
        SELF_DESTRUCT
    }

    private Phase phase = Phase.NONE;
    @Nullable
    private HomingGunConfig config;
    @Nullable
    private ResourceLocation gunId;
    @Nullable
    private UUID ownerUuid;
    private int targetEntityId = -1;
    private Vec3 curDir = new Vec3(0, 0, 1);
    private double cruiseSpeed = 1.0;
    private float expectedPelletDamage = 10.0f;
    private int elapsedTicks = 0;
    private int fuelRemainingTicks = 0;
    private int syncTicker = 0;

    @Nullable
    private Entity cachedDetonateTarget = null;
    private Vec3 cachedDetonateHitPos = Vec3.ZERO;

    public boolean isManaged() {
        return phase != Phase.NONE;
    }

    public boolean isActivelyControlled() {
        return phase == Phase.BOOSTER_DELAY || phase == Phase.MIDCOURSE || phase == Phase.TERMINAL_SEEKER;
    }

    public Vec3 getCurDir() {
        return curDir;
    }

    public Vec3 getCruiseVelocity() {
        return curDir.scale(cruiseSpeed);
    }

    @Nullable
    public Entity getCachedDetonateTarget() {
        return cachedDetonateTarget;
    }

    public Vec3 getCachedDetonateHitPos() {
        return cachedDetonateHitPos;
    }

    public void initServer(HomingGunConfig config, ResourceLocation gunId, @Nullable UUID ownerUuid, int targetEntityId, Vec3 initialVel, float expectedPelletDamage) {
        this.config = config;
        this.gunId = gunId;
        this.ownerUuid = ownerUuid;
        this.targetEntityId = targetEntityId;
        this.expectedPelletDamage = Math.max(0.1f, expectedPelletDamage);
        this.cruiseSpeed = (config.cruiseSpeed() > 0.0f)
                ? Math.max(0.05, config.cruiseSpeed() / 20.0)
                : Math.max(0.05, initialVel.length());
        this.curDir = (initialVel.lengthSqr() > 1.0e-8) ? initialVel.normalize() : new Vec3(0, 0, 1);
        this.elapsedTicks = 0;
        this.fuelRemainingTicks = config.fuelTicks();
        this.syncTicker = 0;
        this.phase = (config.boosterDelayTicks() > 0) ? Phase.BOOSTER_DELAY : Phase.MIDCOURSE;
    }

    public void writeToSpawnBuffer(FriendlyByteBuf buf) {
        boolean active = isActivelyControlled() && config != null && gunId != null;
        buf.writeBoolean(active);
        if (active) {
            buf.writeResourceLocation(gunId);
            buf.writeByte((byte) phase.ordinal());
            buf.writeInt(targetEntityId);
            buf.writeDouble(cruiseSpeed);
            buf.writeInt(fuelRemainingTicks);
            buf.writeFloat(expectedPelletDamage);
        }
    }

    public void readFromSpawnBuffer(FriendlyByteBuf buf, EntityKineticBullet bullet) {
        boolean active = buf.readBoolean();
        if (!active) {
            this.phase = Phase.NONE;
            return;
        }
        ResourceLocation readGunId = buf.readResourceLocation();
        byte phaseOrd = buf.readByte();
        int tgtId = buf.readInt();
        double speed = buf.readDouble();
        int fuel = buf.readInt();
        float pelletDmg = buf.readFloat();

        HomingGunConfig loadedConfig = TaczBridge.getHomingConfig(readGunId);
        if (loadedConfig == null) {
            this.phase = Phase.NONE;
            return;
        }
        this.config = loadedConfig;
        this.gunId = readGunId;
        this.phase = Phase.fromOrdinal(phaseOrd);
        this.targetEntityId = tgtId;
        this.cruiseSpeed = Math.max(0.05, speed);
        this.fuelRemainingTicks = fuel;
        this.expectedPelletDamage = Math.max(0.1f, pelletDmg);
        Vec3 vel = bullet.getDeltaMovement();
        this.curDir = (vel.lengthSqr() > 1.0e-8) ? vel.normalize() : new Vec3(0, 0, 1);
        bullet.setDeltaMovement(getCruiseVelocity());

        if (isActivelyControlled() && bullet.getOwner() instanceof Player owner) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                    ClientLockManager.onClientBulletSpawned(bullet.getId(), owner.getUUID(), tgtId, this.expectedPelletDamage));
        }
    }

    public void syncFromServer(EntityKineticBullet bullet, byte phaseOrd, int targetId, double x, double y, double z, double vx, double vy, double vz) {
        Phase newPhase = Phase.fromOrdinal(phaseOrd);
        this.phase = newPhase;
        this.targetEntityId = targetId;

        if (!isActivelyControlled()) {
            InFlightMissileRegistry.CLIENT.untrackBullet(bullet.getId());
        }

        Vec3 serverPos = new Vec3(x, y, z);
        if (bullet.position().distanceToSqr(serverPos) > 1.5 * 1.5) {
            bullet.setPos(x, y, z);
        }
        Vec3 serverVel = new Vec3(vx, vy, vz);
        if (serverVel.lengthSqr() > 1.0e-8) {
            this.cruiseSpeed = serverVel.length();
            this.curDir = serverVel.normalize();
            bullet.setDeltaMovement(serverVel);
        }
    }

    public TickAction onTickHead(EntityKineticBullet bullet) {
        if (!isActivelyControlled() || config == null) {
            return TickAction.NONE;
        }

        Level level = bullet.level();
        boolean isServer = !level.isClientSide();
        this.elapsedTicks++;
        this.cachedDetonateTarget = null;

        // ① ブースター遅延フェーズ
        if (this.phase == Phase.BOOSTER_DELAY) {
            if (this.elapsedTicks > config.boosterDelayTicks()) {
                this.phase = Phase.MIDCOURSE;
                if (isServer) sendSync(bullet);
            } else {
                bullet.setDeltaMovement(getCruiseVelocity());
                return TickAction.CONTINUE_GUIDED;
            }
        }

        // 燃料消費チェック
        if (this.fuelRemainingTicks <= 0) {
            return handleGuidanceLost(bullet, isServer);
        }
        this.fuelRemainingTicks--;

        // ターゲット取得
        Entity target = (this.targetEntityId >= 0) ? level.getEntity(this.targetEntityId) : null;
        if (target == null || !target.isAlive() || target.isRemoved()) {
            return handleGuidanceLost(bullet, isServer);
        }

        // サーバー側で中間誘導(データリンク)の維持を判定
        Phase prevPhase = this.phase;
        if (isServer && this.phase == Phase.MIDCOURSE) {
            MinecraftServer server = level.getServer();
            boolean linkAlive = (server != null && ownerUuid != null && gunId != null)
                    && ServerLockManager.isDataLinkAlive(server, ownerUuid, targetEntityId, gunId);
            if (!linkAlive) {
                if (config.seekerEnabled()) {
                    this.phase = Phase.TERMINAL_SEEKER;
                } else {
                    return handleGuidanceLost(bullet, true);
                }
            }
        }

        // ③ 終末シーカー判定（ミサイル専用：視野角外または壁遮蔽で即ロスト）
        Vec3 pos = bullet.position();
        Entity aimEntity = resolveClosestAimPart(pos, target);
        Vec3 targetPos = aimEntity.getBoundingBox().getCenter();

        if (this.phase == Phase.TERMINAL_SEEKER) {
            Vec3 toTarget = targetPos.subtract(pos);
            double angle = MissileMath.angleDegreesBetween(this.curDir, toTarget);
            boolean inFov = angle <= config.seekerFovDeg();
            boolean hasLos = TargetClassifier.hasLineOfSight(level, pos, targetPos, bullet);

            if (!inFov || !hasLos) {
                if (isServer) {
                    return handleGuidanceLost(bullet, true);
                } else {
                    bullet.setDeltaMovement(getCruiseVelocity());
                    return TickAction.CONTINUE_GUIDED;
                }
            }
        }

        // 近接信管判定（サーバーのみ、最接近点CPAまたは直撃圏内で作動）
        if (isServer && config.fuzeType() == HomingGunConfig.FuzeType.PROXIMITY) {
            Vec3 nextPos = pos.add(this.curDir.scale(this.cruiseSpeed));
            if (shouldProximityDetonate(pos, nextPos, aimEntity.getBoundingBox(), config.proximityRadius())) {
                this.cachedDetonateTarget = aimEntity;
                this.phase = Phase.BALLISTIC;
                InFlightMissileRegistry.SERVER.untrackBullet(bullet.getId());
                MissileChunkLoader.release(bullet.getUUID());
                return TickAction.PROXIMITY_DETONATE;
            }
        }
        if (isServer) {
            MissileChunkLoader.updateTicket(bullet, this.ownerUuid, this.curDir);
        }

        // 旋回更新（壁回避・別Mob回避はこの後のステップで組み込みます）
        Vec3 desiredDir = targetPos.subtract(pos).normalize();
        this.curDir = MissileMath.rotateTowards(this.curDir, desiredDir, config.maxTurnDegPerSec());
        bullet.setDeltaMovement(getCruiseVelocity());

        if (isServer) {
            this.syncTicker++;
            if (prevPhase != this.phase || this.syncTicker >= 4) {
                this.syncTicker = 0;
                sendSync(bullet);
            }
        }

        return TickAction.CONTINUE_GUIDED;
    }

    private TickAction handleGuidanceLost(EntityKineticBullet bullet, boolean isServer) {
        if (this.phase == Phase.BALLISTIC || this.phase == Phase.NONE) {
            return TickAction.NONE;
        }
        this.phase = Phase.BALLISTIC;
        if (isServer) {
            InFlightMissileRegistry.SERVER.untrackBullet(bullet.getId());
            MissileChunkLoader.release(bullet.getUUID());
        } else {
            InFlightMissileRegistry.CLIENT.untrackBullet(bullet.getId());
        }

        if (config != null && config.selfDestructOnLost()) {
            return isServer ? TickAction.SELF_DESTRUCT : TickAction.NONE;
        }

        if (isServer) {
            sendSync(bullet);
        }
        return TickAction.NONE;
    }

    private void sendSync(EntityKineticBullet bullet) {
        Vec3 pos = bullet.position();
        Vec3 vel = bullet.getDeltaMovement();
        ModNetwork.sendToTracking(bullet, new S2CBulletGuidanceSyncPacket(
                bullet.getId(),
                (byte) this.phase.ordinal(),
                this.targetEntityId,
                pos.x, pos.y, pos.z,
                vel.x, vel.y, vel.z
        ));
    }

    private static Entity resolveClosestAimPart(Vec3 fromPos, Entity rootTarget) {
        if (rootTarget.isMultipartEntity()) {
            PartEntity<?>[] parts = rootTarget.getParts();
            if (parts != null && parts.length > 0) {
                Entity best = rootTarget;
                double bestDistSq = Double.MAX_VALUE;
                for (PartEntity<?> part : parts) {
                    if (part != null && part.isAlive()) {
                        double d = part.getBoundingBox().getCenter().distanceToSqr(fromPos);
                        if (d < bestDistSq) {
                            bestDistSq = d;
                            best = part;
                        }
                    }
                }
                return best;
            }
        }
        return rootTarget;
    }

    private boolean shouldProximityDetonate(Vec3 start, Vec3 end, AABB box, double radius) {
        Vec3 seg = end.subtract(start);
        double lenSq = seg.lengthSqr();
        double t = (lenSq < 1.0e-8)
                ? 0.0
                : Mth.clamp(box.getCenter().subtract(start).dot(seg) / lenSq, 0.0, 1.0);
        Vec3 closestOnSeg = start.add(seg.scale(t));

        double minDistSq = distanceToBoxSqr(box, closestOnSeg);
        if (minDistSq > radius * radius) {
            return false;
        }

        double curDistSq = distanceToBoxSqr(box, start);
        double nextDistSq = distanceToBoxSqr(box, end);

        boolean nearDirect = minDistSq <= 0.4 * 0.4;
        boolean passedCpaInTick = (t > 0.0 && t < 1.0);
        boolean movingAway = nextDistSq >= curDistSq;

        if (nearDirect || passedCpaInTick || movingAway) {
            this.cachedDetonateHitPos = closestPointOnBox(box, closestOnSeg);
            return true;
        }
        return false;
    }

    private static Vec3 closestPointOnBox(AABB box, Vec3 p) {
        return new Vec3(
                Mth.clamp(p.x, box.minX, box.maxX),
                Mth.clamp(p.y, box.minY, box.maxY),
                Mth.clamp(p.z, box.minZ, box.maxZ)
        );
    }

    private static double distanceToBoxSqr(AABB box, Vec3 p) {
        double dx = Math.max(0.0, Math.max(box.minX - p.x, p.x - box.maxX));
        double dy = Math.max(0.0, Math.max(box.minY - p.y, p.y - box.maxY));
        double dz = Math.max(0.0, Math.max(box.minZ - p.z, p.z - box.maxZ));
        return dx * dx + dy * dy + dz * dz;
    }
}