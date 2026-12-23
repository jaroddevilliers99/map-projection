package com.tablemap3d;

import com.tablemap3d.core.Boxes;
import com.tablemap3d.core.Layout;
import com.tablemap3d.core.Voxelizer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;

import java.util.*;

/** The block display entities that make up one map's 3D model. Vanilla clients render them. */
final class Model {
    static final String TAG = "tablemap3d_model";
    private static final DustParticleOptions BLUE = new DustParticleOptions(new Vector3f(0.08f, 0.30f, 1f), 0.28f);
    private static final DustParticleOptions CYAN = new DustParticleOptions(new Vector3f(0.12f, 0.92f, 1f), 0.24f);

    private record Piece(Boxes.Box box, int res, boolean hologram) {}

    private final Map<Piece, Display.BlockDisplay> entities = new HashMap<>();
    private String built = "";
    private ServerLevel level;
    private BlockPos pos;
    private boolean hologram;
    long seen;

    void update(ServerLevel level, ItemFrame frame, ScanJob job, String data, int baseY, int rotation,
                boolean hologram, int budget, double verticalStep) {
        String wanted = data + "/" + baseY + "/" + rotation + "/" + hologram + "/" + budget;
        boolean intact = entities.values().stream().allMatch(e -> e.isAlive());
        if (wanted.equals(built) && intact) return;
        built = wanted;
        this.level = level;
        this.pos = frame.blockPosition();
        this.hologram = hologram;

        List<BlockState> palette = new ArrayList<>();
        palette.add(null);                                   // key 0 = empty
        Map<BlockState, Integer> keys = new HashMap<>();
        int[] fine = Voxelizer.voxelize(job.data, baseY, verticalStep, (state, biome) ->
                keys.computeIfAbsent(BlockLooks.of(Block.stateById(state), hologram), look -> {
                    palette.add(look);
                    return palette.size() - 1;
                }));

        int factor = 1;
        List<Boxes.Box> boxes;
        while (true) {
            int res = Layout.RES / factor, layers = Layout.MAX_LAYERS / factor;
            boxes = Boxes.merge(factor == 1 ? fine : Boxes.downsample(fine, factor), res, layers);
            if (boxes.size() <= budget || factor == 8) break;
            factor *= 2;
        }

        // keep pieces that did not change, so edits to the world do not make the model flicker
        int res = Layout.RES / factor;
        Map<Piece, BlockState> next = new LinkedHashMap<>();
        for (Boxes.Box b : boxes) {
            Boxes.Box turned = Boxes.rotate(b, rotation, res);
            next.put(new Piece(turned, res, hologram), palette.get(b.key()));
        }
        entities.entrySet().removeIf(e -> {
            BlockState state = next.get(e.getKey());
            boolean keep = state != null && e.getValue().isAlive() && e.getValue().getTags().contains(tagFor(state));
            if (!keep) e.getValue().discard();
            return !keep;
        });
        next.forEach((piece, state) -> {
            if (!entities.containsKey(piece)) spawn(piece, state);
        });
    }

    private static String tagFor(BlockState state) {
        return TAG + "_" + Block.getId(state);
    }

    private void spawn(Piece piece, BlockState state) {
        Display.BlockDisplay entity = EntityType.BLOCK_DISPLAY.create(level);
        if (entity == null) return;
        entity.moveTo(pos.getX() + 0.5, pos.getY() + 1.0 / 16 + 0.001, pos.getZ() + 0.5, 0, 0);
        CompoundTag tag = entity.saveWithoutId(new CompoundTag());
        Boxes.Box b = piece.box;
        float unit = 1f / piece.res;
        CompoundTag transform = new CompoundTag();
        transform.put("translation", floats(b.x0() * unit - 0.5f, b.y0() * unit, b.z0() * unit - 0.5f));
        transform.put("scale", floats((b.x1() - b.x0()) * unit, (b.y1() - b.y0()) * unit, (b.z1() - b.z0()) * unit));
        transform.put("left_rotation", floats(0, 0, 0, 1));
        transform.put("right_rotation", floats(0, 0, 0, 1));
        tag.put("transformation", transform);
        tag.put("block_state", NbtUtils.writeBlockState(state));
        tag.putFloat("view_range", 0.5f);
        if (piece.hologram) {                                 // full bright: it glows in the dark
            CompoundTag brightness = new CompoundTag();
            brightness.putInt("block", 15);
            brightness.putInt("sky", 15);
            tag.put("brightness", brightness);
        }
        entity.load(tag);
        entity.addTag(TAG);
        entity.addTag(tagFor(state));
        level.addFreshEntity(entity);
        entities.put(piece, entity);
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float v : values) list.add(FloatTag.valueOf(v));
        return list;
    }

    /** VHS-style hologram: a cyan scan sweep, blue persistence motes and occasional signal noise. */
    void sparkle(long ticks) {
        if (!hologram || level == null) return;

        double phase = (ticks % 48) / 48.0;
        double scanZ = pos.getZ() + 0.08 + phase * 0.84;
        double scanY = pos.getY() + 1.0 / 16.0 + 0.015;
        for (int i = 0; i < 8; i++) {
            double x = pos.getX() + 0.08 + i * 0.12;
            level.sendParticles(CYAN, x, scanY, scanZ, 1, 0.006, 0.006, 0.006, 0);
        }

        if (ticks % 3 == 0) {
            double x = pos.getX() + 0.08 + level.random.nextDouble() * 0.84;
            double z = pos.getZ() + 0.08 + level.random.nextDouble() * 0.84;
            double y = pos.getY() + 0.08 + level.random.nextDouble() * 0.42;
            level.sendParticles(BLUE, x, y, z, 1, 0.015, 0.025, 0.015, 0);
        }

        // Sparse, short-lived horizontal interference streaks give the mode a VHS signal feel
        // without creating hundreds of permanent entities.
        if (ticks % 20 == 0) {
            double z = pos.getZ() + 0.1 + level.random.nextDouble() * 0.8;
            double y = pos.getY() + 0.1 + level.random.nextDouble() * 0.35;
            level.sendParticles(BLUE, pos.getX() + 0.5, y, z, 3, 0.28, 0.004, 0.003, 0);
        }
    }

    void remove() {
        entities.values().forEach(e -> e.discard());
        entities.clear();
    }
}
