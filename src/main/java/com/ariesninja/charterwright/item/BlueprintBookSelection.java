package com.ariesninja.charterwright.item;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.blueprint.StructureScannerService;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Optional;

/**
 * Immutable configuration stored inside an Architect's Blueprint Book ItemStack,
 * including build transform options and Capture/Scan corner coordinates.
 */
public record BlueprintBookSelection(
        @Nullable ResourceLocation selectedBlueprintId,
        int rotationSteps,
        MirrorMode mirrorMode,
        TerrainPolicy terrainPolicy,
        RegionalPalette palette,
        boolean scanMode,
        @Nullable BlockPos scanCorner1,
        @Nullable BlockPos scanCorner2
) {
    public static final ResourceLocation DEFAULT_BLUEPRINT_ID =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "watchpost_starter");

    public static final BlueprintBookSelection DEFAULT = new BlueprintBookSelection(
            DEFAULT_BLUEPRINT_ID,
            0,
            MirrorMode.NONE,
            TerrainPolicy.SURFACE_CLEARING,
            RegionalPalette.DEFAULT,
            false,
            null,
            null
    );

    public static final StreamCodec<FriendlyByteBuf, BlueprintBookSelection> STREAM_CODEC = StreamCodec.of(
            (buf, val) -> {
                buf.writeResourceLocation(val.selectedBlueprintId());
                buf.writeVarInt(val.rotationSteps());
                buf.writeVarInt(val.mirrorMode().ordinal());
                buf.writeVarInt(val.terrainPolicy().ordinal());
                buf.writeVarInt(val.palette().ordinal());
                buf.writeBoolean(val.scanMode());
                buf.writeBoolean(val.scanCorner1() != null);
                if (val.scanCorner1() != null) {
                    buf.writeBlockPos(val.scanCorner1());
                }
                buf.writeBoolean(val.scanCorner2() != null);
                if (val.scanCorner2() != null) {
                    buf.writeBlockPos(val.scanCorner2());
                }
            },
            buf -> {
                ResourceLocation id = buf.readResourceLocation();
                int rot = Math.floorMod(buf.readVarInt(), 4);
                MirrorMode[] mirrors = MirrorMode.values();
                int mOrd = buf.readVarInt();
                MirrorMode mirror = (mOrd >= 0 && mOrd < mirrors.length) ? mirrors[mOrd] : MirrorMode.NONE;
                TerrainPolicy[] policies = TerrainPolicy.values();
                int pOrd = buf.readVarInt();
                TerrainPolicy policy = (pOrd >= 0 && pOrd < policies.length) ? policies[pOrd] : TerrainPolicy.SURFACE_CLEARING;
                RegionalPalette[] palettes = RegionalPalette.values();
                int palOrd = buf.readableBytes() > 0 ? buf.readVarInt() : 0;
                RegionalPalette pal = (palOrd >= 0 && palOrd < palettes.length) ? palettes[palOrd] : RegionalPalette.DEFAULT;
                boolean scan = buf.readableBytes() > 0 && buf.readBoolean();
                BlockPos c1 = (buf.readableBytes() > 0 && buf.readBoolean()) ? buf.readBlockPos() : null;
                BlockPos c2 = (buf.readableBytes() > 0 && buf.readBoolean()) ? buf.readBlockPos() : null;
                return new BlueprintBookSelection(id, rot, mirror, policy, pal, scan, c1, c2);
            }
    );

    public BlueprintBookSelection(
            @Nullable ResourceLocation selectedBlueprintId,
            int rotationSteps,
            MirrorMode mirrorMode,
            TerrainPolicy terrainPolicy
    ) {
        this(selectedBlueprintId, rotationSteps, mirrorMode, terrainPolicy, RegionalPalette.DEFAULT, false, null, null);
    }

    public BlueprintBookSelection(
            @Nullable ResourceLocation selectedBlueprintId,
            int rotationSteps,
            MirrorMode mirrorMode,
            TerrainPolicy terrainPolicy,
            RegionalPalette palette
    ) {
        this(selectedBlueprintId, rotationSteps, mirrorMode, terrainPolicy, palette, false, null, null);
    }

    public BlueprintBookSelection {
        selectedBlueprintId = selectedBlueprintId != null ? selectedBlueprintId : DEFAULT_BLUEPRINT_ID;
        rotationSteps = Math.floorMod(rotationSteps, 4);
        mirrorMode = mirrorMode != null ? mirrorMode : MirrorMode.NONE;
        terrainPolicy = terrainPolicy != null ? terrainPolicy : TerrainPolicy.SURFACE_CLEARING;
        palette = palette != null ? palette : RegionalPalette.DEFAULT;
        scanCorner1 = scanCorner1 != null ? scanCorner1.immutable() : null;
        scanCorner2 = scanCorner2 != null ? scanCorner2.immutable() : null;
    }

    public int rotationDegrees() {
        return rotationSteps * 90;
    }

    public Rotation toVanillaRotation() {
        return switch (rotationSteps) {
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    public BlueprintBookSelection withSelectedBlueprint(@Nullable ResourceLocation id) {
        return new BlueprintBookSelection(id, rotationSteps, mirrorMode, terrainPolicy, palette, scanMode, scanCorner1, scanCorner2);
    }

    public BlueprintBookSelection rotateClockwise() {
        return new BlueprintBookSelection(selectedBlueprintId, (rotationSteps + 1) % 4, mirrorMode, terrainPolicy, palette, scanMode, scanCorner1, scanCorner2);
    }

    public BlueprintBookSelection cycleMirror() {
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode.next(), terrainPolicy, palette, scanMode, scanCorner1, scanCorner2);
    }

    public BlueprintBookSelection cycleTerrainPolicy() {
        TerrainPolicy[] all = TerrainPolicy.values();
        TerrainPolicy next = all[(terrainPolicy.ordinal() + 1) % all.length];
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode, next, palette, scanMode, scanCorner1, scanCorner2);
    }

    public BlueprintBookSelection withPalette(@Nullable RegionalPalette nextPalette) {
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode, terrainPolicy, nextPalette, scanMode, scanCorner1, scanCorner2);
    }

    public BlueprintBookSelection cyclePalette() {
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode, terrainPolicy, palette.next(), scanMode, scanCorner1, scanCorner2);
    }

    public BlueprintBookSelection cyclePalette(@Nullable Collection<String> enabledPackIds) {
        return new BlueprintBookSelection(
                selectedBlueprintId,
                rotationSteps,
                mirrorMode,
                terrainPolicy,
                RegionalPalette.nextAvailable(palette, enabledPackIds),
                scanMode,
                scanCorner1,
                scanCorner2
        );
    }

    public BlueprintBookSelection toggleScanMode() {
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode, terrainPolicy, palette, !scanMode, scanCorner1, scanCorner2);
    }

    public BlueprintBookSelection withScanMode(boolean nextScanMode) {
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode, terrainPolicy, palette, nextScanMode, scanCorner1, scanCorner2);
    }

    public BlueprintBookSelection withScanCorner1(@Nullable BlockPos c1) {
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode, terrainPolicy, palette, scanMode, c1, scanCorner2);
    }

    public BlueprintBookSelection withScanCorner2(@Nullable BlockPos c2) {
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode, terrainPolicy, palette, scanMode, scanCorner1, c2);
    }

    public BlueprintBookSelection clearScanCorners() {
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode, terrainPolicy, palette, scanMode, null, null);
    }

    public Optional<BoundingBox> scanBoundingBox() {
        if (scanCorner1 == null || scanCorner2 == null) {
            return Optional.empty();
        }
        return Optional.of(BoundingBox.fromCorners(scanCorner1, scanCorner2));
    }

    public boolean isScanVolumeValid() {
        Optional<BoundingBox> boxOpt = scanBoundingBox();
        if (boxOpt.isEmpty()) {
            return false;
        }
        BoundingBox box = boxOpt.get();
        return box.getXSpan() >= 1 && box.getXSpan() <= StructureScannerService.MAX_SCAN_DIM
                && box.getYSpan() >= 1 && box.getYSpan() <= StructureScannerService.MAX_SCAN_DIM
                && box.getZSpan() >= 1 && box.getZSpan() <= StructureScannerService.MAX_SCAN_DIM;
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        if (selectedBlueprintId != null) {
            tag.putString("SelectedBlueprintId", selectedBlueprintId.toString());
        }
        tag.putInt("RotationSteps", rotationSteps);
        tag.putString("MirrorMode", mirrorMode.name());
        tag.putString("TerrainPolicy", terrainPolicy.name());
        tag.putString("Palette", palette.name());
        tag.putBoolean("ScanMode", scanMode);
        if (scanCorner1 != null) {
            tag.putBoolean("HasScanC1", true);
            tag.putInt("ScanC1X", scanCorner1.getX());
            tag.putInt("ScanC1Y", scanCorner1.getY());
            tag.putInt("ScanC1Z", scanCorner1.getZ());
        } else {
            tag.putBoolean("HasScanC1", false);
        }
        if (scanCorner2 != null) {
            tag.putBoolean("HasScanC2", true);
            tag.putInt("ScanC2X", scanCorner2.getX());
            tag.putInt("ScanC2Y", scanCorner2.getY());
            tag.putInt("ScanC2Z", scanCorner2.getZ());
        } else {
            tag.putBoolean("HasScanC2", false);
        }
        return tag;
    }

    public static BlueprintBookSelection fromTag(@Nullable CompoundTag tag) {
        if (tag == null || tag.isEmpty()) {
            return DEFAULT;
        }
        ResourceLocation id = tag.contains("SelectedBlueprintId", Tag.TAG_STRING)
                ? ResourceLocation.tryParse(tag.getString("SelectedBlueprintId"))
                : DEFAULT_BLUEPRINT_ID;
        int rot = Math.floorMod(tag.getInt("RotationSteps"), 4);
        MirrorMode mirror = MirrorMode.fromString(
                tag.contains("MirrorMode", Tag.TAG_STRING) ? tag.getString("MirrorMode") : null);
        TerrainPolicy policy = parseTerrainPolicy(
                tag.contains("TerrainPolicy", Tag.TAG_STRING) ? tag.getString("TerrainPolicy") : null);
        RegionalPalette pal = RegionalPalette.fromString(
                tag.contains("Palette", Tag.TAG_STRING) ? tag.getString("Palette") : null);
        boolean scan = tag.getBoolean("ScanMode");
        BlockPos c1 = tag.getBoolean("HasScanC1")
                ? new BlockPos(tag.getInt("ScanC1X"), tag.getInt("ScanC1Y"), tag.getInt("ScanC1Z"))
                : null;
        BlockPos c2 = tag.getBoolean("HasScanC2")
                ? new BlockPos(tag.getInt("ScanC2X"), tag.getInt("ScanC2Y"), tag.getInt("ScanC2Z"))
                : null;
        return new BlueprintBookSelection(id, rot, mirror, policy, pal, scan, c1, c2);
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
}
