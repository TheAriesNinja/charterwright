package com.ariesninja.charterwright.network;

import com.ariesninja.charterwright.Charterwright;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.UUID;

/**
 * Client -> Server payload carrying actions from the Civic Information Podium UI
 * ({@code REFRESH}, {@code REFOCUS_TASK}, {@code RECALL_HOME}).
 */
public record PodiumActionPayload(
        Action action,
        BlockPos anchorPos,
        UUID zoneId,
        UUID entityUuid
) implements CustomPacketPayload {

    public enum Action {
        REFRESH,
        REFOCUS_TASK,
        RECALL_HOME
    }

    public static final UUID EMPTY_UUID = new UUID(0L, 0L);

    public static final Type<PodiumActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "podium_action"));

    public static final StreamCodec<FriendlyByteBuf, PodiumActionPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeUtf(payload.action().name());
                buf.writeBlockPos(payload.anchorPos());
                buf.writeUUID(payload.zoneId());
                buf.writeUUID(payload.entityUuid());
            },
            buf -> new PodiumActionPayload(
                    Action.valueOf(buf.readUtf()),
                    buf.readBlockPos(),
                    buf.readUUID(),
                    buf.readUUID()
            )
    );

    public PodiumActionPayload {
        Objects.requireNonNull(action, "action");
        anchorPos = anchorPos != null ? anchorPos.immutable() : BlockPos.ZERO;
        zoneId = zoneId != null ? zoneId : EMPTY_UUID;
        entityUuid = entityUuid != null ? entityUuid : EMPTY_UUID;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
