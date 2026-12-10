package com.ariesninja.charterwright.api;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe registry of active {@link BlueprintDefinition} templates with built-in fallback preservation.
 */
public final class TemplateRegistry {

    public static final String CITY_EXCLUSIVE_CATEGORY = "city_exclusive";

    public record PlacedBlock(BlockPos relativePos, BlockState state) {
        public PlacedBlock {
            relativePos = Objects.requireNonNull(relativePos, "relativePos").immutable();
            Objects.requireNonNull(state, "state");
        }
    }

    private static final Map<ResourceLocation, BlueprintDefinition> BUILTIN_FALLBACKS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, BlueprintDefinition> RUNTIME_TEMPLATES = new ConcurrentHashMap<>();
    private static final AtomicReference<Map<ResourceLocation, BlueprintDefinition>> LOADED_DATA_TEMPLATES =
            new AtomicReference<>(Map.of());
    private static final AtomicReference<Map<ResourceLocation, BlueprintDefinition>> ACTIVE_TEMPLATES =
            new AtomicReference<>(Map.of());

    private TemplateRegistry() {}

    /**
     * Registers built-in fallback blueprints so core templates remain available even without data packs.
     */
    public static void registerDefaults() {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();

        // Y = 0: 3x3 stone brick base
        for (int x = 0; x <= 2; x++) {
            for (int z = 0; z <= 2; z++) {
                blocks.put(new BlockPos(x, 0, z), Blocks.STONE_BRICKS.defaultBlockState());
            }
        }

        BlockState pillarLog = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
        BlockState stoneBrick = Blocks.STONE_BRICKS.defaultBlockState();
        BlockState ladderNorth = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH);
        BlockState wallTorchSouth = Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH);
        BlockState oakPlank = Blocks.OAK_PLANKS.defaultBlockState();
        BlockState oakFence = Blocks.OAK_FENCE.defaultBlockState();

        // Y = 1: corner oak pillars, back wall support, center ladder
        blocks.put(new BlockPos(0, 1, 0), pillarLog);
        blocks.put(new BlockPos(2, 1, 0), pillarLog);
        blocks.put(new BlockPos(0, 1, 2), pillarLog);
        blocks.put(new BlockPos(1, 1, 2), stoneBrick);
        blocks.put(new BlockPos(2, 1, 2), pillarLog);
        blocks.put(new BlockPos(1, 1, 1), ladderNorth);

        // Y = 2: corner oak pillars, back wall support, ladder, and front-mounted wall torches
        blocks.put(new BlockPos(0, 2, 0), pillarLog);
        blocks.put(new BlockPos(2, 2, 0), pillarLog);
        blocks.put(new BlockPos(0, 2, 2), pillarLog);
        blocks.put(new BlockPos(1, 2, 2), stoneBrick);
        blocks.put(new BlockPos(2, 2, 2), pillarLog);
        blocks.put(new BlockPos(1, 2, 1), ladderNorth);
        blocks.put(new BlockPos(0, 2, 1), wallTorchSouth);
        blocks.put(new BlockPos(2, 2, 1), wallTorchSouth);

        // Y = 3: lookout platform deck with ladder access opening
        for (int x = 0; x <= 2; x++) {
            for (int z = 0; z <= 2; z++) {
                if (x == 1 && z == 1) {
                    blocks.put(new BlockPos(x, 3, z), ladderNorth);
                } else {
                    blocks.put(new BlockPos(x, 3, z), oakPlank);
                }
            }
        }

        // Y = 4: corner stone brick battlements and oak fence railings
        blocks.put(new BlockPos(0, 4, 0), stoneBrick);
        blocks.put(new BlockPos(2, 4, 0), stoneBrick);
        blocks.put(new BlockPos(0, 4, 2), stoneBrick);
        blocks.put(new BlockPos(2, 4, 2), stoneBrick);
        blocks.put(new BlockPos(1, 4, 0), oakFence);
        blocks.put(new BlockPos(0, 4, 1), oakFence);
        blocks.put(new BlockPos(2, 4, 1), oakFence);
        blocks.put(new BlockPos(1, 4, 2), oakFence);

        registerFallback(new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter"),
                "Starter Watchpost",
                "outpost",
                new Vec3i(3, 5, 3),
                new BlockPos(1, 0, 1),
                Direction.NORTH,
                TerrainPolicy.SURFACE_CLEARING,
                FoundationMode.ANCHOR_POINTS,
                blocks,
                Map.of(
                        "entrance", List.of(new BlockPos(1, 1, 0)),
                        "foundation_post", List.of(
                                new BlockPos(0, 0, 0),
                                new BlockPos(2, 0, 0),
                                new BlockPos(0, 0, 2),
                                new BlockPos(2, 0, 2)
                        )
                )
        ));
    }

    /**
     * Registers a built-in fallback blueprint and updates the active view atomically.
     */
    public static void registerFallback(BlueprintDefinition blueprint) {
        Objects.requireNonNull(blueprint, "blueprint");
        BUILTIN_FALLBACKS.put(blueprint.id(), blueprint);
        rebuildActiveTemplates(LOADED_DATA_TEMPLATES.get());
    }

    /**
     * Atomically replaces all data-loaded blueprints while preserving built-in fallbacks
     * (data-loaded blueprints override fallbacks with matching IDs).
     */
    public static void replaceLoadedBlueprints(Map<ResourceLocation, BlueprintDefinition> loaded) {
        Objects.requireNonNull(loaded, "loaded");
        Map<ResourceLocation, BlueprintDefinition> loadedCopy = new LinkedHashMap<>(loaded.size());
        for (Map.Entry<ResourceLocation, BlueprintDefinition> entry : loaded.entrySet()) {
            ResourceLocation id = Objects.requireNonNull(entry.getKey(), "blueprint id");
            BlueprintDefinition def = Objects.requireNonNull(entry.getValue(), "blueprint definition");
            loadedCopy.put(id, def);
        }
        Map<ResourceLocation, BlueprintDefinition> immutableLoaded = Collections.unmodifiableMap(loadedCopy);
        LOADED_DATA_TEMPLATES.set(immutableLoaded);
        rebuildActiveTemplates(immutableLoaded);
    }

    /**
     * Registers or overwrites a runtime-generated blueprint (e.g. AI-generated) so it persists
     * across {@code /reload} unless explicitly cleared via {@link #clearRuntime()}.
     */
    public static void registerRuntime(BlueprintDefinition blueprint) {
        Objects.requireNonNull(blueprint, "blueprint");
        RUNTIME_TEMPLATES.put(blueprint.id(), blueprint);
        rebuildActiveTemplates(LOADED_DATA_TEMPLATES.get());
    }

    /**
     * Removes all runtime-generated blueprints and rebuilds the active registry view.
     */
    public static int clearRuntime() {
        int cleared = RUNTIME_TEMPLATES.size();
        RUNTIME_TEMPLATES.clear();
        rebuildActiveTemplates(LOADED_DATA_TEMPLATES.get());
        return cleared;
    }

    /**
     * Returns an unmodifiable snapshot of runtime-generated blueprints.
     */
    public static Map<ResourceLocation, BlueprintDefinition> runtimeTemplates() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(RUNTIME_TEMPLATES));
    }

    /**
     * Registers or overwrites a single blueprint in the active registry view.
     */
    public static void register(BlueprintDefinition blueprint) {
        Objects.requireNonNull(blueprint, "blueprint");
        ACTIVE_TEMPLATES.updateAndGet(current -> {
            Map<ResourceLocation, BlueprintDefinition> updated = new LinkedHashMap<>(current);
            updated.put(blueprint.id(), blueprint);
            return Collections.unmodifiableMap(updated);
        });
    }

    private static void rebuildActiveTemplates(Map<ResourceLocation, BlueprintDefinition> loadedData) {
        Map<ResourceLocation, BlueprintDefinition> merged = new LinkedHashMap<>(BUILTIN_FALLBACKS);
        merged.putAll(loadedData);
        merged.putAll(RUNTIME_TEMPLATES);
        ACTIVE_TEMPLATES.set(Collections.unmodifiableMap(merged));
    }

    public static Optional<BlueprintDefinition> get(ResourceLocation id) {
        return Optional.ofNullable(ACTIVE_TEMPLATES.get().get(id));
    }

    public static Map<ResourceLocation, BlueprintDefinition> all() {
        return ACTIVE_TEMPLATES.get();
    }

    public static Map<ResourceLocation, BlueprintDefinition> fallbacks() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(BUILTIN_FALLBACKS));
    }

    public static boolean isCityExclusive(@Nullable BlueprintDefinition bp) {
        return bp != null && CITY_EXCLUSIVE_CATEGORY.equalsIgnoreCase(bp.category());
    }

    public static boolean isKnownBlock(Block block) {
        return block != null && block != Blocks.AIR && block != Blocks.VOID_AIR;
    }
}
