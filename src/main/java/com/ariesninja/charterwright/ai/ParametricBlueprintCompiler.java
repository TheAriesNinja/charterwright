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
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.BlastFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.CartographyTableBlock;
import net.minecraft.world.level.block.CauldronBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.LoomBlock;
import net.minecraft.world.level.block.PressurePlateBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SmokerBlock;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.StairsShape;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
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

    public static final int MIN_INTERIOR_FURNISHINGS = 4;

    private enum InteriorTheme {
        APOTHECARY,
        FORGE,
        LIBRARY,
        TAVERN,
        KEEP_BARRACKS,
        HOUSE;

        static InteriorTheme detect(@Nullable String hint, @Nullable String displayName, @Nullable String style, @Nullable List<String> features) {
            StringBuilder sb = new StringBuilder();
            if (hint != null) sb.append(hint).append(' ');
            if (displayName != null) sb.append(displayName).append(' ');
            if (style != null) sb.append(style).append(' ');
            if (features != null) {
                for (String f : features) {
                    if (f != null) sb.append(f).append(' ');
                }
            }
            String text = sb.toString().toLowerCase(Locale.ROOT);
            if (text.contains("apothecary") || text.contains("alchemy") || text.contains("alchemist")
                    || text.contains("potion") || text.contains("brewing")) {
                return APOTHECARY;
            }
            if (text.contains("forge") || text.contains("blacksmith") || text.contains("smithy")
                    || text.contains("foundry") || text.contains("anvil") || text.contains("blast_furnace")) {
                return FORGE;
            }
            if (text.contains("library") || text.contains("archive") || text.contains("scribe")
                    || text.contains("study") || text.contains("lectern") || text.contains("bookshelf")) {
                return LIBRARY;
            }
            if (text.contains("tavern") || text.contains("inn") || text.contains("pub") || text.contains("bakery")) {
                return TAVERN;
            }
            if (text.contains("barracks") || text.contains("guard") || text.contains("watchpost")
                    || text.contains("keep") || text.contains("castle") || text.contains("fort")) {
                return KEEP_BARRACKS;
            }
            return HOUSE;
        }
    }

    /**
     * Compiles a {@link SemanticBuildingPlan} into an immutable {@link BlueprintDefinition}
     * facing {@link Direction#NORTH} with {@link TerrainPolicy#SURFACE_CLEARING} and
     * {@link FoundationMode#PERIMETER_ONLY}.
     */
    public static BlueprintDefinition compile(ResourceLocation id, SemanticBuildingPlan plan) {
        return compile(id, plan, null);
    }

    public static BlueprintDefinition compile(
            ResourceLocation id,
            SemanticBuildingPlan plan,
            @Nullable String promptHint
    ) {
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

        // 3B. Pass-2 interior furnishings (tables, seating, workstations, beds, storage, lighting)
        InteriorTheme theme = InteriorTheme.detect(promptHint, plan.displayName(), plan.style(), plan.interiorFeatures());
        for (int f = 0; f < plan.floors(); f++) {
            int wallStartY = 1 + f * plan.floorHeight();
            int wallEndY = wallStartY + plan.floorHeight() - 2;
            Set<BlockPos> reservedFloorClearance = collectFloorClearance(
                    f, wallStartY, wallMinZ, doorX, doubleDoor, multiStory, f < plan.floors() - 1, ladderX, ladderZ);
            partitionInteriorRooms(
                    blocks, wallState,
                    wallMinX, wallMaxX, wallMinZ, wallMaxZ,
                    wallStartY, wallEndY, f, doorX, doubleDoor,
                    multiStory && f < plan.floors() - 1, ladderX, ladderZ,
                    reservedFloorClearance);
            furnishFloor(blocks, theme, plan.interiorFeatures(),
                    wallMinX, wallMaxX, wallMinZ, wallMaxZ, wallStartY, wallEndY, f, reservedFloorClearance);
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

        BlueprintDefinition compiled = new BlueprintDefinition(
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
        return ensureMinimumInteriorFurnishings(compiled, promptHint);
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
        boolean explicitTorches = interiorFeatures.stream()
                .anyMatch(f -> f.contains("torch") && !f.contains("lantern"));
        BlockState lightState = explicitTorches
                ? Blocks.TORCH.defaultBlockState()
                : Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false);

        BlockPos frontLeft = new BlockPos(wallMinX + 1, floorInteriorY, wallMinZ + 1);
        BlockPos backRight = new BlockPos(wallMaxX - 1, floorInteriorY, wallMaxZ - 1);
        blocks.putIfAbsent(frontLeft, lightState);
        if (!blocks.containsKey(backRight)) {
            blocks.put(backRight, lightState);
        } else {
            blocks.putIfAbsent(new BlockPos(wallMinX + 1, floorInteriorY, wallMaxZ - 1), lightState);
        }
    }

    private static Set<BlockPos> collectFloorClearance(
            int floorIdx,
            int floorY,
            int wallMinZ,
            int doorX,
            boolean doubleDoor,
            boolean multiStory,
            boolean hasUpperLadder,
            int ladderX,
            int ladderZ
    ) {
        Set<BlockPos> reserved = new HashSet<>();
        if (floorIdx == 0) {
            // Leave doorway interior threshold and 2 tiles inward clear
            reserved.add(new BlockPos(doorX, floorY, wallMinZ + 1));
            reserved.add(new BlockPos(doorX, floorY, wallMinZ + 2));
            if (doubleDoor) {
                reserved.add(new BlockPos(doorX + 1, floorY, wallMinZ + 1));
                reserved.add(new BlockPos(doorX + 1, floorY, wallMinZ + 2));
            }
        }
        if (multiStory) {
            reserved.add(new BlockPos(ladderX, floorY, ladderZ));
            reserved.add(new BlockPos(ladderX - 1, floorY, ladderZ));
            reserved.add(new BlockPos(ladderX, floorY, ladderZ - 1));
            if (hasUpperLadder) {
                reserved.add(new BlockPos(ladderX, floorY + 1, ladderZ));
            }
        }
        return reserved;
    }

    /**
     * Subdivides medium and large building interiors (width >= 9 or length >= 9) into distinct
     * rooms joined by 2-tall interior doorways while keeping exterior doors and ladder shafts unobstructed.
     */
    private static void partitionInteriorRooms(
            Map<BlockPos, BlockState> blocks,
            BlockState wallState,
            int wallMinX,
            int wallMaxX,
            int wallMinZ,
            int wallMaxZ,
            int floorY,
            int wallEndY,
            int floorIdx,
            int doorX,
            boolean doubleDoor,
            boolean hasUpperLadder,
            int ladderX,
            int ladderZ,
            Set<BlockPos> reserved
    ) {
        int inMinX = wallMinX + 1;
        int inMaxX = wallMaxX - 1;
        int inMinZ = wallMinZ + 1;
        int inMaxZ = wallMaxZ - 1;
        int inW = inMaxX - inMinX + 1;
        int inL = inMaxZ - inMinZ + 1;
        if (inW < 7 && inL < 7) {
            return;
        }

        int partX = -1;
        if (inW >= 7) {
            int candidateX = wallMinX + ((wallMaxX - wallMinX + 1) / 2);
            if (floorIdx == 0 && (candidateX == doorX || (doubleDoor && candidateX == doorX + 1))) {
                candidateX = (candidateX - 1 > inMinX + 1) ? candidateX - 1 : candidateX + 1;
            }
            if (hasUpperLadder && candidateX == ladderX) {
                candidateX--;
            }
            if (candidateX >= inMinX + 2 && candidateX <= inMaxX - 2) {
                partX = candidateX;
                int doorwayZ = inMinZ + inL / 2;
                if (hasUpperLadder && doorwayZ == ladderZ) {
                    doorwayZ = Math.max(inMinZ + 1, doorwayZ - 1);
                }
                for (int z = inMinZ; z <= inMaxZ; z++) {
                    for (int y = floorY; y <= wallEndY; y++) {
                        BlockPos pos = new BlockPos(partX, y, z);
                        if (z == doorwayZ && y <= floorY + 1) {
                            reserved.add(pos);
                            continue;
                        }
                        if (reserved.contains(pos) || blocks.containsKey(pos)) {
                            continue;
                        }
                        blocks.put(pos, wallState);
                        reserved.add(pos);
                    }
                }
                reserved.add(new BlockPos(partX - 1, floorY, doorwayZ));
                reserved.add(new BlockPos(partX + 1, floorY, doorwayZ));
            }
        }

        if (inL >= 7) {
            int candidateZ = wallMinZ + ((wallMaxZ - wallMinZ + 1) / 2);
            if (floorIdx == 0 && candidateZ <= wallMinZ + 2) {
                candidateZ = wallMinZ + 3;
            }
            if (hasUpperLadder && candidateZ == ladderZ) {
                candidateZ--;
            }
            if (candidateZ >= inMinZ + 2 && candidateZ <= inMaxZ - 2) {
                int spanStartX = (partX > 0) ? (partX + 1) : inMinX;
                int spanEndX = inMaxX;
                if (spanEndX - spanStartX >= 2) {
                    int doorwayX = spanStartX + (spanEndX - spanStartX) / 2;
                    for (int x = spanStartX; x <= spanEndX; x++) {
                        for (int y = floorY; y <= wallEndY; y++) {
                            BlockPos pos = new BlockPos(x, y, candidateZ);
                            if (x == doorwayX && y <= floorY + 1) {
                                reserved.add(pos);
                                continue;
                            }
                            if (reserved.contains(pos) || blocks.containsKey(pos)) {
                                continue;
                            }
                            blocks.put(pos, wallState);
                            reserved.add(pos);
                        }
                    }
                    reserved.add(new BlockPos(doorwayX, floorY, candidateZ - 1));
                    reserved.add(new BlockPos(doorwayX, floorY, candidateZ + 1));
                }
            }
        }
    }

    private static void furnishFloor(
            Map<BlockPos, BlockState> blocks,
            InteriorTheme theme,
            List<String> features,
            int wallMinX,
            int wallMaxX,
            int wallMinZ,
            int wallMaxZ,
            int floorY,
            int wallEndY,
            int floorIdx,
            Set<BlockPos> reserved
    ) {
        int inMinX = wallMinX + 1;
        int inMaxX = wallMaxX - 1;
        int inMinZ = wallMinZ + 1;
        int inMaxZ = wallMaxZ - 1;
        if (inMinX > inMaxX || inMinZ > inMaxZ) {
            return;
        }
        boolean hasHeadroom = wallEndY >= floorY + 1;
        boolean explicitTorches = features.stream().anyMatch(f -> f.contains("torch"));

        // Ensure crisp lighting at opposing floor corners
        BlockState lantern = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false);
        placeInteriorProp(blocks, new BlockPos(inMinX, floorY, inMaxZ), lantern, reserved);
        if (inMaxX - inMinX >= 4) {
            placeInteriorProp(blocks, new BlockPos(inMaxX, floorY, inMinZ), lantern, reserved);
        }

        // Build theme-specific workstations & storage along interior walls (safe from doorway)
        List<BlockState> themeStations = stationsForTheme(theme, features);
        List<BlockPos> backWallSlots = new ArrayList<>();
        for (int x = inMinX + 1; x <= inMaxX - 1; x++) {
            backWallSlots.add(new BlockPos(x, floorY, inMaxZ));
        }
        for (int z = inMaxZ - 1; z >= inMinZ + 1; z--) {
            backWallSlots.add(new BlockPos(inMaxX, floorY, z));
        }
        for (int z = inMinZ + 1; z <= inMaxZ - 1; z++) {
            backWallSlots.add(new BlockPos(inMinX, floorY, z));
        }

        int stationIdx = 0;
        for (BlockPos slot : backWallSlots) {
            if (stationIdx >= themeStations.size()) {
                break;
            }
            if (placeInteriorProp(blocks, slot, themeStations.get(stationIdx), reserved)) {
                if (hasHeadroom && stationIdx == 0 && !(themeStations.get(stationIdx).getBlock() instanceof BrewingStandBlock)) {
                    blocks.putIfAbsent(slot.above(), explicitTorches
                            ? Blocks.TORCH.defaultBlockState()
                            : lantern);
                }
                stationIdx++;
            }
        }

        // Center rug, table & dual facing seats when room interior is >= 5x5
        int midX = (inMinX + inMaxX) / 2;
        int midZ = (inMinZ + inMaxZ) / 2;
        Block carpetBlock = carpetForTheme(theme);
        if (inMaxX - inMinX >= 4 && inMaxZ - inMinZ >= 4) {
            BlockPos tableBase = new BlockPos(midX, floorY, midZ);
            if (!reserved.contains(tableBase) && !blocks.containsKey(tableBase)) {
                blocks.put(tableBase, Blocks.OAK_FENCE.defaultBlockState());
                if (hasHeadroom) {
                    blocks.putIfAbsent(tableBase.above(), Blocks.OAK_PRESSURE_PLATE.defaultBlockState());
                }
                BlockPos westChair = new BlockPos(midX - 1, floorY, midZ);
                placeInteriorProp(blocks, westChair, stair(Blocks.OAK_STAIRS, Direction.EAST), reserved);
                BlockPos eastChair = new BlockPos(midX + 1, floorY, midZ);
                if (!placeInteriorProp(blocks, eastChair, stair(Blocks.OAK_STAIRS, Direction.WEST), reserved)) {
                    placeInteriorProp(blocks, new BlockPos(midX, floorY, midZ + 1), carpetBlock.defaultBlockState(), reserved);
                }
                // Runner carpets framing the central seating area without obstructing entry
                placeInteriorProp(blocks, new BlockPos(midX, floorY, midZ + 1), carpetBlock.defaultBlockState(), reserved);
                if (inMaxZ - inMinZ >= 6) {
                    placeInteriorProp(blocks, new BlockPos(midX, floorY, midZ - 1), carpetBlock.defaultBlockState(), reserved);
                    placeInteriorProp(blocks, new BlockPos(midX - 1, floorY, midZ + 1), carpetBlock.defaultBlockState(), reserved);
                    placeInteriorProp(blocks, new BlockPos(midX + 1, floorY, midZ + 1), carpetBlock.defaultBlockState(), reserved);
                }
            }
        } else if (inMaxX - inMinX >= 2 && inMaxZ - inMinZ >= 2) {
            // Compact rug accent inside smaller huts
            placeInteriorProp(blocks, new BlockPos(midX, floorY, Math.min(inMaxZ - 1, midZ + 1)), carpetBlock.defaultBlockState(), reserved);
        }

        // Paired bed on upper floor or residential/tavern/barracks ground floor when space permits
        if (floorIdx == 1 || theme == InteriorTheme.HOUSE || theme == InteriorTheme.KEEP_BARRACKS || theme == InteriorTheme.TAVERN) {
            Block bedBlock = theme == InteriorTheme.KEEP_BARRACKS ? Blocks.BLUE_BED : Blocks.RED_BED;
            placePairedBed(blocks, bedBlock, inMinX, inMaxX, inMinZ, inMaxZ, floorY, reserved);
        }

        // Warm interior flower pot accent in front corner when space allows
        if (inMaxX - inMinX >= 4 || features.stream().anyMatch(f -> f.contains("flower") || f.contains("pot"))) {
            placeInteriorProp(blocks, new BlockPos(inMinX, floorY, inMinZ), Blocks.FLOWER_POT.defaultBlockState(), reserved);
        }
    }

    private static List<BlockState> stationsForTheme(InteriorTheme theme, List<String> features) {
        List<BlockState> list = new ArrayList<>();
        switch (theme) {
            case APOTHECARY -> {
                list.add(Blocks.CRAFTING_TABLE.defaultBlockState());
                list.add(Blocks.BREWING_STAND.defaultBlockState());
                list.add(Blocks.CAULDRON.defaultBlockState());
                list.add(Blocks.BOOKSHELF.defaultBlockState());
                list.add(Blocks.CHEST.defaultBlockState()
                        .setValue(ChestBlock.FACING, Direction.NORTH)
                        .setValue(ChestBlock.TYPE, ChestType.SINGLE));
                list.add(Blocks.BARREL.defaultBlockState());
                list.add(Blocks.BOOKSHELF.defaultBlockState());
                list.add(Blocks.FLOWER_POT.defaultBlockState());
            }
            case FORGE -> {
                list.add(Blocks.BLAST_FURNACE.defaultBlockState().setValue(BlastFurnaceBlock.FACING, Direction.NORTH));
                list.add(Blocks.ANVIL.defaultBlockState());
                list.add(Blocks.SMITHING_TABLE.defaultBlockState());
                list.add(Blocks.GRINDSTONE.defaultBlockState()
                        .setValue(GrindstoneBlock.FACE, AttachFace.FLOOR)
                        .setValue(GrindstoneBlock.FACING, Direction.NORTH));
                list.add(Blocks.CAULDRON.defaultBlockState());
                list.add(Blocks.CHEST.defaultBlockState()
                        .setValue(ChestBlock.FACING, Direction.NORTH)
                        .setValue(ChestBlock.TYPE, ChestType.SINGLE));
                list.add(Blocks.BARREL.defaultBlockState());
                list.add(Blocks.BARREL.defaultBlockState());
            }
            case LIBRARY -> {
                list.add(Blocks.BOOKSHELF.defaultBlockState());
                list.add(Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, Direction.NORTH));
                list.add(Blocks.BOOKSHELF.defaultBlockState());
                list.add(Blocks.CARTOGRAPHY_TABLE.defaultBlockState());
                list.add(Blocks.CHEST.defaultBlockState()
                        .setValue(ChestBlock.FACING, Direction.NORTH)
                        .setValue(ChestBlock.TYPE, ChestType.SINGLE));
                list.add(Blocks.BOOKSHELF.defaultBlockState());
                list.add(Blocks.ENCHANTING_TABLE.defaultBlockState());
            }
            case TAVERN -> {
                list.add(Blocks.BARREL.defaultBlockState());
                list.add(Blocks.SMOKER.defaultBlockState().setValue(SmokerBlock.FACING, Direction.NORTH));
                list.add(Blocks.CRAFTING_TABLE.defaultBlockState());
                list.add(Blocks.BARREL.defaultBlockState());
                list.add(Blocks.CHEST.defaultBlockState()
                        .setValue(ChestBlock.FACING, Direction.NORTH)
                        .setValue(ChestBlock.TYPE, ChestType.SINGLE));
                list.add(Blocks.CAULDRON.defaultBlockState());
                list.add(Blocks.BARREL.defaultBlockState());
            }
            case KEEP_BARRACKS -> {
                list.add(Blocks.ANVIL.defaultBlockState());
                list.add(Blocks.GRINDSTONE.defaultBlockState()
                        .setValue(GrindstoneBlock.FACE, AttachFace.FLOOR)
                        .setValue(GrindstoneBlock.FACING, Direction.NORTH));
                list.add(Blocks.CRAFTING_TABLE.defaultBlockState());
                list.add(Blocks.CHEST.defaultBlockState()
                        .setValue(ChestBlock.FACING, Direction.NORTH)
                        .setValue(ChestBlock.TYPE, ChestType.SINGLE));
                list.add(Blocks.BARREL.defaultBlockState());
                list.add(Blocks.SMITHING_TABLE.defaultBlockState());
                list.add(Blocks.BARREL.defaultBlockState());
            }
            case HOUSE -> {
                list.add(Blocks.CRAFTING_TABLE.defaultBlockState());
                list.add(Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.NORTH));
                list.add(Blocks.CHEST.defaultBlockState()
                        .setValue(ChestBlock.FACING, Direction.NORTH)
                        .setValue(ChestBlock.TYPE, ChestType.SINGLE));
                list.add(Blocks.BARREL.defaultBlockState());
                list.add(Blocks.BOOKSHELF.defaultBlockState());
                list.add(Blocks.LOOM.defaultBlockState());
            }
        }
        // Honor explicit feature requests if not already present
        for (String feat : features) {
            if (feat.contains("brewing") && list.stream().noneMatch(s -> s.is(Blocks.BREWING_STAND))) {
                list.addFirst(Blocks.BREWING_STAND.defaultBlockState());
            } else if (feat.contains("bookshelf") && list.stream().noneMatch(s -> s.is(Blocks.BOOKSHELF))) {
                list.addFirst(Blocks.BOOKSHELF.defaultBlockState());
            } else if (feat.contains("anvil") && list.stream().noneMatch(s -> s.is(Blocks.ANVIL))) {
                list.addFirst(Blocks.ANVIL.defaultBlockState());
            } else if (feat.contains("lectern") && list.stream().noneMatch(s -> s.is(Blocks.LECTERN))) {
                list.addFirst(Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, Direction.NORTH));
            }
        }
        return list;
    }

    private static Block carpetForTheme(InteriorTheme theme) {
        return switch (theme) {
            case APOTHECARY -> Blocks.PURPLE_CARPET;
            case LIBRARY -> Blocks.BLUE_CARPET;
            case TAVERN -> Blocks.RED_CARPET;
            case FORGE -> Blocks.GRAY_CARPET;
            case KEEP_BARRACKS -> Blocks.BLUE_CARPET;
            case HOUSE -> Blocks.BROWN_CARPET;
        };
    }

    private static boolean placeInteriorProp(
            Map<BlockPos, BlockState> blocks,
            BlockPos pos,
            BlockState state,
            Set<BlockPos> reserved
    ) {
        if (reserved.contains(pos) || blocks.containsKey(pos)) {
            return false;
        }
        blocks.put(pos.immutable(), state);
        return true;
    }

    private static void placePairedBed(
            Map<BlockPos, BlockState> blocks,
            Block bedBlock,
            int inMinX,
            int inMaxX,
            int inMinZ,
            int inMaxZ,
            int floorY,
            Set<BlockPos> reserved
    ) {
        if (inMaxX - inMinX < 2) {
            return;
        }
        for (int z = inMaxZ - 1; z >= inMinZ + 1; z--) {
            BlockPos foot = new BlockPos(inMinX, floorY, z);
            BlockPos head = new BlockPos(inMinX + 1, floorY, z);
            if (!reserved.contains(foot) && !reserved.contains(head)
                    && !blocks.containsKey(foot) && !blocks.containsKey(head)) {
                blocks.put(foot, bedBlock.defaultBlockState()
                        .setValue(BedBlock.FACING, Direction.EAST)
                        .setValue(BedBlock.PART, BedPart.FOOT)
                        .setValue(BedBlock.OCCUPIED, false));
                blocks.put(head, bedBlock.defaultBlockState()
                        .setValue(BedBlock.FACING, Direction.EAST)
                        .setValue(BedBlock.PART, BedPart.HEAD)
                        .setValue(BedBlock.OCCUPIED, false));
                return;
            }
        }
    }

    /**
     * Counts Pass-2 lighting and interior furnishing/workstation/storage blocks inside a blueprint.
     */
    public static int countInteriorFurnishingBlocks(@Nullable BlueprintDefinition blueprint) {
        if (blueprint == null || blueprint.blocks().isEmpty()) {
            return 0;
        }
        int count = 0;
        for (Map.Entry<BlockPos, BlockState> entry : blueprint.blocks().entrySet()) {
            if (entry.getKey().getY() <= 0) {
                continue;
            }
            if (isInteriorFurnishingState(entry.getValue())) {
                count++;
            }
        }
        return count;
    }

    private static boolean isInteriorFurnishingState(@Nullable BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        Block block = state.getBlock();
        return block instanceof BedBlock
                || block instanceof ChestBlock
                || block instanceof BarrelBlock
                || block instanceof AbstractFurnaceBlock
                || block instanceof CraftingTableBlock
                || block instanceof SmithingTableBlock
                || block instanceof AnvilBlock
                || block instanceof GrindstoneBlock
                || block instanceof BrewingStandBlock
                || block instanceof CauldronBlock
                || block instanceof LecternBlock
                || block instanceof CartographyTableBlock
                || block instanceof EnchantingTableBlock
                || block instanceof LoomBlock
                || block instanceof StonecutterBlock
                || block instanceof ComposterBlock
                || state.is(Blocks.BOOKSHELF)
                || block instanceof LanternBlock
                || block instanceof BaseTorchBlock
                || block instanceof CarpetBlock
                || block instanceof FlowerPotBlock
                || block instanceof AbstractBannerBlock
                || block instanceof PressurePlateBlock
                || block instanceof FenceBlock;
    }

    public static int desiredFurnishingsForFootprint(int width, int length) {
        if (width >= 9 && length >= 9) {
            return 8;
        }
        if (width >= 7 && length >= 7) {
            return 6;
        }
        return MIN_INTERIOR_FURNISHINGS;
    }

    /**
     * Deterministic fallback post-processor ensuring AI-generated structures contain at least
     * the footprint-scaled count of doorway-safe Pass-2 interior furnishings and lighting blocks.
     */
    public static BlueprintDefinition ensureMinimumInteriorFurnishings(
            BlueprintDefinition blueprint,
            @Nullable String promptHint
    ) {
        Objects.requireNonNull(blueprint, "blueprint");
        int targetCount = desiredFurnishingsForFootprint(blueprint.size().getX(), blueprint.size().getZ());
        if (countInteriorFurnishingBlocks(blueprint) >= targetCount) {
            return blueprint;
        }
        Map<BlockPos, BlockState> mutable = new LinkedHashMap<>(blueprint.blocks());
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (Map.Entry<BlockPos, BlockState> entry : mutable.entrySet()) {
            if (entry.getKey().getY() == 0 && !entry.getValue().isAir()) {
                minX = Math.min(minX, entry.getKey().getX());
                minZ = Math.min(minZ, entry.getKey().getZ());
                maxX = Math.max(maxX, entry.getKey().getX());
                maxZ = Math.max(maxZ, entry.getKey().getZ());
            }
        }
        if (minX > maxX || minZ > maxZ) {
            return blueprint;
        }

        Set<BlockPos> reserved = new HashSet<>();
        List<BlockPos> entrances = blueprint.markers().getOrDefault("entrance", List.of());
        for (BlockPos door : entrances) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 2; dz++) {
                    reserved.add(new BlockPos(door.getX() + dx, 1, door.getZ() + dz));
                }
            }
        }
        for (Map.Entry<BlockPos, BlockState> e : mutable.entrySet()) {
            if (e.getValue().getBlock() instanceof LadderBlock) {
                BlockPos lp = e.getKey();
                reserved.add(lp);
                reserved.add(lp.west());
                reserved.add(lp.north());
            }
        }

        InteriorTheme theme = InteriorTheme.detect(promptHint, blueprint.displayName(), blueprint.category(), List.of());
        List<BlockState> fallbackProps = new ArrayList<>();
        fallbackProps.add(Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false));
        fallbackProps.addAll(stationsForTheme(theme, List.of()));
        fallbackProps.add(carpetForTheme(theme).defaultBlockState());

        fallbackProps.add(Blocks.FLOWER_POT.defaultBlockState());

        int needed = targetCount - countInteriorFurnishingBlocks(blueprint);
        int propIdx = 0;
        for (int z = minZ + 1; z <= maxZ - 1 && needed > 0 && propIdx < fallbackProps.size(); z++) {
            for (int x = minX + 1; x <= maxX - 1 && needed > 0 && propIdx < fallbackProps.size(); x++) {
                BlockPos floorSupport = new BlockPos(x, 0, z);
                BlockPos target = new BlockPos(x, 1, z);
                BlockPos head = new BlockPos(x, 2, z);
                if (mutable.containsKey(floorSupport)
                        && !mutable.containsKey(target)
                        && !mutable.containsKey(head)
                        && !reserved.contains(target)) {
                    mutable.put(target, fallbackProps.get(propIdx++));
                    needed--;
                }
            }
        }
        return new BlueprintDefinition(
                blueprint.id(),
                blueprint.displayName(),
                blueprint.category(),
                blueprint.size(),
                blueprint.anchorOffset(),
                blueprint.defaultFacing(),
                blueprint.defaultTerrainPolicy(),
                blueprint.foundationMode(),
                mutable,
                blueprint.markers()
        );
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

                    // Gable end-wall infill on front/rear wall lines (including eave base step 0)
                    for (int x = Math.max(wallMinX, leftX + 1); x <= Math.min(wallMaxX, rightX - 1); x++) {
                        blocks.putIfAbsent(new BlockPos(x, y, wallMinZ), wallState);
                        blocks.putIfAbsent(new BlockPos(x, y, wallMaxZ), wallState);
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
