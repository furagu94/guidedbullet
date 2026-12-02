package org.furagu94.guidedbullet.config;

import net.minecraftforge.common.ForgeConfigSpec;
import org.apache.commons.lang3.tuple.Pair;

public class ModConfigs {
    public static final ForgeConfigSpec CLIENT_SPEC;
    public static final Client CLIENT;
    public static final ForgeConfigSpec SERVER_SPEC;
    public static final Server SERVER;

    static {
        Pair<Client, ForgeConfigSpec> clientPair = new ForgeConfigSpec.Builder().configure(Client::new);
        CLIENT_SPEC = clientPair.getRight();
        CLIENT = clientPair.getLeft();

        Pair<Server, ForgeConfigSpec> serverPair = new ForgeConfigSpec.Builder().configure(Server::new);
        SERVER_SPEC = serverPair.getRight();
        SERVER = serverPair.getLeft();
    }

    public static void register() {
        net.minecraftforge.fml.ModLoadingContext.get().registerConfig(net.minecraftforge.fml.config.ModConfig.Type.CLIENT, CLIENT_SPEC);
        net.minecraftforge.fml.ModLoadingContext.get().registerConfig(net.minecraftforge.fml.config.ModConfig.Type.SERVER, SERVER_SPEC);
    }

    public enum HudShape {
        SQUARE,
        CIRCLE
    }

    public enum TargetPriorityMode {
        CROSSHAIR_ANGLE,
        DISTANCE
    }

    public static class Client {
        public final ForgeConfigSpec.EnumValue<HudShape> hudShape;
        public final ForgeConfigSpec.IntValue hudBoxSize;
        public final ForgeConfigSpec.IntValue hudStrokeWidth;
        public final ForgeConfigSpec.ConfigValue<String> colorLocking;
        public final ForgeConfigSpec.ConfigValue<String> colorLocked;
        public final ForgeConfigSpec.ConfigValue<String> colorSustained;
        public final ForgeConfigSpec.BooleanValue showDistance;
        public final ForgeConfigSpec.BooleanValue showRemainingTime;
        public final ForgeConfigSpec.BooleanValue showAssignedCount;
        public final ForgeConfigSpec.DoubleValue hudTextScale;
        public final ForgeConfigSpec.IntValue hudTextOffsetX;
        public final ForgeConfigSpec.IntValue hudTextOffsetY;

        public final ForgeConfigSpec.BooleanValue enableShooterSounds;
        public final ForgeConfigSpec.DoubleValue shooterSoundVolume;
        public final ForgeConfigSpec.IntValue lockingSoundIntervalTicks;
        public final ForgeConfigSpec.ConfigValue<String> soundLocking;
        public final ForgeConfigSpec.DoubleValue pitchLocking;
        public final ForgeConfigSpec.ConfigValue<String> soundLockComplete;
        public final ForgeConfigSpec.DoubleValue pitchLockComplete;

        public final ForgeConfigSpec.BooleanValue enableWarningSound;
        public final ForgeConfigSpec.DoubleValue warningSoundVolume;
        public final ForgeConfigSpec.IntValue warningIntervalLockedTicks;
        public final ForgeConfigSpec.IntValue warningIntervalMissileTicks;
        public final ForgeConfigSpec.ConfigValue<String> soundWarningLocked;
        public final ForgeConfigSpec.DoubleValue pitchWarningLocked;
        public final ForgeConfigSpec.ConfigValue<String> soundWarningMissile;
        public final ForgeConfigSpec.DoubleValue pitchWarningMissile;

        Client(ForgeConfigSpec.Builder builder) {
            builder.push("hud");
            hudShape = builder.comment("Lock-on reticle shape (SQUARE or CIRCLE)")
                    .defineEnum("hudShape", HudShape.SQUARE);
            hudBoxSize = builder.comment("Half-size of lock-on box in pixels")
                    .defineInRange("hudBoxSize", 10, 4, 64);
            hudStrokeWidth = builder.comment("Line thickness of lock-on box in pixels")
                    .defineInRange("hudStrokeWidth", 1, 1, 6);
            colorLocking = builder.comment("Hex ARGB color while locking (e.g. #FF00FF88)")
                    .define("colorLocking", "#FF00FF88");
            colorLocked = builder.comment("Hex ARGB color when locked (e.g. #FFFF3030)")
                    .define("colorLocked", "#FFFF3030");
            colorSustained = builder.comment("Hex ARGB color during lock sustain without LOS (e.g. #FFFFAA00)")
                    .define("colorSustained", "#FFFFAA00");
            showDistance = builder.define("showDistance", true);
            showRemainingTime = builder.define("showRemainingTime", true);
            showAssignedCount = builder.define("showAssignedCount", true);
            hudTextScale = builder.defineInRange("hudTextScale", 0.85, 0.4, 2.0);
            hudTextOffsetX = builder.defineInRange("hudTextOffsetX", 4, -64, 64);
            hudTextOffsetY = builder.defineInRange("hudTextOffsetY", -4, -64, 64);
            builder.pop();

            builder.push("sound");
            enableShooterSounds = builder.define("enableShooterSounds", true);
            shooterSoundVolume = builder.defineInRange("shooterSoundVolume", 0.7, 0.0, 2.0);
            lockingSoundIntervalTicks = builder.defineInRange("lockingSoundIntervalTicks", 5, 2, 40);
            soundLocking = builder.comment("Sound event ID while locking (empty to disable)")
                    .define("soundLocking", "minecraft:block.note_block.bit");
            pitchLocking = builder.defineInRange("pitchLocking", 0.9, 0.5, 2.0);
            soundLockComplete = builder.comment("Sound event ID when lock completes")
                    .define("soundLockComplete", "minecraft:block.note_block.pling");
            pitchLockComplete = builder.defineInRange("pitchLockComplete", 1.8, 0.5, 2.0);

            enableWarningSound = builder.comment("Play RWR warning sound when targeted by another player")
                    .define("enableWarningSound", true);
            warningSoundVolume = builder.defineInRange("warningSoundVolume", 0.85, 0.0, 2.0);
            warningIntervalLockedTicks = builder.defineInRange("warningIntervalLockedTicks", 20, 4, 100);
            warningIntervalMissileTicks = builder.defineInRange("warningIntervalMissileTicks", 5, 2, 40);
            soundWarningLocked = builder.comment("RWR sound ID when locked on by another player")
                    .define("soundWarningLocked", "minecraft:block.note_block.bit");
            pitchWarningLocked = builder.defineInRange("pitchWarningLocked", 1.4, 0.5, 2.0);
            soundWarningMissile = builder.comment("RWR sound ID when a guided missile is incoming")
                    .define("soundWarningMissile", "minecraft:block.note_block.bit");
            pitchWarningMissile = builder.defineInRange("pitchWarningMissile", 2.0, 0.5, 2.0);
            builder.pop();
        }
    }

    public static class Server {
        public final ForgeConfigSpec.BooleanValue allowPlayersOnlyMode;
        public final ForgeConfigSpec.BooleanValue allowAllMobsWithPlayersMode;
        public final ForgeConfigSpec.EnumValue<TargetPriorityMode> priorityMode;

        public final ForgeConfigSpec.IntValue wallAvoidHysteresisTicks;
        public final ForgeConfigSpec.DoubleValue mobAvoidForwardRange;
        public final ForgeConfigSpec.DoubleValue mobAvoidTubeRadius;
        public final ForgeConfigSpec.DoubleValue mobAvoidWeight;
        public final ForgeConfigSpec.DoubleValue targetIgnoreMobRadius;

        public final ForgeConfigSpec.BooleanValue enableChunkForceLoading;
        public final ForgeConfigSpec.IntValue maxGuidedMissilesPerPlayer;

        Server(ForgeConfigSpec.Builder builder) {
            builder.push("targeting");
            allowPlayersOnlyMode = builder.comment("Allow switching to PLAYERS_ONLY (PvP) target mode")
                    .define("allowPlayersOnlyMode", true);
            allowAllMobsWithPlayersMode = builder.comment("Allow switching to ALL_MOBS_WITH_PLAYERS target mode")
                    .define("allowAllMobsWithPlayersMode", true);
            priorityMode = builder.comment("Multi-lock target priority order")
                    .defineEnum("priorityMode", TargetPriorityMode.CROSSHAIR_ANGLE);
            builder.pop();

            builder.push("guidance_avoidance");
            wallAvoidHysteresisTicks = builder.comment("Ticks to maintain wall avoidance direction (20 ticks = 1 sec)")
                    .defineInRange("wallAvoidHysteresisTicks", 5, 1, 20);
            mobAvoidForwardRange = builder.defineInRange("mobAvoidForwardRange", 9.0, 2.0, 30.0);
            mobAvoidTubeRadius = builder.defineInRange("mobAvoidTubeRadius", 1.75, 0.5, 6.0);
            mobAvoidWeight = builder.defineInRange("mobAvoidWeight", 1.5, 0.1, 5.0);
            targetIgnoreMobRadius = builder.comment("Ignore non-target mobs within this radius of the target")
                    .defineInRange("targetIgnoreMobRadius", 3.5, 0.5, 12.0);
            builder.pop();

            builder.push("performance");
            enableChunkForceLoading = builder.comment("Keep chunks loaded around long-range guided missiles")
                    .define("enableChunkForceLoading", false);
            maxGuidedMissilesPerPlayer = builder.defineInRange("maxGuidedMissilesPerPlayer", 16, 1, 64);
            builder.pop();
        }
    }
}