package com.ariesninja.charterwright.network;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.blueprint.BlueprintShareCodec;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client -> Server payload submitting a blueprint share code or JSON snippet for server-side
 * parsing, registration, and immediate selection in the player's Architect's Blueprint Book.
 */
public record ImportBlueprintPayload(String name, String shareCode) implements CustomPacketPayload {

    public static final int MAX_NAME_LENGTH = 64;

    public static final Type<ImportBlueprintPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "import_blueprint"));

    public static final StreamCodec<FriendlyByteBuf, ImportBlueprintPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeUtf(payload.name(), MAX_NAME_LENGTH);
                buf.writeUtf(payload.shareCode(), BlueprintShareCodec.MAX_SHARE_CODE_LENGTH);
            },
            buf -> new ImportBlueprintPayload(
                    buf.readUtf(MAX_NAME_LENGTH),
                    buf.readUtf(BlueprintShareCodec.MAX_SHARE_CODE_LENGTH)
            )
    );

    public ImportBlueprintPayload {
        name = BlueprintShareCodec.sanitizeBlueprintPathName(name);
        if (shareCode == null) {
            shareCode = "";
        } else {
            String trimmed = shareCode.trim();
            shareCode = trimmed.length() > BlueprintShareCodec.MAX_SHARE_CODE_LENGTH
                    ? trimmed.substring(0, BlueprintShareCodec.MAX_SHARE_CODE_LENGTH)
                    : trimmed;
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
