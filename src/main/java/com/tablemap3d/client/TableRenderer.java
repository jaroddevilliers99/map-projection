package com.tablemap3d.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import com.tablemap3d.Net;
import com.tablemap3d.TableMap3D;
import com.tablemap3d.core.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.*;
import java.util.concurrent.CompletableFuture;

@Mod.EventBusSubscriber(modid = TableMap3D.ID, value = Dist.CLIENT)
public final class TableRenderer {
    private static final int STALE_TICKS = 100;

    private static final class Tile {
        Net.Tile info;
        TileData data;
        boolean dirty = true;
        CompletableFuture<List<float[]>> building;
        VertexBuffer mesh;
        boolean meshHologram;
        long seen;

        void close() {
            if (mesh != null) mesh.close();
            mesh = null;
        }
    }

    private static final Map<Integer, Tile> TILES = new HashMap<>();
    private static long ticks;

    static void accept(Net.Tile m) {
        Tile t = TILES.computeIfAbsent(m.entity(), k -> new Tile());
        Net.Tile old = t.info;
        t.seen = ticks;
        if (m.data().length > 0) {
            t.data = TileData.decode(m.data());
            t.dirty = true;
        } else if (old != null && (old.baseY() != m.baseY() || old.hologram() != m.hologram() || old.step() != m.step())) {
            t.dirty = true;
        }
        t.info = m;
    }

    private static void reset() {
        TILES.values().forEach(Tile::close);
        TILES.clear();
        BlockColours.clear();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut e) { reset(); }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || Minecraft.getInstance().isPaused()) return;
        ticks++;
        TILES.values().removeIf(t -> {
            if (ticks - t.seen <= STALE_TICKS) return false;
            t.close();
            return true;
        });
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || TILES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;

        Map<BlockPos, ItemFrame> visible = new HashMap<>();
        List<Map.Entry<ItemFrame, Tile>> solid = new ArrayList<>(), holo = new ArrayList<>();
        boolean started = false;
        for (var entry : TILES.entrySet()) {
            Entity entity = level.getEntity(entry.getKey());
            if (!(entity instanceof ItemFrame f) || f.getDirection() != Direction.UP
                    || !(f.getItem().getItem() instanceof MapItem)) continue;
            Tile t = entry.getValue();
            // at most one new mesh job per frame keeps the game smooth
            if (t.dirty && t.building == null && t.data != null && !started) {
                build(level, t);
                started = true;
            }
            if (t.building != null && t.building.isDone()) upload(t);
            visible.put(f.blockPosition(), f);
            if (t.mesh == null || !e.getFrustum().isVisible(new AABB(f.blockPosition()))) continue;
            (t.meshHologram ? holo : solid).add(Map.entry(f, t));
        }

        Vec3 cam = e.getCamera().getPosition();
        PoseStack pose = e.getPoseStack();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        for (var s : solid) {
            float light = brightness(level, s.getKey().blockPosition(), e.getPartialTick());
            RenderSystem.setShaderColor(light, light, light, 1);
            draw(pose, e.getProjectionMatrix(), cam, s.getKey(), s.getValue());
        }

        if (!holo.isEmpty()) {
            double time = level.getGameTime() + e.getPartialTick();
            float flicker = (float) (0.9 + 0.07 * Math.sin(time * 0.9) + 0.03 * Math.sin(time * 7.3));
            RenderSystem.enableBlend();
            // depth first, so only the nearest hologram surface glows
            RenderSystem.colorMask(false, false, false, false);
            for (var s : holo) draw(pose, e.getProjectionMatrix(), cam, s.getKey(), s.getValue());
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            RenderSystem.depthMask(false);
            RenderSystem.setShaderColor(1, 1, 1, flicker);
            for (var s : holo) draw(pose, e.getProjectionMatrix(), cam, s.getKey(), s.getValue());
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.disableCull();
            for (var s : holo) glow(pose, cam, s.getKey(), visible, time);
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    private static float brightness(ClientLevel level, BlockPos pos, float partial) {
        float block = level.getBrightness(LightLayer.BLOCK, pos) / 15f;
        float sky = level.getBrightness(LightLayer.SKY, pos) / 15f * level.getSkyDarken(partial);
        return 0.15f + 0.85f * Math.max(block, sky);
    }

    private static void place(PoseStack pose, Vec3 cam, ItemFrame f) {
        BlockPos p = f.blockPosition();
        pose.translate(p.getX() + 0.5 - cam.x, p.getY() + 1.0 / 16 + 0.001 - cam.y, p.getZ() + 0.5 - cam.z);
    }

    private static void draw(PoseStack pose, Matrix4f projection, Vec3 cam, ItemFrame f, Tile t) {
        pose.pushPose();
        place(pose, cam, f);
        pose.mulPose(Axis.YP.rotationDegrees(-90f * t.info.rotation()));
        pose.scale(1f / Layout.RES, 1f / Layout.RES, 1f / Layout.RES);
        pose.translate(-Layout.RES / 2f, 0, -Layout.RES / 2f);
        t.mesh.bind();
        t.mesh.drawWithShader(pose.last().pose(), projection, GameRenderer.getPositionColorShader());
        VertexBuffer.unbind();
        pose.popPose();
    }

    /** Scan line sweeping up the projection, plus blue light spilling from the table's open edges. */
    private static void glow(PoseStack pose, Vec3 cam, ItemFrame f, Map<BlockPos, ItemFrame> visible, double time) {
        pose.pushPose();
        place(pose, cam, f);
        Matrix4f m = pose.last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder b = tess.getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        float scan = (float) ((time % 60) / 60.0 * Layout.MAX_LAYERS / Layout.RES);
        flat(b, m, -0.5f, -0.5f, 0.5f, 0.5f, scan, 28);
        flat(b, m, -0.5f, -0.5f, 0.5f, 0.5f, 0.002f, 36);

        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (visible.containsKey(f.blockPosition().relative(d))) continue;
            float nx = d.getStepX(), nz = d.getStepZ(), tx = -nz, tz = nx;
            float ix = nx * 0.5f, iz = nz * 0.5f, ox = nx * 0.85f, oz = nz * 0.85f;
            vertex(b, m, ix + tx * 0.5f, 0, iz + tz * 0.5f, 70);
            vertex(b, m, ix - tx * 0.5f, 0, iz - tz * 0.5f, 70);
            vertex(b, m, ox - tx * 0.5f, 0, oz - tz * 0.5f, 0);
            vertex(b, m, ox + tx * 0.5f, 0, oz + tz * 0.5f, 0);
        }
        tess.end();
        pose.popPose();
    }

    private static void flat(BufferBuilder b, Matrix4f m, float x0, float z0, float x1, float z1, float y, int alpha) {
        vertex(b, m, x0, y, z0, alpha);
        vertex(b, m, x0, y, z1, alpha);
        vertex(b, m, x1, y, z1, alpha);
        vertex(b, m, x1, y, z0, alpha);
    }

    private static void vertex(BufferBuilder b, Matrix4f m, float x, float y, float z, int alpha) {
        b.vertex(m, x, y, z).color(50, 140, 255, alpha).endVertex();
    }

    /** Colours are looked up here; the heavy voxel and mesh work runs on a background thread. */
    private static void build(ClientLevel level, Tile t) {
        t.dirty = false;
        TileData data = t.data;
        Net.Tile info = t.info;

        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        Map<Long, Integer> keys = new HashMap<>();
        List<int[]> colours = new ArrayList<>();
        colours.add(new int[]{0, 0});       // key 0 = empty
        for (int c = 0; c < TileData.COLUMNS; c++) {
            TileData.Run[] runs = data.runs[c];
            if (runs == null) continue;
            int biomeId = data.biome[c], col = c;
            for (TileData.Run run : runs) {
                keys.computeIfAbsent((long) run.state() << 16 | biomeId, k -> {
                    Biome biome = biomes.byId(biomeId);
                    colours.add(BlockColours.get(Block.stateById(run.state()), biome, col % Layout.RES, col / Layout.RES));
                    return colours.size() - 1;
                });
            }
        }

        t.building = CompletableFuture.supplyAsync(() -> {
            int[] vox = Voxelizer.voxelize(data, info.baseY(), info.step(),
                    (state, biome) -> keys.get((long) state << 16 | biome));
            int odd = colours.size();
            if (info.hologram()) {
                for (int i = 0; i < vox.length; i++)
                    if (vox[i] != 0 && (i / TileData.COLUMNS & 1) == 1) vox[i] += odd;
            }
            List<float[]> quads = new ArrayList<>();
            Mesher.mesh(vox, (face, key, a, b, c, d) -> {
                boolean dim = key >= odd;
                int rgb = colours.get(dim ? key - odd : key)[face == Mesher.Face.UP ? 0 : 1];
                float shade = switch (face) { case UP -> 1f; case NORTH, SOUTH -> 0.8f; default -> 0.65f; };
                float r = (rgb >> 16 & 255) / 255f, g = (rgb >> 8 & 255) / 255f, bl = (rgb & 255) / 255f, al = 1;
                if (info.hologram()) {
                    float l = (0.3f * r + 0.6f * g + 0.1f * bl) * shade;
                    r = 0.08f + 0.3f * l;
                    g = 0.3f + 0.55f * l;
                    bl = 1f;
                    al = dim ? 0.3f : 0.62f;
                } else {
                    r *= shade; g *= shade; bl *= shade;
                }
                quads.add(new float[]{a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2], d[0], d[1], d[2], r, g, bl, al});
            });
            return quads;
        }, Util.backgroundExecutor());
    }

    private static void upload(Tile t) {
        List<float[]> quads = t.building.isCompletedExceptionally() ? List.of() : t.building.join();
        t.building = null;
        t.close();
        t.meshHologram = t.info.hologram();
        if (quads.isEmpty()) return;
        BufferBuilder b = new BufferBuilder(quads.size() * 4 * 16);
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (float[] q : quads) {
            for (int v = 0; v < 4; v++) {
                b.vertex(q[v * 3], q[v * 3 + 1], q[v * 3 + 2]).color(q[12], q[13], q[14], q[15]).endVertex();
            }
        }
        t.mesh = new VertexBuffer(VertexBuffer.Usage.STATIC);
        t.mesh.bind();
        t.mesh.upload(b.end());
        VertexBuffer.unbind();
    }
}
