package org.furagu94.guidedbullet.mixin;

import com.tacz.guns.api.item.gun.AbstractGunItem;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.item.ModernKineticGunScriptAPI;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.furagu94.guidedbullet.data.HomingGunConfig;
import org.furagu94.guidedbullet.integration.TaczBridge;
import org.furagu94.guidedbullet.lockon.ServerLockManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ModernKineticGunScriptAPI.class)
public abstract class ModernKineticGunScriptAPIMixin {

    @Shadow(remap = false)
    private LivingEntity shooter;
    @Shadow(remap = false)
    private ItemStack itemStack;
    @Shadow(remap = false)
    private ResourceLocation gunId;
    @Shadow(remap = false)
    private AbstractGunItem abstractGunItem;

    @ModifyArg(
            method = "shootOnce",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/tacz/guns/util/CycleTaskHelper;addCycleTask(Ljava/util/function/BooleanSupplier;JI)V"
            ),
            index = 2,
            remap = false
    )
    private int sono1$limitServerBurstCycles(int originalCycles) {
        if (!(this.shooter instanceof ServerPlayer serverPlayer)) {
            return originalCycles;
        }
        HomingGunConfig config = TaczBridge.getHomingConfig(this.gunId);
        if (config == null || this.abstractGunItem.getFireMode(this.itemStack) != FireMode.BURST) {
            return originalCycles;
        }
        int assignedPellets = ServerLockManager.prepareBurstQueueAndGetCount(serverPlayer, this.itemStack, config);
        if (assignedPellets > 0) {
            int bulletAmount = TaczBridge.getBulletAmount(this.itemStack, this.gunId);
            int neededBurstShots = (int) Math.ceil((double) assignedPellets / bulletAmount);
            return Math.max(1, Math.min(originalCycles, neededBurstShots));
        }
        return originalCycles;
    }
}