package com.tablemap3d.client;

import com.tablemap3d.Net;
import net.minecraft.client.Minecraft;

public final class ClientHooks {
    private ClientHooks() {}

    public static void tile(Net.Tile m) { TableRenderer.accept(m); }

    public static void open(Net.Open m) { Minecraft.getInstance().setScreen(new TableScreen(m)); }
}
