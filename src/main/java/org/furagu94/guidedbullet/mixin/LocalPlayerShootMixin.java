package org.furagu94.guidedbullet.mixin;

import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.client.gameplay.LocalPlayerShoot;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import org.furagu94.guidedbullet.data.HomingGunConfig;
import org.furagu94.guidedbullet.integration.TaczBridge;
import org.furagu94.guidedbullet.lockon.ClientLockManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(LocalPlayerShoot.class)
public abstract class LocalPlayerShootMixin {

    @Shadow(remap = false)
    @Final
    private LocalPlayer player;

    @ModifyArg(
            method = "doShoot",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/lang/Math;min(II)I",
                    ordinal = 0
            ),
            index = 1,
            remap = false
    )
    private int sono1$limitBurstMaxCount(int originalBurstCount) {
        ItemStack stack = this.player.getMainHandItem();
        HomingGunConfig config = TaczBridge.getHomingConfig(stack);
        if (config == null || TaczBridge.getFireMode(stack) != FireMode.BURST) {
            return originalBurstCount;
        }
        int assignedPellets = ClientLockManager.getCurrentAllocation().totalShots();
        if (assignedPellets > 0) {
            int bulletAmount = TaczBridge.getBulletAmount(stack);
            int neededBurstShots = (int) Math.ceil((double) assignedPellets / bulletAmount);
            return Math.max(1, Math.min(originalBurstCount, neededBurstShots));
        }
        return originalBurstCount;
    }
}