package com.ariesninja.charterwright.blueprint;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.TerrainPolicy;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlueprintTransformerTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void transformsCoordinatesDimensionsAndMarkersAcrossAllRotationsAndMirrors() {
        BlockPos anchor = new BlockPos(1, 0, 2);
        BlockPos offsetPos = new BlockPos(2, 1, 0);   // rel = (1, 1, -2)
        BlockPos secondPos = new BlockPos(0, 2, 4);   // rel = (-1, 2, 2)
        Vec3i originalSize = new Vec3i(3, 5, 7);

        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        blocks.put(anchor, Blocks.COBBLESTONE.defaultBlockState());
        blocks.put(offsetPos, Blocks.OAK_PLANKS.defaultBlockState());
        blocks.put(secondPos, Blocks.STONE_BRICKS.defaultBlockState());

        Map<String, List<BlockPos>> markers = Map.of(
                "anchor_spot", List.of(anchor),
                "waypoints", List.of(offsetPos, secondPos)
        );

        BlueprintDefinition original = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "transform_fixture"),
                "Transform Fixture",
                "test",
                originalSize,
                anchor,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.ANCHOR_POINTS,
                blocks,
                markers
        );

        for (Rotation rotation : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                BlueprintDefinition transformed = BlueprintTransformer.transform(original, rotation, mirror);

                // Expected size: X/Z swap only on 90 or 270 degrees regardless of mirror
                Vec3i expectedSize = (rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90)
                        ? new Vec3i(7, 5, 3)
                        : new Vec3i(3, 5, 7);
                assertEquals(expectedSize, transformed.size(),
                        "Size mismatch for " + rotation + " / " + mirror);

                // Anchor itself is invariant under anchor-centered transforms
                assertTrue(transformed.blocks().containsKey(anchor),
                        "Anchor missing for " + rotation + " / " + mirror);

                BlockPos expectedOffsetPos = expectedTransformPos(offsetPos, anchor, rotation, mirror);
                BlockPos expectedSecondPos = expectedTransformPos(secondPos, anchor, rotation, mirror);

                assertEquals(Blocks.OAK_PLANKS.defaultBlockState(), transformed.blocks().get(expectedOffsetPos),
                        "offsetPos mismatch for " + rotation + " / " + mirror);
                assertEquals(Blocks.STONE_BRICKS.defaultBlockState(), transformed.blocks().get(expectedSecondPos),
                        "secondPos mismatch for " + rotation + " / " + mirror);

                // Markers must match exact block coordinate transforms
                assertEquals(List.of(anchor), transformed.markers().get("anchor_spot"));
                assertEquals(List.of(expectedOffsetPos, expectedSecondPos), transformed.markers().get("waypoints"),
                        "Marker mismatch for " + rotation + " / " + mirror);

                // defaultFacing transforms via rotate then mirror
                Direction expectedFacing = mirror.mirror(rotation.rotate(Direction.NORTH));
                assertEquals(expectedFacing, transformed.defaultFacing(),
                        "defaultFacing mismatch for " + rotation + " / " + mirror);
            }
        }
    }

    @Test
    void transformsStairsLogsAndDoorsAcrossAllRotationsAndMirrors() {
        BlockState outerLeftStair = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.NORTH)
                .setValue(StairBlock.HALF, Half.BOTTOM)
                .setValue(StairBlock.SHAPE, StairsShape.OUTER_LEFT);
        BlockState straightStair = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.EAST)
                .setValue(StairBlock.HALF, Half.TOP)
                .setValue(StairBlock.SHAPE, StairsShape.STRAIGHT);
        BlockState logX = Blocks.OAK_LOG.defaultBlockState()
                .setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        BlockState logY = Blocks.OAK_LOG.defaultBlockState()
                .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
        BlockState logZ = Blocks.OAK_LOG.defaultBlockState()
                .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
        BlockState door = Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.NORTH)
                .setValue(DoorBlock.HINGE, DoorHingeSide.LEFT)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER);

        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        blocks.put(new BlockPos(0, 0, 0), outerLeftStair);
        blocks.put(new BlockPos(1, 0, 0), straightStair);
        blocks.put(new BlockPos(0, 1, 0), logX);
        blocks.put(new BlockPos(1, 1, 0), logY);
        blocks.put(new BlockPos(2, 1, 0), logZ);
        blocks.put(new BlockPos(2, 0, 0), door);

        BlueprintDefinition def = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "state_fixture"),
                "State Fixture",
                "test",
                new Vec3i(3, 2, 1),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );

        for (Rotation rotation : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                BlueprintDefinition out = BlueprintTransformer.transform(def, rotation, mirror);

                // Verify outer-left stair facing and shape
                BlockPos pStair1 = BlueprintTransformer.transformPos(new BlockPos(0, 0, 0), BlockPos.ZERO, rotation, mirror);
                BlockState outStair1 = out.blocks().get(pStair1);
                Direction rotFacing1 = rotation.rotate(Direction.NORTH);
                Direction expectedStair1Facing = mirror.mirror(rotFacing1);
                StairsShape expectedShape1 = expectedStairOuterLeftShape(rotFacing1, mirror);
                assertEquals(expectedStair1Facing, outStair1.getValue(StairBlock.FACING),
                        "Stair1 facing mismatch for " + rotation + " / " + mirror);
                assertEquals(expectedShape1, outStair1.getValue(StairBlock.SHAPE),
                        "Stair1 shape mismatch for " + rotation + " / " + mirror);
                assertEquals(Half.BOTTOM, outStair1.getValue(StairBlock.HALF));

                // Verify straight top stair facing
                BlockPos pStair2 = BlueprintTransformer.transformPos(new BlockPos(1, 0, 0), BlockPos.ZERO, rotation, mirror);
                BlockState outStair2 = out.blocks().get(pStair2);
                assertEquals(mirror.mirror(rotation.rotate(Direction.EAST)), outStair2.getValue(StairBlock.FACING),
                        "Stair2 facing mismatch for " + rotation + " / " + mirror);
                assertEquals(StairsShape.STRAIGHT, outStair2.getValue(StairBlock.SHAPE));
                assertEquals(Half.TOP, outStair2.getValue(StairBlock.HALF));

                // Verify logs (X <-> Z on 90/270, Y always Y)
                boolean swapXZ = rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90;
                BlockPos pLogX = BlueprintTransformer.transformPos(new BlockPos(0, 1, 0), BlockPos.ZERO, rotation, mirror);
                BlockPos pLogY = BlueprintTransformer.transformPos(new BlockPos(1, 1, 0), BlockPos.ZERO, rotation, mirror);
                BlockPos pLogZ = BlueprintTransformer.transformPos(new BlockPos(2, 1, 0), BlockPos.ZERO, rotation, mirror);
                assertEquals(swapXZ ? Direction.Axis.Z : Direction.Axis.X, out.blocks().get(pLogX).getValue(RotatedPillarBlock.AXIS));
                assertEquals(Direction.Axis.Y, out.blocks().get(pLogY).getValue(RotatedPillarBlock.AXIS));
                assertEquals(swapXZ ? Direction.Axis.X : Direction.Axis.Z, out.blocks().get(pLogZ).getValue(RotatedPillarBlock.AXIS));

                // Verify door facing & hinge
                BlockPos pDoor = BlueprintTransformer.transformPos(new BlockPos(2, 0, 0), BlockPos.ZERO, rotation, mirror);
                BlockState outDoor = out.blocks().get(pDoor);
                Direction expectedDoorFacing = mirror.mirror(rotation.rotate(Direction.NORTH));
                DoorHingeSide expectedHinge = mirror == Mirror.NONE ? DoorHingeSide.LEFT : DoorHingeSide.RIGHT;
                assertEquals(expectedDoorFacing, outDoor.getValue(DoorBlock.FACING),
                        "Door facing mismatch for " + rotation + " / " + mirror);
                assertEquals(expectedHinge, outDoor.getValue(DoorBlock.HINGE),
                        "Door hinge mismatch for " + rotation + " / " + mirror);
            }
        }
    }

    @Test
    void computesRotationForFacingAndPlayerFacingAcrossAllHorizontalPairs() {
        List<Direction> horizontals = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);
        for (Direction defFacing : horizontals) {
            for (Direction targetFacing : horizontals) {
                Rotation rot = BlueprintTransformer.rotationForFacing(defFacing, targetFacing);
                assertEquals(targetFacing, rot.rotate(defFacing),
                        "Failed rotating " + defFacing + " -> " + targetFacing);
            }
            for (Direction playerLook : horizontals) {
                Rotation playerRot = BlueprintTransformer.rotationToFacePlayer(defFacing, playerLook);
                assertEquals(playerLook.getOpposite(), playerRot.rotate(defFacing),
                        "Structure should face opposite player look " + playerLook);
            }
        }

        assertThrows(IllegalArgumentException.class, () -> BlueprintTransformer.rotationForFacing(Direction.UP, Direction.NORTH));
        assertThrows(IllegalArgumentException.class, () -> BlueprintTransformer.rotationForFacing(Direction.NORTH, Direction.DOWN));
        assertThrows(IllegalArgumentException.class, () -> BlueprintTransformer.rotationToFacePlayer(Direction.NORTH, Direction.UP));
    }

    @Test
    void enforcesStrictImmutabilityBeforeAndAfterTransform() {
        BlockPos.MutableBlockPos mutableAnchor = new BlockPos.MutableBlockPos(1, 0, 1);
        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos(2, 1, 3);
        Map<BlockPos, BlockState> inputBlocks = new LinkedHashMap<>();
        inputBlocks.put(mutablePos, Blocks.COBBLESTONE.defaultBlockState());
        List<BlockPos> markerInput = new ArrayList<>();
        markerInput.add(mutablePos);
        Map<String, List<BlockPos>> inputMarkers = new LinkedHashMap<>();
        inputMarkers.put("door", markerInput);

        BlueprintDefinition original = new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", "immutable_test"),
                "Immutable Test",
                "test",
                new Vec3i(4, 3, 4),
                mutableAnchor,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.FULL_FOOTPRINT,
                inputBlocks,
                inputMarkers
        );

        // Mutating caller inputs must not leak into BlueprintDefinition
        mutableAnchor.set(99, 99, 99);
        mutablePos.set(88, 88, 88);
        inputBlocks.clear();
        markerInput.clear();
        inputMarkers.clear();

        assertEquals(new BlockPos(1, 0, 1), original.anchorOffset());
        assertTrue(original.blocks().containsKey(new BlockPos(2, 1, 3)));
        assertEquals(List.of(new BlockPos(2, 1, 3)), original.markers().get("door"));

        // Returned maps and lists must reject mutation
        assertThrows(UnsupportedOperationException.class,
                () -> original.blocks().put(BlockPos.ZERO, Blocks.STONE.defaultBlockState()));
        assertThrows(UnsupportedOperationException.class,
                () -> original.markers().put("extra", List.of()));
        assertThrows(UnsupportedOperationException.class,
                () -> original.markers().get("door").add(BlockPos.ZERO));

        BlueprintDefinition transformed = BlueprintTransformer.transform(original, Rotation.CLOCKWISE_90, Mirror.LEFT_RIGHT);
        assertThrows(UnsupportedOperationException.class,
                () -> transformed.blocks().put(BlockPos.ZERO, Blocks.STONE.defaultBlockState()));
        assertThrows(UnsupportedOperationException.class,
                () -> transformed.markers().put("extra", List.of()));
        assertThrows(UnsupportedOperationException.class,
                () -> transformed.markers().get("door").add(BlockPos.ZERO));
    }

    private static BlockPos expectedTransformPos(BlockPos local, BlockPos anchor, Rotation rotation, Mirror mirror) {
        int rx = local.getX() - anchor.getX();
        int ry = local.getY() - anchor.getY();
        int rz = local.getZ() - anchor.getZ();

        int rotX = switch (rotation) {
            case NONE -> rx;
            case CLOCKWISE_90 -> -rz;
            case CLOCKWISE_180 -> -rx;
            case COUNTERCLOCKWISE_90 -> rz;
        };
        int rotZ = switch (rotation) {
            case NONE -> rz;
            case CLOCKWISE_90 -> rx;
            case CLOCKWISE_180 -> -rz;
            case COUNTERCLOCKWISE_90 -> -rx;
        };

        int mirX = mirror == Mirror.FRONT_BACK ? -rotX : rotX;
        int mirZ = mirror == Mirror.LEFT_RIGHT ? -rotZ : rotZ;

        return new BlockPos(mirX + anchor.getX(), ry + anchor.getY(), mirZ + anchor.getZ());
    }

    private static StairsShape expectedStairOuterLeftShape(Direction rotatedFacing, Mirror mirror) {
        if (mirror == Mirror.LEFT_RIGHT && rotatedFacing.getAxis() == Direction.Axis.Z) {
            return StairsShape.OUTER_RIGHT;
        }
        if (mirror == Mirror.FRONT_BACK && rotatedFacing.getAxis() == Direction.Axis.X) {
            return StairsShape.OUTER_RIGHT;
        }
        return StairsShape.OUTER_LEFT;
    }
}
