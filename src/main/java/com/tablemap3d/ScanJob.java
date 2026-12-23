package com.tablemap3d;

import com.tablemap3d.core.Layout;
import com.tablemap3d.core.TileData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;

import java.io.File;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Fills one tile's columns a few chunks at a time. Loaded chunks are read directly; unloaded ones are
 * loaded only if already generated (never creates new terrain). Results are saved with the world.
 */
final class ScanJob {
    private static final int SOLID_MERGE = 8, SOLID_STOP = 24, REFRESH_TICKS = 100;

    final ServerLevel level;
    private final Layout.Grid grid;
    private final File file;
    final TileData data = new TileData();
    private final List<Map.Entry<Long, int[]>> chunks;

    private int cursor;
    private boolean firstPass = true, changed, unsaved;
    private long nextPassAt, lastPublish;
    private CompletableFuture<Optional<CompoundTag>> pending;
    long version = 1, lastUsed;
    private byte[] encoded;

    ScanJob(ServerLevel level, Layout.Grid grid) {
        this.level = level;
        this.grid = grid;
        String key = level.dimension().location() + "|" + grid;
        this.file = level.getServer().getWorldPath(LevelResource.ROOT).resolve("data/tablemap3d/"
                + UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".dat").toFile();

        Map<Long, List<Integer>> byChunk = new LinkedHashMap<>();
        for (int k = 0; k < Layout.RES; k++) {
            for (int i = 0; i < Layout.RES; i++) {
                int x = grid.worldX(i), z = grid.worldZ(k);
                int c = i + Layout.RES * k;
                if (!grid.inside(x, z)) { data.runs[c] = new TileData.Run[0]; continue; }
                byChunk.computeIfAbsent(ChunkPos.asLong(x >> 4, z >> 4), n -> new ArrayList<>()).add(c);
            }
        }
        chunks = new ArrayList<>();
        byChunk.forEach((pos, cols) -> chunks.add(Map.entry(pos, cols.stream().mapToInt(Integer::intValue).toArray())));
        load();
    }

    byte[] encoded() {
        if (encoded == null) encoded = data.encode();
        return encoded;
    }

    /** budget[0] = columns left this tick, budget[1] = disk chunk loads left this tick. */
    void tick(long now, int[] budget) {
        if (now < nextPassAt) return;
        while (budget[0] > 0 && cursor < chunks.size()) {
            var entry = chunks.get(cursor);
            int cx = ChunkPos.getX(entry.getKey()), cz = ChunkPos.getZ(entry.getKey());
            LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
            if (chunk == null && firstPass && data.runs[entry.getValue()[0]] == null) {
                if (pending == null) {
                    if (budget[1] <= 0) break;
                    budget[1]--;
                    pending = level.getChunkSource().chunkMap.read(new ChunkPos(cx, cz));
                }
                if (!pending.isDone()) break;
                boolean generated = !pending.isCompletedExceptionally() && pending.join()
                        .map(t -> t.getString("Status").endsWith("full")).orElse(false);
                pending = null;
                if (generated) chunk = level.getChunk(cx, cz);
            }
            pending = null;
            if (chunk != null) {
                for (int c : entry.getValue()) scan(chunk, c);
                budget[0] -= entry.getValue().length + 64;
            }
            cursor++;
        }
        boolean done = cursor >= chunks.size();
        if (changed && (done || now - lastPublish >= 40)) {
            changed = false;
            unsaved = true;
            encoded = null;
            version++;
            lastPublish = now;
        }
        if (done) {
            cursor = 0;
            firstPass = false;
            nextPassAt = now + REFRESH_TICKS;
        }
    }

    private void scan(LevelChunk chunk, int c) {
        int x = grid.worldX(c % Layout.RES), z = grid.worldZ(c / Layout.RES);
        int min = level.getMinBuildHeight();
        int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
        boolean roofed = level.dimensionType().hasCeiling();

        List<TileData.Run> runs = new ArrayList<>(4);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, top, z);
        int solid = 0, runTop = 0, runState = -1, y;
        for (y = top; y >= min; y--) {
            pos.setY(y);
            BlockState state = chunk.getBlockState(pos);
            if (!visible(state, pos)) {
                if (runState != -1) runs.add(new TileData.Run(y + 1, runTop, runState));
                runState = -1;
                solid = 0;
                continue;
            }
            int id = Block.getId(state);
            solid++;
            boolean deep = !roofed && y < level.getSeaLevel();
            if (runState == -1) {
                runState = id;
                runTop = y + 1;
            } else if (id != runState && !(deep && solid > SOLID_MERGE)) {
                runs.add(new TileData.Run(y + 1, runTop, runState));
                runState = id;
                runTop = y + 1;
            }
            // Deep underground: treat the rest as solid instead of recording every cave.
            if ((deep && solid >= SOLID_STOP) || runs.size() >= TileData.MAX_RUNS - 1) { y = min - 1; break; }
        }
        if (runState != -1) runs.add(new TileData.Run(y < min ? min : y + 1, runTop, runState));

        TileData.Run[] result = runs.toArray(TileData.Run[]::new);
        Holder<Biome> biome = level.getBiome(pos.set(x, top, z));
        int biomeId = biomes().getId(biome.value());
        if (!Arrays.equals(result, data.runs[c]) || biomeId != data.biome[c]) {
            data.runs[c] = result;
            data.biome[c] = biomeId;
            changed = true;
        }
    }

    private boolean visible(BlockState state, BlockPos pos) {
        if (state.isAir() || state.is(Blocks.BARRIER) || state.is(Blocks.LIGHT) || state.is(Blocks.STRUCTURE_VOID)) return false;
        return !state.getFluidState().isEmpty() || state.is(Blocks.SNOW)
                || !state.getCollisionShape(level, pos).isEmpty();
    }

    private Registry<Biome> biomes() {
        return level.registryAccess().registryOrThrow(Registries.BIOME);
    }

    /** Numeric ids can change when mods change, so the file stores block states and biome names. */
    void save() {
        if (!unsaved) return;
        List<BlockState> states = new ArrayList<>();
        Map<Integer, Integer> stateIndex = new HashMap<>();
        List<String> names = new ArrayList<>();
        Map<Integer, Integer> biomeIndex = new HashMap<>();
        TileData out = new TileData();
        for (int c = 0; c < TileData.COLUMNS; c++) {
            TileData.Run[] runs = data.runs[c];
            if (runs == null) continue;
            out.biome[c] = biomeIndex.computeIfAbsent(data.biome[c], id -> {
                Biome b = biomes().byId(id);
                names.add(b == null ? "minecraft:plains" : String.valueOf(biomes().getKey(b)));
                return names.size() - 1;
            });
            out.runs[c] = new TileData.Run[runs.length];
            for (int i = 0; i < runs.length; i++) {
                int local = stateIndex.computeIfAbsent(runs[i].state(), id -> {
                    states.add(Block.stateById(id));
                    return states.size() - 1;
                });
                out.runs[c][i] = new TileData.Run(runs[i].y0(), runs[i].y1(), local);
            }
        }
        CompoundTag tag = new CompoundTag();
        ListTag stateTags = new ListTag(), biomeTags = new ListTag();
        states.forEach(s -> stateTags.add(NbtUtils.writeBlockState(s)));
        names.forEach(n -> biomeTags.add(StringTag.valueOf(n)));
        tag.put("states", stateTags);
        tag.put("biomes", biomeTags);
        tag.putByteArray("columns", out.encode());
        try {
            file.getParentFile().mkdirs();
            NbtIo.writeCompressed(tag, file);
            unsaved = false;
        } catch (Exception e) {
            com.mojang.logging.LogUtils.getLogger().warn("Could not save 3D map data {}", file, e);
        }
    }

    private void load() {
        if (!file.isFile()) return;
        try {
            CompoundTag tag = NbtIo.readCompressed(file);
            var blocks = level.holderLookup(Registries.BLOCK);
            int[] states = tag.getList("states", Tag.TAG_COMPOUND).stream()
                    .mapToInt(t -> Block.getId(NbtUtils.readBlockState(blocks, (CompoundTag) t))).toArray();
            int[] ids = tag.getList("biomes", Tag.TAG_STRING).stream().mapToInt(t -> {
                Biome b = biomes().get(new ResourceLocation(t.getAsString()));
                return b == null ? 0 : biomes().getId(b);
            }).toArray();
            TileData in = TileData.decode(tag.getByteArray("columns"));
            for (int c = 0; c < TileData.COLUMNS; c++) {
                TileData.Run[] runs = in.runs[c];
                if (runs == null || runs.length == 0) continue;
                data.biome[c] = ids[in.biome[c]];
                data.runs[c] = new TileData.Run[runs.length];
                for (int i = 0; i < runs.length; i++)
                    data.runs[c][i] = new TileData.Run(runs[i].y0(), runs[i].y1(), states[runs[i].state()]);
            }
        } catch (Exception e) {
            com.mojang.logging.LogUtils.getLogger().warn("Ignoring unreadable 3D map data {}", file, e);
        }
    }
}
