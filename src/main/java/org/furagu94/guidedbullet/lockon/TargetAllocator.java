package org.furagu94.guidedbullet.lockon;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.furagu94.guidedbullet.config.ModConfigs;
import org.furagu94.guidedbullet.guidance.InFlightMissileRegistry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TargetAllocator {

    public record AllocationResult(List<LivingEntity> queue, Map<Integer, Integer> countsByTargetId) {
        public static final AllocationResult EMPTY = new AllocationResult(Collections.emptyList(), Collections.emptyMap());

        public int totalShots() {
            return queue.size();
        }
    }

    private TargetAllocator() {
    }

    public static AllocationResult allocate(
            Player shooter,
            Collection<LivingEntity> lockedTargets,
            InFlightMissileRegistry registry,
            float assumedDamage,
            int maxCapacity,
            ModConfigs.TargetPriorityMode priorityMode
    ) {
        if (lockedTargets.isEmpty() || maxCapacity <= 0 || assumedDamage <= 0.0f) {
            return AllocationResult.EMPTY;
        }

        Vec3 eyePos = shooter.getEyePosition(1.0f);
        Vec3 lookDir = shooter.getLookAngle().normalize();

        List<LivingEntity> sorted = new ArrayList<>();
        for (LivingEntity target : lockedTargets) {
            if (target != null && target.isAlive() && !target.isRemoved()) {
                sorted.add(target);
            }
        }
        if (sorted.isEmpty()) {
            return AllocationResult.EMPTY;
        }

        sorted.sort((a, b) -> {
            if (priorityMode == ModConfigs.TargetPriorityMode.DISTANCE) {
                return Double.compare(a.distanceToSqr(shooter), b.distanceToSqr(shooter));
            }
            double dotA = lookDir.dot(a.getBoundingBox().getCenter().subtract(eyePos).normalize());
            double dotB = lookDir.dot(b.getBoundingBox().getCenter().subtract(eyePos).normalize());
            int cmp = Double.compare(dotB, dotA);
            if (Math.abs(dotA - dotB) < 0.001) {
                return Double.compare(a.distanceToSqr(shooter), b.distanceToSqr(shooter));
            }
            return cmp;
        });

        List<LivingEntity> queue = new ArrayList<>();
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        int remaining = maxCapacity;

        for (LivingEntity target : sorted) {
            if (remaining <= 0) {
                break;
            }
            float incoming = registry.getIncomingDamage(shooter.level(), shooter.getUUID(), target.getId());
            float effectiveHp = Math.max(0.0f, target.getHealth() - incoming);
            if (effectiveHp <= 0.0001f) {
                continue;
            }
            int needed = (int) Math.ceil(effectiveHp / assumedDamage);
            int assign = Math.min(needed, remaining);
            if (assign <= 0) {
                continue;
            }
            for (int i = 0; i < assign; i++) {
                queue.add(target);
            }
            counts.put(target.getId(), assign);
            remaining -= assign;
        }

        return new AllocationResult(queue, counts);
    }
}