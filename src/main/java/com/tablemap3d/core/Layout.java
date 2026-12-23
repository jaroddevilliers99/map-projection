package com.tablemap3d.core;

/** Where each tile of a table looks in the world. "Map space" is north-up. */
public final class Layout {
    public static final int RES = 64;           // finest voxels per block, horizontally
    public static final int MAX_LAYERS = 32;    // 32/64 = a half-block slab of vertical relief
    public static final int MAP_PIXELS = 128;
    public static final double MIN_ZOOM = 0.25, MAX_ZOOM = 16;

    private Layout() {}

    /**
     * World blocks represented by one vertical voxel. Vertical relief is exaggerated 2x
     * relative to the unzoomed map sampling so typical terrain uses more of the half-block
     * model volume. The user zoom slider never changes this value.
     */
    public static double verticalStep(int mapScale) {
        int safeScale = Math.max(0, Math.min(4, mapScale));
        return (MAP_PIXELS << safeScale) / (double) (RES * 2);
    }

    /** Table offset -> map-space offset, for a root map turned r quarter turns clockwise. */
    public static int[] tableToMap(int x, int z, int r) {
        for (int i = 0; i < (r & 3); i++) { int t = x; x = z; z = -t; }
        return new int[]{x, z};
    }

    /** Sampling grid of one tile. Columns outside the bounds are empty. */
    public record Grid(double originX, double originZ, double step,
                       double minX, double minZ, double maxX, double maxZ) {
        public int worldX(int i) { return (int) Math.floor(originX + (i + 0.5) * step); }
        public int worldZ(int k) { return (int) Math.floor(originZ + (k + 0.5) * step); }
        public boolean inside(int x, int z) {
            return x + 0.5 >= minX && x + 0.5 < maxX && z + 0.5 >= minZ && z + 0.5 < maxZ;
        }
    }

    /**
     * centerX/Z and mapScale belong to the first (root) map. u/v is this tile's offset from the
     * root in map space; minU..maxV is the bounding box of the whole table.
     */
    public static Grid grid(int centerX, int centerZ, int mapScale, double zoom,
                            int u, int v, int minU, int maxU, int minV, int maxV) {
        zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
        double span = MAP_PIXELS << mapScale;
        double midU = (minU + maxU) / 2.0, midV = (minV + maxV) / 2.0;
        double wx = centerX + midU * span, wz = centerZ + midV * span;
        double step = span / RES / zoom;
        double halfW = (maxU - minU + 1) * span / 2, halfH = (maxV - minV + 1) * span / 2;
        return new Grid(wx + ((u - midU) * RES - RES / 2.0) * step,
                        wz + ((v - midV) * RES - RES / 2.0) * step,
                        step, wx - halfW, wz - halfH, wx + halfW, wz + halfH);
    }
}
