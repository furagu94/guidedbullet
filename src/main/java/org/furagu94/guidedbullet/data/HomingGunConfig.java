package org.furagu94.guidedbullet.data;

import com.mojang.logging.LogUtils;
import com.tacz.guns.resource.pojo.data.gun.BulletData;
import com.tacz.guns.resource.pojo.data.gun.ExplosionData;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Locale;
import java.util.Map;

public record HomingGunConfig(
        boolean enabled,
        LockMode lockMode,
        float lockFovDeg,
        float lockRange,
        float lockTimeSec,
        float lockSustainSec,
        int maxLocks,
        float assumedDamage,
        boolean hasExplicitAssumedDamage,
        float boosterDelaySec,
        float cruiseSpeed,
        float maxTurnDegPerSec,
        float fuelTimeSec,
        float wallDetectDistance,
        FuzeType fuzeType,
        float proximityRadius,
        boolean seekerEnabled,
        float seekerFovDeg,
        boolean selfDestructOnLost
) {
    private static final Logger LOGGER = LogUtils.getLogger();

    public enum LockMode {
        ADS_ONLY,
        HIPFIRE_ONLY,
        BOTH;

        public static LockMode parse(String raw, @Nullable ResourceLocation gunId) {
            if (raw == null) return ADS_ONLY;
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "ADS_ONLY", "ADS" -> ADS_ONLY;
                case "HIPFIRE_ONLY", "HIPFIRE" -> HIPFIRE_ONLY;
                case "BOTH", "ALL" -> BOTH;
                default -> {
                    LOGGER.warn("[GuidedBullet Guidance] Unknown lock_mode '{}' in gun '{}', fallback to ADS_ONLY", raw, gunId);
                    yield ADS_ONLY;
                }
            };
        }
    }

    public enum FuzeType {
        DIRECT,
        PROXIMITY;

        public static FuzeType parse(String raw, @Nullable ResourceLocation gunId) {
            if (raw == null) return DIRECT;
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "DIRECT" -> DIRECT;
                case "PROXIMITY" -> PROXIMITY;
                default -> {
                    LOGGER.warn("[GuidedBullet Guidance] Unknown fuze_type '{}' in gun '{}', fallback to DIRECT", raw, gunId);
                    yield DIRECT;
                }
            };
        }
    }

    public int lockTimeTicks() {
        return Math.max(1, Math.round(lockTimeSec * 20.0f));
    }

    public int lockSustainTicks() {
        return Math.max(0, Math.round(lockSustainSec * 20.0f));
    }

    public int boosterDelayTicks() {
        return Math.max(0, Math.round(boosterDelaySec * 20.0f));
    }

    public int fuelTicks() {
        return Math.max(1, Math.round(fuelTimeSec * 20.0f));
    }

    @Nullable
    public static HomingGunConfig fromGunData(@Nullable ResourceLocation gunId, @Nullable GunData gunData) {
        if (gunData == null) return null;
        Map<String, Object> scriptParam = gunData.getScriptParam();
        if (scriptParam == null) return null;

        Object homingObj = scriptParam.get("homing");
        if (!(homingObj instanceof Map<?, ?> homingMap)) {
            return null;
        }

        boolean enabled = getBoolean(homingMap, "enabled", false);
        if (!enabled) {
            return null;
        }

        LockMode lockMode = LockMode.parse(getString(homingMap, "lock_mode", "ADS_ONLY"), gunId);
        float lockFov = Math.max(1.0f, Math.min(180.0f, getFloat(homingMap, "lock_fov", 15.0f)));
        float lockRange = Math.max(4.0f, getFloat(homingMap, "lock_range", 120.0f));
        float lockTime = Math.max(0.05f, getFloat(homingMap, "lock_time", 1.2f));
        float lockSustain = Math.max(0.0f, getFloat(homingMap, "lock_sustain_time", 1.5f));
        int maxLocks = Math.max(1, getInt(homingMap, "max_locks", 1));

        float defaultDamage = computeDefaultAssumedDamage(gunData);
        float rawAssumed = getFloat(homingMap, "assumed_damage", -1.0f);
        boolean hasExplicitDamage = rawAssumed > 0.0f;
        float assumedDamage = hasExplicitDamage ? rawAssumed : defaultDamage;

        float boosterDelay = Math.max(0.0f, getFloat(homingMap, "booster_delay", 0.15f));
        float cruiseSpeed = getFloat(homingMap, "cruise_speed", -1.0f);
        float maxTurnRate = Math.max(1.0f, getFloat(homingMap, "max_turn_rate", 180.0f));
        float fuelTime = Math.max(0.1f, getFloat(homingMap, "fuel_time", 6.0f));
        float wallDetectDist = Math.max(1.0f, getFloat(homingMap, "wall_detect_distance", 6.0f));
        FuzeType fuzeType = FuzeType.parse(getString(homingMap, "fuze_type", "DIRECT"), gunId);
        float proximityRadius = Math.max(0.5f, getFloat(homingMap, "proximity_radius", 2.5f));

        boolean seekerEnabled = getBoolean(homingMap, "seeker_enabled", false);
        float seekerFov = Math.max(1.0f, Math.min(180.0f, getFloat(homingMap, "seeker_fov", 30.0f)));
        boolean selfDestructOnLost = seekerEnabled && getBoolean(homingMap, "self_destruct_on_lost", false);

        return new HomingGunConfig(
                true,
                lockMode,
                lockFov,
                lockRange,
                lockTime,
                lockSustain,
                maxLocks,
                assumedDamage,
                hasExplicitDamage,
                boosterDelay,
                cruiseSpeed,
                maxTurnRate,
                fuelTime,
                wallDetectDist,
                fuzeType,
                proximityRadius,
                seekerEnabled,
                seekerFov,
                selfDestructOnLost
        );
    }

    private static float computeDefaultAssumedDamage(GunData gunData) {
        BulletData bullet = gunData.getBulletData();
        if (bullet == null) return 10.0f;
        float total = Math.max(0.0f, bullet.getDamageAmount());
        ExplosionData explosion = bullet.getExplosionData();
        if (explosion != null && explosion.isExplode()) {
            total += Math.max(0.0f, explosion.getDamage());
        }
        return total > 0.0f ? total : 10.0f;
    }

    private static boolean getBoolean(Map<?, ?> map, String key, boolean def) {
        Object val = map.get(key);
        if (val instanceof Boolean b) return b;
        if (val instanceof String s) {
            if ("true".equalsIgnoreCase(s.trim())) return true;
            if ("false".equalsIgnoreCase(s.trim())) return false;
        }
        return def;
    }

    private static String getString(Map<?, ?> map, String key, String def) {
        Object val = map.get(key);
        return val != null ? String.valueOf(val) : def;
    }

    private static float getFloat(Map<?, ?> map, String key, float def) {
        Object val = map.get(key);
        if (val instanceof Number n) {
            float f = n.floatValue();
            return Float.isFinite(f) ? f : def;
        }
        if (val instanceof String s) {
            try {
                float f = Float.parseFloat(s.trim());
                return Float.isFinite(f) ? f : def;
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    private static int getInt(Map<?, ?> map, String key, int def) {
        Object val = map.get(key);
        if (val instanceof Number n) {
            double d = n.doubleValue();
            return Double.isFinite(d) ? (int) Math.round(d) : def;
        }
        if (val instanceof String s) {
            try {
                double d = Double.parseDouble(s.trim());
                return Double.isFinite(d) ? (int) Math.round(d) : def;
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }
}