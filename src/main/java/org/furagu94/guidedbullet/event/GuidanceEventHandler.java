package org.furagu94.guidedbullet.event;

import com.mojang.logging.LogUtils;
import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.furagu94.guidedbullet.data.HomingGunConfig;
import org.furagu94.guidedbullet.guidance.IGuidedBulletAccess;
import org.furagu94.guidedbullet.guidance.InFlightMissileRegistry;
import org.furagu94.guidedbullet.guidance.MissileChunkLoader;
import org.furagu94.guidedbullet.integration.TaczBridge;
import org.furagu94.guidedbullet.lockon.ServerLockManager;
import org.slf4j.Logger;

@Mod.EventBusSubscriber(modid = "guidedbullet", bus = Mod.EventBusSubscriber.Bus.FORGE)
public class GuidanceEventHandler {
    private static final Logger LOGGER = LogUtils.getLogger();

    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (!(event.getEntity() instanceof EntityKineticBullet bullet)) {
            return;
        }
        if (!(bullet.getOwner() instanceof ServerPlayer shooter)) {
            return;
        }
        if (!(bullet instanceof IGuidedBulletAccess access)) {
            LOGGER.error("[GuidedBullet Guidance] EntityKineticBulletMixin が適用されていません (guidedbullet.mixins.json を確認してください)");
            return;
        }

        HomingGunConfig config = TaczBridge.getHomingConfig(bullet.getGunId());
        if (config == null) {
            return;
        }

        int targetId = ServerLockManager.pollNextTargetForShot(shooter, bullet.getGunId(), config);
        if (targetId >= 0) {
            float perPelletDamage = TaczBridge.getPerPelletExpectedDamage(shooter.getMainHandItem(), bullet.getGunId(), config);
            access.sono1$initGuidedMissile(config, shooter.getUUID(), targetId, bullet.getDeltaMovement(), perPelletDamage);
            InFlightMissileRegistry.SERVER.trackBullet(bullet.getId(), shooter.getUUID(), targetId, perPelletDamage);
            LOGGER.info("[GuidedBullet Guidance] 誘導弾発射: shooter={}, targetId={}, 1粒dmg={}, cruiseSpeed={}",
                    shooter.getScoreboardName(), targetId, perPelletDamage, config.cruiseSpeed());
        }
    }

    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof EntityKineticBullet bullet) {
            if (event.getLevel().isClientSide()) {
                InFlightMissileRegistry.CLIENT.untrackBullet(bullet.getId());
            } else {
                InFlightMissileRegistry.SERVER.untrackBullet(bullet.getId());
                MissileChunkLoader.release(bullet.getUUID());
            }
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            ServerLockManager.tick(event.getServer());
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        ServerLockManager.remove(event.getEntity().getUUID());
        InFlightMissileRegistry.SERVER.clearShooter(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        MissileChunkLoader.releaseAll();
    }
}