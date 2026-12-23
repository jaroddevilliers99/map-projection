package com.tablemap3d.core;

/** Cuts the height window out of the columns. Result index = x + 128*(z + 128*y). 0 = empty. */
public final class Voxelizer {
    private Voxelizer() {}

    public interface Palette { int key(int state, int biome); }

    public static int[] voxelize(TileData data, int baseY, double step, Palette palette) {
        int[] vox = new int[TileData.COLUMNS * Layout.MAX_LAYERS];
        for (int c = 0; c < TileData.COLUMNS; c++) {
            TileData.Run[] runs = data.runs[c];
            if (runs == null) continue;
            // bottom up, so the highest run wins when several share a layer
            for (int i = runs.length - 1; i >= 0; i--) {
                TileData.Run run = runs[i];
                int lo = (int) Math.max(0, Math.floor((run.y0() - baseY) / step + 1e-6));
                int hi = (int) Math.min(Layout.MAX_LAYERS, Math.ceil((run.y1() - baseY) / step - 1e-6));
                if (lo >= hi) continue;
                int key = palette.key(run.state(), data.biome[c]);
                for (int y = lo; y < hi; y++) vox[c + TileData.COLUMNS * y] = key;
            }
        }
        return vox;
    }
}
