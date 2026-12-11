package com.ariesninja.charterwright.network;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.city.CityBuildQueueManager;
import com.ariesninja.charterwright.city.CityBuildStage;
import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.entity.GuardPosture;
import com.ariesninja.charterwright.entity.LeaderGender;
import com.ariesninja.charterwright.entity.LeaderRank;
import com.ariesninja.charterwright.raid.GarrisonCommandService;
import com.ariesninja.charterwright.raid.RaidRecord;
import com.ariesninja.charterwright.raid.RaidStatus;
import com.ariesninja.charterwright.raid.RepairLedgerRecord;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.LeaderRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Server -> Client packet synchronizing live server load metrics, active Civic Core / City zones,
 * active staged city build progress, and global settlement waypoints for teleportation.
 */
public record SyncCivicGuiStatePayload(
        double mspt,
        double heapUsagePercent,
        int totalQueuedBlocks,
        int activeNpcCount,
        int effectiveBlocksPerTick,
        ServerHealthMonitor.ServerLoadLevel loadLevel,
        double warningMsptThreshold,
        int maxTotalQueuedBlocks,
        List<ZoneSummary> zones,
        @Nullable CityProgressSummary activeCity,
        List<SettlementWaypoint> worldSettlements
) implements CustomPacketPayload {

    public SyncCivicGuiStatePayload(
            double mspt,
            double heapUsagePercent,
            int totalQueuedBlocks,
            int activeNpcCount,
            int effectiveBlocksPerTick,
            ServerHealthMonitor.ServerLoadLevel loadLevel,
            double warningMsptThreshold,
            int maxTotalQueuedBlocks,
            List<ZoneSummary> zones,
            @Nullable CityProgressSummary activeCity
    ) {
        this(mspt, heapUsagePercent, totalQueuedBlocks, activeNpcCount, effectiveBlocksPerTick,
                loadLevel, warningMsptThreshold, maxTotalQueuedBlocks, zones, activeCity, List.of());
    }

    public record SettlementWaypoint(
            UUID settlementId,
            String name,
            SettlementTier tier,
            ResourceLocation dimensionId,
            BlockPos charterStonePos,
            boolean cityPlannerZone
    ) {
        static void encode(FriendlyByteBuf buf, SettlementWaypoint wp) {
            buf.writeUUID(wp.settlementId());
            buf.writeUtf(wp.name());
            buf.writeUtf(wp.tier().name());
            buf.writeResourceLocation(wp.dimensionId());
            buf.writeBlockPos(wp.charterStonePos());
            buf.writeBoolean(wp.cityPlannerZone());
        }

        static SettlementWaypoint decode(FriendlyByteBuf buf) {
            return new SettlementWaypoint(
                    buf.readUUID(),
                    buf.readUtf(),
                    SettlementTier.valueOf(buf.readUtf()),
                    buf.readResourceLocation(),
                    buf.readBlockPos(),
                    buf.readBoolean()
            );
        }
    }

    public record StructureSummary(
            UUID structureId,
            UUID zoneId,
            ResourceLocation blueprintId,
            String displayName,
            RegionalPalette palette,
            BoundingBox bounds,
            ZoneStructureStatus status,
            int placedBlocks,
            int totalBlocks
    ) {
        public int progressPercent() {
            if (totalBlocks <= 0) {
                return status == ZoneStructureStatus.COMPLETED ? 100 : 0;
            }
            return (int) Math.min(100L, Math.round((100.0D * placedBlocks) / totalBlocks));
        }

        static void encode(FriendlyByteBuf buf, StructureSummary s) {
            buf.writeUUID(s.structureId());
            buf.writeUUID(s.zoneId());
            buf.writeResourceLocation(s.blueprintId());
            buf.writeUtf(s.displayName());
            buf.writeUtf(s.palette().name());
            buf.writeInt(s.bounds().minX());
            buf.writeInt(s.bounds().minY());
            buf.writeInt(s.bounds().minZ());
            buf.writeInt(s.bounds().maxX());
            buf.writeInt(s.bounds().maxY());
            buf.writeInt(s.bounds().maxZ());
            buf.writeUtf(s.status().name());
            buf.writeVarInt(s.placedBlocks());
            buf.writeVarInt(s.totalBlocks());
        }

        static StructureSummary decode(FriendlyByteBuf buf) {
            UUID structureId = buf.readUUID();
            UUID zoneId = buf.readUUID();
            ResourceLocation bpId = buf.readResourceLocation();
            String displayName = buf.readUtf();
            RegionalPalette palette = RegionalPalette.fromString(buf.readUtf());
            BoundingBox bounds = new BoundingBox(
                    buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readInt(), buf.readInt(), buf.readInt()
            );
            ZoneStructureStatus status = ZoneStructureStatus.fromString(buf.readUtf());
            int placed = buf.readVarInt();
            int total = buf.readVarInt();
            return new StructureSummary(structureId, zoneId, bpId, displayName, palette, bounds, status, placed, total);
        }
    }

    public record ZoneSummary(
            UUID zoneId,
            String name,
            SettlementTier tier,
            boolean paired,
            boolean cityPlannerZone,
            BlockPos charterStonePos,
            @Nullable BlockPos controllerPos,
            BlockPos centerPos,
            BoundingBox cubeBounds,
            List<StructureSummary> structures,
            LeaderRank leaderRank,
            LeaderGender leaderGender,
            RaidStatus raidStatus,
            int raidWave,
            int raidTotalWaves,
            int pendingRepairBlocks,
            boolean periodicRaidsEnabled,
            GuardPosture garrisonPosture,
            int maxFoundationDepth
    ) {
        public ZoneSummary(
                UUID zoneId,
                String name,
                SettlementTier tier,
                boolean paired,
                boolean cityPlannerZone,
                BlockPos charterStonePos,
                @Nullable BlockPos controllerPos,
                BlockPos centerPos,
                BoundingBox cubeBounds,
                List<StructureSummary> structures
        ) {
            this(zoneId, name, tier, paired, cityPlannerZone, charterStonePos, controllerPos, centerPos,
                    cubeBounds, structures, LeaderRank.defaultForTier(tier), LeaderGender.MALE,
                    RaidStatus.IDLE, 0, 0, 0, true, GuardPosture.PATROL_POST,
                    Config.getMaxFoundationFillDepth());
        }

        public ZoneSummary(
                UUID zoneId,
                String name,
                SettlementTier tier,
                boolean paired,
                boolean cityPlannerZone,
                BlockPos charterStonePos,
                @Nullable BlockPos controllerPos,
                BlockPos centerPos,
                BoundingBox cubeBounds,
                List<StructureSummary> structures,
                LeaderRank leaderRank,
                LeaderGender leaderGender
        ) {
            this(zoneId, name, tier, paired, cityPlannerZone, charterStonePos, controllerPos, centerPos,
                    cubeBounds, structures, leaderRank, leaderGender, RaidStatus.IDLE, 0, 0, 0,
                    true, GuardPosture.PATROL_POST, Config.getMaxFoundationFillDepth());
        }

        public ZoneSummary(
                UUID zoneId,
                String name,
                SettlementTier tier,
                boolean paired,
                boolean cityPlannerZone,
                BlockPos charterStonePos,
                @Nullable BlockPos controllerPos,
                BlockPos centerPos,
                BoundingBox cubeBounds,
                List<StructureSummary> structures,
                LeaderRank leaderRank,
                LeaderGender leaderGender,
                RaidStatus raidStatus,
                int raidWave,
                int raidTotalWaves,
                int pendingRepairBlocks
        ) {
            this(zoneId, name, tier, paired, cityPlannerZone, charterStonePos, controllerPos, centerPos,
                    cubeBounds, structures, leaderRank, leaderGender, raidStatus, raidWave, raidTotalWaves,
                    pendingRepairBlocks, true, GuardPosture.PATROL_POST, Config.getMaxFoundationFillDepth());
        }

        public ZoneSummary(
                UUID zoneId,
                String name,
                SettlementTier tier,
                boolean paired,
                boolean cityPlannerZone,
                BlockPos charterStonePos,
                @Nullable BlockPos controllerPos,
                BlockPos centerPos,
                BoundingBox cubeBounds,
                List<StructureSummary> structures,
                LeaderRank leaderRank,
                LeaderGender leaderGender,
                RaidStatus raidStatus,
                int raidWave,
                int raidTotalWaves,
                int pendingRepairBlocks,
                boolean periodicRaidsEnabled,
                GuardPosture garrisonPosture
        ) {
            this(zoneId, name, tier, paired, cityPlannerZone, charterStonePos, controllerPos, centerPos,
                    cubeBounds, structures, leaderRank, leaderGender, raidStatus, raidWave, raidTotalWaves,
                    pendingRepairBlocks, periodicRaidsEnabled, garrisonPosture, Config.getMaxFoundationFillDepth());
        }

        public ZoneSummary {
            leaderRank = leaderRank == null ? LeaderRank.defaultForTier(tier) : leaderRank;
            leaderGender = leaderGender == null ? LeaderGender.MALE : leaderGender;
            raidStatus = raidStatus == null ? RaidStatus.IDLE : raidStatus;
            raidWave = Math.max(0, raidWave);
            raidTotalWaves = Math.max(0, raidTotalWaves);
            pendingRepairBlocks = Math.max(0, pendingRepairBlocks);
            garrisonPosture = garrisonPosture == null ? GuardPosture.PATROL_POST : garrisonPosture;
            maxFoundationDepth = maxFoundationDepth <= 0
                    ? Config.getMaxFoundationFillDepth()
                    : Config.clampFoundationDepth(maxFoundationDepth);
        }
        public boolean contains(BlockPos pos) {
            return pos != null
                    && pos.getX() >= cubeBounds.minX() && pos.getX() <= cubeBounds.maxX()
                    && pos.getY() >= cubeBounds.minY() && pos.getY() <= cubeBounds.maxY()
                    && pos.getZ() >= cubeBounds.minZ() && pos.getZ() <= cubeBounds.maxZ();
        }

        public boolean containsBox(BoundingBox box) {
            return box != null
                    && box.minX() >= cubeBounds.minX() && box.maxX() <= cubeBounds.maxX()
                    && box.minY() >= cubeBounds.minY() && box.maxY() <= cubeBounds.maxY()
                    && box.minZ() >= cubeBounds.minZ() && box.maxZ() <= cubeBounds.maxZ();
        }

        public boolean intersectsActiveStructure(BoundingBox box) {
            if (box == null) {
                return false;
            }
            for (StructureSummary st : structures) {
                if (st.status().isOccupant() && st.bounds().intersects(box)) {
                    return true;
                }
            }
            return false;
        }

        static void encode(FriendlyByteBuf buf, ZoneSummary z) {
            buf.writeUUID(z.zoneId());
            buf.writeUtf(z.name());
            buf.writeUtf(z.tier().name());
            buf.writeBoolean(z.paired());
            buf.writeBoolean(z.cityPlannerZone());
            buf.writeBlockPos(z.charterStonePos());
            buf.writeBoolean(z.controllerPos() != null);
            if (z.controllerPos() != null) {
                buf.writeBlockPos(z.controllerPos());
            }
            buf.writeBlockPos(z.centerPos());
            buf.writeInt(z.cubeBounds().minX());
            buf.writeInt(z.cubeBounds().minY());
            buf.writeInt(z.cubeBounds().minZ());
            buf.writeInt(z.cubeBounds().maxX());
            buf.writeInt(z.cubeBounds().maxY());
            buf.writeInt(z.cubeBounds().maxZ());
            buf.writeVarInt(z.structures().size());
            for (StructureSummary st : z.structures()) {
                StructureSummary.encode(buf, st);
            }
            buf.writeUtf(z.leaderRank().name());
            buf.writeUtf(z.leaderGender().name());
            buf.writeUtf(z.raidStatus().name());
            buf.writeVarInt(z.raidWave());
            buf.writeVarInt(z.raidTotalWaves());
            buf.writeVarInt(z.pendingRepairBlocks());
            buf.writeBoolean(z.periodicRaidsEnabled());
            buf.writeUtf(z.garrisonPosture().name());
            buf.writeVarInt(z.maxFoundationDepth());
        }

        static ZoneSummary decode(FriendlyByteBuf buf) {
            UUID zoneId = buf.readUUID();
            String name = buf.readUtf();
            SettlementTier tier = SettlementTier.fromString(buf.readUtf());
            boolean paired = buf.readBoolean();
            boolean cityPlanner = buf.readBoolean();
            BlockPos stonePos = buf.readBlockPos();
            BlockPos ctrlPos = buf.readBoolean() ? buf.readBlockPos() : null;
            BlockPos centerPos = buf.readBlockPos();
            BoundingBox bounds = new BoundingBox(
                    buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readInt(), buf.readInt(), buf.readInt()
            );
            int sCount = buf.readVarInt();
            List<StructureSummary> structures = new ArrayList<>(Math.max(0, sCount));
            for (int i = 0; i < sCount; i++) {
                structures.add(StructureSummary.decode(buf));
            }
            LeaderRank rank = LeaderRank.fromString(buf.readUtf());
            LeaderGender gender = LeaderGender.fromString(buf.readUtf());
            RaidStatus raidStatus = RaidStatus.fromString(buf.readUtf());
            int raidWave = buf.readVarInt();
            int raidTotalWaves = buf.readVarInt();
            int pendingRepair = buf.readVarInt();
            boolean periodicEnabled = buf.readBoolean();
            GuardPosture posture = GuardPosture.fromString(buf.readUtf());
            int foundationDepth = Config.clampFoundationDepth(buf.readVarInt());
            return new ZoneSummary(
                    zoneId, name, tier, paired, cityPlanner, stonePos, ctrlPos, centerPos, bounds, structures,
                    rank, gender, raidStatus, raidWave, raidTotalWaves, pendingRepair, periodicEnabled, posture,
                    foundationDepth
            );
        }
    }

    public record CityProgressSummary(
            UUID cityJobId,
            String presetName,
            CityBuildStage stage,
            int completedOps,
            int totalOps,
            int lotCount,
            int maxConcurrentBuilders,
            BlockPos centerOrigin,
            BoundingBox cityBounds
    ) {
        public double progressPercent() {
            return totalOps <= 0 ? 100.0D : (100.0D * completedOps) / totalOps;
        }

        static void encode(FriendlyByteBuf buf, CityProgressSummary c) {
            buf.writeUUID(c.cityJobId());
            buf.writeUtf(c.presetName());
            buf.writeUtf(c.stage().name());
            buf.writeVarInt(c.completedOps());
            buf.writeVarInt(c.totalOps());
            buf.writeVarInt(c.lotCount());
            buf.writeVarInt(c.maxConcurrentBuilders());
            buf.writeBlockPos(c.centerOrigin());
            buf.writeInt(c.cityBounds().minX());
            buf.writeInt(c.cityBounds().minY());
            buf.writeInt(c.cityBounds().minZ());
            buf.writeInt(c.cityBounds().maxX());
            buf.writeInt(c.cityBounds().maxY());
            buf.writeInt(c.cityBounds().maxZ());
        }

        static CityProgressSummary decode(FriendlyByteBuf buf) {
            UUID jobId = buf.readUUID();
            String preset = buf.readUtf();
            CityBuildStage stage = CityBuildStage.valueOf(buf.readUtf());
            int done = buf.readVarInt();
            int total = buf.readVarInt();
            int lots = buf.readVarInt();
            int cap = buf.readVarInt();
            BlockPos center = buf.readBlockPos();
            BoundingBox bounds = new BoundingBox(
                    buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readInt(), buf.readInt(), buf.readInt()
            );
            return new CityProgressSummary(jobId, preset, stage, done, total, lots, cap, center, bounds);
        }
    }

    public static final Type<SyncCivicGuiStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "sync_civic_gui_state"));

    public static final StreamCodec<FriendlyByteBuf, SyncCivicGuiStatePayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeDouble(payload.mspt());
                buf.writeDouble(payload.heapUsagePercent());
                buf.writeVarInt(payload.totalQueuedBlocks());
                buf.writeVarInt(payload.activeNpcCount());
                buf.writeVarInt(payload.effectiveBlocksPerTick());
                buf.writeUtf(payload.loadLevel().name());
                buf.writeDouble(payload.warningMsptThreshold());
                buf.writeVarInt(payload.maxTotalQueuedBlocks());
                buf.writeVarInt(payload.zones().size());
                for (ZoneSummary z : payload.zones()) {
                    ZoneSummary.encode(buf, z);
                }
                buf.writeBoolean(payload.activeCity() != null);
                if (payload.activeCity() != null) {
                    CityProgressSummary.encode(buf, payload.activeCity());
                }
                buf.writeVarInt(payload.worldSettlements().size());
                for (SettlementWaypoint wp : payload.worldSettlements()) {
                    SettlementWaypoint.encode(buf, wp);
                }
            },
            buf -> {
                double mspt = buf.readDouble();
                double heap = buf.readDouble();
                int queued = buf.readVarInt();
                int npcs = buf.readVarInt();
                int effBpt = buf.readVarInt();
                ServerHealthMonitor.ServerLoadLevel load =
                        ServerHealthMonitor.ServerLoadLevel.valueOf(buf.readUtf());
                double warnMspt = buf.readDouble();
                int maxQueued = buf.readVarInt();
                int zCount = buf.readVarInt();
                List<ZoneSummary> zones = new ArrayList<>(Math.max(0, zCount));
                for (int i = 0; i < zCount; i++) {
                    zones.add(ZoneSummary.decode(buf));
                }
                CityProgressSummary activeCity = buf.readBoolean() ? CityProgressSummary.decode(buf) : null;
                int wCount = buf.readVarInt();
                List<SettlementWaypoint> waypoints = new ArrayList<>(Math.max(0, wCount));
                for (int i = 0; i < wCount; i++) {
                    waypoints.add(SettlementWaypoint.decode(buf));
                }
                return new SyncCivicGuiStatePayload(
                        mspt, heap, queued, npcs, effBpt, load, warnMspt, maxQueued, zones, activeCity, waypoints
                );
            }
    );

    public SyncCivicGuiStatePayload {
        loadLevel = loadLevel == null ? ServerHealthMonitor.ServerLoadLevel.LOW : loadLevel;
        zones = zones == null ? List.of() : List.copyOf(zones);
        worldSettlements = worldSettlements == null ? List.of() : List.copyOf(worldSettlements);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public ServerHealthMonitor.ServerLoadSnapshot toLoadSnapshot() {
        return new ServerHealthMonitor.ServerLoadSnapshot(
                mspt, heapUsagePercent, totalQueuedBlocks, activeNpcCount, effectiveBlocksPerTick, loadLevel
        );
    }

    public static SyncCivicGuiStatePayload captureForDimension(ServerLevel level) {
        Objects.requireNonNull(level, "level");
        MinecraftServer server = level.getServer();
        ServerHealthMonitor.ServerLoadSnapshot load = ServerHealthMonitor.sampleServer(server);

        List<ZoneSummary> summaries = new ArrayList<>();
        if (server != null) {
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
            Set<UUID> seenZoneIds = new HashSet<>();
            for (CivicZoneRecord rec : zoneData.findInDimension(level.dimension())) {
                seenZoneIds.add(rec.zoneId());
                List<StructureSummary> stList = rec.structures().stream()
                        .map(st -> new StructureSummary(
                                st.structureId(),
                                st.zoneId(),
                                st.blueprintId(),
                                st.displayName(),
                                st.palette(),
                                st.bounds(),
                                st.status(),
                                st.placedBlocks(),
                                st.totalBlocks()
                        ))
                        .toList();
                Optional<LeaderRecord> leaderOpt = zoneData.getLeader(rec.zoneId());
                LeaderRank rank = leaderOpt.map(LeaderRecord::rank).orElse(LeaderRank.defaultForTier(rec.tier()));
                LeaderGender gender = leaderOpt.map(LeaderRecord::gender).orElse(LeaderGender.MALE);
                Optional<RaidRecord> raidOpt = zoneData.getRaid(rec.zoneId());
                RaidStatus raidStatus = raidOpt.map(RaidRecord::status).orElse(RaidStatus.IDLE);
                int raidWave = raidOpt.map(RaidRecord::currentWave).orElse(0);
                int raidTotal = raidOpt.map(RaidRecord::totalWaves).orElse(0);
                int damaged = zoneData.getRepairLedger(rec.zoneId()).map(RepairLedgerRecord::size).orElse(0);
                boolean periodicEnabled = raidOpt.map(RaidRecord::periodicRaidsEnabled).orElse(true);
                GuardPosture posture = GarrisonCommandService.resolveEffectiveGarrisonPosture(zoneData, rec.zoneId());
                summaries.add(new ZoneSummary(
                        rec.zoneId(),
                        rec.name(),
                        rec.tier(),
                        rec.paired(),
                        rec.cityPlannerZone(),
                        rec.charterStonePos(),
                        rec.controllerPos(),
                        rec.centerPos(),
                        rec.cubeBounds(),
                        stList,
                        rank,
                        gender,
                        raidStatus,
                        raidWave,
                        raidTotal,
                        damaged,
                        periodicEnabled,
                        posture,
                        rec.maxFoundationDepth()
                ));
            }
            for (SettlementRecord s : SettlementManager.all(CharterSavedData.get(server))) {
                if (!s.dimension().equals(level.dimension()) || seenZoneIds.contains(s.settlementId())) {
                    continue;
                }
                Optional<LeaderRecord> leaderOpt = zoneData.getLeader(s.settlementId());
                LeaderRank rank = leaderOpt.map(LeaderRecord::rank).orElse(LeaderRank.defaultForTier(s.tier()));
                LeaderGender gender = leaderOpt.map(LeaderRecord::gender).orElse(LeaderGender.MALE);
                Optional<RaidRecord> raidOpt = zoneData.getRaid(s.settlementId());
                summaries.add(new ZoneSummary(
                        s.settlementId(),
                        s.name(),
                        s.tier(),
                        false,
                        false,
                        s.charterStonePos(),
                        null,
                        s.charterStonePos(),
                        CivicZoneRecord.computeSingleAnchorCubeBounds(s.charterStonePos()),
                        List.of(),
                        rank,
                        gender,
                        raidOpt.map(RaidRecord::status).orElse(RaidStatus.IDLE),
                        raidOpt.map(RaidRecord::currentWave).orElse(0),
                        raidOpt.map(RaidRecord::totalWaves).orElse(0),
                        zoneData.getRepairLedger(s.settlementId()).map(RepairLedgerRecord::size).orElse(0),
                        raidOpt.map(RaidRecord::periodicRaidsEnabled).orElse(true),
                        GarrisonCommandService.resolveEffectiveGarrisonPosture(zoneData, s.settlementId()),
                        Config.getMaxFoundationFillDepth()
                ));
            }
        }

        CityProgressSummary citySummary = null;
        for (CityBuildQueueManager.ActiveCityJob job : CityBuildQueueManager.activeJobs()) {
            if (job.dimension().equals(level.dimension())) {
                citySummary = new CityProgressSummary(
                        job.cityJobId(),
                        job.plan().presetName(),
                        job.stage(),
                        job.completedOps(),
                        job.totalOps(),
                        job.plan().lots().size(),
                        job.maxConcurrentBuilders(),
                        job.plan().centerOrigin(),
                        job.plan().cityBounds()
                );
                break;
            }
        }

        Map<UUID, SettlementWaypoint> worldWaypointMap = new LinkedHashMap<>();
        if (server != null) {
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
            for (SettlementRecord s : SettlementManager.all(CharterSavedData.get(server))) {
                boolean isCity = zoneData.getById(s.settlementId()).map(CivicZoneRecord::cityPlannerZone).orElse(false);
                worldWaypointMap.put(s.settlementId(), new SettlementWaypoint(
                        s.settlementId(), s.name(), s.tier(), s.dimension().location(), s.charterStonePos(), isCity
                ));
            }
            for (CivicZoneRecord rec : zoneData.all()) {
                worldWaypointMap.putIfAbsent(rec.zoneId(), new SettlementWaypoint(
                        rec.zoneId(), rec.name(), rec.tier(), rec.dimension().location(), rec.charterStonePos(), rec.cityPlannerZone()
                ));
            }
        }
        List<SettlementWaypoint> worldWaypoints = worldWaypointMap.values().stream()
                .sorted(Comparator.comparing(SettlementWaypoint::name, String.CASE_INSENSITIVE_ORDER))
                .toList();

        return new SyncCivicGuiStatePayload(
                load.mspt(),
                load.heapUsagePercent(),
                load.totalQueuedBlocks(),
                load.activeNpcCount(),
                load.effectiveBlocksPerTick(),
                load.level(),
                Config.getWarningMsptThreshold(),
                Config.getMaxTotalActiveQueuedBlocks(),
                summaries,
                citySummary,
                worldWaypoints
        );
    }
}
