package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.economy.BlueprintMaterialCalculator;
import com.ariesninja.charterwright.economy.ConstructionSavedData;
import com.ariesninja.charterwright.economy.MaterialRequirement;
import com.ariesninja.charterwright.economy.SupplyInventoryService;
import com.ariesninja.charterwright.economy.WorksiteRecord;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.PlacementSorter;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.entity.WorksiteBuilderCoordinator;
import com.ariesninja.charterwright.registry.CWBlockEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Ticking BlockEntity driving survival material-gated blueprint construction from adjacent supply chests.
 */
public class ConstructionControllerBlockEntity extends BlockEntity {

    public static final int RESOURCE_RETRY_INTERVAL_TICKS = 20;
    public static final ResourceLocation DEFAULT_BLUEPRINT_ID =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "watchpost_starter");

    /**
     * World/inventory abstraction for deterministic server ticking and offline unit testing.
     */
    public interface ControllerWorldOps {
        boolean isLoaded(BlockPos pos);

        void applyApprovedClearing(List<BlockPos> clearablePositions);

        void setBlock(BlockPos pos, BlockState state);

        List<IItemHandler> getAdjacentInventories();

        static ControllerWorldOps fromServerLevel(ServerLevel level, BlockPos controllerPos) {
            return new ControllerWorldOps() {
                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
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
                    return queryAdjacentInventories(level, controllerPos);
                }
            };
        }
    }

    private ControllerState state = ControllerState.IDLE;
    @Nullable
    private ResourceLocation blueprintId;
    @Nullable
    private UUID ownerUuid;
    @Nullable
    private UUID settlementId;
    private Direction facing = Direction.NORTH;
    private MirrorMode mirrorMode = MirrorMode.NONE;
    private TerrainPolicy terrainPolicy = TerrainPolicy.SURFACE_CLEARING;
    private boolean creativeBypass = false;
    private int cursorIndex = 0;
    private List<PlacedBlock> sortedBlocks = List.of();
    private List<BlockPos> clearablePositions = List.of();
    private boolean clearingApplied = false;
    private final Map<Item, Integer> remainingMaterials = new LinkedHashMap<>();
    private int resourceRetryCooldownTicks = 0;

    private UUID reservationId = UUID.randomUUID();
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

    public void setAttachedSavedData(@Nullable ConstructionSavedData savedData) {
        this.attachedSavedData = savedData;
    }

    public BlockPos getBuildOrigin() {
        return this.worldPosition.above();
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
                ownerUuid,
                creativeBypass,
                StructuralSanitizer.WorldView.fromServerLevel(level),
                settlementData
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
        Objects.requireNonNull(blueprint, "blueprint");
        Objects.requireNonNull(worldView, "worldView");

        if (this.state == ControllerState.BUILDING || this.state == ControllerState.WAITING_FOR_RESOURCES) {
            this.lastFailureReason = "Controller already has an active job (" + this.state + ").";
            return false;
        }

        Direction normalizedFacing = (facing == null || facing.getAxis() == Direction.Axis.Y)
                ? Direction.NORTH
                : facing;
        MirrorMode effectiveMirror = mirrorMode != null ? mirrorMode : MirrorMode.NONE;
        TerrainPolicy effectivePolicy = terrainPolicy != null ? terrainPolicy : blueprint.defaultTerrainPolicy();

        Rotation rotation = BlueprintTransformer.rotationForFacing(blueprint.defaultFacing(), normalizedFacing);
        BlueprintDefinition transformed = BlueprintTransformer.transform(
                blueprint, rotation, effectiveMirror.toVanillaMirror());

        StructuralSanitizer.SanitizationResult result = StructuralSanitizer.sanitize(
                worldView,
                getBuildOrigin(),
                transformed,
                effectivePolicy,
                ownerUuid,
                settlementData
        );
        if (!result.valid() || result.boundingBox() == null) {
            this.lastFailureReason = result.reason();
            return false;
        }

        BoundingBox bounds = result.boundingBox();
        UUID newReservationId = UUID.randomUUID();
        if (!ActiveReservationTracker.reserve(worldView.dimension(), newReservationId, bounds)) {
            this.lastFailureReason = "Failed to reserve build footprint in ActiveReservationTracker.";
            return false;
        }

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
        this.creativeBypass = creativeBypass;
        this.cursorIndex = 0;
        this.sortedBlocks = List.copyOf(combined);
        this.clearablePositions = List.copyOf(result.clearablePositions());
        this.clearingApplied = false;
        this.remainingMaterials.clear();
        this.remainingMaterials.putAll(BlueprintMaterialCalculator.calculateRequirementsFromPlacedBlocks(this.sortedBlocks));
        this.resourceRetryCooldownTicks = 0;
        this.reservationId = newReservationId;
        this.reservationDimension = worldView.dimension();
        this.activeBounds = bounds;
        this.lastKnownBounds = bounds;
        this.state = ControllerState.BUILDING;
        this.lastFailureReason = null;

        syncWorksiteToSavedData();
        ensureBuilderAssignedIfServer();
        markDirtySafe();
        return true;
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
        controller.tickWork(ControllerWorldOps.fromServerLevel(serverLevel, pos), Config.getBlocksPerTick());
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

        if (this.sortedBlocks.isEmpty()) {
            this.state = ControllerState.COMPLETED;
            this.remainingMaterials.clear();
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
        if (this.state != ControllerState.COMPLETED) {
            this.state = ControllerState.CANCELLED;
        }
        releaseBuildersIfServer();
        syncWorksiteToSavedData();
        markDirtySafe();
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
        sb.append("[Charterwright] Controller: ").append(this.state.name())
                .append(" | Blueprint: ").append(getEffectiveBlueprintId())
                .append(" | Progress: ").append(placedCount).append("/").append(totalCount);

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

    public static List<IItemHandler> queryAdjacentInventories(ServerLevel level, BlockPos controllerPos) {
        if (level == null || controllerPos == null) {
            return List.of();
        }
        List<IItemHandler> handlers = new ArrayList<>();
        for (Direction dir : Direction.values()) {
            BlockPos neighborPos = controllerPos.relative(dir);
            if (!level.isLoaded(neighborPos)) {
                continue;
            }
            IItemHandler cap = level.getCapability(Capabilities.ItemHandler.BLOCK, neighborPos, dir.getOpposite());
            if (cap != null) {
                handlers.add(cap);
            } else if (level.getBlockEntity(neighborPos) instanceof Container container) {
                handlers.add(SupplyInventoryService.wrapContainer(container));
            }
        }
        return handlers;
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
        tag.putString("Facing", this.facing.getSerializedName());
        tag.putString("MirrorMode", this.mirrorMode.name());
        tag.putString("TerrainPolicy", this.terrainPolicy.name());
        tag.putBoolean("CreativeBypass", this.creativeBypass);
        tag.putInt("CursorIndex", this.cursorIndex);
        tag.putBoolean("ClearingApplied", this.clearingApplied);
        tag.putInt("ResourceRetryCooldown", this.resourceRetryCooldownTicks);
        tag.putUUID("ReservationId", this.reservationId);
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

        this.creativeBypass = tag.getBoolean("CreativeBypass");
        this.cursorIndex = Math.max(0, tag.getInt("CursorIndex"));
        this.clearingApplied = tag.getBoolean("ClearingApplied");
        this.resourceRetryCooldownTicks = Math.max(0, tag.getInt("ResourceRetryCooldown"));
        if (tag.hasUUID("ReservationId")) {
            this.reservationId = tag.getUUID("ReservationId");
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
            this.activeBounds = (this.state == ControllerState.BUILDING || this.state == ControllerState.WAITING_FOR_RESOURCES)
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
        BlueprintDefinition base = baseOpt.get();
        Rotation rotation = BlueprintTransformer.rotationForFacing(base.defaultFacing(), this.facing);
        BlueprintDefinition transformed = BlueprintTransformer.transform(
                base, rotation, this.mirrorMode.toVanillaMirror());

        List<PlacedBlock> placeable = transformed.blocks().entrySet().stream()
                .filter(e -> !e.getValue().isAir())
                .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                .toList();
        PlacementSorter.SortedPasses passes = PlacementSorter.partition(placeable);
        List<PlacedBlock> combined = new ArrayList<>(passes.primaryPass().size() + passes.secondaryPass().size());
        combined.addAll(passes.primaryPass());
        combined.addAll(passes.secondaryPass());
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
                    Config.isBuilderDismissOnCompletion()
            );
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

    public Direction getFacing() {
        return facing;
    }

    public MirrorMode getMirrorMode() {
        return mirrorMode;
    }

    public TerrainPolicy getTerrainPolicy() {
        return terrainPolicy;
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

    public int getCursorIndex() {
        return cursorIndex;
    }

    @Nullable
    public BlockPos getCurrentTargetPos() {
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
    public String getLastFailureReason() {
        return lastFailureReason;
    }
}
