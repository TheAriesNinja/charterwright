package com.ariesninja.charterwright.network;

import com.ariesninja.charterwright.Charterwright;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;

/**
 * Client -> Server packet requesting asynchronous AI blueprint generation from an architectural prompt.
 */
public record RequestAiBlueprintPayload(String prompt) implements CustomPacketPayload {

    public static final int MAX_PROMPT_LENGTH = 256;

    public static final Type<RequestAiBlueprintPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "request_ai_blueprint"));

    public static final StreamCodec<FriendlyByteBuf, RequestAiBlueprintPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> buf.writeUtf(payload.prompt(), MAX_PROMPT_LENGTH),
            buf -> new RequestAiBlueprintPayload(buf.readUtf(MAX_PROMPT_LENGTH))
    );

    public RequestAiBlueprintPayload {
        prompt = sanitizePrompt(prompt);
    }

    public static String sanitizePrompt(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), MAX_PROMPT_LENGTH));
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (!Character.isISOControl(c) || c == ' ') {
                sb.append(c);
            }
        }
        String trimmed = sb.toString().trim();
        return trimmed.length() > MAX_PROMPT_LENGTH ? trimmed.substring(0, MAX_PROMPT_LENGTH) : trimmed;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
