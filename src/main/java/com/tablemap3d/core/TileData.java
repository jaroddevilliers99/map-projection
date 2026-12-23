package com.tablemap3d.core;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** 128x128 columns, each a list of solid vertical runs, so floating bases stay floating. */
public final class TileData {
    public static final int COLUMNS = Layout.RES * Layout.RES;
    public static final int MAX_RUNS = 24;

    /** y0 inclusive, y1 exclusive, state = caller-defined block id. Runs are ordered top down. */
    public record Run(int y0, int y1, int state) {}

    public final Run[][] runs = new Run[COLUMNS][];
    public final int[] biome = new int[COLUMNS];

    public byte[] encode() {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(bytes))) {
                for (int c = 0; c < COLUMNS; c++) {
                    Run[] r = runs[c];
                    if (r == null) { out.writeByte(255); continue; }   // never scanned
                    int n = Math.min(r.length, MAX_RUNS);
                    out.writeByte(n);
                    out.writeShort(biome[c]);
                    for (int i = 0; i < n; i++) {
                        out.writeShort(r[i].y0);
                        out.writeShort(r[i].y1);
                        out.writeInt(r[i].state);
                    }
                }
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static TileData decode(byte[] data) {
        TileData t = new TileData();
        try (DataInputStream in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(data)))) {
            for (int c = 0; c < COLUMNS; c++) {
                int n = in.readUnsignedByte();
                if (n == 255) continue;
                if (n > MAX_RUNS) throw new IOException("bad run count " + n);
                t.biome[c] = in.readUnsignedShort();
                Run[] r = new Run[n];
                for (int i = 0; i < n; i++) r[i] = new Run(in.readShort(), in.readShort(), in.readInt());
                t.runs[c] = r;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return t;
    }
}
