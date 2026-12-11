package com.ariesninja.charterwright.zone;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.CityPlannerBlock;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.entity.CitizenProfession;
import com.ariesninja.charterwright.entity.GuardPosture;
import com.ariesninja.charterwright.entity.LeaderGender;
import com.ariesninja.charterwright.entity.LeaderRank;
import com.ariesninja.charterwright.raid.RaidRecord;
import com.ariesninja.charterwright.raid.RaidStatus;
import com.ariesninja.charterwright.raid.RepairLedgerRecord;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Persistent Overworld {@link SavedData} ({@code charterwright_zones.dat}) storing all paired
 * 144x144x144 Civic Core zones, City Planner zones, paired anchors, and structure manifests.
 */
public class CharterZoneSavedData extends SavedData {

    public static final String DATA_NAME = "charterwright_zones";
    public static final int SCHEMA_VERSION = 1;

    private final Map<UUID, CivicZoneRecord> zones = new LinkedHashMap<>();
    private final Map<UUID, GarrisonRecord> garrisons = new LinkedHashMap<>();
    private final Map<UUID, LeaderRecord> leaders = new LinkedHashMap<>();
    private final Map<UUID, CitizenRosterRecord> citizenRosters = new LinkedHashMap<>();
    private final Map<UUID, RaidRecord> raids = new LinkedHashMap<>();
    private final Map<UUID, RepairLedgerRecord> repairLedgers = new LinkedHashMap<>();
    private final Set<UUID> demolishingZones = new HashSet<>();

    public CharterZoneSavedData() {
    }

    public static SavedData.Factory<CharterZoneSavedData> factory() {
        return new SavedData.Factory<>(CharterZoneSavedData::new, CharterZoneSavedData::load);
    }

    public static CharterZoneSavedData get(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public synchronized Collection<CivicZoneRecord> all() {
        return List.copyOf(zones.values());
    }

    public synchronized List<CivicZoneRecord> findInDimension(ResourceKey<Level> dimension) {
        return zones.values().stream()
                .filter(z -> z.dimension().equals(dimension))
                .toList();
    }

    public synchronized Optional<CivicZoneRecord> getById(@Nullable UUID zoneId) {
        return zoneId == null ? Optional.empty() : Optional.ofNullable(zones.get(zoneId));
    }

    public synchronized void markDemolishing(@Nullable UUID zoneId) {
        if (zoneId != null) {
            demolishingZones.add(zoneId);
        }
    }

    public synchronized void clearDemolishing(@Nullable UUID zoneId) {
        if (zoneId != null) {
            demolishingZones.remove(zoneId);
        }
    }

    public synchronized boolean isDemolishing(@Nullable UUID zoneId) {
        return zoneId != null && demolishingZones.contains(zoneId);
    }

    public synchronized boolean isNpcSpawningAllowed(@Nullable UUID settlementId) {
        if (settlementId == null) {
            return true;
        }
        if (demolishingZones.contains(settlementId)) {
            return false;
        }
        CivicZoneRecord zone = zones.get(settlementId);
        if (zone == null) {
            return true;
        }
        if (zone.singleBuildingCommandMode()) {
            return false;
        }
        return !zone.cityPlannerZone() || zone.cityStarted();
    }

    /**
     * Validates that an NPC's parent settlement still exists in SavedData and (when loaded) its
     * canonical Charter Stone / City Planner anchor block is intact.
     */
    public static boolean isSettlementStillValid(
            @Nullable ServerLevel level,
            @Nullable UUID settlementId,
            @Nullable BlockPos fallbackAnchorPos
    ) {
        if (level == null || level.getServer() == null || settlementId == null) {
            return false;
        }
        MinecraftServer server = level.getServer();
        Optional<SettlementRecord> settlementOpt = CharterSavedData.get(server).getById(settlementId);
        Optional<CivicZoneRecord> zoneOpt = get(server).getById(settlementId);
        boolean inSettlement = settlementOpt.isPresent();
        boolean inZone = zoneOpt.isPresent();
        BlockPos canonicalAnchor = settlementOpt.map(SettlementRecord::charterStonePos)
                .or(() -> zoneOpt.map(CivicZoneRecord::charterStonePos))
                .orElse(fallbackAnchorPos);
        boolean anchorLoaded = canonicalAnchor != null && level.isLoaded(canonicalAnchor);
        boolean anchorPresent = false;
        if (anchorLoaded) {
            Block anchorBlock = level.getBlockState(canonicalAnchor).getBlock();
            anchorPresent = anchorBlock instanceof CharterStoneBlock || anchorBlock instanceof CityPlannerBlock;
        }
        return isSettlementStillValid(settlementId, inSettlement, inZone, anchorLoaded, anchorPresent);
    }

    public static boolean isSettlementStillValid(
            @Nullable UUID settlementId,
            boolean existsInSettlementData,
            boolean existsInZoneData,
            boolean anchorLoaded,
            boolean anchorBlockPresent
    ) {
        if (settlementId == null || (!existsInSettlementData && !existsInZoneData)) {
            return false;
        }
        return !anchorLoaded || anchorBlockPresent;
    }

    public synchronized Optional<CivicZoneRecord> findByAnchorPos(ResourceKey<Level> dimension, @Nullable BlockPos pos) {
        if (pos == null) {
            return Optional.empty();
        }
        for (CivicZoneRecord rec : zones.values()) {
            if (!rec.dimension().equals(dimension)) {
                continue;
            }
            if (pos.equals(rec.charterStonePos()) || pos.equals(rec.controllerPos())) {
                return Optional.of(rec);
            }
        }
        return Optional.empty();
    }

    public synchronized Optional<CivicZoneRecord> findContainingPos(ResourceKey<Level> dimension, @Nullable BlockPos pos) {
        if (pos == null) {
            return Optional.empty();
        }
        for (CivicZoneRecord rec : zones.values()) {
            if (rec.dimension().equals(dimension) && rec.containsPos(pos)) {
                return Optional.of(rec);
            }
        }
        return Optional.empty();
    }

    public synchronized Optional<CivicZoneRecord> findNearestZone(ResourceKey<Level> dimension, BlockPos pos) {
        CivicZoneRecord best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (CivicZoneRecord rec : zones.values()) {
            if (!rec.dimension().equals(dimension)) {
                continue;
            }
            double distSq = rec.centerPos().distSqr(pos);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = rec;
            }
        }
        return Optional.ofNullable(best);
    }

    public synchronized Optional<CivicZoneRecord> findOverlappingCube(
            ResourceKey<Level> dimension,
            BoundingBox candidateCube,
            @Nullable UUID excludeZoneId
    ) {
        for (CivicZoneRecord rec : zones.values()) {
            if (!rec.dimension().equals(dimension)) {
                continue;
            }
            if (excludeZoneId != null && rec.zoneId().equals(excludeZoneId)) {
                continue;
            }
            if (rec.intersectsCube(candidateCube)) {
                return Optional.of(rec);
            }
        }
        return Optional.empty();
    }

    public synchronized Optional<ZoneStructureRecord> findStructureById(@Nullable UUID structureId) {
        if (structureId == null) {
            return Optional.empty();
        }
        for (CivicZoneRecord rec : zones.values()) {
            for (ZoneStructureRecord st : rec.structures()) {
                if (st.structureId().equals(structureId)) {
                    return Optional.of(st);
                }
            }
        }
        return Optional.empty();
    }

    public synchronized Optional<ZoneStructureRecord> findNearestStructure(ResourceKey<Level> dimension, BlockPos pos) {
        ZoneStructureRecord best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (CivicZoneRecord rec : zones.values()) {
            if (!rec.dimension().equals(dimension)) {
                continue;
            }
            for (ZoneStructureRecord st : rec.structures()) {
                if (!st.status().isOccupant()) {
                    continue;
                }
                BlockPos center = st.bounds().getCenter();
                double distSq = center.distSqr(pos);
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    best = st;
                }
            }
        }
        return Optional.ofNullable(best);
    }

    public synchronized void upsertZone(CivicZoneRecord record) {
        Objects.requireNonNull(record, "record");
        zones.put(record.zoneId(), record);
        setDirty();
    }

    public synchronized Optional<CivicZoneRecord> removeZone(@Nullable UUID zoneId) {
        if (zoneId == null) {
            return Optional.empty();
        }
        demolishingZones.remove(zoneId);
        raids.remove(zoneId);
        repairLedgers.remove(zoneId);
        CivicZoneRecord removed = zones.remove(zoneId);
        if (removed != null) {
            setDirty();
        }
        return Optional.ofNullable(removed);
    }

    public synchronized boolean setCityInfrastructureBlocks(@Nullable UUID zoneId, @Nullable List<BlockPos> blocks) {
        if (zoneId == null) {
            return false;
        }
        CivicZoneRecord zone = zones.get(zoneId);
        if (zone == null) {
            return false;
        }
        zones.put(zoneId, zone.withCityInfrastructureBlocks(blocks));
        setDirty();
        return true;
    }

    public synchronized boolean appendCityInfrastructureBlocks(@Nullable UUID zoneId, @Nullable Collection<BlockPos> extra) {
        if (zoneId == null || extra == null || extra.isEmpty()) {
            return false;
        }
        CivicZoneRecord zone = zones.get(zoneId);
        if (zone == null) {
            return false;
        }
        zones.put(zoneId, zone.withAppendedInfrastructureBlocks(extra));
        setDirty();
        return true;
    }

    public synchronized Collection<GarrisonRecord> allGarrisons() {
        return List.copyOf(garrisons.values());
    }

    public synchronized Optional<GarrisonRecord> getGarrison(@Nullable UUID settlementId) {
        return settlementId == null ? Optional.empty() : Optional.ofNullable(garrisons.get(settlementId));
    }

    public synchronized void upsertGarrison(GarrisonRecord record) {
        Objects.requireNonNull(record, "record");
        garrisons.put(record.settlementId(), record);
        setDirty();
    }

    public synchronized Optional<GarrisonRecord> removeGarrison(@Nullable UUID settlementId) {
        if (settlementId == null) {
            return Optional.empty();
        }
        GarrisonRecord removed = garrisons.remove(settlementId);
        if (removed != null) {
            setDirty();
        }
        return Optional.ofNullable(removed);
    }

    public synchronized boolean updateGuardPosture(
            @Nullable UUID settlementId,
            @Nullable UUID guardUuid,
            GuardPosture posture
    ) {
        if (settlementId == null || guardUuid == null) {
            return false;
        }
        GarrisonRecord existing = garrisons.get(settlementId);
        if (existing == null) {
            return false;
        }
        for (Map.Entry<Integer, UUID> entry : existing.slotGuardUuids().entrySet()) {
            if (guardUuid.equals(entry.getValue())) {
                garrisons.put(settlementId, existing.withGuardPosture(entry.getKey(), posture));
                setDirty();
                return true;
            }
        }
        return false;
    }

    public synchronized Collection<LeaderRecord> allLeaders() {
        return List.copyOf(leaders.values());
    }

    public synchronized Optional<LeaderRecord> getLeader(@Nullable UUID settlementId) {
        return settlementId == null ? Optional.empty() : Optional.ofNullable(leaders.get(settlementId));
    }

    public synchronized void upsertLeader(LeaderRecord record) {
        Objects.requireNonNull(record, "record");
        leaders.put(record.settlementId(), record);
        setDirty();
    }

    public synchronized Optional<LeaderRecord> removeLeader(@Nullable UUID settlementId) {
        if (settlementId == null) {
            return Optional.empty();
        }
        LeaderRecord removed = leaders.remove(settlementId);
        if (removed != null) {
            setDirty();
        }
        return Optional.ofNullable(removed);
    }

    public synchronized Collection<CitizenRosterRecord> allCitizenRosters() {
        return List.copyOf(citizenRosters.values());
    }

    public synchronized Optional<CitizenRosterRecord> getCitizenRoster(@Nullable UUID settlementId) {
        return settlementId == null ? Optional.empty() : Optional.ofNullable(citizenRosters.get(settlementId));
    }

    public synchronized void upsertCitizenRoster(CitizenRosterRecord record) {
        Objects.requireNonNull(record, "record");
        citizenRosters.put(record.settlementId(), record);
        setDirty();
    }

    public synchronized Optional<CitizenRosterRecord> removeCitizenRoster(@Nullable UUID settlementId) {
        if (settlementId == null) {
            return Optional.empty();
        }
        CitizenRosterRecord removed = citizenRosters.remove(settlementId);
        if (removed != null) {
            setDirty();
        }
        return Optional.ofNullable(removed);
    }

    public synchronized Collection<RaidRecord> allRaids() {
        return List.copyOf(raids.values());
    }

    public synchronized Optional<RaidRecord> getRaid(@Nullable UUID zoneId) {
        return zoneId == null ? Optional.empty() : Optional.ofNullable(raids.get(zoneId));
    }

    public synchronized void upsertRaid(RaidRecord record) {
        Objects.requireNonNull(record, "record");
        raids.put(record.zoneId(), record);
        setDirty();
    }

    public synchronized Optional<RaidRecord> removeRaid(@Nullable UUID zoneId) {
        if (zoneId == null) {
            return Optional.empty();
        }
        RaidRecord removed = raids.remove(zoneId);
        if (removed != null) {
            setDirty();
        }
        return Optional.ofNullable(removed);
    }

    public synchronized Collection<RepairLedgerRecord> allRepairLedgers() {
        return List.copyOf(repairLedgers.values());
    }

    public synchronized Optional<RepairLedgerRecord> getRepairLedger(@Nullable UUID zoneId) {
        return zoneId == null ? Optional.empty() : Optional.ofNullable(repairLedgers.get(zoneId));
    }

    public synchronized void upsertRepairLedger(RepairLedgerRecord record) {
        Objects.requireNonNull(record, "record");
        repairLedgers.put(record.zoneId(), record);
        setDirty();
    }

    public synchronized Optional<RepairLedgerRecord> removeRepairLedger(@Nullable UUID zoneId) {
        if (zoneId == null) {
            return Optional.empty();
        }
        RepairLedgerRecord removed = repairLedgers.remove(zoneId);
        if (removed != null) {
            setDirty();
        }
        return Optional.ofNullable(removed);
    }

    public synchronized boolean upsertStructure(ZoneStructureRecord structure) {
        Objects.requireNonNull(structure, "structure");
        CivicZoneRecord zone = zones.get(structure.zoneId());
        if (zone == null) {
            return false;
        }
        zones.put(zone.zoneId(), zone.withUpsertedStructure(structure));
        setDirty();
        return true;
    }

    public synchronized int totalQueuedOrActiveBlocks() {
        int total = 0;
        for (CivicZoneRecord zone : zones.values()) {
            for (ZoneStructureRecord st : zone.structures()) {
                if (st.status() == ZoneStructureStatus.QUEUED
                        || st.status() == ZoneStructureStatus.SITE_PREP
                        || st.status() == ZoneStructureStatus.BUILDING
                        || st.status() == ZoneStructureStatus.WAITING_FOR_RESOURCES) {
                    total += Math.max(0, st.totalBlocks() - st.placedBlocks());
                }
            }
        }
        return total;
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("SchemaVersion", SCHEMA_VERSION);
        ListTag zoneList = new ListTag();
        for (CivicZoneRecord zone : zones.values()) {
            zoneList.add(writeZone(zone));
        }
        tag.put("Zones", zoneList);

        ListTag garrisonList = new ListTag();
        for (GarrisonRecord g : garrisons.values()) {
            garrisonList.add(writeGarrison(g));
        }
        tag.put("Garrisons", garrisonList);

        ListTag leaderList = new ListTag();
        for (LeaderRecord l : leaders.values()) {
            leaderList.add(writeLeader(l));
        }
        tag.put("Leaders", leaderList);

        ListTag citizenList = new ListTag();
        for (CitizenRosterRecord r : citizenRosters.values()) {
            citizenList.add(writeCitizenRoster(r));
        }
        tag.put("CitizenRosters", citizenList);

        ListTag raidList = new ListTag();
        for (RaidRecord raid : raids.values()) {
            raidList.add(writeRaid(raid));
        }
        tag.put("Raids", raidList);

        ListTag ledgerList = new ListTag();
        for (RepairLedgerRecord ledger : repairLedgers.values()) {
            ledgerList.add(writeRepairLedger(ledger));
        }
        tag.put("RepairLedgers", ledgerList);
        return tag;
    }

    public static CharterZoneSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        CharterZoneSavedData data = new CharterZoneSavedData();
        if (tag == null) {
            return data;
        }
        if (tag.contains("Zones", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Zones", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                try {
                    CivicZoneRecord rec = readZone(list.getCompound(i));
                    data.zones.put(rec.zoneId(), rec);
                } catch (RuntimeException ex) {
                    Charterwright.LOGGER.warn("Skipping malformed CivicZone entry {}: {}", i, ex.getMessage());
                }
            }
        }
        if (tag.contains("Garrisons", Tag.TAG_LIST)) {
            ListTag gList = tag.getList("Garrisons", Tag.TAG_COMPOUND);
            for (int i = 0; i < gList.size(); i++) {
                try {
                    GarrisonRecord g = readGarrison(gList.getCompound(i));
                    data.garrisons.put(g.settlementId(), g);
                } catch (RuntimeException ex) {
                    Charterwright.LOGGER.warn("Skipping malformed Garrison entry {}: {}", i, ex.getMessage());
                }
            }
        }
        if (tag.contains("Leaders", Tag.TAG_LIST)) {
            ListTag lList = tag.getList("Leaders", Tag.TAG_COMPOUND);
            for (int i = 0; i < lList.size(); i++) {
                try {
                    LeaderRecord l = readLeader(lList.getCompound(i));
                    data.leaders.put(l.settlementId(), l);
                } catch (RuntimeException ex) {
                    Charterwright.LOGGER.warn("Skipping malformed Leader entry {}: {}", i, ex.getMessage());
                }
            }
        }
        if (tag.contains("CitizenRosters", Tag.TAG_LIST)) {
            ListTag cList = tag.getList("CitizenRosters", Tag.TAG_COMPOUND);
            for (int i = 0; i < cList.size(); i++) {
                try {
                    CitizenRosterRecord r = readCitizenRoster(cList.getCompound(i));
                    data.citizenRosters.put(r.settlementId(), r);
                } catch (RuntimeException ex) {
                    Charterwright.LOGGER.warn("Skipping malformed CitizenRoster entry {}: {}", i, ex.getMessage());
                }
            }
        }
        if (tag.contains("Raids", Tag.TAG_LIST)) {
            ListTag rList = tag.getList("Raids", Tag.TAG_COMPOUND);
            for (int i = 0; i < rList.size(); i++) {
                try {
                    RaidRecord raid = readRaid(rList.getCompound(i));
                    data.raids.put(raid.zoneId(), raid);
                } catch (RuntimeException ex) {
                    Charterwright.LOGGER.warn("Skipping malformed Raid entry {}: {}", i, ex.getMessage());
                }
            }
        }
        if (tag.contains("RepairLedgers", Tag.TAG_LIST)) {
            HolderGetter<Block> blockGetter = registries != null
                    ? registries.lookupOrThrow(Registries.BLOCK)
                    : BuiltInRegistries.BLOCK.asLookup();
            ListTag rlList = tag.getList("RepairLedgers", Tag.TAG_COMPOUND);
            for (int i = 0; i < rlList.size(); i++) {
                try {
                    RepairLedgerRecord ledger = readRepairLedger(rlList.getCompound(i), blockGetter);
                    data.repairLedgers.put(ledger.zoneId(), ledger);
                } catch (RuntimeException ex) {
                    Charterwright.LOGGER.warn("Skipping malformed RepairLedger entry {}: {}", i, ex.getMessage());
                }
            }
        }
        return data;
    }

    static CompoundTag writeZone(CivicZoneRecord rec) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("ZoneId", rec.zoneId());
        tag.putString("Name", rec.name());
        tag.putUUID("OwnerUuid", rec.ownerUuid());
        tag.putString("Dimension", rec.dimension().location().toString());
        putPos(tag, "Stone", rec.charterStonePos());
        if (rec.controllerPos() != null) {
            tag.putBoolean("HasController", true);
            putPos(tag, "Controller", rec.controllerPos());
        } else {
            tag.putBoolean("HasController", false);
        }
        tag.putBoolean("Paired", rec.paired());
        tag.putBoolean("CityPlannerZone", rec.cityPlannerZone());
        tag.putBoolean("CityStarted", rec.cityStarted());
        tag.putBoolean("SingleBuildingCommandMode", rec.singleBuildingCommandMode());
        tag.putString("Tier", rec.tier().name());
        putPos(tag, "Center", rec.centerPos());
        tag.putInt("MinX", rec.minX());
        tag.putInt("MinY", rec.minY());
        tag.putInt("MinZ", rec.minZ());
        tag.putInt("MaxX", rec.maxX());
        tag.putInt("MaxY", rec.maxY());
        tag.putInt("MaxZ", rec.maxZ());

        ListTag structs = new ListTag();
        for (ZoneStructureRecord st : rec.structures()) {
            structs.add(writeStructure(st));
        }
        tag.put("Structures", structs);

        List<BlockPos> infra = rec.cityInfrastructureBlocks();
        if (!infra.isEmpty()) {
            long[] packed = new long[infra.size()];
            for (int i = 0; i < infra.size(); i++) {
                packed[i] = infra.get(i).asLong();
            }
            tag.putLongArray("CityInfraBlocks", packed);
        }
        tag.putInt("MaxFoundationDepth", rec.maxFoundationDepth());
        return tag;
    }

    static CivicZoneRecord readZone(CompoundTag tag) {
        UUID zoneId = tag.getUUID("ZoneId");
        String name = tag.getString("Name");
        UUID ownerUuid = tag.getUUID("OwnerUuid");
        ResourceLocation dimId = ResourceLocation.tryParse(tag.getString("Dimension"));
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, dimId != null ? dimId : Level.OVERWORLD.location());
        BlockPos stonePos = getPos(tag, "Stone");
        BlockPos controllerPos = tag.getBoolean("HasController") ? getPos(tag, "Controller") : null;
        boolean paired = tag.getBoolean("Paired");
        boolean cityPlanner = tag.getBoolean("CityPlannerZone");
        SettlementTier tier = tag.contains("Tier", Tag.TAG_STRING)
                ? SettlementTier.fromString(tag.getString("Tier"))
                : SettlementTier.OUTPOST;
        BlockPos centerPos = getPos(tag, "Center");
        int minX = tag.getInt("MinX");
        int minY = tag.getInt("MinY");
        int minZ = tag.getInt("MinZ");
        int maxX = tag.getInt("MaxX");
        int maxY = tag.getInt("MaxY");
        int maxZ = tag.getInt("MaxZ");

        List<ZoneStructureRecord> structures = new ArrayList<>();
        if (tag.contains("Structures", Tag.TAG_LIST)) {
            ListTag sList = tag.getList("Structures", Tag.TAG_COMPOUND);
            for (int i = 0; i < sList.size(); i++) {
                structures.add(readStructure(sList.getCompound(i), zoneId));
            }
        }
        boolean cityStarted = tag.contains("CityStarted")
                ? tag.getBoolean("CityStarted")
                : (!cityPlanner || !structures.isEmpty());
        boolean singleBuildingCommandMode = tag.getBoolean("SingleBuildingCommandMode");
        List<BlockPos> cityInfra = List.of();
        if (tag.contains("CityInfraBlocks", Tag.TAG_LONG_ARRAY)) {
            long[] packed = tag.getLongArray("CityInfraBlocks");
            List<BlockPos> parsedInfra = new ArrayList<>(packed.length);
            for (long val : packed) {
                parsedInfra.add(BlockPos.of(val));
            }
            cityInfra = List.copyOf(parsedInfra);
        }
        int maxFoundationDepth = tag.contains("MaxFoundationDepth", Tag.TAG_ANY_NUMERIC)
                ? com.ariesninja.charterwright.Config.clampFoundationDepth(tag.getInt("MaxFoundationDepth"))
                : com.ariesninja.charterwright.Config.getMaxFoundationFillDepth();
        return new CivicZoneRecord(
                zoneId, name, ownerUuid, dim, stonePos, controllerPos, paired, cityPlanner, tier,
                centerPos, minX, minY, minZ, maxX, maxY, maxZ, structures, cityStarted, singleBuildingCommandMode,
                cityInfra, maxFoundationDepth
        );
    }

    static CompoundTag writeStructure(ZoneStructureRecord st) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("StructureId", st.structureId());
        tag.putString("BlueprintId", st.blueprintId().toString());
        tag.putString("DisplayName", st.displayName());
        tag.putString("Palette", st.palette().name());
        putPos(tag, "Origin", st.worldOrigin());
        tag.putString("Facing", st.facing().getSerializedName());
        tag.putString("MirrorMode", st.mirrorMode().name());
        tag.putInt("BMinX", st.bounds().minX());
        tag.putInt("BMinY", st.bounds().minY());
        tag.putInt("BMinZ", st.bounds().minZ());
        tag.putInt("BMaxX", st.bounds().maxX());
        tag.putInt("BMaxY", st.bounds().maxY());
        tag.putInt("BMaxZ", st.bounds().maxZ());
        tag.putString("Status", st.status().name());
        tag.putInt("Placed", st.placedBlocks());
        tag.putInt("Total", st.totalBlocks());
        tag.putBoolean("Creative", st.creativeMode());

        ListTag mats = new ListTag();
        for (Map.Entry<Item, Integer> entry : st.consumedMaterials().entrySet()) {
            if (entry.getKey() != Items.AIR && entry.getValue() != null && entry.getValue() > 0) {
                CompoundTag itemTag = new CompoundTag();
                itemTag.putString("Item", BuiltInRegistries.ITEM.getKey(entry.getKey()).toString());
                itemTag.putInt("Count", entry.getValue());
                mats.add(itemTag);
            }
        }
        tag.put("ConsumedMaterials", mats);
        return tag;
    }

    static ZoneStructureRecord readStructure(CompoundTag tag, UUID zoneId) {
        UUID structureId = tag.getUUID("StructureId");
        ResourceLocation bpId = ResourceLocation.tryParse(tag.getString("BlueprintId"));
        if (bpId == null) {
            bpId = ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "watchpost_starter");
        }
        String displayName = tag.getString("DisplayName");
        RegionalPalette palette = RegionalPalette.fromString(tag.getString("Palette"));
        BlockPos origin = getPos(tag, "Origin");
        Direction facing = Direction.byName(tag.getString("Facing"));
        if (facing == null || facing.getAxis() == Direction.Axis.Y) {
            facing = Direction.NORTH;
        }
        MirrorMode mirror = MirrorMode.fromString(tag.getString("MirrorMode"));
        BoundingBox bounds = new BoundingBox(
                tag.getInt("BMinX"), tag.getInt("BMinY"), tag.getInt("BMinZ"),
                tag.getInt("BMaxX"), tag.getInt("BMaxY"), tag.getInt("BMaxZ")
        );
        ZoneStructureStatus status = ZoneStructureStatus.fromString(tag.getString("Status"));
        int placed = tag.getInt("Placed");
        int total = tag.getInt("Total");
        boolean creative = tag.getBoolean("Creative");

        Map<Item, Integer> mats = new LinkedHashMap<>();
        ListTag mList = tag.getList("ConsumedMaterials", Tag.TAG_COMPOUND);
        for (int i = 0; i < mList.size(); i++) {
            CompoundTag mTag = mList.getCompound(i);
            ResourceLocation itemId = ResourceLocation.tryParse(mTag.getString("Item"));
            int cnt = mTag.getInt("Count");
            if (itemId != null && cnt > 0) {
                BuiltInRegistries.ITEM.getOptional(itemId)
                        .filter(it -> it != Items.AIR)
                        .ifPresent(it -> mats.put(it, cnt));
            }
        }

        return new ZoneStructureRecord(
                structureId, zoneId, bpId, displayName, palette, origin,
                facing, mirror, bounds, status, placed, total, creative, mats
        );
    }

    private static CompoundTag writeGarrison(GarrisonRecord g) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("SettlementId", g.settlementId());
        tag.putString("Dimension", g.dimension().location().toString());
        putPos(tag, "Anchor", g.anchorPos());
        tag.putString("Tier", g.tier().name());

        ListTag slotsTag = new ListTag();
        for (Map.Entry<Integer, UUID> entry : g.slotGuardUuids().entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                CompoundTag sTag = new CompoundTag();
                sTag.putInt("Slot", entry.getKey());
                sTag.putUUID("GuardUuid", entry.getValue());
                String guardName = g.slotGuardNames().get(entry.getKey());
                if (guardName != null && !guardName.isBlank()) {
                    sTag.putString("GuardName", guardName);
                }
                GuardPosture posture = g.postureForSlot(entry.getKey());
                sTag.putString("Posture", posture.name());
                slotsTag.add(sTag);
            }
        }
        tag.put("SlotGuards", slotsTag);

        ListTag timersTag = new ListTag();
        for (Map.Entry<Integer, Long> entry : g.slotRespawnAtMillis().entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0L) {
                CompoundTag tTag = new CompoundTag();
                tTag.putInt("Slot", entry.getKey());
                tTag.putLong("RespawnAt", entry.getValue());
                timersTag.add(tTag);
            }
        }
        tag.put("RespawnTimers", timersTag);
        return tag;
    }

    private static GarrisonRecord readGarrison(CompoundTag tag) {
        UUID settlementId = tag.getUUID("SettlementId");
        ResourceLocation dimId = ResourceLocation.tryParse(tag.getString("Dimension"));
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, dimId != null ? dimId : Level.OVERWORLD.location());
        BlockPos anchor = getPos(tag, "Anchor");
        SettlementTier tier = tag.contains("Tier", Tag.TAG_STRING)
                ? SettlementTier.fromString(tag.getString("Tier"))
                : SettlementTier.OUTPOST;

        Map<Integer, UUID> slots = new LinkedHashMap<>();
        Map<Integer, String> guardNames = new LinkedHashMap<>();
        Map<Integer, GuardPosture> guardPostures = new LinkedHashMap<>();
        if (tag.contains("SlotGuards", Tag.TAG_LIST)) {
            ListTag sList = tag.getList("SlotGuards", Tag.TAG_COMPOUND);
            for (int i = 0; i < sList.size(); i++) {
                CompoundTag sTag = sList.getCompound(i);
                if (sTag.hasUUID("GuardUuid")) {
                    int slot = sTag.getInt("Slot");
                    slots.put(slot, sTag.getUUID("GuardUuid"));
                    if (sTag.contains("GuardName", Tag.TAG_STRING)) {
                        String guardName = sTag.getString("GuardName");
                        if (!guardName.isBlank()) {
                            guardNames.put(slot, guardName);
                        }
                    }
                    if (sTag.contains("Posture", Tag.TAG_STRING)) {
                        guardPostures.put(slot, GuardPosture.fromString(sTag.getString("Posture")));
                    }
                }
            }
        }

        Map<Integer, Long> timers = new LinkedHashMap<>();
        if (tag.contains("RespawnTimers", Tag.TAG_LIST)) {
            ListTag tList = tag.getList("RespawnTimers", Tag.TAG_COMPOUND);
            for (int i = 0; i < tList.size(); i++) {
                CompoundTag tTag = tList.getCompound(i);
                timers.put(tTag.getInt("Slot"), tTag.getLong("RespawnAt"));
            }
        }
        return new GarrisonRecord(settlementId, dim, anchor, tier, slots, timers, guardNames, guardPostures);
    }

    private static CompoundTag writeLeader(LeaderRecord l) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("SettlementId", l.settlementId());
        tag.putString("Dimension", l.dimension().location().toString());
        putPos(tag, "Anchor", l.anchorPos());
        if (l.leaderEntityUuid() != null) {
            tag.putUUID("LeaderEntityUuid", l.leaderEntityUuid());
        }
        tag.putString("Rank", l.rank().name());
        tag.putString("Gender", l.gender().name());
        tag.putString("BaseName", l.baseName());
        tag.putBoolean("CustomRankLocked", l.customRankLocked());
        if (l.respawnAtMillis() > 0L) {
            tag.putLong("RespawnAt", l.respawnAtMillis());
        }
        return tag;
    }

    private static LeaderRecord readLeader(CompoundTag tag) {
        UUID settlementId = tag.getUUID("SettlementId");
        ResourceLocation dimId = ResourceLocation.tryParse(tag.getString("Dimension"));
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, dimId != null ? dimId : Level.OVERWORLD.location());
        BlockPos anchor = getPos(tag, "Anchor");
        UUID entityUuid = tag.hasUUID("LeaderEntityUuid") ? tag.getUUID("LeaderEntityUuid") : null;
        LeaderRank rank = LeaderRank.fromString(tag.getString("Rank"));
        LeaderGender gender = LeaderGender.fromString(tag.getString("Gender"));
        String baseName = tag.getString("BaseName");
        boolean locked = tag.getBoolean("CustomRankLocked");
        long respawnAt = Math.max(0L, tag.getLong("RespawnAt"));
        return new LeaderRecord(settlementId, dim, anchor, entityUuid, rank, gender, baseName, locked, respawnAt);
    }

    private static CompoundTag writeCitizenRoster(CitizenRosterRecord r) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("SettlementId", r.settlementId());
        tag.putString("Dimension", r.dimension().location().toString());
        putPos(tag, "Anchor", r.anchorPos());
        tag.putString("Tier", r.tier().name());
        tag.putBoolean("CityPlannerZone", r.cityPlannerZone());

        ListTag slotsTag = new ListTag();
        for (CitizenRosterRecord.CitizenSlotEntry entry : r.slots().values()) {
            CompoundTag sTag = new CompoundTag();
            sTag.putInt("Slot", entry.slot());
            sTag.putUUID("CitizenUuid", entry.citizenUuid());
            sTag.putString("Profession", entry.profession().name());
            sTag.putString("CitizenName", entry.citizenName());
            putPos(sTag, "Work", entry.workstationPos());
            slotsTag.add(sTag);
        }
        tag.put("Slots", slotsTag);

        ListTag timersTag = new ListTag();
        for (Map.Entry<Integer, Long> entry : r.slotRespawnAtMillis().entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0L) {
                CompoundTag tTag = new CompoundTag();
                tTag.putInt("Slot", entry.getKey());
                tTag.putLong("RespawnAt", entry.getValue());
                timersTag.add(tTag);
            }
        }
        tag.put("RespawnTimers", timersTag);
        return tag;
    }

    private static CitizenRosterRecord readCitizenRoster(CompoundTag tag) {
        UUID settlementId = tag.getUUID("SettlementId");
        ResourceLocation dimId = ResourceLocation.tryParse(tag.getString("Dimension"));
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, dimId != null ? dimId : Level.OVERWORLD.location());
        BlockPos anchor = getPos(tag, "Anchor");
        SettlementTier tier = tag.contains("Tier", Tag.TAG_STRING)
                ? SettlementTier.fromString(tag.getString("Tier"))
                : SettlementTier.OUTPOST;
        boolean cityPlanner = tag.getBoolean("CityPlannerZone");

        Map<Integer, CitizenRosterRecord.CitizenSlotEntry> slots = new LinkedHashMap<>();
        if (tag.contains("Slots", Tag.TAG_LIST)) {
            ListTag sList = tag.getList("Slots", Tag.TAG_COMPOUND);
            for (int i = 0; i < sList.size(); i++) {
                CompoundTag sTag = sList.getCompound(i);
                if (sTag.hasUUID("CitizenUuid")) {
                    int slot = sTag.getInt("Slot");
                    UUID cUuid = sTag.getUUID("CitizenUuid");
                    CitizenProfession prof = CitizenProfession.fromString(sTag.getString("Profession"));
                    String cName = sTag.getString("CitizenName");
                    BlockPos work = getPos(sTag, "Work");
                    slots.put(slot, new CitizenRosterRecord.CitizenSlotEntry(slot, cUuid, prof, cName, work));
                }
            }
        }

        Map<Integer, Long> timers = new LinkedHashMap<>();
        if (tag.contains("RespawnTimers", Tag.TAG_LIST)) {
            ListTag tList = tag.getList("RespawnTimers", Tag.TAG_COMPOUND);
            for (int i = 0; i < tList.size(); i++) {
                CompoundTag tTag = tList.getCompound(i);
                timers.put(tTag.getInt("Slot"), tTag.getLong("RespawnAt"));
            }
        }
        return new CitizenRosterRecord(settlementId, dim, anchor, tier, cityPlanner, slots, timers);
    }

    private static CompoundTag writeRaid(RaidRecord raid) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("ZoneId", raid.zoneId());
        tag.putString("Dimension", raid.dimension().location().toString());
        tag.putString("Tier", raid.raidTier().name());
        tag.putString("Status", raid.status().name());
        tag.putInt("CurrentWave", raid.currentWave());
        tag.putInt("TotalWaves", raid.totalWaves());
        ListTag raiders = new ListTag();
        for (UUID u : raid.activeRaiderUuids()) {
            CompoundTag rTag = new CompoundTag();
            rTag.putUUID("Uuid", u);
            raiders.add(rTag);
        }
        tag.put("Raiders", raiders);
        if (raid.rallyTargetPos() != null) {
            tag.putBoolean("HasRally", true);
            putPos(tag, "Rally", raid.rallyTargetPos());
        } else {
            tag.putBoolean("HasRally", false);
        }
        tag.putLong("StartedAt", raid.startedEpochMillis());
        tag.putLong("StateChangedAt", raid.stateChangedEpochMillis());
        tag.putLong("NextScheduledAt", raid.nextScheduledEpochMillis());
        tag.putInt("WarningTicks", raid.warningTicksRemaining());
        tag.putBoolean("ManualTrigger", raid.manualTrigger());
        tag.putBoolean("PeriodicRaidsEnabled", raid.periodicRaidsEnabled());
        return tag;
    }

    private static RaidRecord readRaid(CompoundTag tag) {
        UUID zoneId = tag.getUUID("ZoneId");
        ResourceLocation dimId = ResourceLocation.tryParse(tag.getString("Dimension"));
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, dimId != null ? dimId : Level.OVERWORLD.location());
        SettlementTier tier = tag.contains("Tier", Tag.TAG_STRING)
                ? SettlementTier.fromString(tag.getString("Tier"))
                : SettlementTier.OUTPOST;
        RaidStatus status = tag.contains("Status", Tag.TAG_STRING)
                ? RaidStatus.fromString(tag.getString("Status"))
                : RaidStatus.IDLE;
        int currentWave = Math.max(0, tag.getInt("CurrentWave"));
        int totalWaves = Math.max(0, tag.getInt("TotalWaves"));
        Set<UUID> raiders = new LinkedHashSet<>();
        if (tag.contains("Raiders", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Raiders", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag rTag = list.getCompound(i);
                if (rTag.hasUUID("Uuid")) {
                    raiders.add(rTag.getUUID("Uuid"));
                }
            }
        }
        BlockPos rally = tag.getBoolean("HasRally") ? getPos(tag, "Rally") : null;
        return new RaidRecord(
                zoneId,
                dim,
                tier,
                status,
                currentWave,
                totalWaves,
                raiders,
                rally,
                Math.max(0L, tag.getLong("StartedAt")),
                Math.max(0L, tag.getLong("StateChangedAt")),
                Math.max(0L, tag.getLong("NextScheduledAt")),
                Math.max(0, tag.getInt("WarningTicks")),
                tag.getBoolean("ManualTrigger"),
                !tag.contains("PeriodicRaidsEnabled") || tag.getBoolean("PeriodicRaidsEnabled")
        );
    }

    private static CompoundTag writeRepairLedger(RepairLedgerRecord ledger) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("ZoneId", ledger.zoneId());
        tag.putString("Dimension", ledger.dimension().location().toString());
        ListTag entries = new ListTag();
        for (RepairLedgerRecord.DamagedBlockEntry e : ledger.entries()) {
            CompoundTag eTag = new CompoundTag();
            putPos(eTag, "Pos", e.pos());
            eTag.put("State", NbtUtils.writeBlockState(e.originalState()));
            eTag.putBoolean("Infra", e.infrastructure());
            entries.add(eTag);
        }
        tag.put("Entries", entries);
        return tag;
    }

    private static RepairLedgerRecord readRepairLedger(CompoundTag tag, HolderGetter<Block> blockGetter) {
        UUID zoneId = tag.getUUID("ZoneId");
        ResourceLocation dimId = ResourceLocation.tryParse(tag.getString("Dimension"));
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, dimId != null ? dimId : Level.OVERWORLD.location());
        List<RepairLedgerRecord.DamagedBlockEntry> entries = new ArrayList<>();
        if (tag.contains("Entries", Tag.TAG_LIST)) {
            ListTag eList = tag.getList("Entries", Tag.TAG_COMPOUND);
            for (int i = 0; i < eList.size(); i++) {
                CompoundTag eTag = eList.getCompound(i);
                BlockPos pos = getPos(eTag, "Pos");
                BlockState state = eTag.contains("State", Tag.TAG_COMPOUND)
                        ? NbtUtils.readBlockState(blockGetter, eTag.getCompound("State"))
                        : Blocks.AIR.defaultBlockState();
                if (!state.isAir()) {
                    entries.add(new RepairLedgerRecord.DamagedBlockEntry(pos, state, eTag.getBoolean("Infra")));
                }
            }
        }
        return new RepairLedgerRecord(zoneId, dim, entries);
    }

    private static void putPos(CompoundTag tag, String prefix, BlockPos pos) {
        tag.putInt(prefix + "X", pos.getX());
        tag.putInt(prefix + "Y", pos.getY());
        tag.putInt(prefix + "Z", pos.getZ());
    }

    private static BlockPos getPos(CompoundTag tag, String prefix) {
        return new BlockPos(tag.getInt(prefix + "X"), tag.getInt(prefix + "Y"), tag.getInt(prefix + "Z"));
    }
}
