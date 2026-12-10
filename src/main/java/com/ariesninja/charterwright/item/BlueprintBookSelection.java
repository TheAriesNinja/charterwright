package com.ariesninja.charterwright.item;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Rotation;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * Immutable configuration stored inside an Architect's Blueprint Book ItemStack.
 */
public record BlueprintBookSelection(
        @Nullable ResourceLocation selectedBlueprintId,
        int rotationSteps,
        MirrorMode mirrorMode,
        TerrainPolicy terrainPolicy,
        RegionalPalette palette
) {
    public static final ResourceLocation DEFAULT_BLUEPRINT_ID =
            ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "watchpost_starter");

    public static final BlueprintBookSelection DEFAULT = new BlueprintBookSelection(
            DEFAULT_BLUEPRINT_ID,
            0,
            MirrorMode.NONE,
            TerrainPolicy.SURFACE_CLEARING,
            RegionalPalette.DEFAULT
    );

    public static final StreamCodec<FriendlyByteBuf, BlueprintBookSelection> STREAM_CODEC = StreamCodec.of(
            (buf, val) -> {
                buf.writeResourceLocation(val.selectedBlueprintId());
                buf.writeVarInt(val.rotationSteps());
                buf.writeVarInt(val.mirrorMode().ordinal());
                buf.writeVarInt(val.terrainPolicy().ordinal());
                buf.writeVarInt(val.palette().ordinal());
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
                return new BlueprintBookSelection(id, rot, mirror, policy, pal);
            }
    );

    public BlueprintBookSelection(
            @Nullable ResourceLocation selectedBlueprintId,
            int rotationSteps,
            MirrorMode mirrorMode,
            TerrainPolicy terrainPolicy
    ) {
        this(selectedBlueprintId, rotationSteps, mirrorMode, terrainPolicy, RegionalPalette.DEFAULT);
    }

    public BlueprintBookSelection {
        selectedBlueprintId = selectedBlueprintId != null ? selectedBlueprintId : DEFAULT_BLUEPRINT_ID;
        rotationSteps = Math.floorMod(rotationSteps, 4);
        mirrorMode = mirrorMode != null ? mirrorMode : MirrorMode.NONE;
        terrainPolicy = terrainPolicy != null ? terrainPolicy : TerrainPolicy.SURFACE_CLEARING;
        palette = palette != null ? palette : RegionalPalette.DEFAULT;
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
        return new BlueprintBookSelection(id, rotationSteps, mirrorMode, terrainPolicy, palette);
    }

    public BlueprintBookSelection rotateClockwise() {
        return new BlueprintBookSelection(selectedBlueprintId, (rotationSteps + 1) % 4, mirrorMode, terrainPolicy, palette);
    }

    public BlueprintBookSelection cycleMirror() {
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode.next(), terrainPolicy, palette);
    }

    public BlueprintBookSelection cycleTerrainPolicy() {
        TerrainPolicy[] all = TerrainPolicy.values();
        TerrainPolicy next = all[(terrainPolicy.ordinal() + 1) % all.length];
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode, next, palette);
    }

    public BlueprintBookSelection withPalette(@Nullable RegionalPalette nextPalette) {
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode, terrainPolicy, nextPalette);
    }

    public BlueprintBookSelection cyclePalette() {
        return new BlueprintBookSelection(selectedBlueprintId, rotationSteps, mirrorMode, terrainPolicy, palette.next());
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
        return new BlueprintBookSelection(id, rot, mirror, policy, pal);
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
