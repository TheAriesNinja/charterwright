package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.network.SyncPodiumRosterPayload;
import com.ariesninja.charterwright.zone.InformationPodiumService.CensusEntry;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.UUID;

/**
 * Client cache storing the latest {@link SyncPodiumRosterPayload} snapshot received for
 * the Civic Information Podium GUI.
 */
public final class ClientPodiumRosterCache {

    private static volatile SyncPodiumRosterPayload lastRoster = new SyncPodiumRosterPayload(
            SyncPodiumRosterPayload.EMPTY_UUID,
            "No Settlement Linked",
            "",
            BlockPos.ZERO,
            List.of()
    );

    private ClientPodiumRosterCache() {
    }

    public static void handleSync(SyncPodiumRosterPayload payload) {
        if (payload != null) {
            lastRoster = payload;
        }
    }

    public static SyncPodiumRosterPayload getLastRoster() {
        return lastRoster;
    }

    public static UUID getZoneId() {
        return lastRoster.zoneId();
    }

    public static String getZoneName() {
        return lastRoster.zoneName();
    }

    public static String getTierName() {
        return lastRoster.tierName();
    }

    public static List<CensusEntry> getEntries() {
        return lastRoster.entries();
    }
}
