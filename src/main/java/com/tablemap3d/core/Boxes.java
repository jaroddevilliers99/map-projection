package com.tablemap3d.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns voxels into as few boxes as possible, since every box is one entity. Voxels that are hidden on
 * all sides may be swallowed by any neighbouring box, which cuts the count a lot.
 */
public final class Boxes {
    /** Maximum voxels merged along any one axis; prevents long stretched block-display cuboids. */
    public static final int MAX_BOX_EDGE = 4;

    private Boxes() {}

    /** Half-open box in voxel units. */
    public record Box(int x0, int y0, int z0, int x1, int y1, int z1, int key) {}

    /** Halves the resolution f times over; a cell takes its highest filled voxel. */
    public static int[] downsample(int[] vox, int factor) {
        int r = Layout.RES / factor, h = Layout.MAX_LAYERS / factor;
        int[] out = new int[r * r * h];
        for (int y = 0; y < h * factor; y++)
            for (int z = 0; z < Layout.RES; z++)
                for (int x = 0; x < Layout.RES; x++) {
                    int key = vox[x + Layout.RES * (z + Layout.RES * y)];
                    if (key != 0) out[x / factor + r * (z / factor + r * (y / factor))] = key;
                }
        return out;
    }

    public static List<Box> merge(int[] vox, int res, int layers) {
        boolean[] hidden = new boolean[vox.length];
        for (int y = 0; y < layers; y++)
            for (int z = 0; z < res; z++)
                for (int x = 0; x < res; x++) {
                    int i = x + res * (z + res * y);
                    // the bottom face rests on the table, so it never needs to be seen
                    hidden[i] = vox[i] != 0 && x > 0 && x < res - 1 && z > 0 && z < res - 1 && y < layers - 1
                            && vox[i - 1] != 0 && vox[i + 1] != 0 && vox[i - res] != 0 && vox[i + res] != 0
                            && vox[i + res * res] != 0 && (y == 0 || vox[i - res * res] != 0);
                }
        boolean[] used = new boolean[vox.length];
        List<Box> boxes = new ArrayList<>();
        for (int y = 0; y < layers; y++)
            for (int z = 0; z < res; z++)
                for (int x = 0; x < res; x++) {
                    int i = x + res * (z + res * y);
                    if (vox[i] == 0 || used[i]) continue;
                    int key = vox[i], x1 = x + 1, z1 = z + 1, y1 = y + 1;
                    while (x1 < Math.min(res, x + MAX_BOX_EDGE) && fits(vox, hidden, used, res, key, x1, y, z, x1 + 1, y + 1, z + 1)) x1++;
                    while (z1 < Math.min(res, z + MAX_BOX_EDGE) && fits(vox, hidden, used, res, key, x, y, z1, x1, y + 1, z1 + 1)) z1++;
                    while (y1 < Math.min(layers, y + MAX_BOX_EDGE) && fits(vox, hidden, used, res, key, x, y1, z, x1, y1 + 1, z1)) y1++;
                    for (int b = y; b < y1; b++)
                        for (int c = z; c < z1; c++)
                            for (int a = x; a < x1; a++) used[a + res * (c + res * b)] = true;
                    boxes.add(new Box(x, y, z, x1, y1, z1, key));
                }
        return boxes;
    }

    private static boolean fits(int[] vox, boolean[] hidden, boolean[] used, int res, int key,
                                int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int y = y0; y < y1; y++)
            for (int z = z0; z < z1; z++)
                for (int x = x0; x < x1; x++) {
                    int i = x + res * (z + res * y);
                    if (used[i] || (!hidden[i] && vox[i] != key)) return false;
                }
        return true;
    }

    /** Turns a box r quarter turns clockwise (seen from above) within a res-wide tile. */
    public static Box rotate(Box b, int r, int res) {
        for (int i = 0; i < (r & 3); i++)
            b = new Box(res - b.z1, b.y0, b.x0, res - b.z0, b.y1, b.x1, b.key);
        return b;
    }
}
