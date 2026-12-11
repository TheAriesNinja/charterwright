package com.ariesninja.charterwright.city;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.registry.CWBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.StairsShape;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Provides tier-scaled dedicated Crop Farm and Cattle Farm {@link BlueprintDefinition}s
 * exclusively for City Planner generation across Outpost, Hamlet, Village, and Town tiers.
 */
public final class CityFarmPlanner {

    public static final ResourceLocation CROP_SMALL_ID =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "city_crop_farm_small");
    public static final ResourceLocation CROP_MEDIUM_ID =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "city_crop_farm_medium");
    public static final ResourceLocation CROP_LARGE_ID =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "city_crop_farm_large");

    public static final ResourceLocation CATTLE_SMALL_ID =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "city_cattle_farm_small");
    public static final ResourceLocation CATTLE_MEDIUM_ID =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "city_cattle_farm_medium");
    public static final ResourceLocation CATTLE_LARGE_ID =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "city_cattle_farm_large");

    public static final ResourceLocation UNDERGROUND_MINERAL_FARM_ID =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "city_underground_mineral_extractor");

    private static final Map<ResourceLocation, BlueprintDefinition> FARM_BLUEPRINTS;

    static {
        Map<ResourceLocation, BlueprintDefinition> built = new LinkedHashMap<>();
        built.put(CROP_SMALL_ID, buildCropFarm(CROP_SMALL_ID, "City Crop Plot", 9, 9));
        built.put(CROP_MEDIUM_ID, buildCropFarm(CROP_MEDIUM_ID, "Township Crop Farm", 11, 11));
        built.put(CROP_LARGE_ID, buildCropFarm(CROP_LARGE_ID, "Grand City Granary Farm", 13, 13));
        built.put(CATTLE_SMALL_ID, buildCattleFarm(CATTLE_SMALL_ID, "City Cattle Pen", 9, 9));
        built.put(CATTLE_MEDIUM_ID, buildCattleFarm(CATTLE_MEDIUM_ID, "Township Cattle Ranch", 11, 11));
        built.put(CATTLE_LARGE_ID, buildCattleFarm(CATTLE_LARGE_ID, "Grand City Cattle Pasture", 13, 13));
        FARM_BLUEPRINTS = Collections.unmodifiableMap(built);
    }

    private CityFarmPlanner() {
    }

    public static BlueprintDefinition cropFarmForCityWidth(int cityWidth) {
        if (cityWidth <= 56) {
            return FARM_BLUEPRINTS.get(CROP_SMALL_ID);
        }
        if (cityWidth <= 88) {
            return FARM_BLUEPRINTS.get(CROP_MEDIUM_ID);
        }
        return FARM_BLUEPRINTS.get(CROP_LARGE_ID);
    }

    public static BlueprintDefinition cattleFarmForCityWidth(int cityWidth) {
        if (cityWidth <= 56) {
            return FARM_BLUEPRINTS.get(CATTLE_SMALL_ID);
        }
        if (cityWidth <= 88) {
            return FARM_BLUEPRINTS.get(CATTLE_MEDIUM_ID);
        }
        return FARM_BLUEPRINTS.get(CATTLE_LARGE_ID);
    }

    public static BlueprintDefinition cropFarmForTier(@Nullable SettlementTier tier) {
        SettlementTier effective = tier == null ? SettlementTier.OUTPOST : tier;
        return cropFarmForCityWidth(effective.configuredBlockWidth());
    }

    public static BlueprintDefinition cattleFarmForTier(@Nullable SettlementTier tier) {
        SettlementTier effective = tier == null ? SettlementTier.OUTPOST : tier;
        return cattleFarmForCityWidth(effective.configuredBlockWidth());
    }

    public static int cattleSpawnCountForCityWidth(int cityWidth) {
        if (cityWidth <= 56) {
            return 2;
        }
        if (cityWidth <= 88) {
            return 3;
        }
        return 4;
    }

    public static Optional<BlueprintDefinition> get(@Nullable ResourceLocation id) {
        if (id == null) {
            return Optional.empty();
        }
        if (UNDERGROUND_MINERAL_FARM_ID.equals(id)) {
            return Optional.of(undergroundMineralExtractor());
        }
        return Optional.ofNullable(FARM_BLUEPRINTS.get(id));
    }

    public static boolean isUndergroundMineralFarm(@Nullable ResourceLocation id) {
        return UNDERGROUND_MINERAL_FARM_ID.equals(id);
    }

    public static Map<ResourceLocation, BlueprintDefinition> allFarmBlueprints() {
        return FARM_BLUEPRINTS;
    }

    public static boolean isCropFarm(@Nullable ResourceLocation id) {
        return id != null && id.getPath().contains("crop_farm");
    }

    public static boolean isCattleFarm(@Nullable ResourceLocation id) {
        return id != null && id.getPath().contains("cattle_farm");
    }

    private static BlueprintDefinition buildCropFarm(
            ResourceLocation id,
            String displayName,
            int width,
            int length
    ) {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        int midX = width / 2;
        int gateZ = 0;

        BlockState border = Blocks.COBBLESTONE.defaultBlockState();
        BlockState path = Blocks.GRAVEL.defaultBlockState();
        BlockState farmland = Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7);
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState fence = Blocks.OAK_FENCE.defaultBlockState();
        BlockState gate = Blocks.OAK_FENCE_GATE.defaultBlockState()
                .setValue(FenceGateBlock.FACING, Direction.NORTH)
                .setValue(FenceGateBlock.OPEN, false);
        BlockState lantern = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false);

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < length; z++) {
                boolean isEdge = x == 0 || x == width - 1 || z == 0 || z == length - 1;
                if (isEdge) {
                    blocks.put(new BlockPos(x, 0, z), border);
                    if (z == gateZ && x == midX) {
                        blocks.put(new BlockPos(x, 1, z), gate);
                    } else {
                        blocks.put(new BlockPos(x, 1, z), fence);
                    }
                    boolean isCorner = (x == 0 || x == width - 1) && (z == 0 || z == length - 1);
                    if (isCorner) {
                        blocks.put(new BlockPos(x, 2, z), lantern);
                    }
                    continue;
                }

                // Interior walkway along north side behind gate + rear utility strip
                if (z == 1 || z == length - 2) {
                    blocks.put(new BlockPos(x, 0, z), path);
                    continue;
                }

                // Center irrigation channel(s)
                boolean isWaterChannel = (x == midX) || (width >= 13 && (x == 3 || x == width - 4));
                if (isWaterChannel) {
                    blocks.put(new BlockPos(x, 0, z), water);
                } else {
                    blocks.put(new BlockPos(x, 0, z), farmland);
                    BlockState crop;
                    if (x < midX) {
                        crop = Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 5);
                    } else if ((z % 2) == 0) {
                        crop = Blocks.CARROTS.defaultBlockState();
                    } else {
                        crop = Blocks.POTATOES.defaultBlockState();
                    }
                    blocks.put(new BlockPos(x, 1, z), crop);
                }
            }
        }

        // Utility storage & composter on rear utility strip (z = length - 2)
        int rearZ = length - 2;
        BlockPos composterPos = new BlockPos(1, 1, rearZ);
        blocks.put(composterPos, Blocks.COMPOSTER.defaultBlockState());
        blocks.put(new BlockPos(2, 1, rearZ), Blocks.BARREL.defaultBlockState());
        blocks.put(new BlockPos(width - 3, 1, rearZ), Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, Direction.NORTH)
                .setValue(ChestBlock.TYPE, ChestType.SINGLE));
        blocks.put(new BlockPos(width - 2, 1, rearZ), Blocks.HAY_BLOCK.defaultBlockState()
                .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y));
        blocks.put(new BlockPos(width - 2, 2, rearZ), lantern);

        Map<String, List<BlockPos>> markers = Map.of(
                "entrance", List.of(new BlockPos(midX, 1, 0)),
                "workstation", List.of(composterPos)
        );
        return new BlueprintDefinition(
                id,
                displayName,
                TemplateRegistry.CITY_EXCLUSIVE_CATEGORY,
                new Vec3i(width, 5, length),
                new BlockPos(midX, 0, length / 2),
                Direction.NORTH,
                TerrainPolicy.SURFACE_CLEARING,
                FoundationMode.FULL_FOOTPRINT,
                blocks,
                markers
        );
    }

    private static BlueprintDefinition buildCattleFarm(
            ResourceLocation id,
            String displayName,
            int width,
            int length
    ) {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        int midX = width / 2;

        BlockState border = Blocks.COBBLESTONE.defaultBlockState();
        BlockState pastureGrass = Blocks.GRASS_BLOCK.defaultBlockState();
        BlockState fence = Blocks.OAK_FENCE.defaultBlockState();
        BlockState gate = Blocks.OAK_FENCE_GATE.defaultBlockState()
                .setValue(FenceGateBlock.FACING, Direction.NORTH)
                .setValue(FenceGateBlock.OPEN, false);
        BlockState log = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.SOUTH)
                .setValue(StairBlock.HALF, Half.BOTTOM)
                .setValue(StairBlock.SHAPE, StairsShape.STRAIGHT);
        BlockState lantern = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false);

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < length; z++) {
                boolean isEdge = x == 0 || x == width - 1 || z == 0 || z == length - 1;
                if (isEdge) {
                    blocks.put(new BlockPos(x, 0, z), border);
                    if (z == 0 && x == midX) {
                        blocks.put(new BlockPos(x, 1, z), gate);
                    } else {
                        blocks.put(new BlockPos(x, 1, z), fence);
                    }
                    boolean isCorner = (x == 0 || x == width - 1) && (z == 0 || z == length - 1);
                    if (isCorner) {
                        blocks.put(new BlockPos(x, 2, z), lantern);
                    }
                } else {
                    blocks.put(new BlockPos(x, 0, z), pastureGrass);
                }
            }
        }

        // Timber barn shelter in the rear corners (z = length - 4 .. length - 1, x = 1 .. width - 2)
        int shedMinX = 1;
        int shedMaxX = Math.min(width - 2, Math.max(4, width / 2));
        int shedMinZ = length - 4;
        int shedMaxZ = length - 1;

        for (int x = shedMinX; x <= shedMaxX; x++) {
            blocks.put(new BlockPos(x, 0, shedMaxZ), border);
            for (int y = 1; y <= 3; y++) {
                boolean post = x == shedMinX || x == shedMaxX;
                blocks.put(new BlockPos(x, y, shedMaxZ), post ? log : planks);
            }
        }
        // Front support posts of the open-front cattle shelter
        for (int y = 1; y <= 3; y++) {
            blocks.put(new BlockPos(shedMinX, y, shedMinZ), log);
            blocks.put(new BlockPos(shedMaxX, y, shedMinZ), log);
        }
        // Shelter roof (pitched front-to-back)
        for (int x = shedMinX; x <= shedMaxX; x++) {
            for (int z = shedMinZ; z <= shedMaxZ; z++) {
                blocks.put(new BlockPos(x, 4, z), (z == shedMinZ) ? stairs : slab);
            }
        }

        // Feed, water trough, and rancher storage kept inward away from outer fences so cows cannot step over
        int rearWorkZ = Math.max(2, length - 3);
        int innerMinX = Math.max(2, shedMinX);
        int innerMaxX = Math.min(width - 3, Math.max(innerMinX, shedMaxX));
        blocks.put(new BlockPos(innerMinX, 1, rearWorkZ), Blocks.HAY_BLOCK.defaultBlockState()
                .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y));
        if (innerMinX + 1 <= innerMaxX) {
            blocks.put(new BlockPos(innerMinX + 1, 1, rearWorkZ), Blocks.HAY_BLOCK.defaultBlockState()
                    .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y));
        }
        int storageX = Math.max(2, width - 3);
        BlockPos storagePos = new BlockPos(storageX, 1, rearWorkZ);
        blocks.put(storagePos, Blocks.BARREL.defaultBlockState());
        blocks.put(new BlockPos(storageX, 2, rearWorkZ), lantern);
        if (storageX - 1 >= 2) {
            blocks.put(new BlockPos(storageX - 1, 1, rearWorkZ), Blocks.CHEST.defaultBlockState()
                    .setValue(ChestBlock.FACING, Direction.NORTH)
                    .setValue(ChestBlock.TYPE, ChestType.SINGLE));
        }

        // Water trough positioned >= 2 blocks inward from perimeter fences
        int troughX = Math.max(2, width - 3);
        blocks.put(new BlockPos(troughX, 1, 2), Blocks.CAULDRON.defaultBlockState());
        blocks.put(new BlockPos(troughX, 0, 3), Blocks.WATER.defaultBlockState());

        List<BlockPos> pastureSpawns = new ArrayList<>();
        int safeMidZ = Math.max(2, Math.min(length - 3, length / 2));
        int safeMinX = 2;
        int safeMaxX = Math.max(2, width - 3);
        pastureSpawns.add(new BlockPos(Math.max(safeMinX, Math.min(safeMaxX, midX)), 1, safeMidZ));
        pastureSpawns.add(new BlockPos(Math.max(safeMinX, Math.min(safeMaxX, midX - 1)), 1, Math.max(2, safeMidZ - 1)));
        pastureSpawns.add(new BlockPos(Math.max(safeMinX, Math.min(safeMaxX, midX + 1)), 1, Math.min(length - 3, safeMidZ)));

        Map<String, List<BlockPos>> markers = Map.of(
                "entrance", List.of(new BlockPos(midX, 1, 0)),
                "workstation", List.of(storagePos),
                "pasture_spawn", List.copyOf(pastureSpawns)
        );
        return new BlueprintDefinition(
                id,
                displayName,
                TemplateRegistry.CITY_EXCLUSIVE_CATEGORY,
                new Vec3i(width, 6, length),
                new BlockPos(midX, 0, length / 2),
                Direction.NORTH,
                TerrainPolicy.SURFACE_CLEARING,
                FoundationMode.FULL_FOOTPRINT,
                blocks,
                markers
        );
    }

    /**
     * Signature Underground City automated Redstone Geode &amp; Mineral Extractor farm (11x7x11)
     * featuring a visible Redstone repeater/observer/piston clock, glass extraction chamber,
     * periodic ore/gem extractor block, hopper collection line, chest/barrel storage, and mason station.
     */
    public static BlueprintDefinition undergroundMineralExtractor() {
        int width = 11;
        int height = 7;
        int length = 11;
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();

        BlockState deepslate = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState cobbledDeep = Blocks.COBBLED_DEEPSLATE.defaultBlockState();
        BlockState smoothDeep = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState glass = Blocks.GLASS.defaultBlockState();
        BlockState amethyst = Blocks.AMETHYST_BLOCK.defaultBlockState();
        BlockState deepSlab = Blocks.DEEPSLATE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        BlockState lantern = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false);

        for (int x = 0; x < width; x++) {
            for (int z = 0; z < length; z++) {
                boolean isWall = x == 0 || x == width - 1 || z == 0 || z == length - 1;
                boolean isCorner = (x == 0 || x == width - 1) && (z == 0 || z == length - 1);
                blocks.put(new BlockPos(x, 0, z), isWall ? deepslate : cobbledDeep);

                if (isWall) {
                    for (int y = 1; y <= 4; y++) {
                        boolean doorGap = z == 0 && x == 5 && (y == 1 || y == 2);
                        if (doorGap) {
                            continue;
                        }
                        if (y == 2 && !isCorner && (z == 3 || z == 7 || x == 3 || x == 7)) {
                            blocks.put(new BlockPos(x, y, z), glass);
                        } else {
                            blocks.put(new BlockPos(x, y, z), isCorner ? smoothDeep : deepslate);
                        }
                    }
                }
                blocks.put(new BlockPos(x, 5, z), isWall ? deepslate : glass);
                blocks.put(new BlockPos(x, 6, z), (x >= 2 && x <= 8 && z >= 2 && z <= 8) ? deepSlab : deepslate);
            }
        }

        // Front Oak Door on North face (5,1..2,0)
        blocks.put(new BlockPos(5, 1, 0), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.NORTH)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
                .setValue(DoorBlock.HINGE, DoorHingeSide.LEFT)
                .setValue(DoorBlock.OPEN, false));
        blocks.put(new BlockPos(5, 2, 0), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.NORTH)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)
                .setValue(DoorBlock.HINGE, DoorHingeSide.LEFT)
                .setValue(DoorBlock.OPEN, false));

        // Central Enclosed Extraction Chamber & Redstone Ore/Gem Extractor Core
        BlockState extractorState = CWBlocks.MINERAL_EXTRACTOR.isBound()
                ? CWBlocks.MINERAL_EXTRACTOR.get().defaultBlockState()
                : Blocks.DISPENSER.defaultBlockState();
        BlockPos extractorPos = new BlockPos(5, 2, 5);
        blocks.put(new BlockPos(5, 1, 5), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.NORTH));
        blocks.put(new BlockPos(5, 1, 4), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.NORTH));
        blocks.put(new BlockPos(5, 1, 3), Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, Direction.NORTH)
                .setValue(ChestBlock.TYPE, ChestType.SINGLE));
        blocks.put(new BlockPos(4, 1, 3), Blocks.BARREL.defaultBlockState());
        blocks.put(new BlockPos(6, 1, 3), Blocks.SMITHING_TABLE.defaultBlockState());

        blocks.put(extractorPos, extractorState);
        blocks.put(new BlockPos(5, 3, 5), Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState());
        blocks.put(new BlockPos(5, 4, 5), amethyst);

        // Glass viewing walls around extractor column
        for (int dx : new int[]{-1, 1}) {
            blocks.put(new BlockPos(5 + dx, 2, 5), glass);
            blocks.put(new BlockPos(5 + dx, 3, 5), glass);
        }
        blocks.put(new BlockPos(5, 2, 6), glass);
        blocks.put(new BlockPos(5, 3, 6), glass);
        blocks.put(new BlockPos(5, 3, 4), glass);

        // Visible Redstone Clock & Piston/Observer Conduit along East/West Bays
        blocks.put(new BlockPos(2, 1, 5), Blocks.REDSTONE_WIRE.defaultBlockState());
        blocks.put(new BlockPos(2, 1, 6), Blocks.REPEATER.defaultBlockState()
                .setValue(RepeaterBlock.FACING, Direction.NORTH)
                .setValue(RepeaterBlock.DELAY, 3));
        blocks.put(new BlockPos(3, 1, 6), Blocks.REDSTONE_WIRE.defaultBlockState());
        blocks.put(new BlockPos(3, 1, 5), Blocks.OBSERVER.defaultBlockState()
                .setValue(ObserverBlock.FACING, Direction.EAST));
        blocks.put(new BlockPos(7, 3, 5), Blocks.PISTON.defaultBlockState()
                .setValue(PistonBaseBlock.FACING, Direction.WEST));
        blocks.put(new BlockPos(8, 1, 5), Blocks.REDSTONE_BLOCK.defaultBlockState());
        blocks.put(new BlockPos(8, 2, 5), Blocks.REDSTONE_LAMP.defaultBlockState());

        // Corner Geode Pedestals & Warm Lighting
        blocks.put(new BlockPos(2, 1, 8), amethyst);
        blocks.put(new BlockPos(8, 1, 8), amethyst);
        blocks.put(new BlockPos(2, 1, 2), lantern);
        blocks.put(new BlockPos(8, 1, 2), lantern);
        blocks.put(new BlockPos(2, 1, 9), lantern);
        blocks.put(new BlockPos(8, 1, 9), lantern);

        Map<String, List<BlockPos>> markers = Map.of(
                "entrance", List.of(new BlockPos(5, 1, 0)),
                "workstation", List.of(new BlockPos(5, 1, 3)),
                "mineral_extractor", List.of(extractorPos)
        );
        return new BlueprintDefinition(
                UNDERGROUND_MINERAL_FARM_ID,
                "Underground Redstone Mineral Extractor",
                TemplateRegistry.CITY_EXCLUSIVE_CATEGORY,
                new Vec3i(width, height, length),
                new BlockPos(5, 0, 5),
                Direction.NORTH,
                TerrainPolicy.SURFACE_CLEARING,
                FoundationMode.FULL_FOOTPRINT,
                blocks,
                markers
        );
    }
}
