package com.ariesninja.charterwright.client;

import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.CityProgressSummary;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.SettlementWaypoint;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.ZoneSummary;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/**
 * Client-side cache of live server load metrics, active Civic Core zones, and wireframe overlay toggles.
 */
public final class ClientZoneStateCache {

    public enum ZonePreviewStatus {
        VALID_IN_ZONE,
        OUT_OF_BOUNDS,
        OVERLAPS_STRUCTURE,
        WILDERNESS
    }

    public record PreviewEvaluation(ZonePreviewStatus status, @Nullable String warningMessage, @Nullable ZoneSummary zone) {
    }

    @Nullable
    private static volatile SyncCivicGuiStatePayload latestState;
    private static volatile boolean showZoneBounds = false;
    private static volatile boolean showCityBounds = false;

    private ClientZoneStateCache() {
    }

    public static void handleSync(SyncCivicGuiStatePayload payload) {
        latestState = payload;
    }

    @Nullable
    public static SyncCivicGuiStatePayload getLatestState() {
        return latestState;
    }

    public static ServerHealthMonitor.ServerLoadSnapshot getLoadSnapshot() {
        SyncCivicGuiStatePayload state = latestState;
        return state != null ? state.toLoadSnapshot() : ServerHealthMonitor.ServerLoadSnapshot.nominal();
    }

    public static List<ZoneSummary> getZones() {
        SyncCivicGuiStatePayload state = latestState;
        return state != null ? state.zones() : List.of();
    }

    public static List<SettlementWaypoint> getWorldSettlements() {
        SyncCivicGuiStatePayload state = latestState;
        return state != null ? state.worldSettlements() : List.of();
    }

    @Nullable
    public static CityProgressSummary getActiveCity() {
        SyncCivicGuiStatePayload state = latestState;
        return state != null ? state.activeCity() : null;
    }

    public static boolean isShowZoneBounds() {
        return showZoneBounds;
    }

    public static void toggleShowZoneBounds() {
        showZoneBounds = !showZoneBounds;
    }

    public static boolean isShowCityBounds() {
        return showCityBounds;
    }

    public static void toggleShowCityBounds() {
        showCityBounds = !showCityBounds;
    }

    public static Optional<ZoneSummary> findZoneAt(BlockPos pos) {
        for (ZoneSummary zone : getZones()) {
            if (zone.contains(pos)) {
                return Optional.of(zone);
            }
        }
        return Optional.empty();
    }

    public static Optional<ZoneSummary> findZoneByAnchor(BlockPos anchorPos) {
        for (ZoneSummary zone : getZones()) {
            if (anchorPos.equals(zone.charterStonePos()) || anchorPos.equals(zone.controllerPos())) {
                return Optional.of(zone);
            }
        }
        return Optional.empty();
    }

    public static PreviewEvaluation evaluatePreview(AABB box) {
        if (box == null) {
            return new PreviewEvaluation(ZonePreviewStatus.WILDERNESS, null, null);
        }
        BoundingBox intBox = new BoundingBox(
                (int) Math.floor(box.minX),
                (int) Math.floor(box.minY),
                (int) Math.floor(box.minZ),
                (int) Math.ceil(box.maxX) - 1,
                (int) Math.ceil(box.maxY) - 1,
                (int) Math.ceil(box.maxZ) - 1
        );
        BlockPos anchorCheck = new BlockPos(intBox.minX(), intBox.minY(), intBox.minZ());

        // Find if anchor sits inside a paired zone OR intersects any zone's cube
        ZoneSummary matchingZone = null;
        for (ZoneSummary z : getZones()) {
            if ((z.paired() || z.controllerPos() != null) && (z.contains(anchorCheck) || z.cubeBounds().intersects(intBox))) {
                matchingZone = z;
                break;
            }
        }
        if (matchingZone == null) {
            return new PreviewEvaluation(ZonePreviewStatus.WILDERNESS, null, null);
        }
        if (!matchingZone.containsBox(intBox)) {
            int spanX = matchingZone.cubeBounds().getXSpan();
            int spanZ = matchingZone.cubeBounds().getZSpan();
            return new PreviewEvaluation(
                    ZonePreviewStatus.OUT_OF_BOUNDS,
                    "Outside bound settlement '" + matchingZone.name() + "' bounds (" + spanX + "x" + spanZ + ")!",
                    matchingZone
            );
        }
        if (matchingZone.intersectsActiveStructure(intBox)) {
            return new PreviewEvaluation(
                    ZonePreviewStatus.OVERLAPS_STRUCTURE,
                    "Overlaps an existing zone structure!",
                    matchingZone
            );
        }
        return new PreviewEvaluation(
                ZonePreviewStatus.VALID_IN_ZONE,
                "Inside bound settlement '" + matchingZone.name() + "' — Right-click to build",
                matchingZone
        );
    }
}
