package com.tablemap3d;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;

@Mod(TableMap3D.ID)
public final class TableMap3D {
    public static final String ID = "tablemap3d";

    public TableMap3D() {
        ModNetwork.register();
        MinecraftForge.EVENT_BUS.register(Tables.class);
    }
}
