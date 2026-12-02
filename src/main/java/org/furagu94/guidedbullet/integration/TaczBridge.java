package org.furagu94.guidedbullet.integration;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.item.ModernKineticGunItem;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.resource.pojo.data.gun.BulletData;
import com.tacz.guns.resource.pojo.data.gun.ExplosionData;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.util.AllowAttachmentTagMatcher;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.furagu94.guidedbullet.data.HomingGunConfig;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class TaczBridge {

    private record CachedHomingConfig(
            GunData gunDataRef,
            @Nullable Map<String, Object> scriptParamRef,
            @Nullable HomingGunConfig config
    ) {
    }

    private static final Map<ResourceLocation, CachedHomingConfig> HOMING_CONFIG_CACHE = new ConcurrentHashMap<>();

    private TaczBridge() {
    }

    @Nullable
    public static ResourceLocation getGunId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        IGun iGun = IGun.getIGunOrNull(stack);
        return iGun != null ? iGun.getGunId(stack) : null;
    }

    @Nullable
    public static HomingGunConfig getHomingConfig(ItemStack stack) {
        ResourceLocation gunId = getGunId(stack);
        return gunId != null ? getHomingConfig(gunId) : null;
    }

    @Nullable
    public static HomingGunConfig getHomingConfig(@Nullable ResourceLocation gunId) {
        if (gunId == null) return null;
        Optional<CommonGunIndex> indexOpt = TimelessAPI.getCommonGunIndex(gunId);
        if (indexOpt.isEmpty()) {
            return null;
        }
        GunData currentGunData = indexOpt.get().getGunData();
        Map<String, Object> currentScriptParam = currentGunData.getScriptParam();

        CachedHomingConfig cached = HOMING_CONFIG_CACHE.get(gunId);
        if (cached != null && cached.gunDataRef() == currentGunData && cached.scriptParamRef() == currentScriptParam) {
            return cached.config();
        }

        HomingGunConfig parsed = HomingGunConfig.fromGunData(gunId, currentGunData);
        HOMING_CONFIG_CACHE.put(gunId, new CachedHomingConfig(currentGunData, currentScriptParam, parsed));
        return parsed;
    }

    public static FireMode getFireMode(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return FireMode.UNKNOWN;
        IGun iGun = IGun.getIGunOrNull(stack);
        return iGun != null ? iGun.getFireMode(stack) : FireMode.UNKNOWN;
    }

    public static boolean isAiming(@Nullable LivingEntity entity) {
        if (entity == null) return false;
        IGunOperator operator = IGunOperator.fromLivingEntity(entity);
        return operator.getSynAimingProgress() >= 0.9f || operator.getSynIsAiming();
    }

    public static boolean isReloading(@Nullable LivingEntity entity) {
        if (entity == null) return false;
        return IGunOperator.fromLivingEntity(entity).getSynReloadState().getStateType().isReloading();
    }

    public static int getBurstCount(ItemStack stack) {
        ResourceLocation gunId = getGunId(stack);
        if (gunId == null) return 1;
        return TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> Math.max(1, index.getGunData().getBurstData().getCount()))
                .orElse(1);
    }

    public static int getBulletAmount(@Nullable ItemStack stack, @Nullable ResourceLocation gunId) {
        if (stack != null && !stack.isEmpty()) {
            IGun iGun = IGun.getIGunOrNull(stack);
            if (iGun != null && (gunId == null || gunId.equals(iGun.getGunId(stack)))) {
                if (AllowAttachmentTagMatcher.matchTag(
                        ModernKineticGunItem.DefaultPropertyModification.SLUGS,
                        iGun.getAttachmentId(stack, AttachmentType.EXTENDED_MAG))) {
                    return 1;
                }
                if (gunId == null) {
                    gunId = iGun.getGunId(stack);
                }
            }
        }
        if (gunId == null) return 1;
        return TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> Math.max(1, index.getGunData().getBulletData().getBulletAmount()))
                .orElse(1);
    }

    public static int getBulletAmount(ItemStack stack) {
        return getBulletAmount(stack, getGunId(stack));
    }

    public static float getPerPelletExpectedDamage(@Nullable ItemStack stack, @Nullable ResourceLocation gunId, HomingGunConfig config) {
        int bulletAmount = getBulletAmount(stack, gunId);
        if (config.hasExplicitAssumedDamage() || bulletAmount <= 1) {
            return Math.max(0.1f, config.assumedDamage() / bulletAmount);
        }
        if (gunId == null) {
            return Math.max(0.1f, config.assumedDamage() / bulletAmount);
        }
        return TimelessAPI.getCommonGunIndex(gunId).map(index -> {
            BulletData bullet = index.getGunData().getBulletData();
            float perPellet = Math.max(0.0f, bullet.getDamageAmount()) / bulletAmount;
            ExplosionData exp = bullet.getExplosionData();
            if (exp != null && exp.isExplode()) {
                perPellet += Math.max(0.0f, exp.getDamage());
            }
            return perPellet > 0.0f ? perPellet : 1.0f;
        }).orElse(Math.max(0.1f, config.assumedDamage() / bulletAmount));
    }

    public static int getAvailableAmmoForAllocation(LivingEntity shooter, ItemStack stack) {
        IGun iGun = IGun.getIGunOrNull(stack);
        if (iGun == null) return 0;
        Optional<CommonGunIndex> opt = TimelessAPI.getCommonGunIndex(iGun.getGunId(stack));
        if (opt.isEmpty()) return 0;

        GunData gunData = opt.get().getGunData();
        boolean hasBarrel = iGun.hasBulletInBarrel(stack) && gunData.getBolt() != Bolt.OPEN_BOLT;
        int magAmmo = iGun.getCurrentAmmoCount(stack) + (hasBarrel ? 1 : 0);

        boolean consumesAmmo = IGunOperator.fromLivingEntity(shooter).consumesAmmoOrNot();
        if (!consumesAmmo) {
            int maxMag = AttachmentDataUtils.getAmmoCountWithAttachment(stack, gunData);
            return Math.max(magAmmo, Math.max(1, maxMag));
        }
        if (iGun.useInventoryAmmo(stack)) {
            return 64;
        }
        return magAmmo;
    }

    public static int getAllocationCapacity(LivingEntity shooter, ItemStack stack, HomingGunConfig config) {
        int availableAmmo = getAvailableAmmoForAllocation(shooter, stack);
        if (availableAmmo <= 0) return 0;

        int bulletAmount = getBulletAmount(stack);
        FireMode mode = getFireMode(stack);

        if (mode == FireMode.AUTO) {
            return availableAmmo * bulletAmount;
        }
        if (mode == FireMode.BURST) {
            int burstShots = Math.min(availableAmmo, Math.min(getBurstCount(stack), config.maxLocks()));
            return burstShots * bulletAmount;
        }
        return bulletAmount;
    }

    public static int getMaxLockTargets(LivingEntity shooter, ItemStack stack, HomingGunConfig config) {
        return getAllocationCapacity(shooter, stack, config);
    }
}