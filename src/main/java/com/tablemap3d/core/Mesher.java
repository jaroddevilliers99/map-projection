package com.tablemap3d.core;

/** Greedy mesher: hidden faces are dropped and same-coloured neighbours merge into one quad. */
public final class Mesher {
    private Mesher() {}

    public enum Face { DOWN, UP, NORTH, SOUTH, WEST, EAST }

    public interface Sink {
        /** Corners as x,y,z in voxel units, counter-clockwise seen from outside. */
        void quad(Face face, int key, int[] a, int[] b, int[] c, int[] d);
    }

    private static final int[] SIZE = {Layout.RES, Layout.MAX_LAYERS, Layout.RES};

    private static int at(int[] vox, int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= SIZE[0] || y >= SIZE[1] || z >= SIZE[2]) return 0;
        return vox[x + Layout.RES * (z + Layout.RES * y)];
    }

    public static void mesh(int[] vox, Sink sink) {
        for (Face face : Face.values()) {
            int axis = switch (face) { case DOWN, UP -> 1; case NORTH, SOUTH -> 2; default -> 0; };
            boolean positive = face == Face.UP || face == Face.SOUTH || face == Face.EAST;
            if (face == Face.DOWN) continue;            // the table is under the model
            int u = (axis + 1) % 3, v = (axis + 2) % 3;
            int w = SIZE[u], h = SIZE[v];
            int[] mask = new int[w * h];
            int[] p = new int[3], q = new int[3];
            for (int s = 0; s < SIZE[axis]; s++) {
                for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
                    p[axis] = s; p[u] = i; p[v] = j;
                    int key = at(vox, p[0], p[1], p[2]);
                    q[0] = p[0]; q[1] = p[1]; q[2] = p[2];
                    q[axis] += positive ? 1 : -1;
                    mask[i + w * j] = key != 0 && at(vox, q[0], q[1], q[2]) == 0 ? key : 0;
                }
                for (int j = 0; j < h; j++) for (int i = 0; i < w; ) {
                    int key = mask[i + w * j];
                    if (key == 0) { i++; continue; }
                    int dw = 1, dh = 1;
                    while (i + dw < w && mask[i + dw + w * j] == key) dw++;
                    grow:
                    while (j + dh < h) {
                        for (int k = 0; k < dw; k++) if (mask[i + k + w * (j + dh)] != key) break grow;
                        dh++;
                    }
                    for (int y = 0; y < dh; y++) for (int x = 0; x < dw; x++) mask[i + x + w * (j + y)] = 0;
                    int plane = positive ? s + 1 : s;
                    int[] a = corner(axis, u, v, plane, i, j), b = corner(axis, u, v, plane, i + dw, j);
                    int[] c = corner(axis, u, v, plane, i + dw, j + dh), d = corner(axis, u, v, plane, i, j + dh);
                    if (positive) sink.quad(face, key, a, b, c, d);
                    else sink.quad(face, key, a, d, c, b);
                    i += dw;
                }
            }
        }
    }

    private static int[] corner(int axis, int u, int v, int plane, int i, int j) {
        int[] r = new int[3];
        r[axis] = plane; r[u] = i; r[v] = j;
        return r;
    }
}
