package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.CartographyTableBlock;
import net.minecraft.world.level.block.CauldronBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.LoomBlock;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Spawns role-appropriate resident and guard NPCs upon building completion, respecting
 * settlement tier resident caps and extracting workstation/bed/lit-area/patrol routine targets.
 */
public final class SettlementPopulationCoordinator {

    public record BuildingPoints(
            BlockPos homePos,
            @Nullable BlockPos bedPos,
            @Nullable BlockPos workstationPos,
            @Nullable BlockPos litGatherPos,
            List<BlockPos> patrolWaypoints
    ) {
        public BuildingPoints {
            homePos = Objects.requireNonNull(homePos, "homePos").immutable();
            bedPos = bedPos != null ? bedPos.immutable() : null;
            workstationPos = workstationPos != null ? workstationPos.immutable() : null;
            litGatherPos = litGatherPos != null ? litGatherPos.immutable() : null;
            patrolWaypoints = patrolWaypoints == null ? List.of() : List.copyOf(patrolWaypoints);
        }
    }

    private SettlementPopulationCoordinator() {
    }

    /**
     * Spawns themed resident and/or guard NPCs for a newly completed Construction Controller build.
     */
    public static List<SettlerNpcEntity> populateCompletedBuilding(
            ServerLevel level,
            ConstructionControllerBlockEntity controller,
            BlueprintDefinition blueprint
    ) {
        if (level == null || controller == null || blueprint == null || !Config.isAutoSpawnSettlersEnabled()) {
            return List.of();
        }
        UUID jobId = controller.getJobId();
        UUID settlementId = controller.getSettlementId();
        if (jobId == null) {
            return List.of();
        }

        BoundingBox bounds = controller.getActiveBounds();
        if (bounds == null) {
            bounds = controller.getLastKnownBounds();
        }
        if (bounds == null) {
            bounds = new BoundingBox(controller.getBuildOrigin());
        }
        BuildingPoints points = extractPoints(
                controller.getBuildOrigin(),
                bounds,
                controller.getFacing(),
                controller.getSortedBlocks()
        );
        return populateAtPoints(level, jobId, settlementId, controller.getBlockPos(), points, blueprint);
    }

    /**
     * Spawns role-appropriate settlers for a completed city lot or standalone structure.
     */
    public static List<SettlerNpcEntity> populateCompletedLot(
            ServerLevel level,
            UUID sourceJobId,
            @Nullable UUID settlementId,
            BlockPos buildOrigin,
            BoundingBox bounds,
            Direction facing,
            BlueprintDefinition blueprint
    ) {
        if (level == null || sourceJobId == null || blueprint == null || !Config.isAutoSpawnSettlersEnabled()) {
            return List.of();
        }
        List<PlacedBlock> placed = blueprint.blocks().entrySet().stream()
                .filter(e -> !e.getValue().isAir())
                .map(e -> new PlacedBlock(e.getKey(), e.getValue()))
                .toList();
        BuildingPoints points = extractPoints(buildOrigin, bounds, facing, placed);
        return populateAtPoints(level, sourceJobId, settlementId, points.homePos(), points, blueprint);
    }

    private static List<SettlerNpcEntity> populateAtPoints(
            ServerLevel level,
            UUID sourceJobId,
            @Nullable UUID settlementId,
            BlockPos fallbackAnchor,
            BuildingPoints points,
            BlueprintDefinition blueprint
    ) {
        // Prevent duplicate spawns if this job already populated residents
        List<? extends SettlerNpcEntity> existingForJob = level.getEntities(
                CWEntities.SETTLER_NPC.get(),
                entity -> entity.isAlive() && sourceJobId.equals(entity.getSourceJobId())
        );
        if (!existingForJob.isEmpty()) {
            return List.of();
        }

        List<SettlerRole> desiredRoles = SettlerRole.recommendedSpawnRoles(blueprint);
        int spawnBudget = desiredRoles.size();
        if (settlementId != null && level.getServer() != null) {
            Optional<SettlementRecord> settlementOpt = CharterSavedData.get(level.getServer()).getById(settlementId);
            if (settlementOpt.isPresent()) {
                int maxResidents = settlementOpt.get().tier().configuredMaxResidents();
                int currentInSettlement = level.getEntities(
                        CWEntities.SETTLER_NPC.get(),
                        entity -> entity.isAlive() && settlementId.equals(entity.getSettlementId())
                ).size();
                spawnBudget = computeAllowedSpawnCount(desiredRoles.size(), currentInSettlement, maxResidents);
            }
        }
        if (spawnBudget <= 0) {
            return List.of();
        }

        BuilderNpcEntity.BlockGridView grid = BuilderNpcEntity.BlockGridView.fromLevel(level);
        List<SettlerNpcEntity> spawnedList = new ArrayList<>(spawnBudget);
        for (int i = 0; i < spawnBudget; i++) {
            SettlerRole role = desiredRoles.get(i);
            BlockPos spawnAnchor = i == 0 ? points.homePos() : fallbackAnchor;
            BlockPos spawnPos = BuilderNpcEntity.findSafePerimeterStandPos(grid, spawnAnchor)
                    .or(() -> BuilderNpcEntity.findSafePerimeterStandPos(grid, fallbackAnchor))
                    .orElse(fallbackAnchor.above());

            SettlerNpcEntity npc = CWEntities.SETTLER_NPC.get().create(level);
            if (npc == null) {
                continue;
            }
            npc.moveTo(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D, 0.0F, 0.0F);
            npc.configureHomeAssignment(role, settlementId, sourceJobId, points);
            level.addFreshEntity(npc);
            spawnedList.add(npc);
        }
        return List.copyOf(spawnedList);
    }

    public static int computeAllowedSpawnCount(int desiredCount, int existingInSettlement, int maxResidentsForTier) {
        if (desiredCount <= 0 || maxResidentsForTier <= 0) {
            return 0;
        }
        int remaining = Math.max(0, maxResidentsForTier - Math.max(0, existingInSettlement));
        return Math.min(desiredCount, remaining);
    }

    /**
     * Extracts bed, workstation, lit gathering spot, home threshold, and perimeter patrol waypoints
     * from a completed building's placed block list and world bounding box.
     */
    public static BuildingPoints extractPoints(
            BlockPos buildOrigin,
            BoundingBox bounds,
            Direction facing,
            List<PlacedBlock> placedBlocks
    ) {
        Objects.requireNonNull(buildOrigin, "buildOrigin");
        Objects.requireNonNull(bounds, "bounds");
        Direction frontDir = (facing == null || facing.getAxis() == Direction.Axis.Y) ? Direction.NORTH : facing;

        BlockPos bedPos = null;
        BlockPos workstationPos = null;
        BlockPos litGatherPos = null;

        if (placedBlocks != null) {
            for (PlacedBlock placed : placedBlocks) {
                BlockState state = placed.state();
                Block block = state.getBlock();
                BlockPos worldPos = buildOrigin.offset(placed.relativePos()).immutable();

                if (block instanceof BedBlock) {
                    if (state.getValue(BedBlock.PART) == BedPart.HEAD) {
                        bedPos = worldPos;
                    } else if (bedPos == null) {
                        bedPos = worldPos;
                    }
                }

                if (workstationPos == null && isWorkstation(block)) {
                    workstationPos = worldPos;
                }

                if (litGatherPos == null && isLightBlock(block)) {
                    litGatherPos = worldPos;
                }
            }
        }

        BlockPos frontCenter = switch (frontDir) {
            case NORTH -> new BlockPos((bounds.minX() + bounds.maxX()) / 2, bounds.minY(), bounds.minZ());
            case SOUTH -> new BlockPos((bounds.minX() + bounds.maxX()) / 2, bounds.minY(), bounds.maxZ());
            case WEST -> new BlockPos(bounds.minX(), bounds.minY(), (bounds.minZ() + bounds.maxZ()) / 2);
            case EAST -> new BlockPos(bounds.maxX(), bounds.minY(), (bounds.minZ() + bounds.maxZ()) / 2);
            default -> new BlockPos((bounds.minX() + bounds.maxX()) / 2, bounds.minY(), bounds.minZ());
        };
        BlockPos homePos = frontCenter.relative(frontDir, 1).immutable();

        if (litGatherPos == null) {
            litGatherPos = homePos;
        }

        int pMinX = bounds.minX() - 2;
        int pMaxX = bounds.maxX() + 2;
        int pMinZ = bounds.minZ() - 2;
        int pMaxZ = bounds.maxZ() + 2;
        int y = bounds.minY();

        List<BlockPos> patrolWaypoints = List.of(
                homePos,
                new BlockPos(pMinX, y, pMinZ),
                new BlockPos(pMaxX, y, pMinZ),
                new BlockPos(pMaxX, y, pMaxZ),
                new BlockPos(pMinX, y, pMaxZ)
        );

        return new BuildingPoints(homePos, bedPos, workstationPos, litGatherPos, patrolWaypoints);
    }

    private static boolean isWorkstation(Block block) {
        return block instanceof CraftingTableBlock
                || block instanceof AbstractFurnaceBlock
                || block instanceof AnvilBlock
                || block instanceof GrindstoneBlock
                || block instanceof StonecutterBlock
                || block instanceof SmithingTableBlock
                || block instanceof CartographyTableBlock
                || block instanceof LoomBlock
                || block instanceof LecternBlock
                || block instanceof BrewingStandBlock
                || block instanceof ComposterBlock
                || block instanceof EnchantingTableBlock
                || block instanceof CauldronBlock
                || block == Blocks.FLETCHING_TABLE;
    }

    private static boolean isLightBlock(Block block) {
        return block instanceof LanternBlock
                || block instanceof BaseTorchBlock
                || block instanceof WallTorchBlock;
    }
}
