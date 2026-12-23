package com.tablemap3d.client;

import com.tablemap3d.ModNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.UUID;

/** Live, non-pausing map controls drawn above the hotbar. */
@OnlyIn(Dist.CLIENT)
public final class ProjectionControlScreen extends Screen {
    private static final int PANEL_WIDTH = 360;
    private static final int PANEL_HEIGHT = 94;
    private static final float MIN_ZOOM = 0.25f;
    private static final float MAX_ZOOM = 16.0f;

    private final UUID frameId;
    private float zoom;
    private int baseY;
    private boolean hologram;
    private int dragging = -1;
    private boolean dirty;
    private int lastSentTick;

    private ProjectionControlScreen(UUID frameId, float zoom, int baseY, boolean hologram) {
        super(Component.literal("Map Projection Controls"));
        this.frameId = frameId;
        this.zoom = clampZoom(zoom);
        this.baseY = clampHeight(baseY);
        this.hologram = hologram;
    }

    public static void open(UUID frameId, float zoom, int baseY, boolean hologram) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            minecraft.setScreen(new ProjectionControlScreen(frameId, zoom, baseY, hologram));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            minecraft.setScreen(null);
            return;
        }
        if (dirty && minecraft.player.tickCount - lastSentTick >= 2) sendUpdate();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = panelLeft();
        int top = panelTop();
        int right = left + panelWidth();

        // Translucent technical panel; the world and hotbar remain visible behind it.
        graphics.fill(left, top, right, top + PANEL_HEIGHT, 0xD90A1420);
        graphics.fill(left, top, right, top + 2, 0xFF28C8E8);
        graphics.fill(left, top + 2, left + 1, top + PANEL_HEIGHT, 0xFF236B86);
        graphics.fill(right - 1, top + 2, right, top + PANEL_HEIGHT, 0xFF236B86);
        graphics.fill(left, top + PANEL_HEIGHT - 1, right, top + PANEL_HEIGHT, 0xFF236B86);

        graphics.drawString(this.font, "MAP PROJECTION", left + 10, top + 7, 0xFFE7FBFF, false);
        graphics.drawString(this.font, "LIVE ADJUSTMENT", right - 100, top + 7, 0xFF48DDF5, false);

        drawSlider(graphics, left + 10, top + 25, "SCALE", String.format(java.util.Locale.ROOT, "%.2fx", zoom),
                scaleToUnit(zoom), mouseX, mouseY);
        drawSlider(graphics, left + 10, top + 46, "HEIGHT", "Y " + baseY,
                (baseY + 64.0f) / 383.0f, mouseX, mouseY);

        int by = top + 69;
        int x = left + 8;
        drawButton(graphics, x, by, 80, "START AT FEET", false, mouseX, mouseY); x += 84;
        drawButton(graphics, x, by, 82, hologram ? "VHS HOLO: ON" : "VHS HOLO: OFF", hologram, mouseX, mouseY); x += 86;
        drawButton(graphics, x, by, 94, "SAVE & CLOSE", true, mouseX, mouseY); x += 98;
        drawButton(graphics, x, by, 70, "CLOSE", false, mouseX, mouseY);
    }

    private void drawSlider(GuiGraphics graphics, int x, int y, String label, String value,
                            float amount, int mouseX, int mouseY) {
        int w = panelWidth();
        int trackLeft = x + 72;
        int trackRight = panelLeft() + w - 52;
        int trackY = y + 5;
        graphics.drawString(this.font, label, x, y + 1, 0xFFBDEBF4, false);
        graphics.fill(trackLeft, trackY, trackRight, trackY + 3, 0xFF29404E);
        int knobX = trackLeft + Math.round((trackRight - trackLeft) * amount);
        graphics.fill(trackLeft, trackY, Math.max(trackLeft + 1, knobX), trackY + 3, 0xFF24C8E8);
        graphics.fill(knobX - 3, trackY - 4, knobX + 4, trackY + 7, 0xFFE6FBFF);
        graphics.drawString(this.font, value, panelLeft() + w - 45, y + 1, 0xFFFFFFFF, false);
    }

    private void drawButton(GuiGraphics graphics, int x, int y, int width, String label,
                            boolean accent, int mouseX, int mouseY) {
        boolean hovered = mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + 17;
        int fill = accent ? 0xFF124A5B : 0xFF1A2B38;
        if (hovered) fill = accent ? 0xFF1B7185 : 0xFF2A4658;
        graphics.fill(x, y, x + width, y + 18, fill);
        graphics.fill(x, y, x + width, y + 1, accent ? 0xFF38D5F0 : 0xFF426A7C);
        int textWidth = this.font.width(label);
        graphics.drawString(this.font, label, x + Math.max(3, (width - textWidth) / 2),
                y + 5, accent ? 0xFFE8FCFF : 0xFFD6E7EC, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int left = panelLeft(), top = panelTop(), width = panelWidth();
        int scaleY = top + 30, heightY = top + 51;
        int trackLeft = left + 82, trackRight = left + width - 52;
        if (mouseY >= scaleY - 6 && mouseY <= scaleY + 8 && mouseX >= trackLeft - 5 && mouseX <= trackRight + 5) {
            dragging = 0;
            updateSlider(mouseX);
            return true;
        }
        if (mouseY >= heightY - 6 && mouseY <= heightY + 8 && mouseX >= trackLeft - 5 && mouseX <= trackRight + 5) {
            dragging = 1;
            updateSlider(mouseX);
            return true;
        }

        int buttonY = top + 69;
        if (mouseY >= buttonY && mouseY <= buttonY + 18) {
            int x = left + 8;
            if (mouseX >= x && mouseX <= x + 80) {
                if (Minecraft.getInstance().player != null) {
                    baseY = clampHeight(Minecraft.getInstance().player.getBlockY());
                    sendUpdate();
                }
                return true;
            }
            x += 84;
            if (mouseX >= x && mouseX <= x + 82) {
                hologram = !hologram;
                sendUpdate();
                return true;
            }
            x += 86;
            if (mouseX >= x && mouseX <= x + 94) {
                sendUpdate();
                Minecraft.getInstance().setScreen(null);
                return true;
            }
            x += 98;
            if (mouseX >= x && mouseX <= x + 70) {
                sendUpdate();
                Minecraft.getInstance().setScreen(null);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && dragging >= 0) {
            updateSlider(mouseX);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && dragging >= 0) {
            dragging = -1;
            sendUpdate();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private void updateSlider(double mouseX) {
        int left = panelLeft();
        int trackLeft = left + 82;
        int trackRight = left + panelWidth() - 52;
        float t = (float) Math.max(0, Math.min(1, (mouseX - trackLeft) / (double) (trackRight - trackLeft)));
        if (dragging == 0) {
            zoom = unitToScale(t);
        } else if (dragging == 1) {
            baseY = clampHeight(Math.round(-64 + t * 383));
        }
        dirty = true;
    }

    private void sendUpdate() {
        ModNetwork.sendUpdate(frameId, zoom, baseY, hologram);
        dirty = false;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) lastSentTick = minecraft.player.tickCount;
    }

    private static float scaleToUnit(float scale) {
        return (float) (Math.log(scale / MIN_ZOOM) / Math.log(MAX_ZOOM / MIN_ZOOM));
    }

    private static float unitToScale(float amount) {
        return (float) (MIN_ZOOM * Math.pow(MAX_ZOOM / MIN_ZOOM, amount));
    }

    private static float clampZoom(float value) {
        return Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, value));
    }

    private static int clampHeight(int value) {
        return Math.max(-64, Math.min(319, value));
    }

    private int panelWidth() {
        return Math.min(PANEL_WIDTH, Math.max(250, width - 12));
    }

    private int panelLeft() {
        return (width - panelWidth()) / 2;
    }

    private int panelTop() {
        return Math.max(8, height - PANEL_HEIGHT - 34);
    }

    @Override
    public void onClose() {
        sendUpdate();
        super.onClose();
    }
}
