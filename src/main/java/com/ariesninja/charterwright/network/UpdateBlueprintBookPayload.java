package com.ariesninja.charterwright.network;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client -> Server packet submitting updated selection settings for the player's held Blueprint Book.
 */
public record UpdateBlueprintBookPayload(BlueprintBookSelection selection) implements CustomPacketPayload {

    public static final Type<UpdateBlueprintBookPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "update_blueprint_book"));

    public static final StreamCodec<FriendlyByteBuf, UpdateBlueprintBookPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> BlueprintBookSelection.STREAM_CODEC.encode(buf, payload.selection()),
            buf -> new UpdateBlueprintBookPayload(BlueprintBookSelection.STREAM_CODEC.decode(buf))
    );

    public UpdateBlueprintBookPayload {
        selection = selection != null ? selection : BlueprintBookSelection.DEFAULT;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
