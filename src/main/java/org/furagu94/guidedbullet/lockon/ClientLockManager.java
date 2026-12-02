package org.furagu94.guidedbullet.lockon;

import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.furagu94.guidedbullet.client.ClientKeybinds;
import org.furagu94.guidedbullet.client.ClientSoundHandler;
import org.furagu94.guidedbullet.config.ModConfigs;
import org.furagu94.guidedbullet.data.HomingGunConfig;
import org.furagu94.guidedbullet.guidance.IGuidedBulletAccess;
import org.furagu94.guidedbullet.guidance.InFlightMissileRegistry;
import org.furagu94.guidedbullet.guidance.MissileMath;
import org.furagu94.guidedbullet.integration.TaczBridge;
import org.furagu94.guidedbullet.network.C2SLockStatePacket;
import org.furagu94.guidedbullet.network.C2STargetModePacket;
import org.furagu94.guidedbullet.network.ModNetwork;
import org.furagu94.guidedbullet.network.S2CAngryTargetsPacket;
import org.furagu94.guidedbullet.network.S2CBulletGuidanceSyncPacket;
import org.furagu94.guidedbullet.targeting.TargetClassifier;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Mod.EventBusSubscriber(modid = "guidedbullet", bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientLockManager {

    public static final class LockSlot {
        public final int entityId;
        public float progress = 0.0f;
        public boolean locked = false;
        public int sustainTicksRemaining = 0;
        public boolean hasLos = false;

        LockSlot(int entityId) {
            this.entityId = entityId;
        }
    }

    public record HudDisplayPlan(int entityId, int assignedShots) {
    }

    private static TargetClassifier.TargetMode currentTargetMode = TargetClassifier.TargetMode.HOSTILE_AND_NEUTRAL;

    private static final Set<Integer> SERVER_ANGRY_IDS = ConcurrentHashMap.newKeySet();
    private static long lastAngrySyncTimeMillis = 0L;

    @Nullable
    private static ResourceLocation activeGunId = null;
    @Nullable
    private static HomingGunConfig activeGunConfig = null;
    private static FireMode activeFireMode = FireMode.UNKNOWN;

    private static final Map<Integer, LockSlot> LOCK_SLOTS = new LinkedHashMap<>();
    private static TargetAllocator.AllocationResult currentAllocation = TargetAllocator.AllocationResult.EMPTY;
    private static List<HudDisplayPlan> hudDisplayPlans = Collections.emptyList();
    private static Set<Integer> prevHudLockedIds = new HashSet<>();

    private static int[] lastSentLockedIds = new int[0];
    private static int keepAliveCounter = 0;

    private ClientLockManager() {
    }

    @SubscribeEvent
    public static void onClientLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        if (!TargetClassifier.isModeAllowed(currentTargetMode)) {
            currentTargetMode = TargetClassifier.TargetMode.HOSTILE_AND_NEUTRAL;
        }
        ModNetwork.sendToServer(new C2STargetModePacket((byte) currentTargetMode.ordinal()));
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        Level level = mc.level;
        if (player == null || level == null || !player.isAlive()) {
            resetAll(true);
            InFlightMissileRegistry.CLIENT.clearAll();
            return;
        }
        if (mc.isPaused()) {
            return;
        }

        while (ClientKeybinds.CYCLE_TARGET_MODE.consumeClick()) {
            cycleTargetMode(player);
        }

        if (System.currentTimeMillis() - lastAngrySyncTimeMillis > 2000L) {
            SERVER_ANGRY_IDS.clear();
        }

        ItemStack mainHand = player.getMainHandItem();
        ResourceLocation gunId = TaczBridge.getGunId(mainHand);
        HomingGunConfig config = TaczBridge.getHomingConfig(gunId);

        if (config == null || gunId == null) {
            resetAll(true);
            return;
        }

        if (!gunId.equals(activeGunId)) {
            resetAll(true);
            activeGunId = gunId;
        }
        activeGunConfig = config;
        activeFireMode = TaczBridge.getFireMode(mainHand);

        boolean reloading = TaczBridge.isReloading(player);
        if (reloading) {
            resetAll(true);
            activeGunId = gunId;
            activeGunConfig = config;
            activeFireMode = TaczBridge.getFireMode(mainHand);
            return;
        }

        boolean postureOk = matchesPosture(player, config);
        Vec3 eyePos = player.getEyePosition(1.0f);
        Vec3 look = player.getLookAngle();
        double range = config.lockRange();
        double rangeSq = range * range;
        int maxTargetLimit = TaczBridge.getMaxLockTargets(player, mainHand, config);
        int capacity = TaczBridge.getAllocationCapacity(player, mainHand, config);
        float perPelletDamage = TaczBridge.getPerPelletExpectedDamage(mainHand, gunId, config);
        int bulletAmount = TaczBridge.getBulletAmount(mainHand, gunId);

        // 1. FOV内の有効な視認対象を探す
        Map<Integer, TargetClassifier.ResolvedTarget> visibleMap = new HashMap<>();
        Map<Integer, Double> angleByRoot = new HashMap<>();
        if (postureOk && maxTargetLimit > 0) {
            AABB box = player.getBoundingBox().inflate(range);
            List<Entity> entities = level.getEntities(player, box, e -> e != player && e.isAlive());

            for (Entity raw : entities) {
                TargetClassifier.ResolvedTarget resolved = TargetClassifier.resolveTarget(raw);
                if (resolved == null) continue;
                LivingEntity root = resolved.classificationRoot();
                if (!TargetClassifier.matchesMode(root, player, currentTargetMode, ClientLockManager::isServerMarkedAngry)) continue;
                if (resolved.aimPos().distanceToSqr(eyePos) > rangeSq) continue;

                double angle = MissileMath.angleDegreesBetween(look, resolved.aimPos().subtract(eyePos));
                if (angle > config.lockFovDeg()) continue;
                if (!TargetClassifier.hasLineOfSight(level, eyePos, resolved.aimPos(), player)) continue;

                int rootId = root.getId();
                if (!angleByRoot.containsKey(rootId) || angle < angleByRoot.get(rootId)) {
                    angleByRoot.put(rootId, angle);
                    visibleMap.put(rootId, resolved);
                }
            }
        }

        if (maxTargetLimit == 1 && !LOCK_SLOTS.isEmpty()) {
            Integer lockedOne = null;
            for (LockSlot s : LOCK_SLOTS.values()) {
                if (s.locked) {
                    lockedOne = s.entityId;
                    break;
                }
            }
            if (lockedOne != null) {
                final int keepId = lockedOne;
                LOCK_SLOTS.keySet().removeIf(id -> id != keepId);
            } else if (!visibleMap.isEmpty()) {
                Integer bestVisible = visibleMap.keySet().stream()
                        .min(Comparator.comparingDouble(id -> angleByRoot.getOrDefault(id, 999.0)))
                        .orElse(null);
                if (bestVisible != null) {
                    LOCK_SLOTS.keySet().removeIf(id -> !id.equals(bestVisible));
                }
            }
        }

        // 2. 既存の LockSlot を更新
        Set<Integer> newlyLockedIds = new HashSet<>();
        List<LivingEntity> lockedTargets = new ArrayList<>();
        Iterator<Map.Entry<Integer, LockSlot>> it = LOCK_SLOTS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, LockSlot> entry = it.next();
            int id = entry.getKey();
            LockSlot slot = entry.getValue();

            Entity raw = level.getEntity(id);
            TargetClassifier.ResolvedTarget resolved = TargetClassifier.resolveTarget(raw);
            if (resolved == null || !TargetClassifier.matchesMode(
                    resolved.classificationRoot(), player, currentTargetMode, ClientLockManager::isServerMarkedAngry)) {
                it.remove();
                continue;
            }

            boolean visibleNow = visibleMap.containsKey(id);
            slot.hasLos = visibleNow;

            if (slot.locked) {
                if (visibleNow) {
                    slot.sustainTicksRemaining = config.lockSustainTicks();
                } else {
                    slot.sustainTicksRemaining--;
                    if (slot.sustainTicksRemaining <= 0) {
                        it.remove();
                        continue;
                    }
                }
                lockedTargets.add(resolved.classificationRoot());
            } else {
                if (visibleNow) {
                    slot.progress = Math.min(1.0f, slot.progress + (1.0f / config.lockTimeTicks()));
                    if (slot.progress >= 1.0f) {
                        slot.locked = true;
                        slot.sustainTicksRemaining = config.lockSustainTicks();
                        lockedTargets.add(resolved.classificationRoot());
                        newlyLockedIds.add(id);
                    }
                } else {
                    slot.progress = Math.max(0.0f, slot.progress - (1.75f / config.lockTimeTicks()));
                    if (slot.progress <= 0.0f) {
                        it.remove();
                    }
                }
            }
        }

        // 3. 新規候補を追加
        TargetAllocator.AllocationResult preAlloc = TargetAllocator.allocate(
                player, lockedTargets, InFlightMissileRegistry.CLIENT,
                perPelletDamage, capacity, ModConfigs.SERVER.priorityMode.get()
        );
        int freeSlots = Math.max(0, maxTargetLimit - lockedTargets.size());
        boolean capacityRemaining = preAlloc.totalShots() < capacity;

        if (freeSlots > 0 && capacityRemaining && !visibleMap.isEmpty()) {
            List<Integer> sortedVisible = new ArrayList<>(visibleMap.keySet());
            sortedVisible.sort(Comparator.comparingDouble(id -> angleByRoot.getOrDefault(id, 999.0)));

            for (Integer visibleId : sortedVisible) {
                if (LOCK_SLOTS.size() >= maxTargetLimit) {
                    break;
                }
                if (!LOCK_SLOTS.containsKey(visibleId)) {
                    LockSlot newSlot = new LockSlot(visibleId);
                    newSlot.hasLos = true;
                    newSlot.progress = Math.min(1.0f, 1.0f / config.lockTimeTicks());
                    if (newSlot.progress >= 1.0f) {
                        newSlot.locked = true;
                        newSlot.sustainTicksRemaining = config.lockSustainTicks();
                        Entity raw = level.getEntity(visibleId);
                        if (raw instanceof LivingEntity living) {
                            lockedTargets.add(living);
                            newlyLockedIds.add(visibleId);
                        }
                    }
                    LOCK_SLOTS.put(visibleId, newSlot);
                }
            }
        }

        // 4. リアルタイム最適弾数割り振り
        currentAllocation = TargetAllocator.allocate(
                player,
                lockedTargets,
                InFlightMissileRegistry.CLIENT,
                perPelletDamage,
                capacity,
                ModConfigs.SERVER.priorityMode.get()
        );

        // 5. HUDに表示するターゲット一覧を確定し、表示されているターゲットにのみロック音を鳴らす
        hudDisplayPlans = buildHudDisplayPlans(bulletAmount);
        playSoundsForHudTargets(bulletAmount, newlyLockedIds);

        syncToServerIfNeeded(lockedTargets);
    }

    private static List<HudDisplayPlan> buildHudDisplayPlans(int bulletAmount) {
        if (LOCK_SLOTS.isEmpty()) {
            return Collections.emptyList();
        }
        List<HudDisplayPlan> plans = new ArrayList<>();
        if (activeFireMode == FireMode.AUTO) {
            Map<Integer, Integer> nextShotCounts = new LinkedHashMap<>();
            List<LivingEntity> queue = currentAllocation.queue();
            int limit = Math.min(bulletAmount, queue.size());
            for (int i = 0; i < limit; i++) {
                int id = queue.get(i).getId();
                nextShotCounts.merge(id, 1, Integer::sum);
            }

            for (Map.Entry<Integer, Integer> e : nextShotCounts.entrySet()) {
                if (LOCK_SLOTS.containsKey(e.getKey())) {
                    plans.add(new HudDisplayPlan(e.getKey(), e.getValue()));
                }
            }

            if (limit < bulletAmount) {
                if (bulletAmount <= 1) {
                    int candId = getCandidateEntityId();
                    if (candId >= 0 && !nextShotCounts.containsKey(candId) && LOCK_SLOTS.containsKey(candId)) {
                        plans.add(new HudDisplayPlan(candId, 0));
                    }
                } else {
                    for (LockSlot slot : LOCK_SLOTS.values()) {
                        if (!nextShotCounts.containsKey(slot.entityId) && !slot.locked) {
                            plans.add(new HudDisplayPlan(slot.entityId, 0));
                        }
                    }
                }
            }
        } else {
            for (LockSlot slot : LOCK_SLOTS.values()) {
                int assigned = currentAllocation.countsByTargetId().getOrDefault(slot.entityId, 0);
                plans.add(new HudDisplayPlan(slot.entityId, assigned));
            }
        }
        return plans;
    }

    private static void playSoundsForHudTargets(int bulletAmount, Set<Integer> newlyLockedIds) {
        Set<Integer> nowHudLockedIds = new HashSet<>();
        boolean hudLocking = false;
        boolean hudNewlyLocked = false;

        for (HudDisplayPlan plan : hudDisplayPlans) {
            LockSlot slot = LOCK_SLOTS.get(plan.entityId());
            if (slot == null) continue;
            if (slot.locked) {
                nowHudLockedIds.add(slot.entityId);
                if (newlyLockedIds.contains(slot.entityId)) {
                    hudNewlyLocked = true;
                }
            } else if (slot.hasLos) {
                hudLocking = true;
            }
        }

        boolean singleAutoHud = (activeFireMode == FireMode.AUTO && bulletAmount <= 1);
        if (singleAutoHud) {
            // 1枠表示フルオート時：HUD上で未ロック→ロック完了になった瞬間のみ1回鳴らす（裏のロック完了は無視）
            if (prevHudLockedIds.isEmpty() && !nowHudLockedIds.isEmpty()) {
                ClientSoundHandler.playLockCompleteSound();
            } else if (nowHudLockedIds.isEmpty() && hudLocking) {
                ClientSoundHandler.playLockingTickSound();
            }
        } else {
            if (hudNewlyLocked) {
                ClientSoundHandler.playLockCompleteSound();
            } else if (hudLocking) {
                ClientSoundHandler.playLockingTickSound();
            }
        }

        prevHudLockedIds = nowHudLockedIds;
    }

    public static void cycleTargetMode(Player player) {
        currentTargetMode = currentTargetMode.nextAllowed();
        resetAll(true);
        player.displayClientMessage(Component.literal("§b[ロック対象] §f" + currentTargetMode.getDisplayName()), true);
        if (Minecraft.getInstance().getConnection() != null) {
            ModNetwork.sendToServer(new C2STargetModePacket((byte) currentTargetMode.ordinal()));
        }
    }

    private static boolean matchesPosture(Player player, HomingGunConfig config) {
        boolean aiming = TaczBridge.isAiming(player);
        return switch (config.lockMode()) {
            case ADS_ONLY -> aiming;
            case HIPFIRE_ONLY -> !aiming;
            case BOTH -> true;
        };
    }

    private static void syncToServerIfNeeded(List<LivingEntity> lockedTargets) {
        int[] currentIds = new int[lockedTargets.size()];
        for (int i = 0; i < lockedTargets.size(); i++) {
            currentIds[i] = lockedTargets.get(i).getId();
        }

        keepAliveCounter++;
        boolean changed = !java.util.Arrays.equals(currentIds, lastSentLockedIds);
        if (changed || (currentIds.length > 0 && keepAliveCounter >= 10)) {
            keepAliveCounter = 0;
            lastSentLockedIds = currentIds;
            ModNetwork.sendToServer(new C2SLockStatePacket(currentIds));
        }
    }

    private static void resetAll(boolean notifyServer) {
        activeGunId = null;
        activeGunConfig = null;
        activeFireMode = FireMode.UNKNOWN;
        LOCK_SLOTS.clear();
        currentAllocation = TargetAllocator.AllocationResult.EMPTY;
        hudDisplayPlans = Collections.emptyList();
        prevHudLockedIds.clear();
        if (notifyServer && lastSentLockedIds.length > 0) {
            lastSentLockedIds = new int[0];
            keepAliveCounter = 0;
            if (Minecraft.getInstance().getConnection() != null) {
                ModNetwork.sendToServer(new C2SLockStatePacket(new int[0]));
            }
        }
    }

    public static void handleBulletSync(S2CBulletGuidanceSyncPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        Entity entity = mc.level.getEntity(msg.bulletEntityId());
        if (entity instanceof EntityKineticBullet bullet && bullet instanceof IGuidedBulletAccess access) {
            access.sono1$syncFromServer(
                    msg.phaseOrdinal(),
                    msg.targetEntityId(),
                    msg.x(), msg.y(), msg.z(),
                    msg.vx(), msg.vy(), msg.vz()
            );
        }
    }

    public static void onClientBulletSpawned(int bulletEntityId, UUID ownerUuid, int targetEntityId, float expectedDamage) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.getUUID().equals(ownerUuid)) {
            InFlightMissileRegistry.CLIENT.trackBullet(bulletEntityId, ownerUuid, targetEntityId, expectedDamage);
        }
    }

    public static void handleAngryTargetsSync(S2CAngryTargetsPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        SERVER_ANGRY_IDS.clear();
        for (int id : msg.entityIds()) {
            SERVER_ANGRY_IDS.add(id);
        }
        lastAngrySyncTimeMillis = System.currentTimeMillis();
    }

    private static boolean isServerMarkedAngry(int entityId) {
        return SERVER_ANGRY_IDS.contains(entityId);
    }

    public static Map<Integer, LockSlot> getLockSlots() {
        return LOCK_SLOTS;
    }

    public static List<HudDisplayPlan> getHudDisplayPlans() {
        return hudDisplayPlans;
    }

    public static TargetAllocator.AllocationResult getCurrentAllocation() {
        return currentAllocation;
    }

    public static FireMode getActiveFireMode() {
        return activeFireMode;
    }

    @Nullable
    public static HomingGunConfig getActiveGunConfig() {
        return activeGunConfig;
    }

    public static int getCandidateEntityId() {
        if (!currentAllocation.queue().isEmpty()) {
            return currentAllocation.queue().get(0).getId();
        }
        LockSlot best = getFirstBestSlot();
        return best != null ? best.entityId : -1;
    }

    @Nullable
    private static LockSlot getFirstBestSlot() {
        LockSlot best = null;
        for (LockSlot slot : LOCK_SLOTS.values()) {
            if (slot.locked) return slot;
            if (best == null || slot.progress > best.progress) {
                best = slot;
            }
        }
        return best;
    }

    public static TargetClassifier.TargetMode getTargetMode() {
        return currentTargetMode;
    }
}