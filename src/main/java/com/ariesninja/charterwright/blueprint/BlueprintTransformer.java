package com.ariesninja.charterwright.blueprint;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Canonical coordinate, dimension, marker, and blockstate transformations for {@link BlueprintDefinition}.
 */
public final class BlueprintTransformer {

    private BlueprintTransformer() {}

    /**
     * Transforms an entire blueprint using the canonical order:
     * Local -> Subtract anchorOffset -> Rotate Y -> Mirror X/Z -> Re-anchor.
     */
    public static BlueprintDefinition transform(BlueprintDefinition def, Rotation rotation, Mirror mirror) {
        Objects.requireNonNull(def, "def");
        Objects.requireNonNull(rotation, "rotation");
        Objects.requireNonNull(mirror, "mirror");

        if (rotation == Rotation.NONE && mirror == Mirror.NONE) {
            return def;
        }

        BlockPos anchor = def.anchorOffset();
        Vec3i transformedSize = transformSize(def.size(), rotation);
        Direction transformedFacing = mirror.mirror(rotation.rotate(def.defaultFacing()));

        Map<BlockPos, BlockState> transformedBlocks = new LinkedHashMap<>(def.blocks().size());
        for (Map.Entry<BlockPos, BlockState> entry : def.blocks().entrySet()) {
            BlockPos newPos = transformPos(entry.getKey(), anchor, rotation, mirror);
            BlockState newState = transformState(entry.getValue(), rotation, mirror);
            transformedBlocks.put(newPos, newState);
        }

        Map<String, List<BlockPos>> transformedMarkers = new LinkedHashMap<>(def.markers().size());
        for (Map.Entry<String, List<BlockPos>> entry : def.markers().entrySet()) {
            List<BlockPos> mapped = entry.getValue().stream()
                    .map(pos -> transformPos(pos, anchor, rotation, mirror))
                    .toList();
            transformedMarkers.put(entry.getKey(), mapped);
        }

        return new BlueprintDefinition(
                def.id(),
                def.displayName(),
                def.category(),
                transformedSize,
                anchor,
                transformedFacing,
                def.defaultTerrainPolicy(),
                def.foundationMode(),
                transformedBlocks,
                transformedMarkers
        );
    }

    /**
     * Transforms a single local coordinate around {@code anchorOffset}:
     * Local -> Subtract anchorOffset -> Rotate Y -> Mirror X/Z -> Re-anchor.
     */
    public static BlockPos transformPos(BlockPos localPos, BlockPos anchorOffset, Rotation rotation, Mirror mirror) {
        Objects.requireNonNull(localPos, "localPos");
        Objects.requireNonNull(anchorOffset, "anchorOffset");
        Objects.requireNonNull(rotation, "rotation");
        Objects.requireNonNull(mirror, "mirror");

        int rx = localPos.getX() - anchorOffset.getX();
        int ry = localPos.getY() - anchorOffset.getY();
        int rz = localPos.getZ() - anchorOffset.getZ();

        int rotX;
        int rotZ;
        switch (rotation) {
            case CLOCKWISE_90 -> {
                rotX = -rz;
                rotZ = rx;
            }
            case CLOCKWISE_180 -> {
                rotX = -rx;
                rotZ = -rz;
            }
            case COUNTERCLOCKWISE_90 -> {
                rotX = rz;
                rotZ = -rx;
            }
            case NONE -> {
                rotX = rx;
                rotZ = rz;
            }
            default -> throw new IllegalStateException("Unexpected rotation: " + rotation);
        }

        int mirX;
        int mirZ;
        switch (mirror) {
            case LEFT_RIGHT -> {
                mirX = rotX;
                mirZ = -rotZ;
            }
            case FRONT_BACK -> {
                mirX = -rotX;
                mirZ = rotZ;
            }
            case NONE -> {
                mirX = rotX;
                mirZ = rotZ;
            }
            default -> throw new IllegalStateException("Unexpected mirror: " + mirror);
        }

        return new BlockPos(
                mirX + anchorOffset.getX(),
                ry + anchorOffset.getY(),
                mirZ + anchorOffset.getZ()
        );
    }

    /**
     * Transforms blueprint bounding dimensions; swaps X and Z on 90/270-degree rotations.
     */
    public static Vec3i transformSize(Vec3i size, Rotation rotation) {
        Objects.requireNonNull(size, "size");
        Objects.requireNonNull(rotation, "rotation");

        return switch (rotation) {
            case CLOCKWISE_90, COUNTERCLOCKWISE_90 -> new Vec3i(size.getZ(), size.getY(), size.getX());
            case NONE, CLOCKWISE_180 -> new Vec3i(size.getX(), size.getY(), size.getZ());
        };
    }

    /**
     * Applies canonical rotation followed by mirroring to a {@link BlockState}.
     */
    @SuppressWarnings("deprecation")
    public static BlockState transformState(BlockState state, Rotation rotation, Mirror mirror) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(rotation, "rotation");
        Objects.requireNonNull(mirror, "mirror");
        return state.rotate(rotation).mirror(mirror);
    }

    /**
     * Computes the clockwise {@link Rotation} required to orient {@code defaultFacing} to {@code targetFacing}.
     */
    public static Rotation rotationForFacing(Direction defaultFacing, Direction targetFacing) {
        Objects.requireNonNull(defaultFacing, "defaultFacing");
        Objects.requireNonNull(targetFacing, "targetFacing");
        if (defaultFacing.getAxis() == Direction.Axis.Y || targetFacing.getAxis() == Direction.Axis.Y) {
            throw new IllegalArgumentException(
                    "Both defaultFacing (" + defaultFacing + ") and targetFacing (" + targetFacing + ") must be horizontal");
        }

        int steps = Math.floorMod(targetFacing.get2DDataValue() - defaultFacing.get2DDataValue(), 4);
        return switch (steps) {
            case 0 -> Rotation.NONE;
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> throw new IllegalStateException("Unexpected rotation step count: " + steps);
        };
    }

    /**
     * Computes the {@link Rotation} so a structure defaults to facing toward the player
     * (opposite the player's horizontal look direction).
     */
    public static Rotation rotationToFacePlayer(Direction defaultFacing, Direction playerLookDirection) {
        Objects.requireNonNull(playerLookDirection, "playerLookDirection");
        if (playerLookDirection.getAxis() == Direction.Axis.Y) {
            throw new IllegalArgumentException("playerLookDirection must be horizontal, got " + playerLookDirection);
        }
        return rotationForFacing(defaultFacing, playerLookDirection.getOpposite());
    }
}
