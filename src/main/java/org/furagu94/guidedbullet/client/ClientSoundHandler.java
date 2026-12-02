package org.furagu94.guidedbullet.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.furagu94.guidedbullet.config.ModConfigs;
import org.furagu94.guidedbullet.network.S2CLockWarningPacket;

@Mod.EventBusSubscriber(modid = "guidedbullet", bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientSoundHandler {

    private static byte warningLevel = 0; // 0:なし, 1:ロック警戒, 2:ミサイル接近
    private static int warningTtlTicks = 0;
    private static int warningSoundCooldown = 0;
    private static boolean alternateTone = false;

    private static int lockingSoundCooldown = 0;

    private ClientSoundHandler() {
    }

    public static void handleWarningPacket(S2CLockWarningPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        byte prev = warningLevel;
        warningLevel = msg.warningLevel();
        warningTtlTicks = Math.max(0, msg.ttlTicks());

        if (warningLevel <= 0) {
            warningTtlTicks = 0;
            warningSoundCooldown = 0;
        } else if (prev != warningLevel) {
            // 警戒レベルが上がった瞬間に即座に1発鳴らす
            warningSoundCooldown = 0;
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.isPaused()) {
            return;
        }

        if (lockingSoundCooldown > 0) {
            lockingSoundCooldown--;
        }

        if (warningTtlTicks > 0) {
            warningTtlTicks--;
            if (warningTtlTicks <= 0) {
                warningLevel = 0;
                warningSoundCooldown = 0;
                return;
            }
        }

        if (warningLevel <= 0 || !ModConfigs.CLIENT.enableWarningSound.get()) {
            return;
        }

        if (warningSoundCooldown <= 0) {
            float vol = ModConfigs.CLIENT.warningSoundVolume.get().floatValue();
            if (warningLevel >= 2) {
                float basePitch = ModConfigs.CLIENT.pitchWarningMissile.get().floatValue();
                float pitch = alternateTone ? basePitch : Math.max(0.5f, basePitch * 0.85f);
                alternateTone = !alternateTone;
                playUiSound(ModConfigs.CLIENT.soundWarningMissile.get(), pitch, vol);
                warningSoundCooldown = ModConfigs.CLIENT.warningIntervalMissileTicks.get();
            } else {
                float pitch = ModConfigs.CLIENT.pitchWarningLocked.get().floatValue();
                playUiSound(ModConfigs.CLIENT.soundWarningLocked.get(), pitch, vol);
                warningSoundCooldown = ModConfigs.CLIENT.warningIntervalLockedTicks.get();
            }
        } else {
            warningSoundCooldown--;
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    public static void reset() {
        warningLevel = 0;
        warningTtlTicks = 0;
        warningSoundCooldown = 0;
        lockingSoundCooldown = 0;
        alternateTone = false;
    }

    public static void playLockingTickSound() {
        if (!ModConfigs.CLIENT.enableShooterSounds.get() || lockingSoundCooldown > 0) return;
        float vol = ModConfigs.CLIENT.shooterSoundVolume.get().floatValue();
        float pitch = ModConfigs.CLIENT.pitchLocking.get().floatValue();
        playUiSound(ModConfigs.CLIENT.soundLocking.get(), pitch, vol * 0.65f);
        lockingSoundCooldown = ModConfigs.CLIENT.lockingSoundIntervalTicks.get();
    }

    public static void playLockCompleteSound() {
        if (!ModConfigs.CLIENT.enableShooterSounds.get()) return;
        float vol = ModConfigs.CLIENT.shooterSoundVolume.get().floatValue();
        float pitch = ModConfigs.CLIENT.pitchLockComplete.get().floatValue();
        playUiSound(ModConfigs.CLIENT.soundLockComplete.get(), pitch, vol);
    }

    private static void playUiSound(String soundId, float pitch, float volume) {
        if (soundId == null || soundId.isBlank() || volume <= 0.0f) return;
        ResourceLocation rl = ResourceLocation.tryParse(soundId.trim());
        if (rl == null) return;
        SoundEvent se = ForgeRegistries.SOUND_EVENTS.getValue(rl);
        if (se == null) return;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(se, pitch, volume));
    }
}