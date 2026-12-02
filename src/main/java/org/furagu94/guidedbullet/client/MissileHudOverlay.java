package org.furagu94.guidedbullet.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.tacz.guns.api.item.gun.FireMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.furagu94.guidedbullet.config.ModConfigs;
import org.furagu94.guidedbullet.integration.TaczBridge;
import org.furagu94.guidedbullet.lockon.ClientLockManager;
import org.joml.Matrix4f;

import java.util.List;

@Mod.EventBusSubscriber(modid = "guidedbullet", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class MissileHudOverlay {

    @SubscribeEvent
    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("guidedbullet_missile_hud", OVERLAY);
    }

    private static final IGuiOverlay OVERLAY = (gui, guiGraphics, partialTick, screenWidth, screenHeight) -> {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui) return;
        if (ClientLockManager.getActiveGunConfig() == null) return;

        String keyName = ClientKeybinds.CYCLE_TARGET_MODE.getTranslatedKeyMessage().getString();
        String modeLabel = "[" + keyName + "] 対象: " + ClientLockManager.getTargetMode().getDisplayName();
        guiGraphics.drawString(mc.font, modeLabel, 8, screenHeight - 16, 0xCCFFFFFF, true);

        List<WorldToScreenProjector.HudLockEntry> entries = WorldToScreenProjector.getCachedEntries();
        if (entries.isEmpty()) return;

        ModConfigs.HudShape shape = ModConfigs.CLIENT.hudShape.get();
        int baseSize = ModConfigs.CLIENT.hudBoxSize.get();
        int stroke = ModConfigs.CLIENT.hudStrokeWidth.get();

        int colLocking = parseArgb(ModConfigs.CLIENT.colorLocking.get(), 0xFF00FF88);
        int colLocked = parseArgb(ModConfigs.CLIENT.colorLocked.get(), 0xFFFF3030);
        int colSustain = parseArgb(ModConfigs.CLIENT.colorSustained.get(), 0xFFFFAA00);

        boolean showDist = ModConfigs.CLIENT.showDistance.get();
        boolean showTime = ModConfigs.CLIENT.showRemainingTime.get();
        boolean showCount = ModConfigs.CLIENT.showAssignedCount.get();
        float textScale = ModConfigs.CLIENT.hudTextScale.get().floatValue();
        int textOffX = ModConfigs.CLIENT.hudTextOffsetX.get();
        int textOffY = ModConfigs.CLIENT.hudTextOffsetY.get();

        boolean isAuto = ClientLockManager.getActiveFireMode() == FireMode.AUTO;
        boolean isShotgun = TaczBridge.getBulletAmount(mc.player.getMainHandItem()) > 1;
        boolean showCountForMode = showCount && (!isAuto || isShotgun);

        int minSustainTicks = Integer.MAX_VALUE;

        for (WorldToScreenProjector.HudLockEntry entry : entries) {
            int color;
            float size;
            if (entry.locked()) {
                color = entry.hasLos() ? colLocked : colSustain;
                size = baseSize;
                if (!entry.hasLos()) {
                    minSustainTicks = Math.min(minSustainTicks, entry.sustainTicksLeft());
                }
            } else {
                color = colLocking;
                size = baseSize * (2.0f - entry.progress());
            }

            if (shape == ModConfigs.HudShape.CIRCLE) {
                drawCircleOutline(guiGraphics, entry.guiX(), entry.guiY(), size, stroke, color);
            } else {
                drawSquareOutline(guiGraphics, Math.round(entry.guiX()), Math.round(entry.guiY()), Math.round(size), stroke, color);
            }

            StringBuilder info = new StringBuilder();
            if (entry.locked() && showCountForMode && entry.assignedShots() > 0) {
                info.append("x").append(entry.assignedShots());
            }
            if (showDist) {
                if (!info.isEmpty()) info.append(" ");
                info.append(Math.round(entry.distanceMeters())).append("m");
            }
            if (entry.locked() && !entry.hasLos() && showTime) {
                if (!info.isEmpty()) info.append(" ");
                info.append(String.format("%.1fs", entry.sustainTicksLeft() / 20.0f));
            }
            if (!entry.locked()) {
                if (!info.isEmpty()) info.append(" ");
                info.append(Math.round(entry.progress() * 100.0f)).append("%");
            }

            if (!info.isEmpty()) {
                guiGraphics.pose().pushPose();
                guiGraphics.pose().translate(entry.guiX() + size + textOffX, entry.guiY() + textOffY, 0.0f);
                guiGraphics.pose().scale(textScale, textScale, 1.0f);
                guiGraphics.drawString(mc.font, info.toString(), 0, 0, color, true);
                guiGraphics.pose().popPose();
            }
        }

        if (showTime && minSustainTicks < Integer.MAX_VALUE) {
            String warn = String.format("LOCK SUSTAIN: %.1fs", minSustainTicks / 20.0f);
            int w = mc.font.width(warn);
            guiGraphics.drawString(mc.font, warn, (screenWidth - w) / 2, screenHeight / 2 + 24, colSustain, true);
        }
    };

    private static void drawSquareOutline(GuiGraphics g, int cx, int cy, int halfSize, int stroke, int argb) {
        int left = cx - halfSize;
        int right = cx + halfSize;
        int top = cy - halfSize;
        int bottom = cy + halfSize;
        g.fill(left, top, right, top + stroke, argb);
        g.fill(left, bottom - stroke, right, bottom, argb);
        g.fill(left, top + stroke, left + stroke, bottom - stroke, argb);
        g.fill(right - stroke, top + stroke, right, bottom - stroke, argb);
    }

    private static void drawCircleOutline(GuiGraphics g, float cx, float cy, float radius, int stroke, int argb) {
        float a = ((argb >>> 24) & 0xFF) / 255.0f;
        float r = ((argb >>> 16) & 0xFF) / 255.0f;
        float gr = ((argb >>> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        Matrix4f mat = g.pose().last().pose();
        BufferBuilder buf = Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);

        int segments = 32;
        float rIn = Math.max(1.0f, radius - stroke * 0.5f);
        float rOut = radius + stroke * 0.5f;
        for (int i = 0; i <= segments; i++) {
            double ang = (Math.PI * 2.0 * i) / segments;
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            buf.vertex(mat, cx + cos * rOut, cy + sin * rOut, 0.0f).color(r, gr, b, a).endVertex();
            buf.vertex(mat, cx + cos * rIn, cy + sin * rIn, 0.0f).color(r, gr, b, a).endVertex();
        }
        BufferUploader.drawWithShader(buf.end());

        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static int parseArgb(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        String s = raw.trim();
        if (s.startsWith("#")) s = s.substring(1);
        else if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        try {
            if (s.length() == 6) {
                return (int) (0xFF000000L | Long.parseLong(s, 16));
            }
            if (s.length() == 8) {
                return (int) Long.parseLong(s, 16);
            }
        } catch (NumberFormatException ignored) {
        }
        return fallback;
    }
}