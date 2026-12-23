package com.tablemap3d;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

/**
 * Picks the block shown in the model. Display entities draw no fluids or chests, and stretched stairs
 * or fences look wrong, so those are swapped for a full block of the same material.
 */
final class BlockLooks {
    private BlockLooks() {}

    private static final Map<BlockState, BlockState> COLOUR = new HashMap<>();
    private static final String[] SHAPES = {"_stairs", "_slab", "_wall", "_fence_gate", "_fence",
            "_pressure_plate", "_button", "_trapdoor", "_door", "_pane", "_carpet", "_bed", "_wall_banner", "_banner"};

    static BlockState of(BlockState state, boolean hologram) {
        BlockState colour = COLOUR.computeIfAbsent(state, BlockLooks::colour);
        return hologram ? hologram(colour).defaultBlockState() : colour;
    }

    private static Block hologram(BlockState state) {
        int rgb = state.getMapColor(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,
                net.minecraft.core.BlockPos.ZERO).col;
        int brightness = (3 * (rgb >> 16 & 255) + 6 * (rgb >> 8 & 255) + (rgb & 255)) / 10;
        if (brightness > 150) return Blocks.LIGHT_BLUE_STAINED_GLASS;
        return brightness > 80 ? Blocks.CYAN_STAINED_GLASS : Blocks.BLUE_STAINED_GLASS;
    }

    private static BlockState colour(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof LiquidBlock || (!state.getFluidState().isEmpty() && state.getRenderShape() != RenderShape.MODEL)) {
            return (block == Blocks.LAVA ? Blocks.ORANGE_CONCRETE : Blocks.LIGHT_BLUE_STAINED_GLASS).defaultBlockState();
        }
        if (block == Blocks.SNOW) return Blocks.SNOW_BLOCK.defaultBlockState();
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        for (String shape : SHAPES) {
            if (!id.getPath().endsWith(shape)) continue;
            String base = id.getPath().substring(0, id.getPath().length() - shape.length());
            String[] names = shape.equals("_bed") || shape.contains("banner") || shape.equals("_carpet")
                    ? new String[]{base + "_wool"}
                    : new String[]{base, base + "s", base + "_planks", base + "_block"};
            for (String name : names) {
                var full = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation(id.getNamespace(), name));
                if (full.isPresent()) return full.get().defaultBlockState();
            }
        }
        if (state.getRenderShape() != RenderShape.MODEL) return Blocks.OAK_PLANKS.defaultBlockState();
        return block.defaultBlockState();
    }
}
