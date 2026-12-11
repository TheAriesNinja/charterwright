package com.ariesninja.charterwright.network;

import com.ariesninja.charterwright.Charterwright;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client -> Server payload submitting a scanned region (Corner 1 .. Corner 2) from the
 * Architect's Blueprint Book to be saved to disk and registered in {@code TemplateRegistry}.
 */
public record SaveScannedBlueprintPayload(
        String name,
        String category,
        BlockPos corner1,
        BlockPos corner2
) implements CustomPacketPayload {

    public static final Type<SaveScannedBlueprintPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "save_scanned_blueprint"));

    public static final StreamCodec<FriendlyByteBuf, SaveScannedBlueprintPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeUtf(payload.name(), 64);
                buf.writeUtf(payload.category(), 32);
                buf.writeBlockPos(payload.corner1());
                buf.writeBlockPos(payload.corner2());
            },
            buf -> new SaveScannedBlueprintPayload(
                    buf.readUtf(64),
                    buf.readUtf(32),
                    buf.readBlockPos(),
                    buf.readBlockPos()
            )
    );

    public SaveScannedBlueprintPayload {
        name = name == null ? "custom_scan" : name.trim();
        category = (category == null || category.isBlank()) ? "custom" : category.trim();
        corner1 = corner1 != null ? corner1.immutable() : BlockPos.ZERO;
        corner2 = corner2 != null ? corner2.immutable() : BlockPos.ZERO;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
