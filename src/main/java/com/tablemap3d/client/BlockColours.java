package com.tablemap3d.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Full colour: the average of the block's actual textures (resource packs included) plus biome tint. */
final class BlockColours {
    private record Face(int rgb, boolean tinted) {}

    private static final Map<BlockState, Face[]> CACHE = new HashMap<>();

    static void clear() { CACHE.clear(); }

    /** @return {top, side} as 0xRRGGBB */
    static int[] get(BlockState state, Biome biome, int x, int z) {
        Face[] faces = CACHE.computeIfAbsent(state, s -> new Face[]{face(s, Direction.UP), face(s, Direction.NORTH)});
        return new int[]{tint(state, biome, x, z, faces[0]), tint(state, biome, x, z, faces[1])};
    }

    private static int tint(BlockState state, Biome biome, int x, int z, Face face) {
        Block b = state.getBlock();
        int t;
        if (!state.getFluidState().isEmpty() && b instanceof LiquidBlock) {
            if (b != Blocks.WATER) return face.rgb;
            t = biome == null ? 0x3F76E4 : biome.getWaterColor();
        } else if (!face.tinted) {
            return face.rgb;
        } else if (biome != null && b == Blocks.GRASS_BLOCK) {
            t = biome.getGrassColor(x, z);
        } else if (biome != null && b instanceof LeavesBlock && b != Blocks.SPRUCE_LEAVES && b != Blocks.BIRCH_LEAVES) {
            t = biome.getFoliageColor();
        } else {
            t = Minecraft.getInstance().getBlockColors().getColor(state, null, null, 0);
        }
        if (t == -1) return face.rgb;
        int r = (face.rgb >> 16 & 255) * (t >> 16 & 255) / 255;
        int g = (face.rgb >> 8 & 255) * (t >> 8 & 255) / 255;
        int bl = (face.rgb & 255) * (t & 255) / 255;
        return r << 16 | g << 8 | bl;
    }

    private static Face face(BlockState state, Direction side) {
        BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        List<BakedQuad> quads = model.getQuads(state, side, RandomSource.create(42), ModelData.EMPTY, null);
        TextureAtlasSprite sprite;
        boolean tinted = false;
        if (quads.isEmpty()) {
            sprite = model.getParticleIcon(ModelData.EMPTY);
        } else {
            sprite = quads.get(0).getSprite();
            tinted = quads.get(0).isTinted();
        }
        long r = 0, g = 0, b = 0, n = 0;
        for (int y = 0; y < sprite.contents().height(); y++) {
            for (int x = 0; x < sprite.contents().width(); x++) {
                int p = sprite.getPixelRGBA(0, x, y);     // ABGR
                if ((p >>> 24) < 32) continue;
                r += p & 255; g += p >> 8 & 255; b += p >> 16 & 255; n++;
            }
        }
        if (n == 0) return new Face(0x808080, tinted);
        return new Face((int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n), tinted);
    }
}
