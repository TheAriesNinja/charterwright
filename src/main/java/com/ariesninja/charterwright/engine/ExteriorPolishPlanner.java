package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.blueprint.RegionalPalette;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Plans and applies optional exterior completion polish (flanking streetlamp posts,
 * formatted building nameplate sign, and palette-matched perimeter fencing with entrance gate).
 */
public final class ExteriorPolishPlanner {

    public record PolishPlacement(BlockPos pos, BlockState state) {
        public PolishPlacement {
            pos = Objects.requireNonNull(pos, "pos").immutable();
            Objects.requireNonNull(state, "state");
        }
    }

    public record SignPlacement(BlockPos pos, BlockState state, List<String> lines) {
        public SignPlacement {
            pos = Objects.requireNonNull(pos, "pos").immutable();
            Objects.requireNonNull(state, "state");
            lines = lines == null ? List.of() : List.copyOf(lines);
        }
    }

    public record PolishPlan(List<PolishPlacement> blocks, @Nullable SignPlacement nameplate) {
        public static final PolishPlan EMPTY = new PolishPlan(List.of(), null);

        public PolishPlan {
            blocks = blocks == null ? List.of() : List.copyOf(blocks);
        }

        public boolean isEmpty() {
            return blocks.isEmpty() && nameplate == null;
        }
    }

    /**
     * Minimal world abstraction allowing deterministic unit testing without a running Minecraft server.
     */
    public interface PolishWorldView {
        boolean isLoaded(BlockPos pos);

        boolean isInWorldBounds(BlockPos pos);

        BlockState getBlockState(BlockPos pos);

        boolean hasBlockEntity(BlockPos pos);

        static PolishWorldView fromServerLevel(ServerLevel level) {
            return new PolishWorldView() {
                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
                }

                @Override
                public boolean isInWorldBounds(BlockPos pos) {
                    return level.isInWorldBounds(pos);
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

    private record PaletteMaterials(BlockState wallPost, BlockState fence, BlockState fenceGate, BlockState sign) {
        static PaletteMaterials forPalette(@Nullable RegionalPalette palette) {
            RegionalPalette effective = palette != null ? palette : RegionalPalette.DEFAULT;
            return switch (effective) {
                case DEFAULT, OAK_COBBLE -> new PaletteMaterials(
                        Blocks.COBBLESTONE_WALL.defaultBlockState(),
                        Blocks.OAK_FENCE.defaultBlockState(),
                        Blocks.OAK_FENCE_GATE.defaultBlockState(),
                        Blocks.OAK_SIGN.defaultBlockState()
                );
                case SPRUCE_DEEPSLATE -> new PaletteMaterials(
                        Blocks.COBBLED_DEEPSLATE_WALL.defaultBlockState(),
                        Blocks.SPRUCE_FENCE.defaultBlockState(),
                        Blocks.SPRUCE_FENCE_GATE.defaultBlockState(),
                        Blocks.SPRUCE_SIGN.defaultBlockState()
                );
                case BIRCH_SANDSTONE -> new PaletteMaterials(
                        Blocks.SANDSTONE_WALL.defaultBlockState(),
                        Blocks.BIRCH_FENCE.defaultBlockState(),
                        Blocks.BIRCH_FENCE_GATE.defaultBlockState(),
                        Blocks.BIRCH_SIGN.defaultBlockState()
                );
                case DARK_OAK_STONE_BRICK -> new PaletteMaterials(
                        Blocks.STONE_BRICK_WALL.defaultBlockState(),
                        Blocks.DARK_OAK_FENCE.defaultBlockState(),
                        Blocks.DARK_OAK_FENCE_GATE.defaultBlockState(),
                        Blocks.DARK_OAK_SIGN.defaultBlockState()
                );
                case CHERRY_CALCITE -> new PaletteMaterials(
                        Blocks.ANDESITE_WALL.defaultBlockState(),
                        Blocks.CHERRY_FENCE.defaultBlockState(),
                        Blocks.CHERRY_FENCE_GATE.defaultBlockState(),
                        Blocks.CHERRY_SIGN.defaultBlockState()
                );
                case MANGROVE_COPPER -> new PaletteMaterials(
                        Blocks.MUD_BRICK_WALL.defaultBlockState(),
                        Blocks.MANGROVE_FENCE.defaultBlockState(),
                        Blocks.MANGROVE_FENCE_GATE.defaultBlockState(),
                        Blocks.MANGROVE_SIGN.defaultBlockState()
                );
                case ACACIA_TERRACOTTA -> new PaletteMaterials(
                        Blocks.RED_SANDSTONE_WALL.defaultBlockState(),
                        Blocks.ACACIA_FENCE.defaultBlockState(),
                        Blocks.ACACIA_FENCE_GATE.defaultBlockState(),
                        Blocks.ACACIA_SIGN.defaultBlockState()
                );
                case BAMBOO_PURPUR -> new PaletteMaterials(
                        Blocks.END_STONE_BRICK_WALL.defaultBlockState(),
                        Blocks.BAMBOO_FENCE.defaultBlockState(),
                        Blocks.BAMBOO_FENCE_GATE.defaultBlockState(),
                        Blocks.BAMBOO_SIGN.defaultBlockState()
                );
                case WARPED_PRISMARINE -> new PaletteMaterials(
                        Blocks.PRISMARINE_WALL.defaultBlockState(),
                        Blocks.WARPED_FENCE.defaultBlockState(),
                        Blocks.WARPED_FENCE_GATE.defaultBlockState(),
                        Blocks.WARPED_SIGN.defaultBlockState()
                );
                case CRIMSON_BLACKSTONE -> new PaletteMaterials(
                        Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState(),
                        Blocks.CRIMSON_FENCE.defaultBlockState(),
                        Blocks.CRIMSON_FENCE_GATE.defaultBlockState(),
                        Blocks.CRIMSON_SIGN.defaultBlockState()
                );
                case PROGRAMMER_ART_HERITAGE -> new PaletteMaterials(
                        Blocks.MOSSY_COBBLESTONE_WALL.defaultBlockState(),
                        Blocks.OAK_FENCE.defaultBlockState(),
                        Blocks.OAK_FENCE_GATE.defaultBlockState(),
                        Blocks.OAK_SIGN.defaultBlockState()
                );
                case HIGH_CONTRAST_CITADEL -> new PaletteMaterials(
                        Blocks.POLISHED_BLACKSTONE_BRICK_WALL.defaultBlockState(),
                        Blocks.BIRCH_FENCE.defaultBlockState(),
                        Blocks.BIRCH_FENCE_GATE.defaultBlockState(),
                        Blocks.BIRCH_SIGN.defaultBlockState()
                );
                case WINTER_DROP_FROST -> new PaletteMaterials(
                        Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState(),
                        Blocks.SPRUCE_FENCE.defaultBlockState(),
                        Blocks.SPRUCE_FENCE_GATE.defaultBlockState(),
                        Blocks.SPRUCE_SIGN.defaultBlockState()
                );
                case TRADE_REBALANCE_GUILD -> new PaletteMaterials(
                        Blocks.MUD_BRICK_WALL.defaultBlockState(),
                        Blocks.JUNGLE_FENCE.defaultBlockState(),
                        Blocks.JUNGLE_FENCE_GATE.defaultBlockState(),
                        Blocks.JUNGLE_SIGN.defaultBlockState()
                );
            };
        }
    }

    private ExteriorPolishPlanner() {
    }

    public static PolishPlan planPolish(
            PolishWorldView world,
            BoundingBox bounds,
            BlockPos controllerPos,
            @Nullable Direction facing,
            @Nullable RegionalPalette palette,
            @Nullable String displayName,
            @Nullable String category,
            ExteriorPolishConfig config,
            @Nullable BoundingBox settlementXzBounds
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(controllerPos, "controllerPos");
        if (config == null || !config.enabled()) {
            return PolishPlan.EMPTY;
        }
        if (!config.streetlamps() && !config.nameplate() && !config.perimeterFencing()) {
            return PolishPlan.EMPTY;
        }

        Direction frontDir = (facing == null || facing.getAxis() == Direction.Axis.Y) ? Direction.NORTH : facing;
        Direction rightDir = frontDir.getClockWise();
        PaletteMaterials mats = PaletteMaterials.forPalette(palette);

        int baseY = bounds.minY();
        BlockPos frontCenter = computeFrontCenter(bounds, frontDir, baseY);
        BlockPos gatePos = frontCenter.relative(frontDir, 2).immutable();

        Set<BlockPos> reservedPositions = new HashSet<>();
        reservedPositions.add(controllerPos.immutable());

        List<PolishPlacement> blocks = new ArrayList<>();
        SignPlacement nameplate = null;

        // 1. Building Nameplate Sign (1 block outside front face, offset sideways from the entrance path)
        if (config.nameplate()) {
            BlockPos candidateRight = frontCenter.relative(frontDir, 1).relative(rightDir, 2).immutable();
            BlockPos candidateLeft = frontCenter.relative(frontDir, 1).relative(rightDir.getOpposite(), 2).immutable();
            BlockPos signPos = canPlaceSignAt(world, candidateRight, reservedPositions, settlementXzBounds)
                    ? candidateRight
                    : (canPlaceSignAt(world, candidateLeft, reservedPositions, settlementXzBounds) ? candidateLeft : null);
            if (signPos != null) {
                int rotation = signRotationForFacing(frontDir);
                BlockState signState = mats.sign().hasProperty(StandingSignBlock.ROTATION)
                        ? mats.sign().setValue(StandingSignBlock.ROTATION, rotation)
                        : mats.sign();
                nameplate = new SignPlacement(signPos, signState, formatNameplateLines(displayName, category));
                reservedPositions.add(signPos);
            }
        }

        // 2. Flanking Lantern Streetlamps outside entrance path
        if (config.streetlamps()) {
            BlockPos leftLamp = gatePos.relative(rightDir.getOpposite(), 2).immutable();
            BlockPos rightLamp = gatePos.relative(rightDir, 2).immutable();
            addStreetlamp(world, leftLamp, mats, reservedPositions, settlementXzBounds, blocks);
            addStreetlamp(world, rightLamp, mats, reservedPositions, settlementXzBounds, blocks);
        }

        // 3. Perimeter Fencing + Entrance Fence Gate
        if (config.perimeterFencing()) {
            int pMinX = bounds.minX() - 2;
            int pMaxX = bounds.maxX() + 2;
            int pMinZ = bounds.minZ() - 2;
            int pMaxZ = bounds.maxZ() + 2;

            for (int x = pMinX; x <= pMaxX; x++) {
                for (int z = pMinZ; z <= pMaxZ; z++) {
                    boolean onEdge = x == pMinX || x == pMaxX || z == pMinZ || z == pMaxZ;
                    if (!onEdge) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(x, baseY, z).immutable();
                    if (!canPlaceExteriorGroundDecor(world, pos, reservedPositions, settlementXzBounds)) {
                        continue;
                    }
                    boolean isEntranceOpening = pos.equals(gatePos);
                    BlockState state;
                    if (isEntranceOpening) {
                        state = mats.fenceGate().hasProperty(FenceGateBlock.FACING)
                                ? mats.fenceGate().setValue(FenceGateBlock.FACING, frontDir)
                                : mats.fenceGate();
                    } else {
                        state = mats.fence();
                    }
                    blocks.add(new PolishPlacement(pos, state));
                    reservedPositions.add(pos);
                }
            }
        }

        return new PolishPlan(blocks, nameplate);
    }

    public static void applyToServerLevel(ServerLevel level, @Nullable PolishPlan plan) {
        if (level == null || plan == null || plan.isEmpty()) {
            return;
        }
        for (PolishPlacement placement : plan.blocks()) {
            BlockPos pos = placement.pos();
            if (!level.isLoaded(pos) || !level.isInWorldBounds(pos)) {
                continue;
            }
            BlockState existing = level.getBlockState(pos);
            if (!isClearForPolish(existing, level.getBlockEntity(pos) != null)) {
                continue;
            }
            level.setBlock(pos, placement.state(), Block.UPDATE_ALL);
        }

        SignPlacement sign = plan.nameplate();
        if (sign != null) {
            BlockPos pos = sign.pos();
            if (level.isLoaded(pos) && level.isInWorldBounds(pos)) {
                BlockState existing = level.getBlockState(pos);
                if (isClearForPolish(existing, level.getBlockEntity(pos) != null)) {
                    level.setBlock(pos, sign.state(), Block.UPDATE_ALL);
                    if (level.getBlockEntity(pos) instanceof SignBlockEntity signBe) {
                        SignText text = signBe.getFrontText();
                        List<String> lines = sign.lines();
                        for (int i = 0; i < Math.min(4, lines.size()); i++) {
                            text = text.setMessage(i, Component.literal(lines.get(i)));
                        }
                        signBe.setText(text, true);
                        signBe.setChanged();
                    }
                }
            }
        }
    }

    private static void addStreetlamp(
            PolishWorldView world,
            BlockPos basePos,
            PaletteMaterials mats,
            Set<BlockPos> reservedPositions,
            @Nullable BoundingBox settlementXzBounds,
            List<PolishPlacement> outBlocks
    ) {
        if (!canPlaceExteriorGroundDecor(world, basePos, reservedPositions, settlementXzBounds)) {
            return;
        }
        for (int dy = 1; dy <= 3; dy++) {
            BlockPos upper = basePos.above(dy);
            if (!world.isInWorldBounds(upper)
                    || !world.isLoaded(upper)
                    || reservedPositions.contains(upper)
                    || !isClearForPolish(world.getBlockState(upper), world.hasBlockEntity(upper))) {
                return;
            }
        }

        BlockState standingLantern = Blocks.LANTERN.defaultBlockState().hasProperty(LanternBlock.HANGING)
                ? Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false)
                : Blocks.LANTERN.defaultBlockState();

        BlockPos p0 = basePos.immutable();
        BlockPos p1 = basePos.above(1).immutable();
        BlockPos p2 = basePos.above(2).immutable();
        BlockPos p3 = basePos.above(3).immutable();

        outBlocks.add(new PolishPlacement(p0, mats.wallPost()));
        outBlocks.add(new PolishPlacement(p1, mats.fence()));
        outBlocks.add(new PolishPlacement(p2, mats.fence()));
        outBlocks.add(new PolishPlacement(p3, standingLantern));

        reservedPositions.add(p0);
        reservedPositions.add(p1);
        reservedPositions.add(p2);
        reservedPositions.add(p3);
    }

    private static boolean canPlaceSignAt(
            PolishWorldView world,
            BlockPos pos,
            Set<BlockPos> reservedPositions,
            @Nullable BoundingBox settlementXzBounds
    ) {
        return canPlaceExteriorGroundDecor(world, pos, reservedPositions, settlementXzBounds);
    }

    private static boolean canPlaceExteriorGroundDecor(
            PolishWorldView world,
            BlockPos pos,
            Set<BlockPos> reservedPositions,
            @Nullable BoundingBox settlementXzBounds
    ) {
        if (reservedPositions.contains(pos)) {
            return false;
        }
        if (settlementXzBounds != null && !isInsideXz(settlementXzBounds, pos)) {
            return false;
        }
        BlockPos below = pos.below();
        if (!world.isInWorldBounds(pos) || !world.isInWorldBounds(below)) {
            return false;
        }
        if (!world.isLoaded(pos) || !world.isLoaded(below)) {
            return false;
        }
        BlockState floor = world.getBlockState(below);
        if (!floor.blocksMotion() || !floor.getFluidState().isEmpty()) {
            return false;
        }
        BlockState existing = world.getBlockState(pos);
        return isClearForPolish(existing, world.hasBlockEntity(pos));
    }

    private static boolean isInsideXz(BoundingBox xzBox, BlockPos pos) {
        return pos.getX() >= xzBox.minX()
                && pos.getX() <= xzBox.maxX()
                && pos.getZ() >= xzBox.minZ()
                && pos.getZ() <= xzBox.maxZ();
    }

    private static boolean isClearForPolish(BlockState existing, boolean hasBlockEntity) {
        if (hasBlockEntity || StructuralSanitizer.isProtectedCoreBlock(existing)) {
            return false;
        }
        return existing.isAir() || (existing.getFluidState().isEmpty() && existing.canBeReplaced());
    }

    private static BlockPos computeFrontCenter(BoundingBox bounds, Direction frontDir, int y) {
        int midX = (bounds.minX() + bounds.maxX()) / 2;
        int midZ = (bounds.minZ() + bounds.maxZ()) / 2;
        return switch (frontDir) {
            case NORTH -> new BlockPos(midX, y, bounds.minZ());
            case SOUTH -> new BlockPos(midX, y, bounds.maxZ());
            case WEST -> new BlockPos(bounds.minX(), y, midZ);
            case EAST -> new BlockPos(bounds.maxX(), y, midZ);
            default -> new BlockPos(midX, y, bounds.minZ());
        };
    }

    public static int signRotationForFacing(Direction facing) {
        return switch (facing) {
            case SOUTH -> 0;
            case WEST -> 4;
            case NORTH -> 8;
            case EAST -> 12;
            default -> 8;
        };
    }

    public static List<String> formatNameplateLines(@Nullable String displayName, @Nullable String category) {
        String cleanName = (displayName == null || displayName.isBlank()) ? "Charter Building" : displayName.trim();
        String line1;
        String line2 = "";
        if (cleanName.length() <= 15) {
            line1 = cleanName;
        } else {
            int split = cleanName.lastIndexOf(' ', 15);
            if (split <= 0) {
                split = 15;
            }
            line1 = cleanName.substring(0, split).trim();
            line2 = cleanName.substring(split).trim();
            if (line2.length() > 15) {
                line2 = line2.substring(0, 15);
            }
        }
        String cat = (category == null || category.isBlank()) ? "General" : capitalizeWord(category.trim());
        String line3 = "[" + (cat.length() > 13 ? cat.substring(0, 13) : cat) + "]";
        return List.of(line1, line2, line3, "Charterwright");
    }

    private static String capitalizeWord(String word) {
        if (word.isEmpty()) {
            return word;
        }
        return word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1).toLowerCase(Locale.ROOT);
    }
}
