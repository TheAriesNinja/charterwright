package com.ariesninja.charterwright.api;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class TemplateRegistry {

    public record PlacedBlock(BlockPos relativePos, BlockState state) {}

    public record StructureTemplate(
            ResourceLocation id,
            String displayName,
            int width,
            int height,
            int depth,
            List<PlacedBlock> blocks
    ) {
        public StructureTemplate {
            blocks = List.copyOf(blocks);
        }
    }

    private static final Map<ResourceLocation, StructureTemplate> TEMPLATES = new ConcurrentHashMap<>();

    private TemplateRegistry() {}

    public static void registerDefaults() {
        register(new StructureTemplate(
                ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter"),
                "Starter Watchpost",
                3,
                3,
                3,
                List.of(
                        new PlacedBlock(new BlockPos(0, 0, 0), Blocks.COBBLESTONE.defaultBlockState()),
                        new PlacedBlock(new BlockPos(1, 0, 0), Blocks.COBBLESTONE.defaultBlockState()),
                        new PlacedBlock(new BlockPos(2, 0, 0), Blocks.COBBLESTONE.defaultBlockState()),
                        new PlacedBlock(new BlockPos(0, 1, 0), Blocks.OAK_FENCE.defaultBlockState()),
                        new PlacedBlock(new BlockPos(2, 1, 0), Blocks.OAK_FENCE.defaultBlockState()),
                        new PlacedBlock(new BlockPos(1, 2, 0), Blocks.OAK_PLANKS.defaultBlockState())
                )
        ));
    }

    public static void register(StructureTemplate template) {
        TEMPLATES.put(template.id(), template);
    }

    public static Optional<StructureTemplate> get(ResourceLocation id) {
        return Optional.ofNullable(TEMPLATES.get(id));
    }

    public static Map<ResourceLocation, StructureTemplate> all() {
        return Collections.unmodifiableMap(TEMPLATES);
    }

    public static boolean isKnownBlock(Block block) {
        return block != null && block != Blocks.AIR && block != Blocks.VOID_AIR;
    }
}