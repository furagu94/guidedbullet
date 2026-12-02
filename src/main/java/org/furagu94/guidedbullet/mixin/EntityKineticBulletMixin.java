package org.furagu94.guidedbullet.mixin;

import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.util.ExplodeUtil;
import com.tacz.guns.util.TacHitResult;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.furagu94.guidedbullet.data.HomingGunConfig;
import org.furagu94.guidedbullet.guidance.GuidedBulletState;
import org.furagu94.guidedbullet.guidance.IGuidedBulletAccess;
import org.furagu94.guidedbullet.guidance.MissileMath;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(EntityKineticBullet.class)
public abstract class EntityKineticBulletMixin implements IGuidedBulletAccess {

    @Shadow(remap = false)
    private int life;
    @Shadow(remap = false)
    private boolean explosion;
    @Shadow(remap = false)
    private float explosionDamage;
    @Shadow(remap = false)
    private float explosionRadius;
    @Shadow(remap = false)
    private boolean explosionKnockback;
    @Shadow(remap = false)
    private boolean explosionDestroyBlock;
    @Shadow(remap = false)
    private ResourceLocation gunId;

    @Shadow(remap = false)
    protected abstract void onHitEntity(TacHitResult result, Vec3 startVec, Vec3 endVec);

    @Unique
    private final GuidedBulletState sono1$guidanceState = new GuidedBulletState();

    @Override
    public GuidedBulletState sono1$getGuidanceState() {
        return this.sono1$guidanceState;
    }

    @Override
    public void sono1$initGuidedMissile(HomingGunConfig config, @Nullable UUID ownerUuid, int targetEntityId, Vec3 initialVel, float expectedPelletDamage) {
        this.sono1$guidanceState.initServer(config, this.gunId, ownerUuid, targetEntityId, initialVel, expectedPelletDamage);
    }

    @Override
    public void sono1$syncFromServer(byte phaseOrdinal, int targetEntityId, double x, double y, double z, double vx, double vy, double vz) {
        EntityKineticBullet self = (EntityKineticBullet) (Object) this;
        this.sono1$guidanceState.syncFromServer(self, phaseOrdinal, targetEntityId, x, y, z, vx, vy, vz);
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void sono1$onTickHead(CallbackInfo ci) {
        if (!this.sono1$guidanceState.isActivelyControlled()) {
            return;
        }
        EntityKineticBullet self = (EntityKineticBullet) (Object) this;
        GuidedBulletState.TickAction action = this.sono1$guidanceState.onTickHead(self);

        if (action == GuidedBulletState.TickAction.PROXIMITY_DETONATE) {
            Entity target = this.sono1$guidanceState.getCachedDetonateTarget();
            Vec3 hitPos = this.sono1$guidanceState.getCachedDetonateHitPos();
            if (target != null) {
                Vec3 startVec = self.position();
                self.setPos(hitPos);
                EntityKineticBullet.EntityResult result = new EntityKineticBullet.EntityResult(target, hitPos, false);
                this.onHitEntity(new TacHitResult(result), startVec, hitPos);
            } else if (this.explosion) {
                ExplodeUtil.createExplosion(self.getOwner(), self, this.explosionDamage, this.explosionRadius, this.explosionKnockback, this.explosionDestroyBlock, self.position());
            }
            self.discard();
            ci.cancel();
        } else if (action == GuidedBulletState.TickAction.SELF_DESTRUCT) {
            if (this.explosion) {
                ExplodeUtil.createExplosion(self.getOwner(), self, this.explosionDamage, this.explosionRadius, this.explosionKnockback, this.explosionDestroyBlock, self.position());
            } else if (self.level() instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.SMOKE, self.getX(), self.getY(), self.getZ(), 10, 0.2, 0.2, 0.2, 0.05);
            }
            self.discard();
            ci.cancel();
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void sono1$onTickTail(CallbackInfo ci) {
        EntityKineticBullet self = (EntityKineticBullet) (Object) this;
        if (self.isRemoved() || !this.sono1$guidanceState.isActivelyControlled()) {
            return;
        }
        self.setDeltaMovement(this.sono1$guidanceState.getCruiseVelocity());
        this.life++;
        MissileMath.applyTaczRotation(self, this.sono1$guidanceState.getCurDir());
    }

    @Inject(method = "writeSpawnData", at = @At("TAIL"), remap = false)
    private void sono1$onWriteSpawnData(FriendlyByteBuf buffer, CallbackInfo ci) {
        this.sono1$guidanceState.writeToSpawnBuffer(buffer);
    }

    @Inject(method = "readSpawnData", at = @At("TAIL"), remap = false)
    private void sono1$onReadSpawnData(FriendlyByteBuf additionalData, CallbackInfo ci) {
        EntityKineticBullet self = (EntityKineticBullet) (Object) this;
        this.sono1$guidanceState.readFromSpawnBuffer(additionalData, self);
    }
}