package org.furagu94.guidedbullet.targeting;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.PartEntity;
import org.furagu94.guidedbullet.config.ModConfigs;
import org.jetbrains.annotations.Nullable;

import java.util.function.IntPredicate;

public final class TargetClassifier {
    private TargetClassifier() {
    }

    public enum TargetMode {
        HOSTILE_AND_NEUTRAL("友好モブ・プレイヤー除く全Mob"),
        HOSTILE_ONLY("敵対Mobのみ"),
        PLAYERS_ONLY("PvP (プレイヤーのみ)"),
        FRIENDLY_NEUTRAL_ONLY("友好・中立Mobのみ"),
        ALL_MOBS_NO_PLAYERS("プレイヤー除く全Mob"),
        ALL_MOBS_WITH_PLAYERS("プレイヤー含む全Mob");

        private final String displayName;

        TargetMode(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }

        public TargetMode nextAllowed() {
            TargetMode[] values = values();
            int start = this.ordinal();
            for (int i = 1; i <= values.length; i++) {
                TargetMode candidate = values[(start + i) % values.length];
                if (isModeAllowed(candidate)) {
                    return candidate;
                }
            }
            return HOSTILE_AND_NEUTRAL;
        }
    }

    public record ResolvedTarget(Entity hitEntity, LivingEntity classificationRoot, Vec3 aimPos) {
    }

    public static boolean isModeAllowed(TargetMode mode) {
        return switch (mode) {
            case PLAYERS_ONLY -> ModConfigs.SERVER.allowPlayersOnlyMode.get();
            case ALL_MOBS_WITH_PLAYERS -> ModConfigs.SERVER.allowAllMobsWithPlayersMode.get();
            default -> true;
        };
    }

    @Nullable
    public static ResolvedTarget resolveTarget(@Nullable Entity rawEntity) {
        if (rawEntity == null || !rawEntity.isAlive() || rawEntity.isSpectator()) {
            return null;
        }
        Entity root = rawEntity;
        if (rawEntity instanceof PartEntity<?> part) {
            root = part.getParent();
        }
        if (!(root instanceof LivingEntity living) || !living.isAlive() || living.isSpectator()) {
            return null;
        }
        if (living instanceof ArmorStand) {
            return null;
        }
        return new ResolvedTarget(rawEntity, living, rawEntity.getBoundingBox().getCenter());
    }

    public static boolean isTamedPet(LivingEntity entity) {
        if (entity instanceof TamableAnimal tamable && tamable.isTame()) {
            return true;
        }
        return entity instanceof AbstractHorse horse && horse.isTamed();
    }

    public static boolean matchesMode(LivingEntity target, LivingEntity shooter, TargetMode mode) {
        return matchesMode(target, shooter, mode, id -> false);
    }

    public static boolean matchesMode(LivingEntity target, LivingEntity shooter, TargetMode mode, IntPredicate isServerAngry) {
        if (target == shooter) return false;
        if (target instanceof Player p && p.isSpectator()) return false;

        return switch (mode) {
            case PLAYERS_ONLY -> target instanceof Player;
            case ALL_MOBS_NO_PLAYERS -> !(target instanceof Player);
            case ALL_MOBS_WITH_PLAYERS -> true;
            case HOSTILE_AND_NEUTRAL -> {
                if (target instanceof Player) yield false;
                if (isTamedPet(target)) yield false;
                yield (target instanceof Enemy) || (target instanceof NeutralMob);
            }
            case HOSTILE_ONLY -> {
                if (target instanceof NeutralMob neutral) {
                    yield neutral.isAngryAt(shooter) || isServerAngry.test(target.getId());
                }
                yield target instanceof Enemy;
            }
            case FRIENDLY_NEUTRAL_ONLY -> {
                if (target instanceof Player) yield false;
                if (target instanceof NeutralMob neutral) {
                    yield !(neutral.isAngryAt(shooter) || isServerAngry.test(target.getId()));
                }
                yield !(target instanceof Enemy);
            }
        };
    }

    /**
     * ブロック・ガラス・葉を遮蔽、草・花・水・溶岩を透過とする視認判定。
     */
    public static boolean hasLineOfSight(Level level, Vec3 from, Vec3 to, Entity viewer) {
        BlockHitResult hit = level.clip(new ClipContext(
                from,
                to,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                viewer
        ));
        return hit.getType() == HitResult.Type.MISS;
    }
}