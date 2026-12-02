package org.furagu94.guidedbullet.lockon;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.furagu94.guidedbullet.config.ModConfigs;
import org.furagu94.guidedbullet.data.HomingGunConfig;
import org.furagu94.guidedbullet.guidance.InFlightMissileRegistry;
import org.furagu94.guidedbullet.guidance.MissileMath;
import org.furagu94.guidedbullet.integration.TaczBridge;
import org.furagu94.guidedbullet.network.C2SLockStatePacket;
import org.furagu94.guidedbullet.network.ModNetwork;
import org.furagu94.guidedbullet.network.S2CAngryTargetsPacket;
import org.furagu94.guidedbullet.network.S2CLockWarningPacket;
import org.furagu94.guidedbullet.targeting.TargetClassifier;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ServerLockManager {

    private static class ServerLockEntry {
        int sustainTicksLeft;

        ServerLockEntry(int sustainTicksLeft) {
            this.sustainTicksLeft = sustainTicksLeft;
        }
    }

    private static class PlayerLockState {
        TargetClassifier.TargetMode targetMode = TargetClassifier.TargetMode.HOSTILE_AND_NEUTRAL;
        @Nullable ResourceLocation gunId = null;
        final Map<Integer, ServerLockEntry> lockedTargets = new LinkedHashMap<>();
        final Deque<Integer> activeBurstQueue = new ArrayDeque<>();
        long lastPacketGameTime = -100L;
        long lastKeepAliveGameTime = 0L;
        int angrySyncTicker = 0;
    }

    private static final Map<UUID, PlayerLockState> STATES = new ConcurrentHashMap<>();
    private static final Map<UUID, Byte> LAST_WARNING_LEVELS = new ConcurrentHashMap<>();
    private static int warningSyncTicker = 0;

    private ServerLockManager() {
    }

    public static void setPlayerTargetMode(ServerPlayer player, TargetClassifier.TargetMode mode) {
        PlayerLockState state = STATES.computeIfAbsent(player.getUUID(), k -> new PlayerLockState());
        TargetClassifier.TargetMode validated = TargetClassifier.isModeAllowed(mode)
                ? mode
                : TargetClassifier.TargetMode.HOSTILE_AND_NEUTRAL;
        if (state.targetMode != validated) {
            state.targetMode = validated;
            state.lockedTargets.clear();
            state.activeBurstQueue.clear();
        }
    }

    public static void handleClientPacket(ServerPlayer player, C2SLockStatePacket msg) {
        long now = player.level().getGameTime();
        PlayerLockState state = STATES.computeIfAbsent(player.getUUID(), k -> new PlayerLockState());

        if ((now - state.lastPacketGameTime) < 1L && msg.lockedTargetIds().length > 0) {
            return;
        }
        state.lastPacketGameTime = now;

        int[] incomingIds = msg.lockedTargetIds();
        if (incomingIds.length == 0) {
            clearState(state);
            return;
        }

        ItemStack mainHand = player.getMainHandItem();
        ResourceLocation gunId = TaczBridge.getGunId(mainHand);
        HomingGunConfig config = TaczBridge.getHomingConfig(gunId);
        if (config == null || gunId == null || !TargetClassifier.isModeAllowed(state.targetMode)) {
            clearState(state);
            return;
        }

        if (!gunId.equals(state.gunId)) {
            state.lockedTargets.clear();
            state.activeBurstQueue.clear();
            state.gunId = gunId;
        }

        Vec3 eyePos = player.getEyePosition(1.0f);
        Vec3 look = player.getLookAngle();
        double maxRange = config.lockRange() * 1.15;
        double maxRangeSq = maxRange * maxRange;
        boolean postureOk = checkLockPosture(player, config);

        Map<Integer, ServerLockEntry> updatedMap = new LinkedHashMap<>();
        for (int rawId : incomingIds) {
            Entity rawEntity = player.level().getEntity(rawId);
            TargetClassifier.ResolvedTarget resolved = TargetClassifier.resolveTarget(rawEntity);
            if (resolved == null) continue;

            LivingEntity target = resolved.classificationRoot();
            if (!TargetClassifier.matchesMode(target, player, state.targetMode, id -> isActuallyAngryOnServer(player, target))) {
                continue;
            }
            if (player.distanceToSqr(target) > maxRangeSq) {
                continue;
            }

            int rootId = target.getId();
            ServerLockEntry existing = state.lockedTargets.get(rootId);
            if (existing != null) {
                updatedMap.put(rootId, existing);
            } else {
                if (!postureOk) continue;
                if (!TargetClassifier.hasLineOfSight(player.level(), eyePos, resolved.aimPos(), player)) continue;
                double angle = MissileMath.angleDegreesBetween(look, resolved.aimPos().subtract(eyePos));
                if (angle > config.lockFovDeg() * 1.35 + 5.0) continue;

                updatedMap.put(rootId, new ServerLockEntry(config.lockSustainTicks() + 10));
            }
        }

        state.lockedTargets.clear();
        state.lockedTargets.putAll(updatedMap);
        state.lastKeepAliveGameTime = now;
    }

    public static void tick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.isAlive()) continue;
            HomingGunConfig heldConfig = TaczBridge.getHomingConfig(player.getMainHandItem());
            if (heldConfig == null) continue;

            PlayerLockState state = STATES.computeIfAbsent(player.getUUID(), k -> new PlayerLockState());
            state.angrySyncTicker++;
            if (state.angrySyncTicker >= 5) {
                state.angrySyncTicker = 0;
                sendAngryTargetsSync(player, heldConfig.lockRange());
            }
        }

        Iterator<Map.Entry<UUID, PlayerLockState>> it = STATES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, PlayerLockState> entry = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            PlayerLockState state = entry.getValue();

            if (player == null || !player.isAlive()) {
                it.remove();
                continue;
            }
            if (state.lockedTargets.isEmpty() || state.gunId == null) {
                continue;
            }

            long now = player.level().getGameTime();
            if (now - state.lastKeepAliveGameTime > 30L) {
                clearState(state);
                continue;
            }

            ItemStack mainHand = player.getMainHandItem();
            ResourceLocation currentGunId = TaczBridge.getGunId(mainHand);
            HomingGunConfig config = TaczBridge.getHomingConfig(currentGunId);
            if (config == null || !state.gunId.equals(currentGunId) || TaczBridge.isReloading(player)) {
                clearState(state);
                continue;
            }

            boolean postureOk = checkLockPosture(player, config);
            Vec3 eyePos = player.getEyePosition(1.0f);
            double maxRangeSq = (config.lockRange() * 1.15) * (config.lockRange() * 1.15);

            Iterator<Map.Entry<Integer, ServerLockEntry>> targetIt = state.lockedTargets.entrySet().iterator();
            while (targetIt.hasNext()) {
                Map.Entry<Integer, ServerLockEntry> tEntry = targetIt.next();
                Entity rawTarget = player.level().getEntity(tEntry.getKey());
                TargetClassifier.ResolvedTarget resolved = TargetClassifier.resolveTarget(rawTarget);

                if (resolved == null || !TargetClassifier.matchesMode(
                        resolved.classificationRoot(), player, state.targetMode, id -> isActuallyAngryOnServer(player, resolved.classificationRoot()))) {
                    targetIt.remove();
                    continue;
                }

                LivingEntity target = resolved.classificationRoot();
                double angle = MissileMath.angleDegreesBetween(player.getLookAngle(), resolved.aimPos().subtract(eyePos));
                boolean inRange = player.distanceToSqr(target) <= maxRangeSq;
                boolean inFov = angle <= config.lockFovDeg() * 1.25 + 3.0;
                boolean hasLos = TargetClassifier.hasLineOfSight(player.level(), eyePos, resolved.aimPos(), player);

                if (postureOk && inRange && inFov && hasLos) {
                    tEntry.getValue().sustainTicksLeft = config.lockSustainTicks() + 10;
                } else {
                    tEntry.getValue().sustainTicksLeft--;
                    if (tEntry.getValue().sustainTicksLeft <= 0) {
                        targetIt.remove();
                    }
                }
            }
        }

        updatePlayerWarnings(server);
    }

    private static void updatePlayerWarnings(MinecraftServer server) {
        warningSyncTicker++;
        boolean periodicSync = (warningSyncTicker >= 10);
        if (periodicSync) {
            warningSyncTicker = 0;
        }

        Map<UUID, Byte> currentWarnings = new HashMap<>();

        // 1. 飛翔中の誘導弾から「ミサイル接近中 (level=2)」を集計
        Set<Integer> missileTargetIds = new HashSet<>();
        for (ServerLevel sl : server.getAllLevels()) {
            InFlightMissileRegistry.SERVER.collectActiveTargets(sl, missileTargetIds);
            for (int tgtId : missileTargetIds) {
                Entity e = sl.getEntity(tgtId);
                if (e instanceof ServerPlayer targetPlayer && targetPlayer.isAlive()) {
                    currentWarnings.put(targetPlayer.getUUID(), (byte) 2);
                }
            }
            missileTargetIds.clear();
        }

        // 2. ロック完了されている対象から「ロックオン警戒 (level=1)」を集計
        for (Map.Entry<UUID, PlayerLockState> entry : STATES.entrySet()) {
            ServerPlayer shooter = server.getPlayerList().getPlayer(entry.getKey());
            if (shooter == null) continue;
            for (Integer tgtId : entry.getValue().lockedTargets.keySet()) {
                Entity e = shooter.level().getEntity(tgtId);
                if (e instanceof ServerPlayer targetPlayer && targetPlayer.isAlive()) {
                    currentWarnings.putIfAbsent(targetPlayer.getUUID(), (byte) 1);
                }
            }
        }

        // 3. 変化時または10Tickごとに通知送信
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID uuid = player.getUUID();
            byte nextLevel = currentWarnings.getOrDefault(uuid, (byte) 0);
            byte prevLevel = LAST_WARNING_LEVELS.getOrDefault(uuid, (byte) 0);

            if (nextLevel != prevLevel || (nextLevel > 0 && periodicSync)) {
                if (nextLevel > 0) {
                    LAST_WARNING_LEVELS.put(uuid, nextLevel);
                    ModNetwork.sendToPlayer(player, new S2CLockWarningPacket(nextLevel, 25));
                } else {
                    LAST_WARNING_LEVELS.remove(uuid);
                    ModNetwork.sendToPlayer(player, new S2CLockWarningPacket((byte) 0, 0));
                }
            }
        }
    }

    private static void sendAngryTargetsSync(ServerPlayer player, double range) {
        AABB box = player.getBoundingBox().inflate(range);
        List<Entity> candidates = player.level().getEntities(player, box, e ->
                e instanceof LivingEntity && e.isAlive() && isActuallyAngryOnServer(player, (LivingEntity) e));
        List<Integer> ids = new ArrayList<>();
        for (Entity e : candidates) {
            if (e instanceof NeutralMob) {
                ids.add(e.getId());
            }
        }
        int[] arr = new int[ids.size()];
        for (int i = 0; i < ids.size(); i++) {
            arr[i] = ids.get(i);
        }
        ModNetwork.sendToPlayer(player, new S2CAngryTargetsPacket(arr));
    }

    private static boolean isActuallyAngryOnServer(ServerPlayer player, LivingEntity entity) {
        if (entity instanceof NeutralMob neutral && neutral.isAngryAt(player)) {
            return true;
        }
        return entity instanceof Mob mob && mob.getTarget() == player;
    }

    public static int prepareBurstQueueAndGetCount(ServerPlayer shooter, ItemStack gunStack, HomingGunConfig config) {
        ResourceLocation gunId = TaczBridge.getGunId(gunStack);
        if (gunId == null) return 0;
        PlayerLockState state = STATES.get(shooter.getUUID());
        if (state == null) return 0;

        state.activeBurstQueue.clear();
        if (state.lockedTargets.isEmpty() || !gunId.equals(state.gunId)) {
            return 0;
        }

        List<LivingEntity> candidates = new ArrayList<>();
        for (Integer id : state.lockedTargets.keySet()) {
            Entity e = shooter.level().getEntity(id);
            if (e instanceof LivingEntity living && living.isAlive()) {
                candidates.add(living);
            }
        }
        if (candidates.isEmpty()) return 0;

        int cap = TaczBridge.getAllocationCapacity(shooter, gunStack, config);
        float perPelletDamage = TaczBridge.getPerPelletExpectedDamage(gunStack, gunId, config);
        TargetAllocator.AllocationResult result = TargetAllocator.allocate(
                shooter, candidates, InFlightMissileRegistry.SERVER,
                perPelletDamage, cap, ModConfigs.SERVER.priorityMode.get()
        );
        for (LivingEntity target : result.queue()) {
            state.activeBurstQueue.addLast(target.getId());
        }
        return state.activeBurstQueue.size();
    }

    public static int pollNextTargetForShot(ServerPlayer shooter, @Nullable ResourceLocation bulletGunId, HomingGunConfig config) {
        if (bulletGunId == null) return -1;
        PlayerLockState state = STATES.get(shooter.getUUID());
        if (state == null || state.lockedTargets.isEmpty() || !bulletGunId.equals(state.gunId)) {
            return -1;
        }

        while (!state.activeBurstQueue.isEmpty()) {
            int queuedId = state.activeBurstQueue.pollFirst();
            Entity e = shooter.level().getEntity(queuedId);
            if (e instanceof LivingEntity living && living.isAlive() && state.lockedTargets.containsKey(queuedId)) {
                return queuedId;
            }
        }

        List<LivingEntity> candidates = new ArrayList<>();
        for (Integer id : state.lockedTargets.keySet()) {
            Entity e = shooter.level().getEntity(id);
            if (e instanceof LivingEntity living && living.isAlive()) {
                candidates.add(living);
            }
        }
        if (candidates.isEmpty()) return -1;

        ItemStack held = shooter.getMainHandItem();
        int bulletAmount = TaczBridge.getBulletAmount(held, bulletGunId);
        float perPelletDamage = TaczBridge.getPerPelletExpectedDamage(held, bulletGunId, config);
        int cap = TaczBridge.getAllocationCapacity(shooter, held, config);
        int effectiveCap = Math.max(bulletAmount, cap);

        TargetAllocator.AllocationResult result = TargetAllocator.allocate(
                shooter,
                candidates,
                InFlightMissileRegistry.SERVER,
                perPelletDamage,
                effectiveCap,
                ModConfigs.SERVER.priorityMode.get()
        );
        if (result.queue().isEmpty()) {
            return -1;
        }
        return result.queue().get(0).getId();
    }

    public static boolean isDataLinkAlive(MinecraftServer server, UUID shooterUuid, int targetEntityId, ResourceLocation bulletGunId) {
        ServerPlayer player = server.getPlayerList().getPlayer(shooterUuid);
        if (player == null || !player.isAlive()) return false;
        PlayerLockState state = STATES.get(shooterUuid);
        if (state == null || !bulletGunId.equals(state.gunId)) return false;
        return state.lockedTargets.containsKey(targetEntityId);
    }

    public static void remove(UUID playerUuid) {
        STATES.remove(playerUuid);
        LAST_WARNING_LEVELS.remove(playerUuid);
    }

    private static boolean checkLockPosture(ServerPlayer player, HomingGunConfig config) {
        if (TaczBridge.isReloading(player)) return false;
        boolean aiming = TaczBridge.isAiming(player);
        return switch (config.lockMode()) {
            case ADS_ONLY -> aiming;
            case HIPFIRE_ONLY -> !aiming;
            case BOTH -> true;
        };
    }

    private static void clearState(PlayerLockState state) {
        state.lockedTargets.clear();
        state.activeBurstQueue.clear();
        state.gunId = null;
    }
}