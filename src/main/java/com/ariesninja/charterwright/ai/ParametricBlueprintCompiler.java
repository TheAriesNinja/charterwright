package com.ariesninja.charterwright.ai;

import com.ariesninja.charterwright.ai.SemanticBuildingPlan.Opening;
import com.ariesninja.charterwright.ai.SemanticBuildingPlan.Palette;
import com.ariesninja.charterwright.ai.SemanticBuildingPlan.RoofType;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TerrainPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.StairsShape;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Deterministic parametric compiler converting a {@link SemanticBuildingPlan}
 * into a structurally valid {@link BlueprintDefinition}.
 */
public final class ParametricBlueprintCompiler {

    private static final Set<Block> UNSAFE_BLOCKS = Set.of(
            Blocks.AIR,
            Blocks.CAVE_AIR,
            Blocks.VOID_AIR,
            Blocks.WATER,
            Blocks.LAVA,
            Blocks.BEDROCK,
            Blocks.BARRIER,
            Blocks.STRUCTURE_VOID,
            Blocks.COMMAND_BLOCK,
            Blocks.CHAIN_COMMAND_BLOCK,
            Blocks.REPEATING_COMMAND_BLOCK,
            Blocks.STRUCTURE_BLOCK,
            Blocks.JIGSAW,
            Blocks.TNT,
            Blocks.NETHER_PORTAL,
            Blocks.END_PORTAL,
            Blocks.END_PORTAL_FRAME,
            Blocks.END_GATEWAY
    );

    private ParametricBlueprintCompiler() {}

    /**
     * Compiles a {@link SemanticBuildingPlan} into an immutable {@link BlueprintDefinition}
     * facing {@link Direction#NORTH} with {@link TerrainPolicy#SURFACE_CLEARING} and
     * {@link FoundationMode#PERIMETER_ONLY}.
     */
    public static BlueprintDefinition compile(ResourceLocation id, SemanticBuildingPlan plan) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(plan, "plan");

        Palette palette = plan.palette();
        BlockState foundationState = resolveSafeSolidBlock(palette.foundation(), Blocks.COBBLESTONE).defaultBlockState();
        BlockState wallState = resolveSafeSolidBlock(palette.wall(), Blocks.OAK_PLANKS).defaultBlockState();
        BlockState trimState = resolvePillarOrSolid(resolveSafeSolidBlock(palette.trim(), Blocks.OAK_LOG));
        BlockState floorState = resolveSafeSolidBlock(palette.floor(), Blocks.OAK_PLANKS).defaultBlockState();

        Block roofRaw = resolveSafeSolidBlock(palette.roof(), Blocks.OAK_STAIRS);
        Block roofStairs = resolveMatchingStairs(palette.roof(), roofRaw, Blocks.OAK_STAIRS);
        Block roofSlab = resolveMatchingSlab(palette.roof(), roofRaw, Blocks.OAK_SLAB);
        Block doorBlock = resolveMatchingDoor(palette.wall(), palette.trim());

        int overhang = plan.roofType() == RoofType.FLAT ? 0 : plan.roofOverhang();
        int wallMinX = overhang;
        int wallMaxX = overhang + plan.width() - 1;
        int wallMinZ = overhang;
        int wallMaxZ = overhang + plan.length() - 1;
        int totalW = plan.width() + 2 * overhang;
        int totalL = plan.length() + 2 * overhang;

        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();

        // 1. Foundation & ground floor (y = 0)
        for (int x = wallMinX; x <= wallMaxX; x++) {
            for (int z = wallMinZ; z <= wallMaxZ; z++) {
                boolean perimeter = x == wallMinX || x == wallMaxX || z == wallMinZ || z == wallMaxZ;
                blocks.put(new BlockPos(x, 0, z), perimeter ? foundationState : floorState);
            }
        }

        boolean multiStory = plan.floors() > 1;
        int ladderX = wallMaxX - 1;
        int ladderZ = wallMaxZ - 1;
        BlockState ladderState = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH);

        // 2. Multi-story walls, corner trim pillars, windows, floor separators, and lighting
        for (int f = 0; f < plan.floors(); f++) {
            int wallStartY = 1 + f * plan.floorHeight();
            int wallEndY = wallStartY + plan.floorHeight() - 2;
            int deckY = wallEndY + 1;

            for (int y = wallStartY; y <= wallEndY; y++) {
                for (int x = wallMinX; x <= wallMaxX; x++) {
                    for (int z = wallMinZ; z <= wallMaxZ; z++) {
                        boolean onXEdge = x == wallMinX || x == wallMaxX;
                        boolean onZEdge = z == wallMinZ || z == wallMaxZ;
                        if (!onXEdge && !onZEdge) {
                            continue;
                        }
                        boolean isCorner = onXEdge && onZEdge;
                        blocks.put(new BlockPos(x, y, z), isCorner ? trimState : wallState);
                    }
                }
            }

            // Inter-floor deck / top wall plate at deckY
            for (int x = wallMinX; x <= wallMaxX; x++) {
                for (int z = wallMinZ; z <= wallMaxZ; z++) {
                    boolean onXEdge = x == wallMinX || x == wallMaxX;
                    boolean onZEdge = z == wallMinZ || z == wallMaxZ;
                    boolean isCorner = onXEdge && onZEdge;
                    if (isCorner) {
                        blocks.put(new BlockPos(x, deckY, z), trimState);
                    } else if (onXEdge || onZEdge) {
                        blocks.put(new BlockPos(x, deckY, z), wallState);
                    } else if (f < plan.floors() - 1) {
                        if (x == ladderX && z == ladderZ) {
                            blocks.put(new BlockPos(x, deckY, z), ladderState);
                        } else {
                            blocks.put(new BlockPos(x, deckY, z), floorState);
                        }
                    }
                }
            }

            // Windows on side & rear walls (plus front flanking windows if wide enough)
            int windowY = Math.min(wallStartY + 1, wallEndY);
            placeFloorWindows(blocks, wallMinX, wallMaxX, wallMinZ, wallMaxZ, windowY, plan.width(), plan.length());

            // Interior lighting on every floor
            placeFloorLighting(blocks, wallMinX, wallMaxX, wallMinZ, wallMaxZ, wallStartY, plan.interiorFeatures());

            // Ladder shaft for multi-story buildings
            if (multiStory && f < plan.floors() - 1) {
                for (int y = wallStartY; y <= wallEndY; y++) {
                    blocks.put(new BlockPos(ladderX, y, ladderZ), ladderState);
                }
                blocks.put(new BlockPos(ladderX, deckY + 1, ladderZ), ladderState);
            }
        }

        // 3. Front door on north face (z = wallMinZ), floor 0, centered on X
        int doorX = wallMinX + plan.width() / 2;
        boolean doubleDoor = requestsDoubleDoor(plan.openings()) && plan.width() >= 7;
        placeDoorPair(blocks, doorBlock, doorX, 1, wallMinZ, Direction.NORTH, DoorHingeSide.LEFT);
        if (doubleDoor && doorX + 1 < wallMaxX) {
            placeDoorPair(blocks, doorBlock, doorX + 1, 1, wallMinZ, Direction.NORTH, DoorHingeSide.RIGHT);
        }

        // 4. Roof
        int roofBaseY = plan.floors() * plan.floorHeight();
        buildRoof(blocks, plan, wallMinX, wallMaxX, wallMinZ, wallMaxZ, totalW, totalL,
                roofBaseY, overhang, wallState, roofStairs, roofSlab);

        // 5. Compute tight bounds from placed blocks (guaranteed >= 1 per axis and non-negative)
        int maxX = 0;
        int maxY = 0;
        int maxZ = 0;
        for (BlockPos pos : blocks.keySet()) {
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }

        Vec3i size = new Vec3i(maxX + 1, maxY + 1, maxZ + 1);
        BlockPos anchorOffset = new BlockPos(totalW / 2, 0, totalL / 2);

        Map<String, List<BlockPos>> markers = Map.of(
                "entrance", List.of(new BlockPos(doorX, 1, wallMinZ)),
                "foundation_post", List.of(
                        new BlockPos(wallMinX, 0, wallMinZ),
                        new BlockPos(wallMaxX, 0, wallMinZ),
                        new BlockPos(wallMinX, 0, wallMaxZ),
                        new BlockPos(wallMaxX, 0, wallMaxZ)
                )
        );

        return new BlueprintDefinition(
                id,
                plan.displayName(),
                plan.style(),
                size,
                anchorOffset,
                Direction.NORTH,
                TerrainPolicy.SURFACE_CLEARING,
                FoundationMode.PERIMETER_ONLY,
                blocks,
                markers
        );
    }

    private static void placeDoorPair(
            Map<BlockPos, BlockState> blocks,
            Block doorBlock,
            int x,
            int bottomY,
            int z,
            Direction facing,
            DoorHingeSide hinge
    ) {
        BlockState lower = doorBlock.defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
                .setValue(DoorBlock.HINGE, hinge)
                .setValue(DoorBlock.OPEN, false);
        BlockState upper = doorBlock.defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)
                .setValue(DoorBlock.HINGE, hinge)
                .setValue(DoorBlock.OPEN, false);
        blocks.put(new BlockPos(x, bottomY, z), lower);
        blocks.put(new BlockPos(x, bottomY + 1, z), upper);
    }

    private static void placeFloorWindows(
            Map<BlockPos, BlockState> blocks,
            int wallMinX,
            int wallMaxX,
            int wallMinZ,
            int wallMaxZ,
            int windowY,
            int width,
            int length
    ) {
        BlockState pane = Blocks.GLASS_PANE.defaultBlockState();
        int centerZ = wallMinZ + length / 2;
        int centerX = wallMinX + width / 2;

        // Left & Right side walls
        blocks.put(new BlockPos(wallMinX, windowY, centerZ), pane);
        blocks.put(new BlockPos(wallMaxX, windowY, centerZ), pane);
        if (length >= 9) {
            blocks.put(new BlockPos(wallMinX, windowY, centerZ - 2), pane);
            blocks.put(new BlockPos(wallMinX, windowY, centerZ + 2), pane);
            blocks.put(new BlockPos(wallMaxX, windowY, centerZ - 2), pane);
            blocks.put(new BlockPos(wallMaxX, windowY, centerZ + 2), pane);
        }

        // Rear wall
        blocks.put(new BlockPos(centerX, windowY, wallMaxZ), pane);
        if (width >= 7) {
            blocks.put(new BlockPos(wallMinX + 2, windowY, wallMaxZ), pane);
            blocks.put(new BlockPos(wallMaxX - 2, windowY, wallMaxZ), pane);
        }

        // Front wall flanking windows (skip door columns)
        if (width >= 7 && windowY > 2) {
            blocks.put(new BlockPos(centerX, windowY, wallMinZ), pane);
        }
        if (width >= 9) {
            blocks.put(new BlockPos(wallMinX + 1, windowY, wallMinZ), pane);
            blocks.put(new BlockPos(wallMaxX - 1, windowY, wallMinZ), pane);
        }
    }

    private static void placeFloorLighting(
            Map<BlockPos, BlockState> blocks,
            int wallMinX,
            int wallMaxX,
            int wallMinZ,
            int wallMaxZ,
            int floorInteriorY,
            List<String> interiorFeatures
    ) {
        boolean useLantern = interiorFeatures.stream()
                .anyMatch(f -> f.contains("lantern"));
        BlockState lightState = useLantern
                ? Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false)
                : Blocks.TORCH.defaultBlockState();

        BlockPos frontLeft = new BlockPos(wallMinX + 1, floorInteriorY, wallMinZ + 1);
        BlockPos backRight = new BlockPos(wallMaxX - 1, floorInteriorY, wallMaxZ - 1);
        blocks.putIfAbsent(frontLeft, lightState);
        if (!blocks.containsKey(backRight)) {
            blocks.put(backRight, lightState);
        } else {
            blocks.putIfAbsent(new BlockPos(wallMinX + 1, floorInteriorY, wallMaxZ - 1), lightState);
        }
    }

    private static void buildRoof(
            Map<BlockPos, BlockState> blocks,
            SemanticBuildingPlan plan,
            int wallMinX,
            int wallMaxX,
            int wallMinZ,
            int wallMaxZ,
            int totalW,
            int totalL,
            int roofBaseY,
            int overhang,
            BlockState wallState,
            Block roofStairs,
            Block roofSlab
    ) {
        BlockState slabBottom = roofSlab.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        RoofType roofType = plan.roofType();

        switch (roofType) {
            case FLAT -> {
                for (int x = wallMinX; x <= wallMaxX; x++) {
                    for (int z = wallMinZ; z <= wallMaxZ; z++) {
                        boolean perimeter = x == wallMinX || x == wallMaxX || z == wallMinZ || z == wallMaxZ;
                        blocks.put(new BlockPos(x, roofBaseY, z), perimeter ? wallState : slabBottom);
                        if (perimeter) {
                            blocks.put(new BlockPos(x, roofBaseY + 1, z), slabBottom);
                        }
                    }
                }
            }
            case SHED -> {
                int steps = Math.min(totalW, Math.max(1, plan.roofPitch() + 2));
                for (int z = 0; z < totalL; z++) {
                    for (int x = 0; x < totalW; x++) {
                        int rise = (x * steps) / Math.max(1, totalW);
                        int y = roofBaseY + rise;
                        blocks.put(new BlockPos(x, y, z), stair(roofStairs, Direction.EAST));
                    }
                }
            }
            case HIP, PYRAMID -> {
                int maxSteps = Math.min((Math.min(totalW, totalL) + 1) / 2, Math.max(2, plan.roofPitch() + 2));
                for (int step = 0; step < maxSteps; step++) {
                    int minX = step;
                    int maxX = totalW - 1 - step;
                    int minZ = step;
                    int maxZ = totalL - 1 - step;
                    if (minX > maxX || minZ > maxZ) {
                        break;
                    }
                    int y = roofBaseY + step;
                    if (minX == maxX || minZ == maxZ || step == maxSteps - 1) {
                        for (int x = minX; x <= maxX; x++) {
                            for (int z = minZ; z <= maxZ; z++) {
                                blocks.put(new BlockPos(x, y, z), slabBottom);
                            }
                        }
                        break;
                    }
                    for (int x = minX; x <= maxX; x++) {
                        blocks.put(new BlockPos(x, y, minZ), stair(roofStairs, Direction.SOUTH));
                        blocks.put(new BlockPos(x, y, maxZ), stair(roofStairs, Direction.NORTH));
                    }
                    for (int z = minZ + 1; z < maxZ; z++) {
                        blocks.put(new BlockPos(minX, y, z), stair(roofStairs, Direction.EAST));
                        blocks.put(new BlockPos(maxX, y, z), stair(roofStairs, Direction.WEST));
                    }
                }
            }
            case GABLE -> {
                int halfSpan = (totalW + 1) / 2;
                int maxSteps = Math.min(halfSpan, Math.max(2, plan.roofPitch() + 2));
                for (int step = 0; step < maxSteps; step++) {
                    int leftX = step;
                    int rightX = totalW - 1 - step;
                    int y = roofBaseY + step;

                    if (leftX > rightX) {
                        break;
                    }
                    if (leftX == rightX) {
                        for (int z = 0; z < totalL; z++) {
                            blocks.put(new BlockPos(leftX, y, z), slabBottom);
                        }
                        break;
                    }

                    // Gable end-wall infill on front/rear wall lines
                    if (step > 0) {
                        for (int x = Math.max(wallMinX, leftX + 1); x <= Math.min(wallMaxX, rightX - 1); x++) {
                            blocks.put(new BlockPos(x, y, wallMinZ), wallState);
                            blocks.put(new BlockPos(x, y, wallMaxZ), wallState);
                        }
                    }

                    if (step == maxSteps - 1 && rightX - leftX >= 1) {
                        for (int x = leftX; x <= rightX; x++) {
                            for (int z = 0; z < totalL; z++) {
                                blocks.put(new BlockPos(x, y, z), slabBottom);
                            }
                        }
                        break;
                    }

                    for (int z = 0; z < totalL; z++) {
                        blocks.put(new BlockPos(leftX, y, z), stair(roofStairs, Direction.EAST));
                        blocks.put(new BlockPos(rightX, y, z), stair(roofStairs, Direction.WEST));
                    }
                }
            }
        }
    }

    private static BlockState stair(Block stairsBlock, Direction facing) {
        return stairsBlock.defaultBlockState()
                .setValue(StairBlock.FACING, facing)
                .setValue(StairBlock.HALF, Half.BOTTOM)
                .setValue(StairBlock.SHAPE, StairsShape.STRAIGHT);
    }

    private static boolean requestsDoubleDoor(List<Opening> openings) {
        for (Opening opening : openings) {
            if ((opening.type().contains("double") || opening.count() >= 2)
                    && opening.type().contains("door")
                    && "front".equals(opening.side())) {
                return true;
            }
        }
        return false;
    }

    private static BlockState resolvePillarOrSolid(Block block) {
        BlockState state = block.defaultBlockState();
        if (block instanceof RotatedPillarBlock && state.hasProperty(RotatedPillarBlock.AXIS)) {
            return state.setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
        }
        return state;
    }

    static Block resolveSafeSolidBlock(@Nullable String rawToken, Block fallback) {
        if (rawToken == null || rawToken.isBlank()) {
            return fallback;
        }
        String normalized = rawToken.trim().toLowerCase(Locale.ROOT);
        ResourceLocation loc = normalized.contains(":")
                ? ResourceLocation.tryParse(normalized)
                : ResourceLocation.fromNamespaceAndPath("minecraft", normalized);
        if (loc == null || !BuiltInRegistries.BLOCK.containsKey(loc)) {
            return fallback;
        }
        Block block = BuiltInRegistries.BLOCK.get(loc);
        if (!isSafeArchitecturalBlock(block)) {
            return fallback;
        }
        return block;
    }

    private static boolean isSafeArchitecturalBlock(Block block) {
        if (block == null || UNSAFE_BLOCKS.contains(block) || block instanceof EntityBlock) {
            return false;
        }
        BlockState state = block.defaultBlockState();
        return state.getFluidState().isEmpty() && state.blocksMotion();
    }

    private static Block resolveMatchingStairs(String token, Block resolvedRoof, Block fallback) {
        if (resolvedRoof instanceof StairBlock) {
            return resolvedRoof;
        }
        String base = extractMaterialFamily(token);
        if (base != null) {
            Block candidate = resolveSafeSolidBlock(base + "_stairs", Blocks.AIR);
            if (candidate instanceof StairBlock) {
                return candidate;
            }
        }
        return fallback;
    }

    private static Block resolveMatchingSlab(String token, Block resolvedRoof, Block fallback) {
        if (resolvedRoof instanceof SlabBlock) {
            return resolvedRoof;
        }
        String base = extractMaterialFamily(token);
        if (base != null) {
            Block candidate = resolveSafeSolidBlock(base + "_slab", Blocks.AIR);
            if (candidate instanceof SlabBlock) {
                return candidate;
            }
        }
        return fallback;
    }

    private static Block resolveMatchingDoor(String wallToken, String trimToken) {
        for (String token : List.of(wallToken, trimToken)) {
            String family = extractMaterialFamily(token);
            if (family != null) {
                Block candidate = resolveSafeSolidBlock(family + "_door", Blocks.AIR);
                if (candidate instanceof DoorBlock) {
                    return candidate;
                }
            }
        }
        return Blocks.OAK_DOOR;
    }

    @Nullable
    private static String extractMaterialFamily(@Nullable String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String name = token.trim().toLowerCase(Locale.ROOT);
        int colon = name.indexOf(':');
        if (colon >= 0) {
            name = name.substring(colon + 1);
        }
        for (String suffix : List.of("_planks", "_stairs", "_slab", "_log", "_wood", "_bricks", "_brick")) {
            if (name.endsWith(suffix)) {
                String prefix = name.substring(0, name.length() - suffix.length());
                if ("stone".equals(prefix) && suffix.startsWith("_brick")) {
                    return "stone_brick";
                }
                return prefix;
            }
        }
        return name;
    }
}
