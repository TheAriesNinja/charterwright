package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.CityPlannerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.DeadBushBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.PinkPetalsBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.TallFlowerBlock;
import net.minecraft.world.level.block.TallGrassBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Strictly read-only preflight site validator for {@link BlueprintDefinition} placement,
 * plus targeted execution of pre-approved surface clutter clearing.
 */
public final class StructuralSanitizer {

    public static final int MAX_FOUNDATION_DEPTH = 3;
    public static final int MAX_CLEARABLE_SNOW_LAYERS = 2;

    private static final Set<Block> PROTECTED_BLOCKS = Set.of(
            Blocks.BEDROCK,
            Blocks.NETHER_PORTAL,
            Blocks.END_PORTAL,
            Blocks.END_PORTAL_FRAME,
            Blocks.END_GATEWAY,
            Blocks.BARRIER,
            Blocks.COMMAND_BLOCK,
            Blocks.CHAIN_COMMAND_BLOCK,
            Blocks.REPEATING_COMMAND_BLOCK,
            Blocks.STRUCTURE_BLOCK,
            Blocks.JIGSAW
    );

    private static final Set<Block> VANILLA_LOG_BLOCKS = Set.of(
            Blocks.OAK_LOG, Blocks.SPRUCE_LOG, Blocks.BIRCH_LOG, Blocks.JUNGLE_LOG,
            Blocks.ACACIA_LOG, Blocks.DARK_OAK_LOG, Blocks.MANGROVE_LOG, Blocks.CHERRY_LOG,
            Blocks.CRIMSON_STEM, Blocks.WARPED_STEM, Blocks.BAMBOO_BLOCK,
            Blocks.STRIPPED_OAK_LOG, Blocks.STRIPPED_SPRUCE_LOG, Blocks.STRIPPED_BIRCH_LOG,
            Blocks.STRIPPED_JUNGLE_LOG, Blocks.STRIPPED_ACACIA_LOG, Blocks.STRIPPED_DARK_OAK_LOG,
            Blocks.STRIPPED_MANGROVE_LOG, Blocks.STRIPPED_CHERRY_LOG,
            Blocks.STRIPPED_CRIMSON_STEM, Blocks.STRIPPED_WARPED_STEM, Blocks.STRIPPED_BAMBOO_BLOCK,
            Blocks.OAK_WOOD, Blocks.SPRUCE_WOOD, Blocks.BIRCH_WOOD, Blocks.JUNGLE_WOOD,
            Blocks.ACACIA_WOOD, Blocks.DARK_OAK_WOOD, Blocks.MANGROVE_WOOD, Blocks.CHERRY_WOOD,
            Blocks.CRIMSON_HYPHAE, Blocks.WARPED_HYPHAE,
            Blocks.STRIPPED_OAK_WOOD, Blocks.STRIPPED_SPRUCE_WOOD, Blocks.STRIPPED_BIRCH_WOOD,
            Blocks.STRIPPED_JUNGLE_WOOD, Blocks.STRIPPED_ACACIA_WOOD, Blocks.STRIPPED_DARK_OAK_WOOD,
            Blocks.STRIPPED_MANGROVE_WOOD, Blocks.STRIPPED_CHERRY_WOOD,
            Blocks.STRIPPED_CRIMSON_HYPHAE, Blocks.STRIPPED_WARPED_HYPHAE
    );

    private static final Set<Block> VANILLA_NATURAL_TERRAIN_BLOCKS = Set.of(
            Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.COARSE_DIRT, Blocks.PODZOL,
            Blocks.MYCELIUM, Blocks.ROOTED_DIRT, Blocks.DIRT_PATH, Blocks.FARMLAND,
            Blocks.MUD, Blocks.MOSS_BLOCK, Blocks.CLAY,
            Blocks.STONE, Blocks.DEEPSLATE, Blocks.GRANITE, Blocks.DIORITE,
            Blocks.ANDESITE, Blocks.TUFF, Blocks.CALCITE, Blocks.DRIPSTONE_BLOCK,
            Blocks.BASALT, Blocks.BLACKSTONE, Blocks.NETHERRACK, Blocks.END_STONE,
            Blocks.SAND, Blocks.RED_SAND, Blocks.GRAVEL, Blocks.SOUL_SAND, Blocks.SOUL_SOIL,
            Blocks.SANDSTONE, Blocks.RED_SANDSTONE,
            Blocks.SNOW_BLOCK, Blocks.POWDER_SNOW, Blocks.ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE,
            Blocks.TERRACOTTA
    );

    /**
     * Read-only view of world state used during {@link #sanitize} to guarantee zero world mutation.
     */
    public interface WorldView {
        ResourceKey<Level> dimension();

        int getMinBuildHeight();

        int getMaxBuildHeight();

        boolean isInWorldBounds(BlockPos pos);

        boolean isWithinWorldBorder(BoundingBox box);

        boolean hasChunksAt(BoundingBox box);

        BlockState getBlockState(BlockPos pos);

        boolean hasBlockEntity(BlockPos pos);

        static WorldView fromServerLevel(ServerLevel level) {
            return new WorldView() {
                @Override
                public ResourceKey<Level> dimension() {
                    return level.dimension();
                }

                @Override
                public int getMinBuildHeight() {
                    return level.getMinBuildHeight();
                }

                @Override
                public int getMaxBuildHeight() {
                    return level.getMaxBuildHeight();
                }

                @Override
                public boolean isInWorldBounds(BlockPos pos) {
                    return level.isInWorldBounds(pos);
                }

                @Override
                public boolean isWithinWorldBorder(BoundingBox box) {
                    WorldBorder border = level.getWorldBorder();
                    return border.isWithinBounds(new BlockPos(box.minX(), box.minY(), box.minZ()))
                            && border.isWithinBounds(new BlockPos(box.maxX(), box.maxY(), box.maxZ()));
                }

                @Override
                public boolean hasChunksAt(BoundingBox box) {
                    return level.hasChunksAt(
                            new BlockPos(box.minX(), box.minY(), box.minZ()),
                            new BlockPos(box.maxX(), box.maxY(), box.maxZ())
                    );
                }

                @Override
                public BlockState getBlockState(BlockPos pos) {
                    return level.getBlockState(pos);
                }

                @Override
                public boolean hasBlockEntity(BlockPos pos) {
                    return level.getBlockEntity(pos) != null;
                }
            };
        }
    }

    /**
     * Minimal world write abstraction for clearing pre-approved clutter positions.
     */
    interface ClearingTarget {
        boolean isLoaded(BlockPos pos);

        BlockState getBlockState(BlockPos pos);

        boolean hasBlockEntity(BlockPos pos);

        void setAir(BlockPos pos);

        static ClearingTarget fromServerLevel(ServerLevel level) {
            return new ClearingTarget() {
                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
                }

                @Override
                public BlockState getBlockState(BlockPos pos) {
                    return level.getBlockState(pos);
                }

                @Override
                public boolean hasBlockEntity(BlockPos pos) {
                    return level.getBlockEntity(pos) != null;
                }

                @Override
                public void setAir(BlockPos pos) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            };
        }
    }

    public record SanitizationResult(
            boolean valid,
            String reason,
            List<PlacedBlock> safeBlocks,
            List<BlockPos> clearablePositions,
            @Nullable BoundingBox boundingBox,
            Optional<UUID> settlementId
    ) {
        public SanitizationResult {
            safeBlocks = List.copyOf(safeBlocks);
            clearablePositions = clearablePositions.stream().map(BlockPos::immutable).toList();
            boundingBox = boundingBox == null ? null : copyBox(boundingBox);
            settlementId = settlementId == null ? Optional.empty() : settlementId;
        }

        public SanitizationResult(
                boolean valid,
                String reason,
                List<PlacedBlock> safeBlocks,
                List<BlockPos> clearablePositions,
                @Nullable BoundingBox boundingBox
        ) {
            this(valid, reason, safeBlocks, clearablePositions, boundingBox, Optional.empty());
        }

        public static SanitizationResult reject(String reason) {
            return new SanitizationResult(false, reason, List.of(), List.of(), null, Optional.empty());
        }

        public static SanitizationResult accept(List<PlacedBlock> safeBlocks) {
            return new SanitizationResult(true, "OK", safeBlocks, List.of(), null, Optional.empty());
        }

        public static SanitizationResult accept(
                List<PlacedBlock> safeBlocks,
                List<BlockPos> clearablePositions,
                BoundingBox boundingBox
        ) {
            return new SanitizationResult(true, "OK", safeBlocks, clearablePositions, boundingBox, Optional.empty());
        }

        public static SanitizationResult accept(
                List<PlacedBlock> safeBlocks,
                List<BlockPos> clearablePositions,
                BoundingBox boundingBox,
                Optional<UUID> settlementId
        ) {
            return new SanitizationResult(true, "OK", safeBlocks, clearablePositions, boundingBox, settlementId);
        }
    }

    private StructuralSanitizer() {}

    /**
     * Preflight validation using the blueprint's configured default {@link TerrainPolicy}.
     */
    public static SanitizationResult sanitize(ServerLevel level, BlockPos origin, BlueprintDefinition blueprint) {
        if (blueprint == null) {
            return SanitizationResult.reject("Missing level, origin, or template.");
        }
        return sanitize(level, origin, blueprint, blueprint.defaultTerrainPolicy());
    }

    /**
     * Strictly read-only preflight validation of world bounds, chunks, active reservations,
     * target cell protections, terrain policy, and foundation support (admin/system territory bypass).
     */
    public static SanitizationResult sanitize(
            ServerLevel level,
            BlockPos worldOrigin,
            BlueprintDefinition blueprint,
            TerrainPolicy policy
    ) {
        if (level == null || worldOrigin == null || blueprint == null) {
            return SanitizationResult.reject("Missing level, origin, or template.");
        }
        TerrainPolicy effectivePolicy = policy != null ? policy : TerrainPolicy.SURFACE_CLEARING;
        return sanitize(WorldView.fromServerLevel(level), worldOrigin, blueprint, effectivePolicy, null, null);
    }

    /**
     * Preflight validation enforcing settlement territory protection via the server's {@link CharterSavedData}.
     */
    public static SanitizationResult sanitize(
            ServerLevel level,
            BlockPos worldOrigin,
            BlueprintDefinition blueprint,
            TerrainPolicy policy,
            @Nullable UUID requesterId
    ) {
        if (level == null || worldOrigin == null || blueprint == null) {
            return SanitizationResult.reject("Missing level, origin, or template.");
        }
        TerrainPolicy effectivePolicy = policy != null ? policy : TerrainPolicy.SURFACE_CLEARING;
        CharterSavedData settlementData = level.getServer() != null ? CharterSavedData.get(level.getServer()) : null;
        return sanitize(WorldView.fromServerLevel(level), worldOrigin, blueprint, effectivePolicy, requesterId, settlementData);
    }

    /**
     * Preflight validation enforcing settlement territory protection against an explicit {@link CharterSavedData} instance.
     */
    public static SanitizationResult sanitize(
            ServerLevel level,
            BlockPos worldOrigin,
            BlueprintDefinition blueprint,
            TerrainPolicy policy,
            @Nullable UUID requesterId,
            @Nullable CharterSavedData settlementData
    ) {
        if (level == null || worldOrigin == null || blueprint == null) {
            return SanitizationResult.reject("Missing level, origin, or template.");
        }
        TerrainPolicy effectivePolicy = policy != null ? policy : TerrainPolicy.SURFACE_CLEARING;
        return sanitize(WorldView.fromServerLevel(level), worldOrigin, blueprint, effectivePolicy, requesterId, settlementData);
    }

    public static SanitizationResult sanitize(
            WorldView world,
            BlockPos worldOrigin,
            BlueprintDefinition blueprint,
            TerrainPolicy policy
    ) {
        return sanitize(world, worldOrigin, blueprint, policy, null, null);
    }

    public static SanitizationResult sanitize(
            WorldView world,
            BlockPos worldOrigin,
            BlueprintDefinition blueprint,
            TerrainPolicy policy,
            @Nullable UUID requesterId,
            @Nullable CharterSavedData settlementData
    ) {
        return sanitize(world, worldOrigin, blueprint, policy, requesterId, settlementData, false);
    }

    public static SanitizationResult sanitize(
            WorldView world,
            BlockPos worldOrigin,
            BlueprintDefinition blueprint,
            TerrainPolicy policy,
            @Nullable UUID requesterId,
            @Nullable CharterSavedData settlementData,
            boolean autoClearTerrain
    ) {
        if (world == null || worldOrigin == null || blueprint == null) {
            return SanitizationResult.reject("Missing level, origin, or template.");
        }
        if (blueprint.blocks().isEmpty()) {
            return SanitizationResult.reject("Template defines no blocks.");
        }

        TerrainPolicy effectivePolicy = policy != null ? policy : TerrainPolicy.SURFACE_CLEARING;
        BoundingBox box = computeBoundingBox(worldOrigin, blueprint);

        // 1. Build height, world border, and loaded chunk checks
        if (box.minY() < world.getMinBuildHeight()) {
            return SanitizationResult.reject(
                    "Template extends below dimension minimum build height ("
                            + box.minY() + " < " + world.getMinBuildHeight() + ").");
        }
        if (box.maxY() >= world.getMaxBuildHeight()) {
            return SanitizationResult.reject(
                    "Template extends above dimension maximum build height ("
                            + box.maxY() + " >= " + world.getMaxBuildHeight() + ").");
        }
        if (!world.isWithinWorldBorder(box)) {
            return SanitizationResult.reject("Template extends outside the world border.");
        }
        if (!world.hasChunksAt(box)) {
            return SanitizationResult.reject("Target area contains unloaded chunks.");
        }

        // 2. Active spatial reservation overlap check
        if (ActiveReservationTracker.isOverlapping(world.dimension(), box)) {
            return SanitizationResult.reject("Target area overlaps an active build reservation.");
        }

        // 2b. Settlement territory protection check
        Optional<UUID> resolvedSettlementId = Optional.empty();
        if (settlementData != null) {
            List<SettlementRecord> intersecting = SettlementManager.findAllOverlappingBox(
                    settlementData, world.dimension(), box);
            if (intersecting.size() > 1) {
                String names = intersecting.stream()
                        .map(record -> "'" + record.name() + "'")
                        .collect(Collectors.joining(", "));
                return SanitizationResult.reject(
                        "Blueprint footprint straddles multiple settlements: " + names + ".");
            }
            if (intersecting.size() == 1) {
                SettlementRecord settlement = intersecting.getFirst();
                if (requesterId == null || !settlement.isAuthorized(requesterId)) {
                    return SanitizationResult.reject(
                            "Territory protected by settlement '" + settlement.name()
                                    + "': you are not authorized to build here.");
                }
                if (Config.isTierBlueprintScaleEnforced()) {
                    int spanX = box.getXSpan();
                    int spanZ = box.getZSpan();
                    int maxAllowed = settlement.tier().configuredMaxBlueprintFootprint();
                    if (spanX > maxAllowed || spanZ > maxAllowed) {
                        return SanitizationResult.reject(
                                "Blueprint footprint (" + spanX + "x" + spanZ + ") exceeds "
                                        + settlement.tier().displayName() + " tier limit ("
                                        + maxAllowed + "x" + maxAllowed + ") in settlement '" + settlement.name()
                                        + "'. Upgrade the Charter Stone to unlock larger structures.");
                    }
                }
                resolvedSettlementId = Optional.of(settlement.settlementId());
            }
        }

        // 3. Target cell inspection (protected blocks, BlockEntities, TerrainPolicy)
        List<PlacedBlock> safeBlocks = new ArrayList<>(blueprint.blocks().size());
        List<BlockPos> clearablePositions = new ArrayList<>();

        for (Map.Entry<BlockPos, BlockState> entry : blueprint.blocks().entrySet()) {
            BlockPos relativePos = entry.getKey();
            BlockState plannedState = entry.getValue();

            if (plannedState.is(Blocks.BEDROCK)
                    || plannedState.is(Blocks.BARRIER)
                    || plannedState.is(Blocks.STRUCTURE_VOID)) {
                continue;
            }

            BlockPos targetPos = worldOrigin.offset(relativePos);
            if (!world.isInWorldBounds(targetPos)) {
                return SanitizationResult.reject("Target position out of world bounds at " + targetPos.toShortString());
            }

            BlockState existing = world.getBlockState(targetPos);
            boolean hasBlockEntity = existing.hasBlockEntity() || world.hasBlockEntity(targetPos);

            if (plannedState.isAir()) {
                if (effectivePolicy != TerrainPolicy.STRICT_AIR_ONLY
                        && isProtectedFromSitePrep(existing, hasBlockEntity)) {
                    return SanitizationResult.reject(
                            "Protected block or block entity at " + targetPos.toShortString() + ": " + existing.getBlock().getName().getString());
                }
                continue;
            }

            if (isProtectedFromSitePrep(existing, hasBlockEntity)) {
                return SanitizationResult.reject(
                        "Cannot overwrite protected block or block entity at " + targetPos.toShortString()
                                + " (" + existing.getBlock().getName().getString() + ")");
            }

            if (!autoClearTerrain) {
                String policyRejection = evaluateCellForPolicy(targetPos, existing, effectivePolicy, clearablePositions);
                if (policyRejection != null) {
                    return SanitizationResult.reject(policyRejection);
                }
            }

            safeBlocks.add(new PlacedBlock(relativePos, plannedState));
        }

        if (safeBlocks.isEmpty()) {
            return SanitizationResult.reject("Template contains no placeable blocks after sanitization.");
        }

        // 4. Foundation support validation (skipped when staged SITE_PREP auto-fills foundations)
        if (!autoClearTerrain) {
            String foundationRejection = validateFoundation(world, worldOrigin, blueprint, box);
            if (foundationRejection != null) {
                return SanitizationResult.reject(foundationRejection);
            }
        }

        return SanitizationResult.accept(safeBlocks, clearablePositions, box, resolvedSettlementId);
    }

    /**
     * Clears only pre-approved clutter positions when an accepted build job starts.
     * Re-checks loaded state and protected/BlockEntity guards before mutating.
     */
    public static void applyApprovedClearing(ServerLevel level, List<BlockPos> clearablePositions) {
        if (level == null || clearablePositions == null || clearablePositions.isEmpty()) {
            return;
        }
        applyApprovedClearing(ClearingTarget.fromServerLevel(level), clearablePositions);
    }

    static void applyApprovedClearing(ClearingTarget target, List<BlockPos> clearablePositions) {
        if (target == null || clearablePositions == null || clearablePositions.isEmpty()) {
            return;
        }
        for (BlockPos pos : clearablePositions) {
            if (pos == null || !target.isLoaded(pos)) {
                continue;
            }
            BlockState existing = target.getBlockState(pos);
            if (existing.isAir()
                    || existing.hasBlockEntity()
                    || target.hasBlockEntity(pos)
                    || isProtectedBlock(existing)) {
                continue;
            }
            target.setAir(pos);
        }
    }

    @Nullable
    private static String evaluateCellForPolicy(
            BlockPos targetPos,
            BlockState existing,
            TerrainPolicy policy,
            List<BlockPos> clearablePositions
    ) {
        if (existing.isAir()) {
            return null;
        }

        if (isFluid(existing)) {
            return "Fluid obstruction at " + targetPos.toShortString() + " (" + existing.getBlock().getName().getString() + ")";
        }

        return switch (policy) {
            case STRICT_AIR_ONLY -> {
                if (existing.getBlock() instanceof SnowLayerBlock && existing.getValue(SnowLayerBlock.LAYERS) > 1) {
                    yield "STRICT_AIR_ONLY rejects snow layer > 1 at " + targetPos.toShortString();
                }
                if (isNonFluidReplaceable(existing)) {
                    yield null;
                }
                yield "STRICT_AIR_ONLY requires air or replaceable block at " + targetPos.toShortString()
                        + " (found " + existing.getBlock().getName().getString() + ")";
            }
            case SURFACE_CLEARING -> {
                if (isTreeOrLog(existing)) {
                    yield "SURFACE_CLEARING rejects tree/log block at " + targetPos.toShortString()
                            + " (" + existing.getBlock().getName().getString() + ")";
                }
                if (existing.getBlock() instanceof SnowLayerBlock) {
                    int layers = existing.getValue(SnowLayerBlock.LAYERS);
                    if (layers <= MAX_CLEARABLE_SNOW_LAYERS) {
                        clearablePositions.add(targetPos.immutable());
                        yield null;
                    }
                    yield "SURFACE_CLEARING rejects snow deeper than " + MAX_CLEARABLE_SNOW_LAYERS
                            + " layers at " + targetPos.toShortString();
                }
                if (isClearableSurfaceClutter(existing)) {
                    clearablePositions.add(targetPos.immutable());
                    yield null;
                }
                yield "SURFACE_CLEARING rejects non-clearable block at " + targetPos.toShortString()
                        + " (" + existing.getBlock().getName().getString() + ")";
            }
            case TERRAIN_REPLACEMENT -> {
                if (existing.getBlock() instanceof SnowLayerBlock || isClearableSurfaceClutter(existing)) {
                    clearablePositions.add(targetPos.immutable());
                    yield null;
                }
                if (isNaturalTerrain(existing)) {
                    yield null;
                }
                yield "TERRAIN_REPLACEMENT rejects non-terrain block at " + targetPos.toShortString()
                        + " (" + existing.getBlock().getName().getString() + ")";
            }
        };
    }

    @Nullable
    private static String validateFoundation(
            WorldView world,
            BlockPos worldOrigin,
            BlueprintDefinition blueprint,
            BoundingBox box
    ) {
        FoundationMode mode = blueprint.foundationMode();
        return switch (mode) {
            case NONE -> null;
            case FULL_FOOTPRINT -> {
                for (int x = box.minX(); x <= box.maxX(); x++) {
                    for (int z = box.minZ(); z <= box.maxZ(); z++) {
                        if (!hasSolidSupportBelow(world, x, box.minY(), z)) {
                            yield "FULL_FOOTPRINT lacks solid ground within " + MAX_FOUNDATION_DEPTH
                                    + " blocks below (" + x + ", " + box.minY() + ", " + z + ")";
                        }
                    }
                }
                yield null;
            }
            case PERIMETER_ONLY -> {
                for (int x = box.minX(); x <= box.maxX(); x++) {
                    for (int z = box.minZ(); z <= box.maxZ(); z++) {
                        boolean onPerimeter = x == box.minX() || x == box.maxX() || z == box.minZ() || z == box.maxZ();
                        if (onPerimeter && !hasSolidSupportBelow(world, x, box.minY(), z)) {
                            yield "PERIMETER_ONLY lacks solid ground within " + MAX_FOUNDATION_DEPTH
                                    + " blocks below (" + x + ", " + box.minY() + ", " + z + ")";
                        }
                    }
                }
                yield null;
            }
            case ANCHOR_POINTS -> {
                List<BlockPos> posts = blueprint.markers().get("foundation_post");
                if (posts == null || posts.isEmpty()) {
                    yield "ANCHOR_POINTS requires at least one 'foundation_post' marker.";
                }
                for (BlockPos relPost : posts) {
                    BlockPos worldPost = worldOrigin.offset(relPost);
                    BoundingBox postBox = new BoundingBox(worldPost);
                    if (!world.isWithinWorldBorder(postBox) || !world.hasChunksAt(postBox)) {
                        yield "ANCHOR_POINTS foundation_post out of bounds/unloaded at " + worldPost.toShortString();
                    }
                    if (!hasSolidSupportBelow(world, worldPost.getX(), worldPost.getY(), worldPost.getZ())) {
                        yield "ANCHOR_POINTS lacks solid ground within " + MAX_FOUNDATION_DEPTH
                                + " blocks below foundation_post at " + worldPost.toShortString();
                    }
                }
                yield null;
            }
        };
    }

    private static boolean hasSolidSupportBelow(WorldView world, int x, int baseY, int z) {
        for (int dy = 1; dy <= MAX_FOUNDATION_DEPTH; dy++) {
            int checkY = baseY - dy;
            if (checkY < world.getMinBuildHeight()) {
                return false;
            }
            BlockPos checkPos = new BlockPos(x, checkY, z);
            if (!world.isInWorldBounds(checkPos)) {
                return false;
            }
            BlockState below = world.getBlockState(checkPos);
            if (isSolidGround(below)) {
                return true;
            }
        }
        return false;
    }

    public static BoundingBox computeBoundingBox(BlockPos worldOrigin, BlueprintDefinition blueprint) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;

        for (BlockPos relPos : blueprint.blocks().keySet()) {
            BlockPos worldPos = worldOrigin.offset(relPos);
            minX = Math.min(minX, worldPos.getX());
            minY = Math.min(minY, worldPos.getY());
            minZ = Math.min(minZ, worldPos.getZ());
            maxX = Math.max(maxX, worldPos.getX());
            maxY = Math.max(maxY, worldPos.getY());
            maxZ = Math.max(maxZ, worldPos.getZ());
        }
        return new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    public static boolean isProtectedBlock(BlockState state) {
        Block block = state.getBlock();
        return PROTECTED_BLOCKS.contains(block)
                || block instanceof GameMasterBlock
                || state.hasBlockEntity();
    }

    /**
     * Returns {@code true} if {@code state} is a core protected/unbreakable block (Bedrock, portals,
     * barriers, command/structure blocks, Charter Stones, or Construction Controllers), excluding
     * ordinary placeable furniture containers (chests, furnaces, barrels, lecterns) removed during
     * deliberate structure deconstruction.
     */
    public static boolean isProtectedCoreBlock(BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        Block block = state.getBlock();
        return block.defaultDestroyTime() < 0.0F
                || PROTECTED_BLOCKS.contains(block)
                || block instanceof GameMasterBlock
                || block instanceof CharterStoneBlock
                || block instanceof ConstructionControllerBlock
                || block instanceof CityPlannerBlock;
    }

    /**
     * Returns {@code true} if {@code state} must never be cleared or replaced by automated
     * {@code SITE_PREP} bulldozing (unbreakable blocks, Charter Stones, Construction Controllers,
     * City Planners, portals, or containers/BlockEntities).
     */
    public static boolean isProtectedFromSitePrep(BlockState state, boolean hasBlockEntity) {
        if (state == null || state.isAir()) {
            return false;
        }
        Block block = state.getBlock();
        return block.defaultDestroyTime() < 0.0F
                || block instanceof CharterStoneBlock
                || block instanceof ConstructionControllerBlock
                || block instanceof CityPlannerBlock
                || hasBlockEntity
                || isProtectedBlock(state);
    }

    public static boolean isFluid(BlockState state) {
        return !state.getFluidState().isEmpty()
                || state.liquid()
                || state.is(Blocks.BUBBLE_COLUMN);
    }

    public static boolean isTreeOrLog(BlockState state) {
        Block block = state.getBlock();
        return state.is(BlockTags.LOGS)
                || state.is(BlockTags.LEAVES)
                || block instanceof LeavesBlock
                || VANILLA_LOG_BLOCKS.contains(block);
    }

    static boolean isNonFluidReplaceable(BlockState state) {
        return !isFluid(state) && (state.is(BlockTags.REPLACEABLE) || state.canBeReplaced());
    }

    public static boolean isClearableSurfaceClutter(BlockState state) {
        Block block = state.getBlock();
        return isNonFluidReplaceable(state)
                || state.is(BlockTags.SMALL_FLOWERS)
                || state.is(BlockTags.TALL_FLOWERS)
                || block instanceof FlowerBlock
                || block instanceof TallFlowerBlock
                || block instanceof PinkPetalsBlock
                || block instanceof TallGrassBlock
                || block instanceof DeadBushBlock
                || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.LARGE_FERN);
    }

    public static boolean isInteriorClearableFoliageOrClutter(BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        if (isFluid(state) || isTreeOrLog(state) || isClearableSurfaceClutter(state)) {
            return true;
        }
        Block block = state.getBlock();
        return state.is(BlockTags.SAPLINGS)
                || state.is(BlockTags.FLOWERS)
                || state.is(BlockTags.CROPS)
                || block instanceof BushBlock
                || block instanceof VineBlock
                || block instanceof BambooStalkBlock
                || block instanceof SugarCaneBlock
                || block instanceof CactusBlock
                || block instanceof SnowLayerBlock
                || state.is(Blocks.MOSS_CARPET)
                || state.is(Blocks.GLOW_LICHEN)
                || state.is(Blocks.LILY_PAD)
                || state.is(Blocks.VINE)
                || state.is(Blocks.BAMBOO)
                || state.is(Blocks.BAMBOO_SAPLING)
                || state.is(Blocks.SUGAR_CANE)
                || state.is(Blocks.FERN)
                || state.is(Blocks.SHORT_GRASS)
                || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.LARGE_FERN);
    }

    public static boolean isVoidOrFluidSupportTarget(@Nullable BlockState state) {
        if (state == null || state.isAir() || isFluid(state)) {
            return true;
        }
        return state.canBeReplaced() || !isSolidGround(state);
    }

    public static boolean isNaturalTerrain(BlockState state) {
        return state.is(BlockTags.DIRT)
                || state.is(BlockTags.SAND)
                || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.BASE_STONE_NETHER)
                || state.is(BlockTags.TERRACOTTA)
                || state.is(BlockTags.SNOW)
                || VANILLA_NATURAL_TERRAIN_BLOCKS.contains(state.getBlock());
    }

    public static boolean isSolidGround(BlockState state) {
        if (state == null || state.isAir() || isFluid(state) || isTreeOrLog(state)) {
            return false;
        }
        Block block = state.getBlock();
        if (block instanceof SnowLayerBlock || state.canBeReplaced() || state.is(BlockTags.REPLACEABLE)) {
            return false;
        }
        return state.blocksMotion();
    }

    private static BoundingBox copyBox(BoundingBox box) {
        return new BoundingBox(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
    }
}
