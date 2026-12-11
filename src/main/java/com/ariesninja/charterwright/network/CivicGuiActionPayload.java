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
 * Client -> Server payload carrying actions triggered from the Construction Controller,
 * Charter Stone, or City Planner MenuProvider GUIs.
 */
public record CivicGuiActionPayload(
        Action action,
        BlockPos anchorPos,
        UUID targetId,
        String value,
        boolean confirmed
) implements CustomPacketPayload {

    public enum Action {
        CANCEL_STRUCTURE,
        DECONSTRUCT_STRUCTURE,
        UPGRADE_SETTLEMENT_TIER,
        SET_LEADER_TITLE,
        DESTROY_CHARTER_STONE,
        CITY_SELECT_PRESET,
        CITY_SELECT_PALETTE,
        CITY_GENERATE,
        CITY_DEMOLISH,
        TRIGGER_RAID,
        REPAIR_SETTLEMENT,
        TOGGLE_PERIODIC_RAIDS,
        RALLY_GUARDS_GATES,
        RECALL_GUARDS_POST,
        SET_GARRISON_POSTURE,
        SET_FOUNDATION_DEPTH,
        TELEPORT_TO_SETTLEMENT,
        REFRESH
    }

    public static final UUID EMPTY_UUID = new UUID(0L, 0L);

    public static final Type<CivicGuiActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "civic_gui_action"));

    public static final StreamCodec<FriendlyByteBuf, CivicGuiActionPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeUtf(payload.action().name());
                buf.writeBlockPos(payload.anchorPos());
                buf.writeUUID(payload.targetId());
                buf.writeUtf(payload.value());
                buf.writeBoolean(payload.confirmed());
            },
            buf -> new CivicGuiActionPayload(
                    Action.valueOf(buf.readUtf()),
                    buf.readBlockPos(),
                    buf.readUUID(),
                    buf.readUtf(),
                    buf.readBoolean()
            )
    );

    public CivicGuiActionPayload {
        Objects.requireNonNull(action, "action");
        anchorPos = anchorPos != null ? anchorPos.immutable() : BlockPos.ZERO;
        targetId = targetId != null ? targetId : EMPTY_UUID;
        value = value == null ? "" : value;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
