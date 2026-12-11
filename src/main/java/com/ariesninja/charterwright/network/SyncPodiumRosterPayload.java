package com.ariesninja.charterwright.network;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.InformationPodiumService;
import com.ariesninja.charterwright.zone.InformationPodiumService.CensusEntry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server -> Client payload synchronizing the live settlement census roster for an Information Podium.
 */
public record SyncPodiumRosterPayload(
        UUID zoneId,
        String zoneName,
        String tierName,
        BlockPos anchorPos,
        List<CensusEntry> entries
) implements CustomPacketPayload {

    public static final UUID EMPTY_UUID = new UUID(0L, 0L);

    public static final Type<SyncPodiumRosterPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "sync_podium_roster"));

    public static final StreamCodec<FriendlyByteBuf, SyncPodiumRosterPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeUUID(payload.zoneId());
                buf.writeUtf(payload.zoneName());
                buf.writeUtf(payload.tierName());
                buf.writeBlockPos(payload.anchorPos());
                buf.writeVarInt(payload.entries().size());
                for (CensusEntry entry : payload.entries()) {
                    CensusEntry.encode(buf, entry);
                }
            },
            buf -> {
                UUID zId = buf.readUUID();
                String zName = buf.readUtf();
                String tName = buf.readUtf();
                BlockPos pos = buf.readBlockPos();
                int count = buf.readVarInt();
                List<CensusEntry> list = new ArrayList<>(Math.max(0, count));
                for (int i = 0; i < count; i++) {
                    list.add(CensusEntry.decode(buf));
                }
                return new SyncPodiumRosterPayload(zId, zName, tName, pos, list);
            }
    );

    public SyncPodiumRosterPayload {
        zoneId = zoneId != null ? zoneId : EMPTY_UUID;
        zoneName = (zoneName == null || zoneName.isBlank()) ? "No Settlement Linked" : zoneName;
        tierName = tierName == null ? "" : tierName;
        anchorPos = anchorPos != null ? anchorPos.immutable() : BlockPos.ZERO;
        entries = entries == null ? List.of() : List.copyOf(entries);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static SyncPodiumRosterPayload capture(
            ServerLevel level,
            BlockPos anchorPos,
            @Nullable CivicZoneRecord zone
    ) {
        if (zone == null) {
            return new SyncPodiumRosterPayload(EMPTY_UUID, "No Settlement Linked", "", anchorPos, List.of());
        }
        List<CensusEntry> entries = InformationPodiumService.collectZoneCensus(level, zone.zoneId());
        return new SyncPodiumRosterPayload(
                zone.zoneId(),
                zone.name(),
                zone.tier().displayName(),
                anchorPos,
                entries
        );
    }
}
