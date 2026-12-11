package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.PaletteRemapper;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.economy.BlueprintMaterialCalculator;
import com.ariesninja.charterwright.economy.ConstructionSavedData;
import com.ariesninja.charterwright.economy.MaterialRequirement;
import com.ariesninja.charterwright.economy.SupplyInventoryService;
import com.ariesninja.charterwright.economy.WorksiteRecord;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.ExteriorPolishPlanner;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.entity.BuilderWorkStage;
import com.ariesninja.charterwright.entity.SettlementPopulationCoordinator;
import com.ariesninja.charterwright.entity.WorksiteBuilderCoordinator;
import com.ariesninja.charterwright.menu.ConstructionControllerMenu;
import com.ariesninja.charterwright.registry.CWBlockEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Ticking BlockEntity driving survival material-gated blueprint construction from adjacent supply chests.
 */
public class ConstructionControllerBlockEntity extends BlockEntity implements MenuProvider {

    public static final int RESOURCE_RETRY_INTERVAL_TICKS = 20;
    public static final ResourceLocation DEFAULT_BLUEPRINT_ID =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "watchpost_starter");

    public record SitePrepOp(BlockPos pos, BlockState targetState) {
        public SitePrepOp {
            pos = Objects.requireNonNull(pos, "pos").immutable();
            Objects.requireNonNull(targetState, "targetState");
        }
    }

    /**
     * World/inventory abstraction for deterministic server ticking and offline unit testing.
     */
    public interface ControllerWorldOps {
        boolean isLoaded(BlockPos pos);

        default BlockState getBlockState(BlockPos pos) {
            return Blocks.AIR.defaultBlockState();
        }

        default boolean hasBlockEntity(BlockPos pos) {
            return false;
        }

        void applyApprovedClearing(List<BlockPos> clearablePositions);

        void setBlock(BlockPos pos, BlockState state);

        List<IItemHandler> getAdjacentInventories();

        static ControllerWorldOps fromServerLevel(
                ServerLevel level,
                BlockPos controllerPos,
                @Nullable ConstructionControllerBlockEntity controller
        ) {
            return new ControllerWorldOps() {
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
                public void applyApprovedClearing(List<BlockPos> clearablePositions) {
                    StructuralSanitizer.applyApprovedClearing(level, clearablePositions);
                }

                @Override
                public void setBlock(BlockPos pos, BlockState state) {
                    level.setBlock(pos, state, Block.UPDATE_ALL);
                }

                @Override
                public List<IItemHandler> getAdjacentInventories() {
                    return controller != null
                            ? controller.querySupplyInventories(level)
                            : queryAdjacentInventories(level, controllerPos);
                }
            };
        }

        static ControllerWorldOps fromServerLevel(ServerLevel level, BlockPos controllerPos) {
            return fromServerLevel(level, controllerPos, null);
        }
    }

    public static final int MAX_SUPPLY_LINK_DISTANCE = 16;

    private ControllerState state = ControllerState.IDLE;
    @Nullable
    private ResourceLocation blueprintId;
    @Nullable
    private UUID ownerUuid;
    @Nullable
    private UUID settlementId;
    @Nullable
    private UUID boundZoneId;
    private Direction facing = Direction.NORTH;
    private MirrorMode mirrorMode = MirrorMode.NONE;
    private TerrainPolicy terrainPolicy = TerrainPolicy.SURFACE_CLEARING;
    private RegionalPalette palette = RegionalPalette.DEFAULT;
    private boolean creativeBypass = false;
    private int maxFoundationDepth = Config.getMaxFoundationFillDepth();
    private int cursorIndex = 0;
    private int primaryPassCount = 0;
    private int sitePrepIndex = 0;
    private List<SitePrepOp> sitePrepOps = List.of();
    private int deconstructIndex = 0;
    private List<BlockPos> deconstructPositions = List.of();
    private List<PlacedBlock> sortedBlocks = List.of();
    private List<BlockPos> clearablePositions = List.of();
    private boolean clearingApplied = false;
    private final ItemStackHandler internalInventory = new ItemStackHandler(9);
    @Nullable
    private BlockPos linkedSupplyPos;
    private final Map<Item, Integer> remainingMaterials = new LinkedHashMap<>();
    private int resourceRetryCooldownTicks = 0;

    private UUID reservationId = UUID.randomUUID();
    @Nullable
    private BlockPos buildOrigin;
    @Nullable
    private ResourceKey<Level> reservationDimension;
    @Nullable
    private BoundingBox activeBounds;
    @Nullable
    private BoundingBox lastKnownBounds;
    @Nullable
    private ConstructionSavedData attachedSavedData;
    @Nullable
    private String lastFailureReason;

    public ConstructionControllerBlockEntity(BlockPos pos, BlockState state) {
        this(CWBlockEntities.CONSTRUCTION_CONTROLLER.get(), pos, state);
    }

    public ConstructionControllerBlockEntity(@Nullable BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public Component getDisplayName() {
        return Component.literal("Construction Controller");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new ConstructionControllerMenu(containerId, playerInventory, this.worldPosition);
    }

    public void setAttachedSavedData(@Nullable ConstructionSavedData savedData) {
        this.attachedSavedData = savedData;
    }

    public BlockPos getBuildOrigin() {
        return this.buildOrigin != null
                ? this.buildOrigin
                : computeBuildAnchor(this.worldPosition, this.facing);
    }

    /**
     * Computes the ground-level anchor position 1 block outward from the controller (opposite {@code facing}),
     * keeping {@code Y = controllerPos.getY()} so built structures never overlap or sit atop the controller.
     */
    public static BlockPos computeBuildAnchor(BlockPos controllerPos, @Nullable Direction facing) {
        Objects.requireNonNull(controllerPos, "controllerPos");
        Direction normalizedFacing = normalizeHorizontalFacing(facing);
        return controllerPos.relative(normalizedFacing.getOpposite(), 1).immutable();
    }

    /**
     * Computes the world minimum (NW-bottom) corner of a horizontal footprint of size {@code spanX x spanZ}
     * positioned outward from {@code controllerPos} relative to {@code facing} and centered perpendicularly.
     */
    public static BlockPos computeFootprintMin(
            BlockPos controllerPos,
            @Nullable Direction facing,
            int spanX,
            int spanZ
    ) {
        Objects.requireNonNull(controllerPos, "controllerPos");
        Direction normalizedFacing = normalizeHorizontalFacing(facing);
        int widthX = Math.max(1, spanX);
        int lengthZ = Math.max(1, spanZ);
        BlockPos anchor = computeBuildAnchor(controllerPos, normalizedFacing);

        return switch (normalizedFacing) {
            case NORTH -> new BlockPos(anchor.getX() - (widthX / 2), anchor.getY(), anchor.getZ());
            case SOUTH -> new BlockPos(anchor.getX() - (widthX / 2), anchor.getY(), anchor.getZ() - lengthZ + 1);
            case EAST -> new BlockPos(anchor.getX() - widthX + 1, anchor.getY(), anchor.getZ() - (lengthZ / 2));
            case WEST -> new BlockPos(anchor.getX(), anchor.getY(), anchor.getZ() - (lengthZ / 2));
            default -> throw new IllegalStateException("Unexpected horizontal facing: " + normalizedFacing);
        };
    }

    /**
     * Computes the world origin passed to {@link StructuralSanitizer} and placed-block offsetting so that
     * all transformed local coordinates map exactly to the outward ground-level footprint starting at
     * {@link #computeFootprintMin(BlockPos, Direction, int, int)}.
     */
    public static BlockPos computeBuildOrigin(
            BlockPos controllerPos,
            @Nullable Direction facing,
            BlueprintDefinition transformed
    ) {
        Objects.requireNonNull(controllerPos, "controllerPos");
        Objects.requireNonNull(transformed, "transformed");

        if (transformed.blocks().isEmpty()) {
            int spanX = Math.max(1, transformed.size().getX());
            int spanZ = Math.max(1, transformed.size().getZ());
            return computeFootprintMin(controllerPos, facing, spanX, spanZ);
        }

        int localMinX = Integer.MAX_VALUE;
        int localMinY = Integer.MAX_VALUE;
        int localMinZ = Integer.MAX_VALUE;
        int localMaxX = Integer.MIN_VALUE;
        int localMaxZ = Integer.MIN_VALUE;

        for (BlockPos pos : transformed.blocks().keySet()) {
            if (pos.getX() < localMinX) localMinX = pos.getX();
            if (pos.getY() < localMinY) localMinY = pos.getY();
            if (pos.getZ() < localMinZ) localMinZ = pos.getZ();
            if (pos.getX() > localMaxX) localMaxX = pos.getX();
            if (pos.getZ() > localMaxZ) localMaxZ = pos.getZ();
        }

        int spanX = Math.max(1, localMaxX - localMinX + 1);
        int spanZ = Math.max(1, localMaxZ - localMinZ + 1);
        BlockPos footprintMin = computeFootprintMin(controllerPos, facing, spanX, spanZ);

        return new BlockPos(
                footprintMin.getX() - localMinX,
                footprintMin.getY() - localMinY,
                footprintMin.getZ() - localMinZ
        );
    }

    private static Direction normalizeHorizontalFacing(@Nullable Direction facing) {
        return (facing == null || facing.getAxis() == Direction.Axis.Y) ? Direction.NORTH : facing;
    }

    /**
     * Assigns a blueprint and begins site validation, spatial reservation, two-pass sorting,
     * and survival material tracking.
     */
    public boolean assignAndStart(
            BlueprintDefinition blueprint,
            Direction facing,
            UUID ownerUuid,
            boolean creativeBypass,
            @Nullable StructuralSanitizer sanitizer,
            @Nullable SettlementManager settlements,
            @Nullable ActiveReservationTracker reservations
    ) {
        if (this.level instanceof ServerLevel serverLevel) {
            return assignAndStart(serverLevel, blueprint, facing, ownerUuid, creativeBypass);
        }
        this.lastFailureReason = "Construction controller has no ServerLevel attached.";
        return false;
    }

    public static Direction computeEffectiveFacing(@Nullable Direction baseFacing, int rotationSteps) {
        Direction effective = (baseFacing == null || baseFacing.getAxis() == Direction.Axis.Y)
                ? Direction.NORTH
                : baseFacing;
        int steps = Math.floorMod(rotationSteps, 4);
        for (int i = 0; i < steps; i++) {
            effective = effective.getClockWise();
        }
        return effective;
    }

    public boolean assignAndStart(
            ServerLevel level,
            BlueprintDefinition blueprint,
            Direction facing,
            UUID ownerUuid,
            boolean creativeBypass
    ) {
        return assignAndStart(
                level,
                blueprint,
                facing,
                MirrorMode.NONE,
                blueprint != null ? blueprint.defaultTerrainPolicy() : TerrainPolicy.SURFACE_CLEARING,
                ownerUuid,
                creativeBypass
        );
    }

    public boolean assignAndStart(
            ServerLevel level,
            BlueprintDefinition blueprint,
            Direction facing,
            MirrorMode mirrorMode,
            TerrainPolicy terrainPolicy,
            UUID ownerUuid,
            boolean creativeBypass
    ) {
        return assignAndStart(
                level,
                blueprint,
                facing,
                mirrorMode,
                terrainPolicy,
                RegionalPalette.DEFAULT,
                ownerUuid,
                creativeBypass
        );
    }

    public boolean assignAndStart(
            ServerLevel level,
            BlueprintDefinition blueprint,
            Direction facing,
            MirrorMode mirrorMode,
            TerrainPolicy terrainPolicy,
            RegionalPalette palette,
            UUID ownerUuid,
            boolean creativeBypass
    ) {
        if (level == null) {
            this.lastFailureReason = "Missing ServerLevel.";
            return false;
        }
        CharterSavedData settlementData = level.getServer() != null ? CharterSavedData.get(level.getServer()) : null;
        return assignAndStart(
                blueprint,
                facing,
                mirrorMode,
                terrainPolicy,
                palette,
                ownerUuid,
                creativeBypass,
                StructuralSanitizer.WorldView.fromServerLevel(level),
                settlementData,
                Config.isAutoClearTerrainEnabled(),
                this.maxFoundationDepth,
                Config.getFoundationFillBlockState()
        );
    }

    public boolean assignAndStart(
            BlueprintDefinition blueprint,
            Direction facing,
            @Nullable UUID ownerUuid,
            boolean creativeBypass,
            StructuralSanitizer.WorldView worldView,
            @Nullable CharterSavedData settlementData
    ) {
        return assignAndStart(
                blueprint,
                facing,
                MirrorMode.NONE,
                blueprint != null ? blueprint.defaultTerrainPolicy() : TerrainPolicy.SURFACE_CLEARING,
                ownerUuid,
                creativeBypass,
                worldView,
                settlementData
        );
    }

    public boolean assignAndStart(
            BlueprintDefinition blueprint,
            Direction facing,
            MirrorMode mirrorMode,
            TerrainPolicy terrainPolicy,
            @Nullable UUID ownerUuid,
            boolean creativeBypass,
            StructuralSanitizer.WorldView worldView,
            @Nullable CharterSavedData settlementData
    ) {
        return assignAndStart(
                blueprint,
                facing,
                mirrorMode,
                terrainPolicy,
                ownerUuid,
                creativeBypass,
                worldView,
                settlementData,
                false,
                this.maxFoundationDepth,
                Config.getFoundationFillBlockState()
        );
    }

    public boolean assignAndStart(
            BlueprintDefinition blueprint,
            Direction facing,
            MirrorMode mirrorMode,
            TerrainPolicy terrainPolicy,
            @Nullable UUID ownerUuid,
            boolean creativeBypass,
            StructuralSanitizer.WorldView worldView,
            @Nullable CharterSavedData settlementData,
            boolean autoClearTerrain,
            int maxFoundationFillDepth,
            BlockState foundationFillBlock
    ) {
        return assignAndStart(
                blueprint,
                facing,
                mirrorMode,
                terrainPolicy,
                RegionalPalette.DEFAULT,
                ownerUuid,
                creativeBypass,
                worldView,
                settlementData,
                autoClearTerrain,
                maxFoundationFillDepth,
                foundationFillBlock
        );
    }

    public boolean assignAndStart(
            BlueprintDefinition blueprint,
            Direction facing,
            MirrorMode mirrorMode,
            TerrainPolicy terrainPolicy,
            @Nullable RegionalPalette palette,
            @Nullable UUID ownerUuid,
            boolean creativeBypass,
            StructuralSanitizer.WorldView worldView,
            @Nullable CharterSavedData settlementData,
            boolean autoClearTerrain,
            int maxFoundationFillDepth,
            BlockState foundationFillBlock
    ) {
        Objects.requireNonNull(blueprint, "blueprint");
        Objects.requireNonNull(worldView, "worldView");

        if (this.state == ControllerState.SITE_PREP
                || this.state == ControllerState.BUILDING
                || this.state == ControllerState.WAITING_FOR_RESOURCES
                || this.state == ControllerState.DECONSTRUCTING) {
            this.lastFailureReason = "Controller already has an active job (" + this.state.displayName() + ").";
            return false;
        }

        Direction normalizedFacing = normalizeHorizontalFacing(facing);
        MirrorMode effectiveMirror = mirrorMode != null ? mirrorMode : MirrorMode.NONE;
        TerrainPolicy effectivePolicy = terrainPolicy != null ? terrainPolicy : blueprint.defaultTerrainPolicy();
        RegionalPalette effectivePalette = palette != null ? palette : RegionalPalette.DEFAULT;

        BlueprintDefinition themed = PaletteRemapper.apply(blueprint, effectivePalette);
        Rotation rotation = BlueprintTransformer.rotationForFacing(themed.defaultFacing(), normalizedFacing);
        BlueprintDefinition transformed = BlueprintTransformer.transform(
                themed, rotation, effectiveMirror.toVanillaMirror());
        BlockPos targetBuildOrigin = computeBuildOrigin(this.worldPosition, normalizedFacing, transformed);

        StructuralSanitizer.SanitizationResult result = StructuralSanitizer.sanitize(
                worldView,
                targetBuildOrigin,
                transformed,
                effectivePolicy,
                ownerUuid,
                settlementData,
                autoClearTerrain
        );
        if (!result.valid() || result.boundingBox() == null) {
            this.lastFailureReason = result.reason();
            return false;
        }

        BoundingBox bounds = result.boundingBox();
        if (bounds.isInside(this.worldPosition)) {
            this.lastFailureReason = "Resolved build footprint overlaps Construction Controller position.";
            return false;
        }
        UUID newReservationId = UUID.randomUUID();
        if (!ActiveReservationTracker.reserve(worldView.dimension(), newReservationId, bounds)) {
            this.lastFailureReason = "Failed to reserve build footprint in ActiveReservationTracker.";
            return false;
        }

        List<SitePrepOp> plannedSitePrep = autoClearTerrain
                ? planSitePrep(worldView, bounds, transformed.size().getY(), this.worldPosition,
                        maxFoundationFillDepth, foundationFillBlock)
                : List.of();

        PlacementSorter.SortedPasses passes = PlacementSorter.partition(result.safeBlocks());
        List<PlacedBlock> combined = new ArrayList<>(passes.primaryPass().size() + passes.secondaryPass().size());
        combined.addAll(passes.primaryPass());
        combined.addAll(passes.secondaryPass());

        this.blueprintId = blueprint.id();
        this.ownerUuid = ownerUuid;
        this.settlementId = result.settlementId().orElse(null);
        this.facing = normalizedFacing;
        this.mirrorMode = effectiveMirror;
        this.terrainPolicy = effectivePolicy;
        this.palette = effectivePalette;
        this.creativeBypass = creativeBypass;
        this.cursorIndex = 0;
        this.primaryPassCount = passes.primaryPass().size();
        this.sitePrepIndex = 0;
        this.sitePrepOps = List.copyOf(plannedSitePrep);
        this.deconstructIndex = 0;
        this.deconstructPositions = List.of();
        this.sortedBlocks = List.copyOf(combined);
        this.clearablePositions = autoClearTerrain
                ? List.of()
                : result.clearablePositions().stream().filter(pos -> !pos.equals(this.worldPosition)).toList();
        this.clearingApplied = false;
        this.remainingMaterials.clear();
        this.remainingMaterials.putAll(BlueprintMaterialCalculator.calculateRequirementsFromPlacedBlocks(this.sortedBlocks));
        this.resourceRetryCooldownTicks = 0;
        this.reservationId = newReservationId;
        this.buildOrigin = targetBuildOrigin;
        this.reservationDimension = worldView.dimension();
        this.activeBounds = bounds;
        this.lastKnownBounds = bounds;
        this.state = this.sitePrepOps.isEmpty() ? ControllerState.BUILDING : ControllerState.SITE_PREP;
        this.lastFailureReason = null;

        syncWorksiteToSavedData();
        ensureBuilderAssignedIfServer();
        markDirtySafe();
        return true;
    }

    /**
     * Plans the deterministic staged {@code SITE_PREP} operations across {@code bounds}:
     * top-down above-grade clearing ({@code anchorY .. anchorY + blueprintHeight}) and
     * bottom-up below-grade foundation fill ({@code anchorY - maxFoundationFillDepth .. anchorY - 1}).
     */
    public static List<SitePrepOp> planSitePrep(
            StructuralSanitizer.WorldView world,
            BoundingBox bounds,
            int blueprintHeight,
            BlockPos controllerPos,
            int maxFoundationFillDepth,
            @Nullable BlockState foundationFillBlock
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(controllerPos, "controllerPos");

        List<SitePrepOp> ops = new ArrayList<>();
        int anchorY = bounds.minY();
        int maxClearY = Math.min(world.getMaxBuildHeight() - 1, anchorY + Math.max(1, blueprintHeight));

        // 1. Clear Above Grade top-down (trees, logs, leaves, snow, tall grass, water/lava, protruding terrain)
        for (int y = maxClearY; y >= anchorY; y--) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (pos.equals(controllerPos) || !world.isInWorldBounds(pos)) {
                        continue;
                    }
                    BlockState existing = world.getBlockState(pos);
                    if (existing.isAir()
                            || StructuralSanitizer.isProtectedFromSitePrep(existing, world.hasBlockEntity(pos))) {
                        continue;
                    }
                    ops.add(new SitePrepOp(pos, Blocks.AIR.defaultBlockState()));
                }
            }
        }

        // 2. Fill Low Spots & Water Below Grade (anchorY - depth up to anchorY - 1)
        int clampedDepth = Math.max(1, Math.min(128, maxFoundationFillDepth));
        BlockState subFill = (foundationFillBlock == null
                || foundationFillBlock.isAir()
                || foundationFillBlock.getBlock().defaultDestroyTime() < 0.0F
                || foundationFillBlock.hasBlockEntity())
                ? Blocks.DIRT.defaultBlockState()
                : foundationFillBlock;
        BlockState capFill = Blocks.COBBLESTONE.defaultBlockState();

        for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
            for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                boolean isPerimeterEdge = x == bounds.minX() || x == bounds.maxX()
                        || z == bounds.minZ() || z == bounds.maxZ();
                boolean columnHasWater = false;
                List<BlockPos> fillColumn = new ArrayList<>();
                for (int dy = 1; dy <= clampedDepth; dy++) {
                    int checkY = anchorY - dy;
                    if (checkY < world.getMinBuildHeight()) {
                        break;
                    }
                    BlockPos pos = new BlockPos(x, checkY, z);
                    if (!world.isInWorldBounds(pos) || pos.equals(controllerPos)) {
                        break;
                    }
                    BlockState existing = world.getBlockState(pos);
                    if (StructuralSanitizer.isProtectedFromSitePrep(existing, world.hasBlockEntity(pos))) {
                        break;
                    }
                    if (!StructuralSanitizer.isVoidOrFluidSupportTarget(existing)) {
                        break;
                    }
                    if (StructuralSanitizer.isFluid(existing)) {
                        columnHasWater = true;
                    }
                    fillColumn.add(pos.immutable());
                }

                // Emit bottom-to-top so fluids/pits fill cleanly with cobblestone cap at anchorY - 1
                // and layered stone/cobble masonry (no bare straight dirt walls) on deep/water columns
                boolean deepColumn = fillColumn.size() > 3;
                for (int i = fillColumn.size() - 1; i >= 0; i--) {
                    BlockPos targetPos = fillColumn.get(i);
                    int dy = anchorY - targetPos.getY();
                    BlockState fillState;
                    if (dy == 1) {
                        fillState = capFill;
                    } else if (!deepColumn) {
                        fillState = subFill;
                    } else if (targetPos.getY() < 0) {
                        fillState = Blocks.DEEPSLATE.defaultBlockState();
                    } else if (columnHasWater && isPerimeterEdge && dy == 2) {
                        fillState = Blocks.STONE_BRICKS.defaultBlockState();
                    } else if (columnHasWater && (dy <= 3 || isPerimeterEdge)) {
                        fillState = capFill;
                    } else if (dy >= 4 || isPerimeterEdge) {
                        fillState = Blocks.STONE.defaultBlockState();
                    } else {
                        fillState = subFill;
                    }
                    ops.add(new SitePrepOp(targetPos, fillState));
                }
            }
        }

        return Collections.unmodifiableList(ops);
    }

    public static void serverTick(
            Level level,
            BlockPos pos,
            BlockState blockState,
            ConstructionControllerBlockEntity controller
    ) {
        if (level == null || level.isClientSide() || !(level instanceof ServerLevel serverLevel) || controller == null) {
            return;
        }
        controller.tickWork(ControllerWorldOps.fromServerLevel(serverLevel, pos, controller), ServerHealthMonitor.getEffectiveBlocksPerTick());
    }

    /**
     * Executes a single construction controller tick using {@code worldOps} and {@code blocksPerTick}.
     */
    public void tickWork(ControllerWorldOps worldOps, int blocksPerTick) {
        Objects.requireNonNull(worldOps, "worldOps");

        if (this.state == ControllerState.IDLE
                || this.state == ControllerState.COMPLETED
                || this.state == ControllerState.CANCELLED) {
            return;
        }

        if (this.state == ControllerState.SITE_PREP) {
            int budget = Math.max(1, blocksPerTick);
            int opsThisTick = 0;

            while (opsThisTick < budget && this.sitePrepIndex < this.sitePrepOps.size()) {
                SitePrepOp op = this.sitePrepOps.get(this.sitePrepIndex);
                BlockPos targetPos = op.pos();
                if (!worldOps.isLoaded(targetPos)) {
                    break;
                }
                if (!targetPos.equals(this.worldPosition)) {
                    BlockState liveState = worldOps.getBlockState(targetPos);
                    if (!StructuralSanitizer.isProtectedFromSitePrep(liveState, worldOps.hasBlockEntity(targetPos))) {
                        worldOps.setBlock(targetPos, op.targetState());
                    }
                }
                this.sitePrepIndex++;
                opsThisTick++;
            }

            if (this.sitePrepIndex >= this.sitePrepOps.size()) {
                this.sitePrepOps = List.of();
                this.sitePrepIndex = 0;
                this.state = this.sortedBlocks.isEmpty() ? ControllerState.COMPLETED : ControllerState.BUILDING;
                if (this.state == ControllerState.COMPLETED) {
                    this.remainingMaterials.clear();
                    onBuildCompletedIfServer();
                    releaseReservation();
                    releaseBuildersIfServer();
                }
                syncWorksiteToSavedData();
                markDirtySafe();
            } else if (opsThisTick > 0) {
                markDirtySafe();
            }
            return;
        }

        if (this.state == ControllerState.DECONSTRUCTING) {
            int budget = Math.max(1, blocksPerTick);
            int opsThisTick = 0;

            while (opsThisTick < budget && this.deconstructIndex < this.deconstructPositions.size()) {
                BlockPos targetPos = this.deconstructPositions.get(this.deconstructIndex);
                if (!worldOps.isLoaded(targetPos)) {
                    break;
                }
                if (!targetPos.equals(this.worldPosition)) {
                    BlockState liveState = worldOps.getBlockState(targetPos);
                    if (!liveState.isAir() && !StructuralSanitizer.isProtectedCoreBlock(liveState)) {
                        worldOps.setBlock(targetPos, Blocks.AIR.defaultBlockState());
                    }
                }
                this.deconstructIndex++;
                opsThisTick++;
            }

            if (this.deconstructIndex >= this.deconstructPositions.size()) {
                this.deconstructPositions = List.of();
                this.deconstructIndex = 0;
                this.cursorIndex = 0;
                this.sitePrepOps = List.of();
                this.sitePrepIndex = 0;
                this.remainingMaterials.clear();
                releaseReservation();
                this.state = ControllerState.CANCELLED;
                releaseBuildersIfServer();
                syncWorksiteToSavedData();
                markDirtySafe();
            } else if (opsThisTick > 0) {
                markDirtySafe();
            }
            return;
        }

        if (this.sortedBlocks.isEmpty()) {
            this.state = ControllerState.COMPLETED;
            this.remainingMaterials.clear();
            onBuildCompletedIfServer();
            releaseReservation();
            releaseBuildersIfServer();
            syncWorksiteToSavedData();
            markDirtySafe();
            return;
        }

        if (this.state == ControllerState.WAITING_FOR_RESOURCES) {
            if (--this.resourceRetryCooldownTicks > 0) {
                return;
            }
            this.resourceRetryCooldownTicks = RESOURCE_RETRY_INTERVAL_TICKS;

            if (this.cursorIndex >= this.sortedBlocks.size()) {
                this.state = ControllerState.COMPLETED;
                this.remainingMaterials.clear();
                onBuildCompletedIfServer();
                releaseReservation();
                releaseBuildersIfServer();
                syncWorksiteToSavedData();
                markDirtySafe();
                return;
            }

            List<IItemHandler> handlers = worldOps.getAdjacentInventories();
            Optional<MaterialRequirement> nextReq = BlueprintMaterialCalculator.resolveBlockRequirement(
                    this.sortedBlocks.get(this.cursorIndex).state());

            if (this.creativeBypass
                    || nextReq.isEmpty()
                    || SupplyInventoryService.countAvailable(handlers, nextReq.get().item()) >= nextReq.get().count()) {
                this.state = ControllerState.BUILDING;
                ensureBuilderAssignedIfServer();
                syncWorksiteToSavedData();
                markDirtySafe();
            }
            return;
        }

        if (this.state == ControllerState.BUILDING) {
            if (!this.clearingApplied && !this.clearablePositions.isEmpty()) {
                worldOps.applyApprovedClearing(this.clearablePositions);
                this.clearingApplied = true;
            }

            List<IItemHandler> handlers = this.creativeBypass ? List.of() : worldOps.getAdjacentInventories();
            int budget = Math.max(1, blocksPerTick);
            int placedThisTick = 0;

            while (placedThisTick < budget && this.cursorIndex < this.sortedBlocks.size()) {
                PlacedBlock next = this.sortedBlocks.get(this.cursorIndex);
                BlockPos targetPos = getBuildOrigin().offset(next.relativePos());
                if (!worldOps.isLoaded(targetPos)) {
                    break;
                }

                Optional<MaterialRequirement> reqOpt = BlueprintMaterialCalculator.resolveBlockRequirement(next.state());
                if (!this.creativeBypass && reqOpt.isPresent()) {
                    MaterialRequirement req = reqOpt.get();
                    if (!SupplyInventoryService.tryConsumeSingleItem(handlers, req.item(), req.count())) {
                        this.state = ControllerState.WAITING_FOR_RESOURCES;
                        this.resourceRetryCooldownTicks = RESOURCE_RETRY_INTERVAL_TICKS;
                        syncWorksiteToSavedData();
                        markDirtySafe();
                        return;
                    }
                }

                worldOps.setBlock(targetPos, next.state());
                if (reqOpt.isPresent()) {
                    decrementRemainingMaterial(reqOpt.get().item(), reqOpt.get().count());
                }
                this.cursorIndex++;
                placedThisTick++;
            }

            boolean completed = false;
            if (this.cursorIndex >= this.sortedBlocks.size()) {
                this.state = ControllerState.COMPLETED;
                this.remainingMaterials.clear();
                onBuildCompletedIfServer();
                releaseReservation();
                releaseBuildersIfServer();
                completed = true;
            }

            if (placedThisTick > 0 || completed) {
                syncWorksiteToSavedData();
            }
            markDirtySafe();
        }
    }

    /**
     * Releases any active spatial reservation and transitions active controllers to CANCELLED.
     */
    public void cancelAndRelease() {
        releaseReservation();
        this.sitePrepOps = List.of();
        this.sitePrepIndex = 0;
        this.deconstructPositions = List.of();
        this.deconstructIndex = 0;
        if (this.state != ControllerState.COMPLETED) {
            this.state = ControllerState.CANCELLED;
        }
        releaseBuildersIfServer();
        syncWorksiteToSavedData();
        markDirtySafe();
    }

    /**
     * Cancels an active build immediately if no blocks were placed yet, or transitions to
     * {@link ControllerState#DECONSTRUCTING} to remove placed blocks in dependency-safe reverse order
     * (Pass 2 attachments/doors/beds first, then Pass 1 structural blocks top-down).
     *
     * @return {@code true} if teardown started or cancellation occurred
     */
    public boolean startCancelOrDeconstruct() {
        if (this.state == ControllerState.IDLE || this.state == ControllerState.CANCELLED) {
            return false;
        }
        if (this.state == ControllerState.DECONSTRUCTING) {
            return true;
        }

        int placedCount = Math.min(this.cursorIndex, this.sortedBlocks.size());
        if (placedCount <= 0) {
            this.state = ControllerState.CANCELLED;
            cancelAndRelease();
            return true;
        }

        BlockPos origin = getBuildOrigin();
        List<BlockPos> teardownOrder = new ArrayList<>(placedCount);

        // 1. Remove Pass 2 (attached, doors upper before lower, beds head before foot, torches, lanterns) first
        for (int i = placedCount - 1; i >= this.primaryPassCount; i--) {
            teardownOrder.add(origin.offset(this.sortedBlocks.get(i).relativePos()).immutable());
        }

        // 2. Remove Pass 1 (structural) strictly top-down (Y descending)
        int structuralPlaced = Math.min(placedCount, this.primaryPassCount);
        if (structuralPlaced > 0) {
            List<BlockPos> structuralPositions = new ArrayList<>(structuralPlaced);
            for (int i = 0; i < structuralPlaced; i++) {
                structuralPositions.add(origin.offset(this.sortedBlocks.get(i).relativePos()).immutable());
            }
            structuralPositions.sort(Comparator
                    .comparingInt((BlockPos pos) -> pos.getY())
                    .thenComparingInt(BlockPos::getZ)
                    .thenComparingInt(BlockPos::getX)
                    .reversed());
            teardownOrder.addAll(structuralPositions);
        }

        this.sitePrepOps = List.of();
        this.sitePrepIndex = 0;
        this.deconstructPositions = teardownOrder.stream()
                .filter(pos -> !pos.equals(this.worldPosition))
                .toList();
        this.deconstructIndex = 0;
        this.state = ControllerState.DECONSTRUCTING;

        if (this.activeBounds == null && this.lastKnownBounds != null && this.reservationDimension != null) {
            if (ActiveReservationTracker.reserve(this.reservationDimension, this.reservationId, this.lastKnownBounds)) {
                this.activeBounds = this.lastKnownBounds;
            }
        }
        syncWorksiteToSavedData();
        ensureBuilderAssignedIfServer();
        markDirtySafe();
        return true;
    }

    public boolean linkSupplyContainer(@Nullable BlockPos supplyPos) {
        if (supplyPos == null) {
            this.linkedSupplyPos = null;
            markDirtySafe();
            return true;
        }
        if (supplyPos.equals(this.worldPosition)) {
            this.lastFailureReason = "Cannot link Construction Controller to itself.";
            return false;
        }
        if (this.worldPosition.distManhattan(supplyPos) > MAX_SUPPLY_LINK_DISTANCE) {
            this.lastFailureReason = "Supply chest is too far (max " + MAX_SUPPLY_LINK_DISTANCE + " blocks).";
            return false;
        }
        this.linkedSupplyPos = supplyPos.immutable();
        markDirtySafe();
        return true;
    }

    @Nullable
    public BlockPos getLinkedSupplyPos() {
        return linkedSupplyPos;
    }

    public ItemStackHandler getInternalInventory() {
        return internalInventory;
    }

    public BuilderWorkStage getCurrentWorkStage() {
        return switch (this.state) {
            case SITE_PREP -> {
                if (this.sitePrepIndex >= 0 && this.sitePrepIndex < this.sitePrepOps.size()
                        && this.sitePrepOps.get(this.sitePrepIndex).targetState().isAir()) {
                    yield BuilderWorkStage.CLEARING;
                }
                yield BuilderWorkStage.FOUNDATION;
            }
            case BUILDING -> (this.primaryPassCount > 0 && this.cursorIndex >= this.primaryPassCount)
                    ? BuilderWorkStage.FURNISHING
                    : BuilderWorkStage.BUILDING;
            case WAITING_FOR_RESOURCES -> (this.primaryPassCount > 0 && this.cursorIndex >= this.primaryPassCount)
                    ? BuilderWorkStage.FURNISHING
                    : BuilderWorkStage.BUILDING;
            case DECONSTRUCTING -> BuilderWorkStage.DECONSTRUCTING;
            case IDLE, COMPLETED, CANCELLED -> BuilderWorkStage.IDLE;
        };
    }

    public String getCurrentPhaseLabel() {
        if (this.state == ControllerState.SITE_PREP || this.state == ControllerState.BUILDING) {
            return getCurrentWorkStage().displayName();
        }
        return this.state.displayName();
    }

    public ResourceLocation getEffectiveBlueprintId() {
        return this.blueprintId != null ? this.blueprintId : DEFAULT_BLUEPRINT_ID;
    }

    public void setBlueprintId(@Nullable ResourceLocation blueprintId) {
        this.blueprintId = blueprintId;
        markDirtySafe();
    }

    public ResourceLocation cycleBlueprint() {
        List<ResourceLocation> ids = TemplateRegistry.all().keySet().stream()
                .sorted(Comparator.comparing(ResourceLocation::toString))
                .toList();
        if (ids.isEmpty()) {
            this.blueprintId = DEFAULT_BLUEPRINT_ID;
            return this.blueprintId;
        }
        ResourceLocation current = getEffectiveBlueprintId();
        int idx = ids.indexOf(current);
        ResourceLocation next = (idx < 0 || idx + 1 >= ids.size()) ? ids.getFirst() : ids.get(idx + 1);
        this.blueprintId = next;
        markDirtySafe();
        return next;
    }

    public String formatStatusSummary(List<IItemHandler> adjacentHandlers) {
        int totalCount = this.sortedBlocks.size();
        int placedCount = Math.min(this.cursorIndex, totalCount);
        StringBuilder sb = new StringBuilder();
        sb.append("[Charterwright] Controller: ").append(this.state.displayName())
                .append(" (Phase: ").append(getCurrentPhaseLabel()).append(")")
                .append(" | Blueprint: ").append(getEffectiveBlueprintId());
        if (this.palette != RegionalPalette.DEFAULT) {
            sb.append(" | Palette: ").append(this.palette.displayName());
        }
        if (this.state == ControllerState.SITE_PREP) {
            int prepTotal = this.sitePrepOps.size();
            int prepDone = Math.min(this.sitePrepIndex, prepTotal);
            int pct = prepTotal > 0 ? (int) Math.round((100.0 * prepDone) / prepTotal) : 100;
            sb.append(" | Site Prep: ").append(prepDone).append("/").append(prepTotal)
                    .append(" (").append(pct).append("%)");
        } else if (this.state == ControllerState.DECONSTRUCTING) {
            int decTotal = this.deconstructPositions.size();
            int decDone = Math.min(this.deconstructIndex, decTotal);
            int pct = decTotal > 0 ? (int) Math.round((100.0 * decDone) / decTotal) : 100;
            sb.append(" | Deconstructing: ").append(decDone).append("/").append(decTotal)
                    .append(" (").append(pct).append("%)");
        } else {
            int pct = totalCount > 0 ? (int) Math.round((100.0 * placedCount) / totalCount) : 0;
            sb.append(" | Progress: ").append(placedCount).append("/").append(totalCount)
                    .append(" (").append(pct).append("%)");
        }

        if (!this.creativeBypass && !this.remainingMaterials.isEmpty()) {
            SupplyInventoryService.MaterialCheckResult check =
                    SupplyInventoryService.checkMaterials(adjacentHandlers, this.remainingMaterials);
            if (!check.sufficient()) {
                sb.append(" | Missing: ");
                for (int i = 0; i < Math.min(4, check.missingItems().size()); i++) {
                    if (i > 0) {
                        sb.append(", ");
                    }
                    SupplyInventoryService.MissingMaterialEntry entry = check.missingItems().get(i);
                    sb.append(BuiltInRegistries.ITEM.getKey(entry.item()).getPath())
                            .append(" x").append(entry.missing());
                }
                if (check.missingItems().size() > 4) {
                    sb.append(" (+").append(check.missingItems().size() - 4).append(" more)");
                }
            }
        }
        return sb.toString();
    }

    public List<IItemHandler> querySupplyInventories(ServerLevel level) {
        return querySupplyInventories(level, this.worldPosition, this.linkedSupplyPos, this.internalInventory);
    }

    public static List<IItemHandler> queryAdjacentInventories(ServerLevel level, BlockPos controllerPos) {
        return querySupplyInventories(level, controllerPos, null, null);
    }

    public static List<IItemHandler> querySupplyInventories(
            ServerLevel level,
            BlockPos controllerPos,
            @Nullable BlockPos linkedSupplyPos,
            @Nullable IItemHandler controllerInventory
    ) {
        if (level == null || controllerPos == null) {
            return List.of();
        }
        List<IItemHandler> handlers = new ArrayList<>();
        if (controllerInventory != null) {
            handlers.add(controllerInventory);
        }
        Set<BlockPos> visited = new HashSet<>();
        visited.add(controllerPos);

        if (linkedSupplyPos != null
                && controllerPos.distManhattan(linkedSupplyPos) <= MAX_SUPPLY_LINK_DISTANCE
                && level.isLoaded(linkedSupplyPos)
                && visited.add(linkedSupplyPos.immutable())) {
            addContainerHandler(level, linkedSupplyPos, Direction.UP, handlers);
        }

        for (Direction dir : Direction.values()) {
            BlockPos neighborPos = controllerPos.relative(dir);
            if (level.isLoaded(neighborPos) && visited.add(neighborPos.immutable())) {
                addContainerHandler(level, neighborPos, dir.getOpposite(), handlers);
            }
        }

        // Also scan nearby supply chests/barrels within 2 blocks horizontally at controller ground level
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                BlockPos nearby = controllerPos.offset(dx, 0, dz);
                if (level.isLoaded(nearby) && visited.add(nearby.immutable())) {
                    addContainerHandler(level, nearby, Direction.UP, handlers);
                }
            }
        }

        return handlers;
    }

    private static void addContainerHandler(
            ServerLevel level,
            BlockPos pos,
            Direction side,
            List<IItemHandler> outHandlers
    ) {
        IItemHandler cap = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side);
        if (cap != null) {
            outHandlers.add(cap);
        } else if (level.getBlockEntity(pos) instanceof Container container) {
            outHandlers.add(SupplyInventoryService.wrapContainer(container));
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("State", this.state.name());
        if (this.blueprintId != null) {
            tag.putString("BlueprintId", this.blueprintId.toString());
        }
        if (this.ownerUuid != null) {
            tag.putUUID("OwnerUuid", this.ownerUuid);
        }
        if (this.settlementId != null) {
            tag.putUUID("SettlementId", this.settlementId);
        }
        if (this.boundZoneId != null) {
            tag.putUUID("BoundZoneId", this.boundZoneId);
        }
        tag.putString("Facing", this.facing.getSerializedName());
        tag.putString("MirrorMode", this.mirrorMode.name());
        tag.putString("TerrainPolicy", this.terrainPolicy.name());
        tag.putString("RegionalPalette", this.palette.name());
        tag.putBoolean("CreativeBypass", this.creativeBypass);
        tag.putInt("MaxFoundationDepth", this.maxFoundationDepth);
        tag.putInt("CursorIndex", this.cursorIndex);
        tag.putInt("PrimaryPassCount", this.primaryPassCount);
        tag.putInt("SitePrepIndex", this.sitePrepIndex);
        ListTag prepTag = new ListTag();
        for (SitePrepOp op : this.sitePrepOps) {
            CompoundTag opTag = new CompoundTag();
            opTag.putInt("X", op.pos().getX());
            opTag.putInt("Y", op.pos().getY());
            opTag.putInt("Z", op.pos().getZ());
            opTag.putString("State", BlockStateParser.serialize(op.targetState()));
            prepTag.add(opTag);
        }
        tag.put("SitePrepOps", prepTag);
        tag.putInt("DeconstructIndex", this.deconstructIndex);
        ListTag decTag = new ListTag();
        for (BlockPos pos : this.deconstructPositions) {
            CompoundTag pTag = new CompoundTag();
            pTag.putInt("X", pos.getX());
            pTag.putInt("Y", pos.getY());
            pTag.putInt("Z", pos.getZ());
            decTag.add(pTag);
        }
        tag.put("DeconstructPositions", decTag);
        if (this.linkedSupplyPos != null) {
            tag.putInt("LinkedSupplyX", this.linkedSupplyPos.getX());
            tag.putInt("LinkedSupplyY", this.linkedSupplyPos.getY());
            tag.putInt("LinkedSupplyZ", this.linkedSupplyPos.getZ());
        }
        tag.put("InternalInventory", this.internalInventory.serializeNBT(registries));
        tag.putBoolean("ClearingApplied", this.clearingApplied);
        tag.putInt("ResourceRetryCooldown", this.resourceRetryCooldownTicks);
        tag.putUUID("ReservationId", this.reservationId);
        if (this.buildOrigin != null) {
            tag.putInt("BuildOriginX", this.buildOrigin.getX());
            tag.putInt("BuildOriginY", this.buildOrigin.getY());
            tag.putInt("BuildOriginZ", this.buildOrigin.getZ());
        }
        if (this.reservationDimension != null) {
            tag.putString("ReservationDimension", this.reservationDimension.location().toString());
        }
        BoundingBox boundsToSave = this.activeBounds != null ? this.activeBounds : this.lastKnownBounds;
        if (boundsToSave != null) {
            tag.putInt("MinBoundX", boundsToSave.minX());
            tag.putInt("MinBoundY", boundsToSave.minY());
            tag.putInt("MinBoundZ", boundsToSave.minZ());
            tag.putInt("MaxBoundX", boundsToSave.maxX());
            tag.putInt("MaxBoundY", boundsToSave.maxY());
            tag.putInt("MaxBoundZ", boundsToSave.maxZ());
        }

        ListTag matsTag = new ListTag();
        for (Map.Entry<Item, Integer> entry : this.remainingMaterials.entrySet()) {
            if (entry.getKey() == Items.AIR || entry.getValue() == null || entry.getValue() <= 0) {
                continue;
            }
            CompoundTag itemTag = new CompoundTag();
            itemTag.putString("Item", BuiltInRegistries.ITEM.getKey(entry.getKey()).toString());
            itemTag.putInt("Count", entry.getValue());
            matsTag.add(itemTag);
        }
        tag.put("RemainingMaterials", matsTag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.state = ControllerState.fromString(tag.getString("State"));
        this.blueprintId = tag.contains("BlueprintId", Tag.TAG_STRING)
                ? ResourceLocation.tryParse(tag.getString("BlueprintId"))
                : null;
        this.ownerUuid = tag.hasUUID("OwnerUuid") ? tag.getUUID("OwnerUuid") : null;
        this.settlementId = tag.hasUUID("SettlementId") ? tag.getUUID("SettlementId") : null;
        this.boundZoneId = tag.hasUUID("BoundZoneId") ? tag.getUUID("BoundZoneId") : null;

        Direction parsedFacing = tag.contains("Facing", Tag.TAG_STRING)
                ? Direction.byName(tag.getString("Facing"))
                : null;
        this.facing = (parsedFacing == null || parsedFacing.getAxis() == Direction.Axis.Y)
                ? Direction.NORTH
                : parsedFacing;

        this.mirrorMode = MirrorMode.fromString(
                tag.contains("MirrorMode", Tag.TAG_STRING) ? tag.getString("MirrorMode") : null);
        this.terrainPolicy = parseTerrainPolicy(
                tag.contains("TerrainPolicy", Tag.TAG_STRING) ? tag.getString("TerrainPolicy") : null);
        this.palette = RegionalPalette.fromString(
                tag.contains("RegionalPalette", Tag.TAG_STRING) ? tag.getString("RegionalPalette") : null);

        this.creativeBypass = tag.getBoolean("CreativeBypass");
        this.maxFoundationDepth = tag.contains("MaxFoundationDepth", Tag.TAG_ANY_NUMERIC)
                ? Config.clampFoundationDepth(tag.getInt("MaxFoundationDepth"))
                : Config.getMaxFoundationFillDepth();
        this.cursorIndex = Math.max(0, tag.getInt("CursorIndex"));
        this.primaryPassCount = Math.max(0, tag.getInt("PrimaryPassCount"));
        this.sitePrepIndex = Math.max(0, tag.getInt("SitePrepIndex"));
        ListTag prepTag = tag.getList("SitePrepOps", Tag.TAG_COMPOUND);
        List<SitePrepOp> loadedPrep = new ArrayList<>(prepTag.size());
        for (int i = 0; i < prepTag.size(); i++) {
            CompoundTag opTag = prepTag.getCompound(i);
            BlockPos pos = new BlockPos(opTag.getInt("X"), opTag.getInt("Y"), opTag.getInt("Z"));
            String rawState = opTag.getString("State");
            BlockState parsedState = Blocks.AIR.defaultBlockState();
            if (!rawState.isBlank()) {
                try {
                    parsedState = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), rawState, false).blockState();
                } catch (CommandSyntaxException ignored) {
                    parsedState = Blocks.AIR.defaultBlockState();
                }
            }
            loadedPrep.add(new SitePrepOp(pos, parsedState));
        }
        this.sitePrepOps = List.copyOf(loadedPrep);
        if (this.sitePrepIndex > this.sitePrepOps.size()) {
            this.sitePrepIndex = this.sitePrepOps.size();
        }
        this.deconstructIndex = Math.max(0, tag.getInt("DeconstructIndex"));
        ListTag decTag = tag.getList("DeconstructPositions", Tag.TAG_COMPOUND);
        List<BlockPos> loadedDec = new ArrayList<>(decTag.size());
        for (int i = 0; i < decTag.size(); i++) {
            CompoundTag pTag = decTag.getCompound(i);
            loadedDec.add(new BlockPos(pTag.getInt("X"), pTag.getInt("Y"), pTag.getInt("Z")));
        }
        this.deconstructPositions = List.copyOf(loadedDec);
        if (this.deconstructIndex > this.deconstructPositions.size()) {
            this.deconstructIndex = this.deconstructPositions.size();
        }
        if (tag.contains("LinkedSupplyX", Tag.TAG_ANY_NUMERIC)
                && tag.contains("LinkedSupplyY", Tag.TAG_ANY_NUMERIC)
                && tag.contains("LinkedSupplyZ", Tag.TAG_ANY_NUMERIC)) {
            this.linkedSupplyPos = new BlockPos(
                    tag.getInt("LinkedSupplyX"),
                    tag.getInt("LinkedSupplyY"),
                    tag.getInt("LinkedSupplyZ")
            );
        } else {
            this.linkedSupplyPos = null;
        }
        if (tag.contains("InternalInventory", Tag.TAG_COMPOUND)) {
            this.internalInventory.deserializeNBT(registries, tag.getCompound("InternalInventory"));
        }
        this.clearingApplied = tag.getBoolean("ClearingApplied");
        this.resourceRetryCooldownTicks = Math.max(0, tag.getInt("ResourceRetryCooldown"));
        if (tag.hasUUID("ReservationId")) {
            this.reservationId = tag.getUUID("ReservationId");
        }
        if (tag.contains("BuildOriginX", Tag.TAG_ANY_NUMERIC)
                && tag.contains("BuildOriginY", Tag.TAG_ANY_NUMERIC)
                && tag.contains("BuildOriginZ", Tag.TAG_ANY_NUMERIC)) {
            this.buildOrigin = new BlockPos(
                    tag.getInt("BuildOriginX"),
                    tag.getInt("BuildOriginY"),
                    tag.getInt("BuildOriginZ")
            );
        } else {
            this.buildOrigin = null;
        }
        if (tag.contains("ReservationDimension", Tag.TAG_STRING)) {
            ResourceLocation dimId = ResourceLocation.tryParse(tag.getString("ReservationDimension"));
            this.reservationDimension = dimId != null ? ResourceKey.create(Registries.DIMENSION, dimId) : null;
        } else {
            this.reservationDimension = null;
        }
        if (tag.contains("MinBoundX", Tag.TAG_ANY_NUMERIC) && tag.contains("MaxBoundX", Tag.TAG_ANY_NUMERIC)) {
            this.lastKnownBounds = new BoundingBox(
                    tag.getInt("MinBoundX"),
                    tag.getInt("MinBoundY"),
                    tag.getInt("MinBoundZ"),
                    tag.getInt("MaxBoundX"),
                    tag.getInt("MaxBoundY"),
                    tag.getInt("MaxBoundZ")
            );
            this.activeBounds = (this.state == ControllerState.SITE_PREP
                    || this.state == ControllerState.BUILDING
                    || this.state == ControllerState.WAITING_FOR_RESOURCES
                    || this.state == ControllerState.DECONSTRUCTING)
                    ? this.lastKnownBounds
                    : null;
        } else {
            this.lastKnownBounds = null;
            this.activeBounds = null;
        }

        this.remainingMaterials.clear();
        ListTag matsTag = tag.getList("RemainingMaterials", Tag.TAG_COMPOUND);
        for (int i = 0; i < matsTag.size(); i++) {
            CompoundTag itemTag = matsTag.getCompound(i);
            ResourceLocation itemId = ResourceLocation.tryParse(itemTag.getString("Item"));
            int count = itemTag.getInt("Count");
            if (itemId != null && count > 0) {
                BuiltInRegistries.ITEM.getOptional(itemId)
                        .filter(item -> item != Items.AIR)
                        .ifPresent(item -> this.remainingMaterials.put(item, count));
            }
        }

        rebuildSortedBlocksFromRegistry();
    }

    private void rebuildSortedBlocksFromRegistry() {
        if (this.blueprintId == null) {
            this.sortedBlocks = List.of();
            return;
        }
        Optional<BlueprintDefinition> baseOpt = TemplateRegistry.get(this.blueprintId);
        if (baseOpt.isEmpty()) {
            this.sortedBlocks = List.of();
            return;
        }
        BlueprintDefinition base = PaletteRemapper.apply(baseOpt.get(), this.palette);
        Rotation rotation = BlueprintTransformer.rotationForFacing(base.defaultFacing(), this.facing);
        BlueprintDefinition transformed = BlueprintTransformer.transform(
                base, rotation, this.mirrorMode.toVanillaMirror());
        if (this.buildOrigin == null) {
            this.buildOrigin = computeBuildOrigin(this.worldPosition, this.facing, transformed);
        }

        List<PlacedBlock> placeable = transformed.blocks().entrySet().stream()
                .filter(e -> !e.getValue().isAir())
                .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                .toList();
        PlacementSorter.SortedPasses passes = PlacementSorter.partition(placeable);
        List<PlacedBlock> combined = new ArrayList<>(passes.primaryPass().size() + passes.secondaryPass().size());
        combined.addAll(passes.primaryPass());
        combined.addAll(passes.secondaryPass());
        this.primaryPassCount = passes.primaryPass().size();
        this.sortedBlocks = List.copyOf(combined);
        this.cursorIndex = Math.min(this.cursorIndex, this.sortedBlocks.size());
    }

    private void decrementRemainingMaterial(Item item, int count) {
        Integer existing = this.remainingMaterials.get(item);
        if (existing == null) {
            return;
        }
        int next = existing - count;
        if (next <= 0) {
            this.remainingMaterials.remove(item);
        } else {
            this.remainingMaterials.put(item, next);
        }
    }

    public Optional<WorksiteRecord> toWorksiteRecord() {
        if (this.blueprintId == null || this.ownerUuid == null) {
            return Optional.empty();
        }
        ResourceKey<Level> dim = this.reservationDimension != null
                ? this.reservationDimension
                : (this.level != null ? this.level.dimension() : Level.OVERWORLD);
        BoundingBox box = this.activeBounds != null
                ? this.activeBounds
                : (this.lastKnownBounds != null ? this.lastKnownBounds : new BoundingBox(getBuildOrigin()));
        return Optional.of(new WorksiteRecord(
                this.reservationId,
                dim,
                this.worldPosition,
                this.blueprintId,
                this.ownerUuid,
                Optional.ofNullable(this.settlementId),
                this.facing,
                this.creativeBypass,
                this.state,
                this.cursorIndex,
                this.sortedBlocks.size(),
                new BlockPos(box.minX(), box.minY(), box.minZ()),
                new BlockPos(box.maxX(), box.maxY(), box.maxZ())
        ));
    }

    private void syncWorksiteToSavedData() {
        ConstructionSavedData saved = resolveSavedData();
        if (saved == null) {
            return;
        }
        toWorksiteRecord().ifPresent(saved::upsertWorksite);
    }

    @Nullable
    private ConstructionSavedData resolveSavedData() {
        if (this.attachedSavedData != null) {
            return this.attachedSavedData;
        }
        if (this.level instanceof ServerLevel serverLevel && serverLevel.getServer() != null) {
            return ConstructionSavedData.get(serverLevel.getServer());
        }
        return null;
    }

    private void ensureBuilderAssignedIfServer() {
        if (this.level instanceof ServerLevel serverLevel) {
            WorksiteBuilderCoordinator.ensureBuilderAssigned(serverLevel, this);
        }
    }

    private void releaseBuildersIfServer() {
        if (this.level instanceof ServerLevel serverLevel) {
            WorksiteBuilderCoordinator.releaseBuildersForJob(
                    serverLevel,
                    this.reservationId,
                    true
            );
        }
    }

    private void onBuildCompletedIfServer() {
        if (!(this.level instanceof ServerLevel serverLevel)) {
            return;
        }
        Optional<BlueprintDefinition> bpOpt = TemplateRegistry.get(getEffectiveBlueprintId());
        if (bpOpt.isEmpty()) {
            return;
        }
        BlueprintDefinition bp = bpOpt.get();

        if (Config.isExteriorPolishEnabled() && this.lastKnownBounds != null) {
            BoundingBox settlementBounds = null;
            if (this.settlementId != null && serverLevel.getServer() != null) {
                Optional<SettlementRecord> settlementOpt =
                        CharterSavedData.get(serverLevel.getServer()).getById(this.settlementId);
                if (settlementOpt.isPresent()) {
                    SettlementRecord rec = settlementOpt.get();
                    settlementBounds = new BoundingBox(
                            rec.minX(), serverLevel.getMinBuildHeight(), rec.minZ(),
                            rec.maxX(), serverLevel.getMaxBuildHeight() - 1, rec.maxZ()
                    );
                }
            }
            com.ariesninja.charterwright.engine.ExteriorPolishConfig rawPolish = Config.getExteriorPolishConfig();
            ExteriorPolishPlanner.PolishPlan polishPlan = ExteriorPolishPlanner.planPolish(
                    ExteriorPolishPlanner.PolishWorldView.fromServerLevel(serverLevel),
                    this.lastKnownBounds,
                    this.worldPosition,
                    this.facing,
                    this.palette,
                    bp.displayName(),
                    bp.category(),
                    new com.ariesninja.charterwright.engine.ExteriorPolishConfig(
                            rawPolish.enabled(), rawPolish.streetlamps(), rawPolish.nameplate(), false),
                    settlementBounds
            );
            ExteriorPolishPlanner.applyToServerLevel(serverLevel, polishPlan);
        }

        if (Config.isAutoSpawnSettlersEnabled()) {
            SettlementPopulationCoordinator.populateCompletedBuilding(serverLevel, this, bp);
        }
    }

    private void releaseReservation() {
        if (this.reservationDimension != null && this.reservationId != null) {
            ActiveReservationTracker.release(this.reservationDimension, this.reservationId);
        }
        this.activeBounds = null;
    }

    private void markDirtySafe() {
        if (this.level != null) {
            setChanged();
        }
    }

    public ControllerState getState() {
        return state;
    }

    @Nullable
    public ResourceLocation getBlueprintId() {
        return blueprintId;
    }

    @Nullable
    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    @Nullable
    public UUID getSettlementId() {
        return settlementId;
    }

    @Nullable
    public UUID getBoundZoneId() {
        return boundZoneId;
    }

    public void setBoundZoneId(@Nullable UUID boundZoneId) {
        this.boundZoneId = boundZoneId;
        if (boundZoneId != null && this.settlementId == null) {
            this.settlementId = boundZoneId;
        }
        markDirtySafe();
    }

    public Direction getFacing() {
        return facing;
    }

    public MirrorMode getMirrorMode() {
        return mirrorMode;
    }

    public TerrainPolicy getTerrainPolicy() {
        return terrainPolicy;
    }

    public RegionalPalette getPalette() {
        return palette;
    }

    public int getPrimaryPassCount() {
        return primaryPassCount;
    }

    public int getDeconstructIndex() {
        return deconstructIndex;
    }

    public int getDeconstructTotalCount() {
        return deconstructPositions.size();
    }

    private static TerrainPolicy parseTerrainPolicy(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return TerrainPolicy.SURFACE_CLEARING;
        }
        try {
            return TerrainPolicy.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return TerrainPolicy.SURFACE_CLEARING;
        }
    }

    public boolean isCreativeBypass() {
        return creativeBypass;
    }

    public int getMaxFoundationDepth() {
        return Config.clampFoundationDepth(maxFoundationDepth);
    }

    public void setMaxFoundationDepth(int depth) {
        this.maxFoundationDepth = Config.clampFoundationDepth(depth);
        setChanged();
    }

    public int getCursorIndex() {
        return cursorIndex;
    }

    public int getSitePrepIndex() {
        return sitePrepIndex;
    }

    public int getSitePrepTotalCount() {
        return sitePrepOps.size();
    }

    @Nullable
    public BlockPos getCurrentTargetPos() {
        if (this.state == ControllerState.SITE_PREP) {
            if (!this.sitePrepOps.isEmpty() && this.sitePrepIndex >= 0 && this.sitePrepIndex < this.sitePrepOps.size()) {
                return this.sitePrepOps.get(this.sitePrepIndex).pos();
            }
            return null;
        }
        if (this.state == ControllerState.DECONSTRUCTING) {
            if (!this.deconstructPositions.isEmpty()
                    && this.deconstructIndex >= 0
                    && this.deconstructIndex < this.deconstructPositions.size()) {
                return this.deconstructPositions.get(this.deconstructIndex);
            }
            return null;
        }
        if (this.sortedBlocks.isEmpty() || this.cursorIndex < 0 || this.cursorIndex >= this.sortedBlocks.size()) {
            return null;
        }
        return getBuildOrigin().offset(this.sortedBlocks.get(this.cursorIndex).relativePos()).immutable();
    }

    public int getTotalBlockCount() {
        return sortedBlocks.size();
    }

    public List<PlacedBlock> getSortedBlocks() {
        return sortedBlocks;
    }

    public Map<Item, Integer> getRemainingMaterials() {
        return Collections.unmodifiableMap(remainingMaterials);
    }

    public int getResourceRetryCooldownTicks() {
        return resourceRetryCooldownTicks;
    }

    public UUID getJobId() {
        return reservationId;
    }

    public UUID getReservationId() {
        return reservationId;
    }

    @Nullable
    public BoundingBox getActiveBounds() {
        return activeBounds;
    }

    @Nullable
    public BoundingBox getLastKnownBounds() {
        return lastKnownBounds;
    }

    @Nullable
    public String getLastFailureReason() {
        return lastFailureReason;
    }
}
