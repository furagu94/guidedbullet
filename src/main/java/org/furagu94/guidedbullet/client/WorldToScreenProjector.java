package org.furagu94.guidedbullet.client;

import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.furagu94.guidedbullet.data.HomingGunConfig;
import org.furagu94.guidedbullet.lockon.ClientLockManager;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Mod.EventBusSubscriber(modid = "guidedbullet", bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class WorldToScreenProjector {

    public record HudLockEntry(
            int entityId,
            float guiX,
            float guiY,
            boolean inFront,
            boolean onScreen,
            boolean locked,
            boolean hasLos,
            float progress,
            int sustainTicksLeft,
            int assignedShots,
            float distanceMeters
    ) {
    }

    public record ScreenProjection(float guiX, float guiY, boolean inFront, boolean onScreen) {
    }

    private static volatile List<HudLockEntry> cachedEntries = Collections.emptyList();

    private WorldToScreenProjector() {
    }

    public static List<HudLockEntry> getCachedEntries() {
        return cachedEntries;
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            cachedEntries = Collections.emptyList();
            return;
        }
        Camera camera = event.getCamera();
        if (mc.gameRenderer.getMainCamera() != camera) {
            return;
        }

        HomingGunConfig config = ClientLockManager.getActiveGunConfig();
        Map<Integer, ClientLockManager.LockSlot> slots = ClientLockManager.getLockSlots();
        List<ClientLockManager.HudDisplayPlan> plans = ClientLockManager.getHudDisplayPlans();
        if (config == null || slots.isEmpty() || plans.isEmpty()) {
            cachedEntries = Collections.emptyList();
            return;
        }

        Matrix4f viewMatrix = new Matrix4f()
                .rotate(Axis.XP.rotationDegrees(camera.getXRot()))
                .rotate(Axis.YP.rotationDegrees(camera.getYRot() + 180.0F));
        Matrix4f projMatrix = new Matrix4f(event.getProjectionMatrix());
        Vec3 camPos = camera.getPosition();
        float partialTick = event.getPartialTick();
        int guiW = mc.getWindow().getGuiScaledWidth();
        int guiH = mc.getWindow().getGuiScaledHeight();

        List<HudLockEntry> nextEntries = new ArrayList<>();
        for (ClientLockManager.HudDisplayPlan plan : plans) {
            ClientLockManager.LockSlot slot = slots.get(plan.entityId());
            if (slot != null) {
                HudLockEntry entry = buildEntry(mc, slot, plan.assignedShots(), camPos, viewMatrix, projMatrix, partialTick, guiW, guiH);
                if (entry != null) {
                    nextEntries.add(entry);
                }
            }
        }
        cachedEntries = nextEntries;
    }

    private static HudLockEntry buildEntry(
            Minecraft mc,
            ClientLockManager.LockSlot slot,
            int assignedShots,
            Vec3 camPos,
            Matrix4f viewMatrix,
            Matrix4f projMatrix,
            float partialTick,
            int guiW,
            int guiH
    ) {
        Entity entity = mc.level.getEntity(slot.entityId);
        if (!(entity instanceof LivingEntity) || !entity.isAlive()) {
            return null;
        }

        Vec3 targetPos = entity.getPosition(partialTick).add(0.0, entity.getBbHeight() * 0.5, 0.0);
        ScreenProjection proj = projectToGui(targetPos, camPos, viewMatrix, projMatrix, guiW, guiH, 16.0f);
        float dist = mc.player.distanceTo(entity);

        return new HudLockEntry(
                slot.entityId,
                proj.guiX(),
                proj.guiY(),
                proj.inFront(),
                proj.onScreen(),
                slot.locked,
                slot.hasLos,
                slot.progress,
                slot.sustainTicksRemaining,
                assignedShots,
                dist
        );
    }

    public static ScreenProjection projectToGui(
            Vec3 targetWorldPos, Vec3 camPos, Matrix4f viewMatrix, Matrix4f projMatrix,
            int guiW, int guiH, float edgeMargin
    ) {
        Vector4f clip = new Vector4f(
                (float) (targetWorldPos.x - camPos.x),
                (float) (targetWorldPos.y - camPos.y),
                (float) (targetWorldPos.z - camPos.z),
                1.0f
        );
        viewMatrix.transform(clip);
        projMatrix.transform(clip);

        float cx = guiW * 0.5f;
        float cy = guiH * 0.5f;
        float maxHalfW = Math.max(1.0f, cx - edgeMargin);
        float maxHalfH = Math.max(1.0f, cy - edgeMargin);

        if (clip.w <= 1e-4f) {
            float dx = clip.x;
            float dy = -clip.y;
            float scale = Math.max(Math.abs(dx) / maxHalfW, Math.abs(dy) / maxHalfH);
            if (scale < 1e-5f) {
                return new ScreenProjection(cx, cy + maxHalfH, false, false);
            }
            return new ScreenProjection(cx + dx / scale, cy + dy / scale, false, false);
        }

        float ndcX = clip.x / clip.w;
        float ndcY = clip.y / clip.w;
        float rawX = (ndcX * 0.5f + 0.5f) * guiW;
        float rawY = (0.5f - ndcY * 0.5f) * guiH;

        boolean onScreen = Math.abs(ndcX) <= 1.0f && Math.abs(ndcY) <= 1.0f;
        float dx = rawX - cx;
        float dy = rawY - cy;
        float scale = Math.max(Math.abs(dx) / maxHalfW, Math.abs(dy) / maxHalfH);

        if (scale > 1.0f) {
            return new ScreenProjection(cx + dx / scale, cy + dy / scale, true, false);
        }
        return new ScreenProjection(rawX, rawY, true, onScreen);
    }
}