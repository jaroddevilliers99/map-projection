package com.tablemap3d;

import com.tablemap3d.core.Layout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.*;

/** Server side: finds floor-map tables, keeps their settings and builds their models while players are near. */
public final class Tables {
    private static final String TAG = "tablemap3d", LIT = "tablemap3d_lit";
    private static final int PERIOD = 4, VIEW_DISTANCE = 32, LIGHT_LEVEL = 10;

    private static final Set<ItemFrame> frames = new HashSet<>();
    private static final Map<String, ScanJob> jobs = new LinkedHashMap<>();
    private static final Map<UUID, Model> models = new HashMap<>();
    private static long ticks;

    private static boolean isTableMap(ItemFrame f) {
        return f.isAlive() && f.getDirection() == Direction.UP && f.getItem().getItem() instanceof MapItem;
    }

    @SubscribeEvent
    public static void join(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide) return;
        if (e.getEntity() instanceof ItemFrame f) frames.add(f);
        // model pieces are rebuilt on demand, so any that were saved to disk are stale
        if (e.loadedFromDisk() && e.getEntity().getTags().contains(Model.TAG)) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent e) {
        if (e.getLevel().isClientSide || !(e.getEntity() instanceof ItemFrame f)) return;
        frames.remove(f);
        Entity.RemovalReason reason = f.getRemovalReason();
        if (reason != null && reason.shouldDestroy()) light(f, false);
    }

    @SubscribeEvent
    public static void interact(PlayerInteractEvent.EntityInteract e) {
        if (!(e.getTarget() instanceof ItemFrame f) || !e.getEntity().isShiftKeyDown() || !isTableMap(f)) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.SUCCESS);
        if (e.getEntity() instanceof ServerPlayer p && p.mayBuild()) {
            if (ModNetwork.CHANNEL.isRemotePresent(p.connection.connection)) ModNetwork.openControls(p, f);
            else ControlMenu.open(p, f);
        }
    }

    /** Current table settings, read from its first map. */
    static CompoundTag current(ItemFrame f) {
        return settings(root(group(f))).copy();
    }

    /** Applies to every map on the table. Returns false if the frame or player no longer qualifies. */
    static boolean apply(ServerPlayer p, ItemFrame f, float zoom, int baseY, boolean hologram) {
        if (!p.mayBuild() || p.level() != f.level() || !isTableMap(f) || p.distanceToSqr(f) > 100) return false;
        for (ItemFrame member : group(f)) {
            CompoundTag s = settings(member);
            s.putFloat("zoom", (float) Mth.clamp(zoom, Layout.MIN_ZOOM, Layout.MAX_ZOOM));
            s.putInt("baseY", Mth.clamp(baseY, -64, 319));
            s.putBoolean("holo", hologram);
        }
        update(p.server);
        return true;
    }

    static boolean apply(ServerPlayer player, UUID frameId, float zoom, int baseY, boolean hologram) {
        for (ItemFrame frame : frames) {
            if (frame.getUUID().equals(frameId)) return apply(player, frame, zoom, baseY, hologram);
        }
        return false;
    }

    private static CompoundTag settings(ItemFrame f) {
        CompoundTag data = f.getPersistentData();
        if (!data.contains(TAG)) {
            CompoundTag s = new CompoundTag();
            s.putLong("placed", f.level().getGameTime());
            s.putInt("seq", f.getId());
            s.putFloat("zoom", 1);
            // a few blocks under the table if it sits at ground level, so houses show from the floor up
            s.putInt("baseY", Mth.clamp(f.blockPosition().getY() - 6, -64, 319));
            data.put(TAG, s);
        }
        return data.getCompound(TAG);
    }

    /** All floor maps touching each other at the same height. */
    private static List<ItemFrame> group(ItemFrame start) {
        Map<BlockPos, ItemFrame> at = new HashMap<>();
        for (ItemFrame f : frames) if (f.level() == start.level() && isTableMap(f)) at.put(f.blockPosition(), f);
        return flood(at, start);
    }

    private static List<ItemFrame> flood(Map<BlockPos, ItemFrame> at, ItemFrame start) {
        List<ItemFrame> result = new ArrayList<>();
        Deque<ItemFrame> todo = new ArrayDeque<>(List.of(start));
        Set<BlockPos> seen = new HashSet<>(List.of(start.blockPosition()));
        while (!todo.isEmpty() && result.size() < 64) {
            ItemFrame f = todo.pop();
            result.add(f);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos next = f.blockPosition().relative(d);
                if (at.containsKey(next) && seen.add(next)) todo.add(at.get(next));
            }
        }
        return result;
    }

    /** The first map placed rules the table. */
    private static ItemFrame root(List<ItemFrame> group) {
        return Collections.min(group, Comparator.<ItemFrame>comparingLong(f -> settings(f).getLong("placed"))
                .thenComparingInt(f -> settings(f).getInt("seq")).thenComparing(Entity::getUUID));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        ticks++;
        if (ticks % PERIOD == 0) update(e.getServer());
        if (ticks % 4 == 0) models.values().forEach(m -> m.sparkle(ticks));

        int[] budget = {6000, 2};   // columns and disk loads per tick, shared by all maps
        List<String> order = new ArrayList<>(jobs.keySet());
        for (int n = 0; n < order.size(); n++) {
            // rotate the starting job so one big map cannot starve the rest
            ScanJob job = jobs.get(order.get((int) ((ticks + n) % order.size())));
            job.tick(ticks, budget);
        }
    }

    private static void update(MinecraftServer server) {
        Map<ServerLevel, Map<BlockPos, ItemFrame>> byLevel = new HashMap<>();
        for (ItemFrame f : frames) {
            if (!(f.level() instanceof ServerLevel level)) continue;
            if (isTableMap(f)) {
                byLevel.computeIfAbsent(level, l -> new HashMap<>()).put(f.blockPosition(), f);
            } else if (f.isAlive()) {
                // map taken out: forget its age so it counts as new next time
                f.getPersistentData().remove(TAG);
                light(f, false);
            }
        }

        byLevel.forEach((level, at) -> {
            Set<ItemFrame> done = new HashSet<>();
            for (ItemFrame start : at.values()) {
                if (done.contains(start)) continue;
                List<ItemFrame> group = flood(at, start);
                done.addAll(group);
                if (level.players().stream().noneMatch(p -> group.stream()
                        .anyMatch(f -> p.distanceToSqr(f) < VIEW_DISTANCE * VIEW_DISTANCE))) continue;
                process(server, level, group);
            }
        });

        models.values().removeIf(model -> {
            if (model.seen == ticks) return false;
            model.remove();
            return true;
        });

        jobs.values().removeIf(job -> {
            if (ticks - job.lastUsed < 600) return false;
            job.save();
            return true;
        });
        if (ticks % 1200 == 0) jobs.values().forEach(ScanJob::save);
    }

    private static void process(MinecraftServer server, ServerLevel level, List<ItemFrame> group) {
        ItemFrame root = root(group);
        MapItemSavedData map = MapItem.getSavedData(root.getItem(), level);
        if (map == null) return;
        ServerLevel target = server.getLevel(map.dimension);
        if (target == null) return;

        CompoundTag s = settings(root);
        int rotation = root.getRotation() & 3;
        Map<ItemFrame, int[]> offsets = new HashMap<>();
        int minU = 0, maxU = 0, minV = 0, maxV = 0;
        for (ItemFrame f : group) {
            int[] o = Layout.tableToMap(f.blockPosition().getX() - root.blockPosition().getX(),
                    f.blockPosition().getZ() - root.blockPosition().getZ(), rotation);
            offsets.put(f, o);
            minU = Math.min(minU, o[0]); maxU = Math.max(maxU, o[0]);
            minV = Math.min(minV, o[1]); maxV = Math.max(maxV, o[1]);
        }

        boolean holo = s.getBoolean("holo");
        // the whole table shares one entity budget, so big tables use coarser voxels
        int budget = Math.max(250, Math.min(2000, 6000 / group.size()));
        for (ItemFrame f : group) {
            CompoundTag own = settings(f);
            // lock every tile to the root's settings, so they survive the root being removed
            own.putFloat("zoom", s.getFloat("zoom"));
            own.putInt("baseY", s.getInt("baseY"));
            own.putBoolean("holo", holo);
            light(f, holo);

            int[] o = offsets.get(f);
            Layout.Grid grid = Layout.grid(map.centerX, map.centerZ, map.scale, s.getFloat("zoom"),
                    o[0], o[1], minU, maxU, minV, maxV);
            String key = target.dimension().location() + "|" + grid;
            ScanJob job = jobs.computeIfAbsent(key, k -> new ScanJob(target, grid));
            job.lastUsed = ticks;

            Model model = models.computeIfAbsent(f.getUUID(), id -> new Model());
            model.seen = ticks;
            model.update(level, f, job, key + "#" + job.version, s.getInt("baseY"), rotation, holo, budget,
                    Layout.verticalStep(map.scale));
        }
    }

    /** Hologram tiles place an invisible vanilla light in their own block space. */
    private static void light(ItemFrame f, boolean on) {
        if (!(f.level() instanceof ServerLevel level)) return;
        CompoundTag data = f.getPersistentData();
        BlockPos pos = f.blockPosition();
        if (on && !data.getBoolean(LIT) && level.getBlockState(pos).isAir()) {
            level.setBlock(pos, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LIGHT_LEVEL), 3);
            data.putBoolean(LIT, true);
        } else if (!on && data.getBoolean(LIT)) {
            if (level.getBlockState(pos).is(Blocks.LIGHT)) level.removeBlock(pos, false);
            data.remove(LIT);
        }
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent e) {
        models.values().forEach(Model::remove);
        models.clear();
        jobs.values().forEach(ScanJob::save);
        jobs.clear();
        frames.clear();
    }
}
