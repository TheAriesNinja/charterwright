package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.city.ZonedLot;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CitizenRosterRecord;
import com.ariesninja.charterwright.zone.CitizenRosterRecord.CitizenSlotEntry;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.GarrisonRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Coordinates functional tier-scaled trading citizens (`Outpost` 2 -> `Hamlet` 5 -> `Village` 8 ->
 * `Town` 12 -> `City Planner` 14), smart building binding, 200-tick sync cadence, death respawn
 * cooldowns, and clean despawn on Charter Stone removal.
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class SettlementCitizenManager {

    public static final int SYNC_INTERVAL_TICKS = 200;
    public static final int RESIDENT_SLOT_BASE = 1000;
    public static final int FARM_SLOT_BASE = 2000;
    public static final int WARDEN_SLOT_BASE = 3000;
    public static final int MAX_ZONE_CITIZENS_AND_RESIDENTS = 40;

    public static int fireWardenCountFor(@Nullable SettlementTier tier, boolean cityPlannerZone) {
        if (cityPlannerZone) {
            return 2;
        }
        if (tier == SettlementTier.TOWN) {
            return 2;
        }
        if (tier == SettlementTier.VILLAGE) {
            return 1;
        }
        return 0;
    }
    public static final Set<String> RESIDENTIAL_HOUSING_TEMPLATES = Set.of(
            "city_townhouse", "duplex_cottage", "boarding_house", "courtyard_villa", "cottage_oak", "timber_cabin"
    );
    private static int tickCounter = 0;

    public static boolean isResidentialHousingTemplate(@Nullable ResourceLocation bpId) {
        if (bpId == null) {
            return false;
        }
        String path = bpId.getPath();
        return RESIDENTIAL_HOUSING_TEMPLATES.contains(path)
                || path.contains("townhouse") || path.contains("duplex")
                || path.contains("boarding") || path.contains("villa");
    }

    public static int computeResidentialHousingCapacity(@Nullable ResourceLocation bpId) {
        if (bpId == null) {
            return 0;
        }
        String path = bpId.getPath();
        if (path.contains("boarding_house")) {
            return 4;
        }
        if (path.contains("city_townhouse") || path.contains("courtyard_villa")) {
            return 3;
        }
        if (path.contains("duplex_cottage")) {
            return 2;
        }
        return isResidentialHousingTemplate(bpId) ? 1 : 0;
    }

    public interface CitizenWorld {
        boolean isLoaded(BlockPos pos);

        boolean isCitizenAlive(UUID citizenUuid);

        void updateCitizenBinding(
                UUID citizenUuid,
                BlockPos homePost,
                BlockPos workstationPos,
                CitizenProfession profession,
                String citizenName
        );

        default void updateCitizenBinding(
                UUID citizenUuid,
                BlockPos homePost,
                BlockPos workstationPos,
                @Nullable BlockPos charterStonePos,
                CitizenProfession profession,
                String citizenName
        ) {
            updateCitizenBinding(citizenUuid, homePost, workstationPos, profession, citizenName);
        }

        Optional<UUID> spawnCitizen(
                UUID settlementId,
                BlockPos homePost,
                BlockPos workstationPos,
                int slotIndex,
                CitizenProfession profession,
                String citizenName
        );

        default Optional<UUID> spawnCitizen(
                UUID settlementId,
                BlockPos homePost,
                BlockPos workstationPos,
                @Nullable BlockPos charterStonePos,
                int slotIndex,
                CitizenProfession profession,
                String citizenName
        ) {
            return spawnCitizen(settlementId, homePost, workstationPos, slotIndex, profession, citizenName);
        }

        void despawnCitizen(UUID citizenUuid);

        static CitizenWorld fromServerLevel(ServerLevel level) {
            return new CitizenWorld() {
                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
                }

                @Override
                public boolean isCitizenAlive(UUID citizenUuid) {
                    Entity e = level.getEntity(citizenUuid);
                    return e instanceof SettlementCitizenEntity c && c.isAlive();
                }

                @Override
                public void updateCitizenBinding(
                        UUID citizenUuid,
                        BlockPos homePost,
                        BlockPos workstationPos,
                        CitizenProfession profession,
                        String citizenName
                ) {
                    updateCitizenBinding(citizenUuid, homePost, workstationPos, null, profession, citizenName);
                }

                @Override
                public void updateCitizenBinding(
                        UUID citizenUuid,
                        BlockPos homePost,
                        BlockPos workstationPos,
                        @Nullable BlockPos charterStonePos,
                        CitizenProfession profession,
                        String citizenName
                ) {
                    Entity e = level.getEntity(citizenUuid);
                    if (e instanceof SettlementCitizenEntity citizen && citizen.isAlive()) {
                        citizen.updateBinding(homePost, workstationPos, charterStonePos, profession, citizenName);
                    }
                }

                @Override
                public Optional<UUID> spawnCitizen(
                        UUID settlementId,
                        BlockPos homePost,
                        BlockPos workstationPos,
                        int slotIndex,
                        CitizenProfession profession,
                        String citizenName
                ) {
                    return spawnCitizen(
                            settlementId, homePost, workstationPos, homePost, slotIndex, profession, citizenName);
                }

                @Override
                public Optional<UUID> spawnCitizen(
                        UUID settlementId,
                        BlockPos homePost,
                        BlockPos workstationPos,
                        @Nullable BlockPos charterStonePos,
                        int slotIndex,
                        CitizenProfession profession,
                        String citizenName
                ) {
                    SettlementCitizenEntity citizen = CWEntities.SETTLEMENT_CITIZEN.get().create(level);
                    if (citizen == null) {
                        return Optional.empty();
                    }
                    BlockPos anchorTarget = workstationPos != null ? workstationPos : homePost;
                    BuilderNpcEntity.BlockGridView grid = BuilderNpcEntity.BlockGridView.fromLevel(level);
                    BoundingBox indoorWindow = new BoundingBox(
                            anchorTarget.getX() - 3,
                            anchorTarget.getY(),
                            anchorTarget.getZ() - 3,
                            anchorTarget.getX() + 3,
                            anchorTarget.getY() + 4,
                            anchorTarget.getZ() + 3
                    );
                    BlockPos spawnPos = findSafeInteriorStandPos(grid, indoorWindow, anchorTarget)
                            .or(() -> BuilderNpcEntity.findSafePerimeterStandPos(grid, anchorTarget))
                            .or(() -> findSurfaceStandPos(level, grid, anchorTarget))
                            .or(() -> BuilderNpcEntity.findSafePerimeterStandPos(grid, homePost))
                            .orElse(anchorTarget.above());

                    citizen.moveTo(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D, 0.0F, 0.0F);
                    citizen.initializeCitizen(
                            settlementId, homePost, workstationPos, charterStonePos, profession, citizenName);
                    if (!level.addFreshEntity(citizen)) {
                        return Optional.empty();
                    }
                    return Optional.of(citizen.getUUID());
                }

                private static Optional<BlockPos> findSurfaceStandPos(
                        ServerLevel level,
                        BuilderNpcEntity.BlockGridView grid,
                        BlockPos xzTarget
                ) {
                    if (!level.isLoaded(xzTarget)) {
                        return Optional.empty();
                    }
                    int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, xzTarget.getX(), xzTarget.getZ());
                    BlockPos candidate = new BlockPos(xzTarget.getX(), surfaceY, xzTarget.getZ());
                    if (BuilderNpcEntity.isSafeStandPosition(grid, candidate)) {
                        return Optional.of(candidate);
                    }
                    return BuilderNpcEntity.findSafePerimeterStandPos(grid, candidate);
                }

                @Override
                public void despawnCitizen(UUID citizenUuid) {
                    Entity e = level.getEntity(citizenUuid);
                    if (e instanceof SettlementCitizenEntity citizen) {
                        citizen.discard();
                    }
                }
            };
        }
    }

    private SettlementCitizenManager() {
    }

    @SubscribeEvent
    public static void onServerTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server == null || !Config.isSettlementCitizensEnabled()) {
            return;
        }
        tickCounter++;
        if ((tickCounter % SYNC_INTERVAL_TICKS) != 0) {
            return;
        }

        CharterSavedData settlementData = CharterSavedData.get(server);
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        long now = System.currentTimeMillis();
        int respawnSeconds = Config.getCitizenRespawnSeconds();

        for (SettlementRecord settlement : SettlementManager.all(settlementData)) {
            ServerLevel level = server.getLevel(settlement.dimension());
            if (level == null || !level.isLoaded(settlement.charterStonePos())) {
                continue;
            }
            Optional<CivicZoneRecord> zoneOpt = zoneData.getById(settlement.settlementId());
            boolean isCityPlanner = zoneOpt.map(CivicZoneRecord::cityPlannerZone).orElse(false);
            List<ZoneStructureRecord> structures = zoneOpt.map(CivicZoneRecord::structures).orElse(List.of());
            syncCitizens(
                    CitizenWorld.fromServerLevel(level),
                    zoneData,
                    settlement.settlementId(),
                    settlement.dimension(),
                    settlement.charterStonePos(),
                    settlement.tier(),
                    isCityPlanner,
                    structures,
                    now,
                    respawnSeconds,
                    true
            );
        }
    }

    public static void syncForServerLevel(ServerLevel level, SettlementRecord settlement) {
        if (level == null || settlement == null || level.getServer() == null) {
            return;
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        Optional<CivicZoneRecord> zoneOpt = zoneData.getById(settlement.settlementId());
        boolean isCityPlanner = zoneOpt.map(CivicZoneRecord::cityPlannerZone).orElse(false);
        List<ZoneStructureRecord> structures = zoneOpt.map(CivicZoneRecord::structures).orElse(List.of());
        syncCitizens(
                CitizenWorld.fromServerLevel(level),
                zoneData,
                settlement.settlementId(),
                settlement.dimension(),
                settlement.charterStonePos(),
                settlement.tier(),
                isCityPlanner,
                structures,
                System.currentTimeMillis(),
                Config.getCitizenRespawnSeconds(),
                Config.isSettlementCitizensEnabled()
        );
    }

    public static void despawnForServerLevel(ServerLevel level, UUID settlementId) {
        if (level == null || settlementId == null || level.getServer() == null) {
            return;
        }
        despawnCitizens(
                CitizenWorld.fromServerLevel(level),
                CharterZoneSavedData.get(level.getServer()),
                settlementId
        );
    }

    /**
     * Computes a staggered, well-spaced perimeter/courtyard sector anchor inside the settlement
     * bounds (at least 10-20 blocks from the Charter Stone and 8+ blocks from adjacent sectors)
     * so outpost/settlement citizens never clump around the Charter Stone when no building exists yet.
     */
    public static BlockPos computeDispersedSectorAnchor(
            BlockPos charterStonePos,
            @Nullable SettlementTier tier,
            int slotIndex
    ) {
        Objects.requireNonNull(charterStonePos, "charterStonePos");
        int halfExtent = tier != null ? Math.max(12, tier.configuredBlockWidth() / 2) : 24;
        int safeSlot = Math.max(0, slotIndex);
        int radius;
        double angleRadians;
        if (safeSlot < 6) {
            radius = Math.min(10, Math.max(8, halfExtent - 6));
            angleRadians = Math.toRadians(safeSlot * 60.0D);
        } else if (safeSlot < 14) {
            radius = Math.min(20, Math.max(16, halfExtent - 4));
            angleRadians = Math.toRadians(22.5D + (safeSlot - 6) * 45.0D);
        } else {
            int ring = (safeSlot - 14) / 8;
            radius = Math.min(halfExtent - 3, 14 + ((ring % 3) * 4));
            angleRadians = Math.toRadians(15.0D + ((safeSlot - 14) % 8) * 45.0D);
        }
        int dx = (int) Math.round(Math.cos(angleRadians) * radius);
        int dz = (int) Math.round(Math.sin(angleRadians) * radius);
        if (dx == 0 && dz == 0) {
            dx = radius;
        }
        return charterStonePos.offset(dx, 0, dz).immutable();
    }

    public static BlockPos resolveWorkstationAnchor(
            CitizenProfession profession,
            BlockPos civicCoreAnchor,
            @Nullable List<ZoneStructureRecord> structures
    ) {
        return resolveWorkstationAnchor(profession, civicCoreAnchor, SettlementTier.OUTPOST, 0, 0, structures);
    }

    public static BlockPos resolveWorkstationAnchor(
            CitizenProfession profession,
            BlockPos civicCoreAnchor,
            @Nullable SettlementTier tier,
            int slotIndex,
            int professionOccurrenceIndex,
            @Nullable List<ZoneStructureRecord> structures
    ) {
        if (structures != null && !structures.isEmpty()) {
            List<ZoneStructureRecord> matching = new ArrayList<>();
            for (ZoneStructureRecord st : structures) {
                if (st.status() == ZoneStructureStatus.COMPLETED
                        && profession.matchesBlueprintPath(st.blueprintId().getPath())) {
                    matching.add(st);
                }
            }
            if (!matching.isEmpty()) {
                ZoneStructureRecord picked = matching.get(Math.floorMod(professionOccurrenceIndex, matching.size()));
                BlockPos center = picked.bounds().getCenter();
                if (matching.size() == 1 && professionOccurrenceIndex > 0) {
                    int offX = ((professionOccurrenceIndex % 2 == 0) ? -2 : 2);
                    int offZ = (professionOccurrenceIndex >= 2 ? 2 : -2);
                    return new BlockPos(center.getX() + offX, picked.bounds().minY(), center.getZ() + offZ);
                }
                return new BlockPos(center.getX(), picked.bounds().minY(), center.getZ());
            }
        }
        return computeDispersedSectorAnchor(civicCoreAnchor, tier, slotIndex);
    }

    /**
     * In City Planner city builds with active/queued buildings, defers spawning a functional citizen
     * until a matching workplace structure reaches {@link ZoneStructureStatus#COMPLETED}.
     */
    public static boolean isCitizenSlotUnlocked(
            CitizenProfession profession,
            boolean cityPlannerZone,
            @Nullable List<ZoneStructureRecord> structures
    ) {
        if (!cityPlannerZone || structures == null || structures.isEmpty()) {
            return true;
        }
        boolean hasIncompleteBuildings = false;
        for (ZoneStructureRecord st : structures) {
            ZoneStructureStatus status = st.status();
            if (status == ZoneStructureStatus.QUEUED
                    || status == ZoneStructureStatus.SITE_PREP
                    || status == ZoneStructureStatus.BUILDING
                    || status == ZoneStructureStatus.WAITING_FOR_RESOURCES) {
                hasIncompleteBuildings = true;
                break;
            }
        }
        if (!hasIncompleteBuildings) {
            return true;
        }
        for (ZoneStructureRecord st : structures) {
            if (st.status() == ZoneStructureStatus.COMPLETED
                    && profession.matchesBlueprintPath(st.blueprintId().getPath())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Searches strictly inside {@code bounds} (avoiding outer perimeter walls when span >= 3) for a
     * solid floor block with 2-block passable headroom, prioritizing positions closest to the room center.
     */
    public static Optional<BlockPos> findSafeInteriorStandPos(
            @Nullable BuilderNpcEntity.BlockGridView grid,
            @Nullable BoundingBox bounds,
            @Nullable BlockPos preferredPos
    ) {
        if (grid == null || bounds == null) {
            return Optional.empty();
        }
        int minX = bounds.getXSpan() >= 3 ? bounds.minX() + 1 : bounds.minX();
        int maxX = bounds.getXSpan() >= 3 ? bounds.maxX() - 1 : bounds.maxX();
        int minZ = bounds.getZSpan() >= 3 ? bounds.minZ() + 1 : bounds.minZ();
        int maxZ = bounds.getZSpan() >= 3 ? bounds.maxZ() - 1 : bounds.maxZ();
        BlockPos center = preferredPos != null ? preferredPos : bounds.getCenter();

        if (preferredPos != null
                && preferredPos.getX() >= minX && preferredPos.getX() <= maxX
                && preferredPos.getZ() >= minZ && preferredPos.getZ() <= maxZ) {
            BlockPos abovePreferred = preferredPos.above();
            if (abovePreferred.getY() <= bounds.maxY() && BuilderNpcEntity.isSafeStandPosition(grid, abovePreferred)) {
                return Optional.of(abovePreferred.immutable());
            }
            if (BuilderNpcEntity.isSafeStandPosition(grid, preferredPos)) {
                return Optional.of(preferredPos.immutable());
            }
        }

        List<BlockPos> candidates = new ArrayList<>();
        int maxFloorSearchY = Math.min(bounds.minY() + 3, bounds.maxY());
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                candidates.add(new BlockPos(x, bounds.minY() + 1, z));
            }
        }
        candidates.sort(Comparator.comparingDouble(p ->
                Math.pow(p.getX() - center.getX(), 2) + Math.pow(p.getZ() - center.getZ(), 2)));

        int[] candidateYs = {
                bounds.minY() + 1,
                bounds.minY(),
                Math.min(bounds.minY() + 2, maxFloorSearchY)
        };
        for (BlockPos xz : candidates) {
            for (int y : candidateYs) {
                BlockPos standPos = new BlockPos(xz.getX(), y, xz.getZ());
                if (BuilderNpcEntity.isSafeStandPosition(grid, standPos)) {
                    return Optional.of(standPos);
                }
            }
        }
        return Optional.empty();
    }

    public static CitizenRosterRecord syncCitizens(
            CitizenWorld world,
            CharterZoneSavedData zoneData,
            UUID settlementId,
            ResourceKey<Level> dimension,
            BlockPos anchorPos,
            SettlementTier tier,
            boolean cityPlannerZone,
            @Nullable List<ZoneStructureRecord> structures,
            long nowMillis,
            int respawnSeconds,
            boolean autoEnabled
    ) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(settlementId, "settlementId");

        CitizenRosterRecord existing = zoneData.getCitizenRoster(settlementId)
                .orElseGet(() -> CitizenRosterRecord.empty(settlementId, dimension, anchorPos, tier, cityPlannerZone));
        if (!autoEnabled || !zoneData.isNpcSpawningAllowed(settlementId) || !world.isLoaded(anchorPos)) {
            return existing;
        }

        List<CitizenProfession> roster = CitizenProfession.rosterFor(tier, cityPlannerZone);
        int cap = roster.size();
        long cooldownMillis = Math.max(10L, respawnSeconds) * 1000L;

        Map<Integer, CitizenSlotEntry> nextSlots = new LinkedHashMap<>(existing.slots());
        Map<Integer, Long> nextTimers = new LinkedHashMap<>(existing.slotRespawnAtMillis());
        Set<String> claimedFirstNames = SettlementNameGenerator.collectLeaderAndGuardFirstNames(zoneData, settlementId);

        for (Map.Entry<Integer, CitizenSlotEntry> entry : existing.slots().entrySet()) {
            Integer slotIdx = entry.getKey();
            if ((slotIdx >= cap && slotIdx < RESIDENT_SLOT_BASE)
                    || slotIdx >= WARDEN_SLOT_BASE + fireWardenCountFor(tier, cityPlannerZone)) {
                CitizenSlotEntry removed = nextSlots.remove(slotIdx);
                if (removed != null) {
                    world.despawnCitizen(removed.citizenUuid());
                }
                nextTimers.remove(slotIdx);
            }
        }

        Map<CitizenProfession, Integer> occurrenceCounts = new LinkedHashMap<>();
        for (int slot = 0; slot < cap; slot++) {
            CitizenProfession profession = roster.get(slot);
            int occIdx = occurrenceCounts.getOrDefault(profession, 0);
            occurrenceCounts.put(profession, occIdx + 1);
            BlockPos workstationPos = resolveWorkstationAnchor(profession, anchorPos, tier, slot, occIdx, structures);
            CitizenSlotEntry current = nextSlots.get(slot);

            if (current != null && world.isCitizenAlive(current.citizenUuid())) {
                String citizenName = current.citizenName();
                String normFirst = SettlementNameGenerator.normalizeFirstName(citizenName);
                if (normFirst.isEmpty() || claimedFirstNames.contains(normFirst)) {
                    citizenName = SettlementNameGenerator.pickUniqueName(
                            settlementId, "citizen:" + profession.name(), slot, null, claimedFirstNames, false);
                } else {
                    claimedFirstNames.add(normFirst);
                }
                world.updateCitizenBinding(
                        current.citizenUuid(), workstationPos, workstationPos, anchorPos, profession, citizenName);
                nextSlots.put(slot, new CitizenSlotEntry(
                        slot, current.citizenUuid(), profession, citizenName, workstationPos));
                nextTimers.remove(slot);
                continue;
            }

            if (current == null) {
                if (!isCitizenSlotUnlocked(profession, cityPlannerZone, structures)) {
                    continue;
                }
                String cName = SettlementNameGenerator.pickUniqueName(
                        settlementId, "citizen:" + profession.name(), slot, null, claimedFirstNames, false);
                Optional<UUID> spawned = world.spawnCitizen(
                        settlementId, workstationPos, workstationPos, anchorPos, slot, profession, cName);
                if (spawned.isPresent()) {
                    nextSlots.put(slot, new CitizenSlotEntry(slot, spawned.get(), profession, cName, workstationPos));
                    nextTimers.remove(slot);
                }
                continue;
            }

            String existingName = current.citizenName();
            String normExisting = SettlementNameGenerator.normalizeFirstName(existingName);
            boolean canReuseExistingName = !normExisting.isEmpty() && !claimedFirstNames.contains(normExisting);
            if (canReuseExistingName) {
                claimedFirstNames.add(normExisting);
            }

            Long respawnAt = nextTimers.get(slot);
            if (respawnAt == null) {
                nextTimers.put(slot, nowMillis + cooldownMillis);
            } else if (nowMillis >= respawnAt) {
                String cName = canReuseExistingName
                        ? existingName
                        : SettlementNameGenerator.pickUniqueName(
                                settlementId, "citizen:" + profession.name(), slot, null, claimedFirstNames, false);
                Optional<UUID> replacement = world.spawnCitizen(
                        settlementId, workstationPos, workstationPos, anchorPos, slot, profession, cName);
                if (replacement.isPresent()) {
                    nextSlots.put(slot, new CitizenSlotEntry(slot, replacement.get(), profession, cName, workstationPos));
                    nextTimers.remove(slot);
                }
            }
        }

        // Fire Warden emergency responder specialist slots (VILLAGE=1, TOWN/CityPlanner=2)
        int wardenCount = fireWardenCountFor(tier, cityPlannerZone);
        for (int wi = 0; wi < wardenCount; wi++) {
            int slot = WARDEN_SLOT_BASE + wi;
            BlockPos wardenAnchor = resolveWorkstationAnchor(
                    CitizenProfession.FIRE_WARDEN, anchorPos, tier, slot, wi, structures);
            CitizenSlotEntry current = nextSlots.get(slot);
            if (current != null && world.isCitizenAlive(current.citizenUuid())) {
                String wName = current.citizenName();
                String normFirst = SettlementNameGenerator.normalizeFirstName(wName);
                if (normFirst.isEmpty() || claimedFirstNames.contains(normFirst)) {
                    wName = SettlementNameGenerator.pickUniqueName(
                            settlementId, "citizen:FIRE_WARDEN", slot, null, claimedFirstNames, false);
                } else {
                    claimedFirstNames.add(normFirst);
                }
                world.updateCitizenBinding(
                        current.citizenUuid(), wardenAnchor, wardenAnchor, anchorPos, CitizenProfession.FIRE_WARDEN, wName);
                nextSlots.put(slot, new CitizenSlotEntry(
                        slot, current.citizenUuid(), CitizenProfession.FIRE_WARDEN, wName, wardenAnchor));
                nextTimers.remove(slot);
                continue;
            }
            if (current == null) {
                if (!isCitizenSlotUnlocked(CitizenProfession.FIRE_WARDEN, cityPlannerZone, structures)) {
                    continue;
                }
                String wName = SettlementNameGenerator.pickUniqueName(
                        settlementId, "citizen:FIRE_WARDEN", slot, null, claimedFirstNames, false);
                Optional<UUID> spawned = world.spawnCitizen(
                        settlementId, wardenAnchor, wardenAnchor, anchorPos, slot, CitizenProfession.FIRE_WARDEN, wName);
                if (spawned.isPresent()) {
                    nextSlots.put(slot, new CitizenSlotEntry(
                            slot, spawned.get(), CitizenProfession.FIRE_WARDEN, wName, wardenAnchor));
                    nextTimers.remove(slot);
                }
            }
        }

        CitizenRosterRecord updated = new CitizenRosterRecord(
                settlementId, dimension, anchorPos, tier, cityPlannerZone, nextSlots, nextTimers
        );
        zoneData.upsertCitizenRoster(updated);
        return updated;
    }

    public static int despawnCitizens(
            CitizenWorld world,
            CharterZoneSavedData zoneData,
            @Nullable UUID settlementId
    ) {
        if (settlementId == null) {
            return 0;
        }
        Optional<CitizenRosterRecord> removed = zoneData.removeCitizenRoster(settlementId);
        if (removed.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (CitizenSlotEntry entry : removed.get().entries()) {
            world.despawnCitizen(entry.citizenUuid());
            count++;
        }
        return count;
    }

    public static String defaultCitizenName(UUID settlementId, int slotIndex) {
        return SettlementNameGenerator.pickUniqueName(settlementId, "citizen", slotIndex, null, null, false);
    }

    /**
     * Spawns ONLY the single NPC corresponding to a standalone {@code /charterwright build} building
     * (without spawning a full Settlement Leader, Garrison, or unrelated Citizens).
     */
    public static boolean spawnSingleBuildingNpc(
            ServerLevel level,
            CivicZoneRecord zone,
            ZoneStructureRecord structure,
            @Nullable BlueprintDefinition blueprint
    ) {
        if (level == null || zone == null || structure == null || level.getServer() == null) {
            return false;
        }
        return spawnSingleBuildingNpc(
                CitizenWorld.fromServerLevel(level),
                SettlementGarrisonManager.GarrisonWorld.fromServerLevel(level),
                CharterZoneSavedData.get(level.getServer()),
                zone,
                structure,
                blueprint
        );
    }

    public static boolean spawnSingleBuildingNpc(
            CitizenWorld citizenWorld,
            SettlementGarrisonManager.GarrisonWorld garrisonWorld,
            CharterZoneSavedData zoneData,
            CivicZoneRecord zone,
            ZoneStructureRecord structure,
            @Nullable BlueprintDefinition blueprint
    ) {
        Objects.requireNonNull(citizenWorld, "citizenWorld");
        Objects.requireNonNull(garrisonWorld, "garrisonWorld");
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(structure, "structure");

        String displayName = blueprint != null ? blueprint.displayName() : structure.displayName();
        CitizenProfession.BuildingNpcSpec spec =
                CitizenProfession.resolveForSingleBuilding(structure.blueprintId(), displayName);
        BlockPos buildingAnchor = new BlockPos(
                structure.bounds().getCenter().getX(),
                structure.bounds().minY(),
                structure.bounds().getCenter().getZ()
        );
        UUID zoneId = zone.zoneId();
        Set<String> usedNames = SettlementNameGenerator.collectUsedFirstNames(zoneData, zoneId);

        if (spec.spawnGuard()) {
            if (!garrisonWorld.isLoaded(buildingAnchor)) {
                return false;
            }
            GarrisonRecord existing = zoneData.getGarrison(zoneId)
                    .orElseGet(() -> GarrisonRecord.empty(zoneId, zone.dimension(), buildingAnchor, zone.tier()));
            int slot = existing.slotGuardUuids().size();
            String guardName = SettlementNameGenerator.pickUniqueName(zoneId, "single_guard", slot, null, usedNames, false);
            Optional<UUID> spawned = garrisonWorld.spawnGuard(
                    zoneId, buildingAnchor, slot, zone.tier(), GuardCombatStyle.MELEE, 20, guardName);
            if (spawned.isEmpty()) {
                return false;
            }
            Map<Integer, UUID> nextUuids = new LinkedHashMap<>(existing.slotGuardUuids());
            Map<Integer, String> nextNames = new LinkedHashMap<>(existing.slotGuardNames());
            nextUuids.put(slot, spawned.get());
            nextNames.put(slot, guardName);
            zoneData.upsertGarrison(existing.withUpdates(
                    buildingAnchor, zone.tier(), nextUuids, existing.slotRespawnAtMillis(), nextNames, existing.slotGuardPostures()));
            return true;
        }

        if (!citizenWorld.isLoaded(buildingAnchor)) {
            return false;
        }
        CitizenProfession profession = spec.citizenProfession() != null ? spec.citizenProfession() : CitizenProfession.WOODCUTTER;
        CitizenRosterRecord existing = zoneData.getCitizenRoster(zoneId)
                .orElseGet(() -> CitizenRosterRecord.empty(zoneId, zone.dimension(), zone.charterStonePos(), zone.tier(), false));
        int slot = existing.slots().size();
        String citizenName = SettlementNameGenerator.pickUniqueName(
                zoneId, "single:" + profession.name(), slot, null, usedNames, false);
        Optional<UUID> spawned = citizenWorld.spawnCitizen(
                zoneId, zone.charterStonePos(), buildingAnchor, slot, profession, citizenName);
        if (spawned.isEmpty()) {
            return false;
        }
        Map<Integer, CitizenSlotEntry> nextSlots = new LinkedHashMap<>(existing.slots());
        nextSlots.put(slot, new CitizenSlotEntry(slot, spawned.get(), profession, citizenName, buildingAnchor));
        zoneData.upsertCitizenRoster(new CitizenRosterRecord(
                zoneId, zone.dimension(), zone.charterStonePos(), zone.tier(), false, nextSlots, existing.slotRespawnAtMillis()));
        return true;
    }

    /**
     * Marks a completed city lot in {@link CharterZoneSavedData} and immediately spawns the matching
     * functional citizen inside the finished structure on a safe interior floor block.
     */
    public static void onCityLotCompletedForServerLevel(
            ServerLevel level,
            @Nullable UUID zoneId,
            UUID cityJobId,
            ZonedLot lot,
            @Nullable BlueprintDefinition transformedBlueprint
    ) {
        if (level == null || zoneId == null || lot == null || level.getServer() == null) {
            return;
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        Optional<CivicZoneRecord> zoneOpt = zoneData.getById(zoneId);
        if (zoneOpt.isEmpty()) {
            return;
        }
        CivicZoneRecord zone = zoneOpt.get();
        UUID lotStructId = UUID.nameUUIDFromBytes(
                (cityJobId + ":" + lot.lotId()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        int totalBlocks = transformedBlueprint != null ? transformedBlueprint.blocks().size() : 1;
        ZoneStructureRecord existingStruct = zoneData.findStructureById(lotStructId).orElse(null);
        ZoneStructureRecord completedStruct = existingStruct != null
                ? existingStruct.withStatusAndProgress(ZoneStructureStatus.COMPLETED, totalBlocks, totalBlocks)
                : new ZoneStructureRecord(
                        lotStructId,
                        zoneId,
                        lot.templateId(),
                        lot.lotId(),
                        lot.palette(),
                        lot.worldOrigin(),
                        lot.facing(),
                        MirrorMode.NONE,
                        lot.footprint(),
                        ZoneStructureStatus.COMPLETED,
                        totalBlocks,
                        totalBlocks,
                        true,
                        Map.of()
                );

        onCityLotCompleted(
                CitizenWorld.fromServerLevel(level),
                SettlementGarrisonManager.GarrisonWorld.fromServerLevel(level),
                zoneData,
                zoneId,
                completedStruct,
                BuilderNpcEntity.BlockGridView.fromLevel(level),
                System.currentTimeMillis()
        );
    }

    public static int onCityLotCompleted(
            CitizenWorld citizenWorld,
            @Nullable SettlementGarrisonManager.GarrisonWorld garrisonWorld,
            CharterZoneSavedData zoneData,
            UUID zoneId,
            ZoneStructureRecord completedStructure,
            @Nullable BuilderNpcEntity.BlockGridView grid,
            long nowMillis
    ) {
        Objects.requireNonNull(citizenWorld, "citizenWorld");
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(zoneId, "zoneId");
        Objects.requireNonNull(completedStructure, "completedStructure");

        ZoneStructureRecord persistedCompleted = completedStructure.status() == ZoneStructureStatus.COMPLETED
                ? completedStructure
                : completedStructure.withStatusAndProgress(
                        ZoneStructureStatus.COMPLETED,
                        Math.max(1, completedStructure.totalBlocks()),
                        Math.max(1, completedStructure.totalBlocks())
                );
        zoneData.upsertStructure(persistedCompleted);

        if (!zoneData.isNpcSpawningAllowed(zoneId) || !Config.isSettlementCitizensEnabled()) {
            return 0;
        }
        Optional<CivicZoneRecord> zoneOpt = zoneData.getById(zoneId);
        if (zoneOpt.isEmpty()) {
            return 0;
        }
        CivicZoneRecord zone = zoneOpt.get();

        BlockPos center = persistedCompleted.bounds().getCenter();
        BlockPos fallbackInterior = new BlockPos(center.getX(), persistedCompleted.bounds().minY() + 1, center.getZ());
        BlockPos interiorPos = grid != null
                ? findSafeInteriorStandPos(grid, persistedCompleted.bounds(), fallbackInterior).orElse(fallbackInterior)
                : fallbackInterior;
        if (!citizenWorld.isLoaded(interiorPos)) {
            return 0;
        }

        CitizenProfession.BuildingNpcSpec spec = CitizenProfession.resolveForSingleBuilding(
                persistedCompleted.blueprintId(), persistedCompleted.displayName());
        if (spec.spawnGuard()) {
            if (garrisonWorld != null && Config.isAutoSettlementGuardsEnabled()) {
                SettlementGarrisonManager.syncGarrison(
                        garrisonWorld, zoneData, zoneId, zone.dimension(), zone.charterStonePos(),
                        zone.tier(), nowMillis, Config.getGuardRespawnSeconds(), true);
            }
            return 0;
        }

        List<CitizenProfession> roster = CitizenProfession.rosterFor(zone.tier(), zone.cityPlannerZone());
        CitizenRosterRecord existingRoster = zoneData.getCitizenRoster(zoneId)
                .orElseGet(() -> CitizenRosterRecord.empty(
                        zoneId, zone.dimension(), zone.charterStonePos(), zone.tier(), zone.cityPlannerZone()));
        Map<Integer, CitizenSlotEntry> nextSlots = new LinkedHashMap<>(existingRoster.slots());
        Set<String> claimedFirstNames = SettlementNameGenerator.collectUsedFirstNames(zoneData, zoneId);

        int spawnedCount = 0;
        String bpPath = persistedCompleted.blueprintId().getPath();
        int residentialCap = computeResidentialHousingCapacity(persistedCompleted.blueprintId());
        if (residentialCap > 0) {
            int alreadyHousedHere = 0;
            int nextResidentSlot = RESIDENT_SLOT_BASE;
            for (Map.Entry<Integer, CitizenSlotEntry> entry : nextSlots.entrySet()) {
                if (entry.getKey() >= RESIDENT_SLOT_BASE && entry.getKey() < FARM_SLOT_BASE) {
                    nextResidentSlot = Math.max(nextResidentSlot, entry.getKey() + 1);
                }
                if (entry.getValue().profession() == CitizenProfession.RESIDENT
                        && citizenWorld.isCitizenAlive(entry.getValue().citizenUuid())
                        && persistedCompleted.bounds().isInside(entry.getValue().workstationPos())) {
                    alreadyHousedHere++;
                }
            }
            int toSpawn = Math.max(0, residentialCap - alreadyHousedHere);
            for (int r = 0; r < toSpawn && nextSlots.size() < MAX_ZONE_CITIZENS_AND_RESIDENTS; r++) {
                int rSlot = nextResidentSlot++;
                String cName = SettlementNameGenerator.pickUniqueName(
                        zoneId, "citizen:RESIDENT:" + persistedCompleted.structureId(), rSlot, null, claimedFirstNames, false);
                Optional<UUID> spawned = citizenWorld.spawnCitizen(
                        zoneId, interiorPos, interiorPos, zone.charterStonePos(), rSlot, CitizenProfession.RESIDENT, cName);
                if (spawned.isPresent()) {
                    nextSlots.put(rSlot, new CitizenSlotEntry(
                            rSlot, spawned.get(), CitizenProfession.RESIDENT, cName, interiorPos));
                    spawnedCount++;
                }
            }
        } else {
            // Dedicated worker specialist slots for completed workplaces
            for (int slot = 0; slot < roster.size(); slot++) {
                CitizenProfession prof = roster.get(slot);
                boolean matches = prof.matchesBlueprintPath(bpPath) || prof == spec.citizenProfession();
                if (!matches) {
                    continue;
                }
                CitizenSlotEntry current = nextSlots.get(slot);
                if (current != null && citizenWorld.isCitizenAlive(current.citizenUuid())) {
                    BlockPos currentWork = current.workstationPos();
                    if (currentWork.equals(zone.charterStonePos())
                            || !persistedCompleted.bounds().isInside(currentWork)) {
                        citizenWorld.updateCitizenBinding(
                                current.citizenUuid(), interiorPos, interiorPos, zone.charterStonePos(),
                                prof, current.citizenName());
                        nextSlots.put(slot, new CitizenSlotEntry(
                                slot, current.citizenUuid(), prof, current.citizenName(), interiorPos));
                    }
                    continue;
                }
                String cName = SettlementNameGenerator.pickUniqueName(
                        zoneId, "citizen:" + prof.name(), slot, null, claimedFirstNames, false);
                Optional<UUID> spawned = citizenWorld.spawnCitizen(
                        zoneId, interiorPos, interiorPos, zone.charterStonePos(), slot, prof, cName);
                if (spawned.isPresent()) {
                    nextSlots.put(slot, new CitizenSlotEntry(slot, spawned.get(), prof, cName, interiorPos));
                    spawnedCount++;
                    break; // One dedicated indoor specialist spawn per completed building lot
                }
            }
        }
        // Dedicated farm specialists (Herder for cattle farms; Farmer fallback for crop farms)
        if (spawnedCount == 0 && (spec.citizenProfession() == CitizenProfession.HERDER
                || spec.citizenProfession() == CitizenProfession.FARMER)) {
            CitizenProfession farmProf = spec.citizenProfession();
            boolean alreadyHasActive = nextSlots.values().stream()
                    .anyMatch(e -> e.profession() == farmProf
                            && citizenWorld.isCitizenAlive(e.citizenUuid())
                            && persistedCompleted.bounds().isInside(e.workstationPos()));
            if (!alreadyHasActive) {
                int extraSlot = FARM_SLOT_BASE;
                for (Integer k : nextSlots.keySet()) {
                    if (k >= FARM_SLOT_BASE) {
                        extraSlot = Math.max(extraSlot, k + 1);
                    }
                }
                String cName = SettlementNameGenerator.pickUniqueName(
                        zoneId, "citizen:" + farmProf.name(), extraSlot, null, claimedFirstNames, false);
                Optional<UUID> spawned = citizenWorld.spawnCitizen(
                        zoneId, interiorPos, interiorPos, zone.charterStonePos(), extraSlot, farmProf, cName);
                if (spawned.isPresent()) {
                    nextSlots.put(extraSlot, new CitizenSlotEntry(extraSlot, spawned.get(), farmProf, cName, interiorPos));
                    spawnedCount++;
                }
            }
        }
        zoneData.upsertCitizenRoster(new CitizenRosterRecord(
                zoneId,
                zone.dimension(),
                zone.charterStonePos(),
                zone.tier(),
                zone.cityPlannerZone(),
                nextSlots,
                existingRoster.slotRespawnAtMillis()
        ));
        return spawnedCount;
    }
}
