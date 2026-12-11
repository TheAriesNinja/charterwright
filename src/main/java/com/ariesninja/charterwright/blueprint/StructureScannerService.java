package com.ariesninja.charterwright.blueprint;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.CityPlannerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
import com.ariesninja.charterwright.block.GarrisonCommandPostBlock;
import com.ariesninja.charterwright.engine.PlacementSorter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.CartographyTableBlock;
import net.minecraft.world.level.block.CauldronBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.LoomBlock;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * In-world region scanner capturing player-built structures into versioned Schema v1
 * {@link BlueprintDefinition}s, automatically classifying Pass-1 structural geometry
 * vs. Pass-2 interior fixtures and furnishings.
 */
public final class StructureScannerService {

    public static final int MAX_SCAN_DIM = 48;

    public interface BlockGridSource {
        BlockState getBlockState(BlockPos pos);

        boolean isLoaded(BlockPos pos);

        static BlockGridSource fromLevel(Level level) {
            Objects.requireNonNull(level, "level");
            return new BlockGridSource() {
                @Override
                public BlockState getBlockState(BlockPos pos) {
                    return level.getBlockState(pos);
                }

                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
                }
            };
        }
    }

    public record PassPartition(
            List<PlacedBlock> pass1Structural,
            List<PlacedBlock> pass2InteriorAndFixtures
    ) {
        public PassPartition {
            pass1Structural = pass1Structural == null ? List.of() : List.copyOf(pass1Structural);
            pass2InteriorAndFixtures = pass2InteriorAndFixtures == null ? List.of() : List.copyOf(pass2InteriorAndFixtures);
        }
    }

    public record ScanResult(
            boolean success,
            String message,
            @Nullable BlueprintDefinition blueprint,
            int pass1Count,
            int pass2Count,
            int totalBlocks
    ) {
        public static ScanResult ok(String message, BlueprintDefinition blueprint, int pass1Count, int pass2Count) {
            return new ScanResult(true, message, blueprint, pass1Count, pass2Count, pass1Count + pass2Count);
        }

        public static ScanResult fail(String message) {
            return new ScanResult(false, message, null, 0, 0, 0);
        }
    }

    private StructureScannerService() {
    }

    /**
     * Classifies blocks inside a scanned structure into Pass-1 structural geometry vs.
     * Pass-2 attached props, workstations, storage containers, doors, beds, lighting, and furnishings.
     */
    public static boolean isPass2InteriorOrFixture(@Nullable BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        if (PlacementSorter.isSecondaryPassBlock(state)) {
            return true;
        }
        Block block = state.getBlock();
        return block instanceof ChestBlock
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
                || state.is(Blocks.BOOKSHELF);
    }

    public static PassPartition classifyPasses(BlueprintDefinition blueprint) {
        Objects.requireNonNull(blueprint, "blueprint");
        List<PlacedBlock> pass1 = new ArrayList<>();
        List<PlacedBlock> pass2 = new ArrayList<>();
        for (Map.Entry<BlockPos, BlockState> entry : blueprint.blocks().entrySet()) {
            BlockState state = entry.getValue();
            if (state == null || state.isAir()) {
                continue;
            }
            PlacedBlock pb = new PlacedBlock(entry.getKey(), state);
            if (isPass2InteriorOrFixture(state)) {
                pass2.add(pb);
            } else {
                pass1.add(pb);
            }
        }
        return new PassPartition(pass1, pass2);
    }

    public static ScanResult scanRegion(
            BlockGridSource source,
            @Nullable BlockPos corner1,
            @Nullable BlockPos corner2,
            String rawName,
            @Nullable String category
    ) {
        Objects.requireNonNull(source, "source");
        if (corner1 == null || corner2 == null) {
            return ScanResult.fail("Set both Corner 1 and Corner 2 before saving a scanned blueprint.");
        }
        BoundingBox bounds = BoundingBox.fromCorners(corner1, corner2);
        int spanX = bounds.getXSpan();
        int spanY = bounds.getYSpan();
        int spanZ = bounds.getZSpan();
        if (spanX > MAX_SCAN_DIM || spanY > MAX_SCAN_DIM || spanZ > MAX_SCAN_DIM) {
            return ScanResult.fail(String.format(
                    "Scan selection %dx%dx%d exceeds maximum allowed %dx%dx%d volume.",
                    spanX, spanY, spanZ, MAX_SCAN_DIM, MAX_SCAN_DIM, MAX_SCAN_DIM));
        }

        String sanitizedPath = BlueprintShareCodec.sanitizeBlueprintPathName(rawName);
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, sanitizedPath);
        String displayName = formatDisplayName(rawName, sanitizedPath);
        String effectiveCategory = (category == null || category.isBlank()) ? "custom" : category.trim().toLowerCase(java.util.Locale.ROOT);

        Map<BlockPos, BlockState> captured = new LinkedHashMap<>();
        List<BlockPos> entrances = new ArrayList<>();
        int pass1 = 0;
        int pass2 = 0;

        for (int y = bounds.minY(); y <= bounds.maxY(); y++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                    BlockPos worldPos = new BlockPos(x, y, z);
                    if (!source.isLoaded(worldPos)) {
                        return ScanResult.fail("Cannot capture unloaded chunk at " + worldPos.toShortString() + ".");
                    }
                    BlockState state = source.getBlockState(worldPos);
                    if (isIgnoredScanBlock(state)) {
                        continue;
                    }
                    BlockPos rel = new BlockPos(x - bounds.minX(), y - bounds.minY(), z - bounds.minZ());
                    captured.put(rel, state);
                    if (isPass2InteriorOrFixture(state)) {
                        pass2++;
                    } else {
                        pass1++;
                    }
                    if (state.getBlock() instanceof DoorBlock
                            && state.hasProperty(DoorBlock.HALF)
                            && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
                        entrances.add(rel);
                    }
                }
            }
        }

        if (captured.isEmpty()) {
            return ScanResult.fail("Selected region contains no placeable non-air blocks.");
        }
        if (entrances.isEmpty()) {
            entrances.add(new BlockPos(spanX / 2, Math.min(1, Math.max(0, spanY - 1)), 0));
        }

        BlueprintDefinition blueprint = new BlueprintDefinition(
                id,
                displayName,
                effectiveCategory,
                new Vec3i(spanX, spanY, spanZ),
                new BlockPos(spanX / 2, 0, spanZ / 2),
                Direction.NORTH,
                TerrainPolicy.SURFACE_CLEARING,
                FoundationMode.FULL_FOOTPRINT,
                captured,
                Map.of("entrance", entrances)
        );
        return ScanResult.ok(
                String.format("Scanned '%s' (%dx%dx%d: %d structural + %d interior/fixture blocks).",
                        displayName, spanX, spanY, spanZ, pass1, pass2),
                blueprint,
                pass1,
                pass2
        );
    }

    private static boolean isIgnoredScanBlock(@Nullable BlockState state) {
        if (state == null || state.isAir()) {
            return true;
        }
        Block block = state.getBlock();
        return block == Blocks.BEDROCK
                || block == Blocks.BARRIER
                || block == Blocks.STRUCTURE_VOID
                || block == Blocks.COMMAND_BLOCK
                || block == Blocks.CHAIN_COMMAND_BLOCK
                || block == Blocks.REPEATING_COMMAND_BLOCK
                || block == Blocks.STRUCTURE_BLOCK
                || block instanceof CharterStoneBlock
                || block instanceof ConstructionControllerBlock
                || block instanceof CityPlannerBlock
                || block instanceof GarrisonCommandPostBlock;
    }

    private static String formatDisplayName(@Nullable String rawName, String fallbackSlug) {
        if (rawName != null && !rawName.isBlank()) {
            return rawName.trim();
        }
        String[] parts = fallbackSlug.split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.isEmpty() ? "Custom Scan" : sb.toString();
    }
}
