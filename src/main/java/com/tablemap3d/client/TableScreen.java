package com.tablemap3d.client;

import com.tablemap3d.Net;
import com.tablemap3d.core.Layout;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.gui.widget.ForgeSlider;

import java.util.Locale;

/** Sneak + right-click screen. Changes apply to the whole table when you let go of a slider. */
final class TableScreen extends Screen {
    private final int entity;
    private float zoom;
    private int baseY;
    private boolean hologram;
    private String lastSent;
    private ForgeSlider zoomSlider, heightSlider;

    TableScreen(Net.Open m) {
        super(Component.translatable("screen.tablemap3d.title"));
        entity = m.entity();
        zoom = m.zoom();
        baseY = m.baseY();
        hologram = m.hologram();
        lastSent = state();
    }

    @Override
    protected void init() {
        int x = width / 2 - 100, y = height / 2 - 40;
        // the slider runs over powers of two, so 0.5x and 2x are equally far from 1x
        double exponent = Math.log(zoom) / Math.log(2);
        zoomSlider = new ForgeSlider(x, y, 200, 20, Component.empty(), Component.empty(),
                Math.log(Layout.MIN_ZOOM) / Math.log(2), Math.log(Layout.MAX_ZOOM) / Math.log(2),
                exponent, 0.25, 2, true) {
            @Override
            protected void updateMessage() {
                setMessage(Component.translatable("screen.tablemap3d.scale",
                        String.format(Locale.ROOT, "%.2f", Math.pow(2, getValue()))));
            }
        };
        heightSlider = new ForgeSlider(x, y + 24, 200, 20, Component.translatable("screen.tablemap3d.start_y"),
                Component.empty(), -64, 319, baseY, 1, 0, true);
        addRenderableWidget(zoomSlider);
        addRenderableWidget(heightSlider);
        addRenderableWidget(Button.builder(styleName(), b -> {
            hologram = !hologram;
            b.setMessage(styleName());
            send();
        }).bounds(x, y + 48, 200, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(x, y + 76, 200, 20).build());
    }

    private Component styleName() {
        return Component.translatable(hologram ? "screen.tablemap3d.hologram" : "screen.tablemap3d.colour");
    }

    private String state() { return zoom + "/" + baseY + "/" + hologram; }

    private void send() {
        zoom = (float) Math.pow(2, zoomSlider.getValue());
        baseY = heightSlider.getValueInt();
        if (state().equals(lastSent)) return;
        lastSent = state();
        Net.CHANNEL.sendToServer(new Net.Apply(entity, zoom, baseY, hologram));
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        boolean handled = super.mouseReleased(x, y, button);
        send();
        return handled;
    }

    @Override
    public void onClose() {
        send();
        super.onClose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        // no dark background, so you can watch the table change
        g.drawCenteredString(font, title, width / 2, height / 2 - 58, 0xFFFFFF);
        super.render(g, mouseX, mouseY, partial);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
