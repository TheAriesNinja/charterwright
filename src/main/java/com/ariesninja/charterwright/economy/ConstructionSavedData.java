package com.ariesninja.charterwright.economy;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.block.ControllerState;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Overworld {@link SavedData} persistence backing active, paused, and historical
 * {@link WorksiteRecord} entries for Construction Controllers across server restarts.
 */
public class ConstructionSavedData extends SavedData {

    public static final String DATA_NAME = "charterwright_construction";
    public static final int SCHEMA_VERSION = 1;

    private final Map<UUID, WorksiteRecord> worksites = new LinkedHashMap<>();

    public ConstructionSavedData() {}

    public static SavedData.Factory<ConstructionSavedData> factory() {
        return new SavedData.Factory<>(ConstructionSavedData::new, ConstructionSavedData::load);
    }

    public static ConstructionSavedData get(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public synchronized void upsertWorksite(WorksiteRecord record) {
        Objects.requireNonNull(record, "record");
        worksites.put(record.jobId(), record);
        setDirty();
    }

    public synchronized Optional<WorksiteRecord> removeWorksite(@Nullable UUID jobId) {
        if (jobId == null) {
            return Optional.empty();
        }
        WorksiteRecord removed = worksites.remove(jobId);
        if (removed != null) {
            setDirty();
        }
        return Optional.ofNullable(removed);
    }

    public synchronized Optional<WorksiteRecord> getByJobId(@Nullable UUID jobId) {
        if (jobId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(worksites.get(jobId));
    }

    public synchronized Optional<WorksiteRecord> findByControllerPos(
            @Nullable ResourceKey<Level> dimension,
            @Nullable BlockPos controllerPos
    ) {
        if (dimension == null || controllerPos == null) {
            return Optional.empty();
        }
        WorksiteRecord fallback = null;
        for (WorksiteRecord record : worksites.values()) {
            if (record.dimension().equals(dimension) && record.controllerPos().equals(controllerPos)) {
                if (record.isActive()) {
                    return Optional.of(record);
                }
                fallback = record;
            }
        }
        return Optional.ofNullable(fallback);
    }

    public synchronized List<WorksiteRecord> listActiveWorksites() {
        return worksites.values().stream()
                .filter(WorksiteRecord::isActive)
                .sorted(Comparator
                        .comparing((WorksiteRecord r) -> r.blueprintId().toString())
                        .thenComparing(r -> r.dimension().location().toString())
                        .thenComparingInt(r -> r.controllerPos().getX())
                        .thenComparingInt(r -> r.controllerPos().getY())
                        .thenComparingInt(r -> r.controllerPos().getZ()))
                .toList();
    }

    public synchronized Collection<WorksiteRecord> all() {
        return List.copyOf(worksites.values());
    }

    public synchronized int size() {
        return worksites.size();
    }

    /**
     * Re-registers spatial reservations for all active {@code BUILDING} and {@code WAITING_FOR_RESOURCES}
     * worksites on server startup, ignoring {@code COMPLETED}, {@code CANCELLED}, and {@code IDLE} entries.
     */
    public synchronized int restoreReservations(@Nullable ActiveReservationTracker tracker) {
        int restored = 0;
        for (WorksiteRecord record : worksites.values()) {
            if (!record.isActive()) {
                continue;
            }
            if (ActiveReservationTracker.reserve(record.dimension(), record.jobId(), record.toBoundingBox())) {
                restored++;
            }
        }
        return restored;
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", SCHEMA_VERSION);
        ListTag list = new ListTag();
        for (WorksiteRecord record : worksites.values()) {
            list.add(writeRecord(record));
        }
        tag.put("worksites", list);
        return tag;
    }

    public static ConstructionSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        ConstructionSavedData data = new ConstructionSavedData();
        if (tag == null || !tag.contains("worksites", Tag.TAG_LIST)) {
            return data;
        }
        ListTag list = tag.getList("worksites", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            try {
                WorksiteRecord record = readRecord(entry);
                data.worksites.put(record.jobId(), record);
            } catch (RuntimeException ex) {
                Charterwright.LOGGER.warn("Skipping malformed worksite entry at index {}: {}", i, ex.getMessage());
            }
        }
        return data;
    }

    static CompoundTag writeRecord(WorksiteRecord record) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("job_id", record.jobId());
        tag.putString("dimension", record.dimension().location().toString());
        tag.putInt("controller_x", record.controllerPos().getX());
        tag.putInt("controller_y", record.controllerPos().getY());
        tag.putInt("controller_z", record.controllerPos().getZ());
        tag.putString("blueprint_id", record.blueprintId().toString());
        tag.putUUID("owner_uuid", record.ownerUuid());
        record.settlementId().ifPresent(id -> tag.putUUID("settlement_id", id));
        tag.putString("facing", record.facing().getSerializedName());
        tag.putBoolean("creative_bypass", record.creativeBypass());
        tag.putString("state", record.state().name());
        tag.putInt("cursor_index", record.cursorIndex());
        tag.putInt("total_blocks", record.totalBlocks());
        tag.putInt("min_x", record.minBound().getX());
        tag.putInt("min_y", record.minBound().getY());
        tag.putInt("min_z", record.minBound().getZ());
        tag.putInt("max_x", record.maxBound().getX());
        tag.putInt("max_y", record.maxBound().getY());
        tag.putInt("max_z", record.maxBound().getZ());
        return tag;
    }

    static WorksiteRecord readRecord(CompoundTag tag) {
        if (!tag.hasUUID("job_id") || !tag.hasUUID("owner_uuid")) {
            throw new IllegalArgumentException("Missing job_id or owner_uuid");
        }
        UUID jobId = tag.getUUID("job_id");
        UUID ownerUuid = tag.getUUID("owner_uuid");

        String rawBlueprint = tag.contains("blueprint_id", Tag.TAG_STRING) ? tag.getString("blueprint_id") : "";
        ResourceLocation blueprintId = ResourceLocation.tryParse(rawBlueprint);
        if (blueprintId == null) {
            throw new IllegalArgumentException("Missing or invalid blueprint_id: " + rawBlueprint);
        }

        String rawDim = tag.contains("dimension", Tag.TAG_STRING) ? tag.getString("dimension") : "minecraft:overworld";
        ResourceLocation dimId = ResourceLocation.tryParse(rawDim);
        if (dimId == null) {
            dimId = Level.OVERWORLD.location();
        }
        ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, dimId);

        BlockPos controllerPos = new BlockPos(
                tag.getInt("controller_x"),
                tag.getInt("controller_y"),
                tag.getInt("controller_z")
        );

        Optional<UUID> settlementId = tag.hasUUID("settlement_id")
                ? Optional.of(tag.getUUID("settlement_id"))
                : Optional.empty();

        Direction parsedFacing = tag.contains("facing", Tag.TAG_STRING)
                ? Direction.byName(tag.getString("facing"))
                : null;
        Direction facing = (parsedFacing == null || parsedFacing.getAxis() == Direction.Axis.Y)
                ? Direction.NORTH
                : parsedFacing;

        boolean creativeBypass = tag.getBoolean("creative_bypass");
        ControllerState state = ControllerState.fromString(
                tag.contains("state", Tag.TAG_STRING) ? tag.getString("state") : null);
        int cursorIndex = Math.max(0, tag.getInt("cursor_index"));
        int totalBlocks = Math.max(0, tag.getInt("total_blocks"));

        BlockPos minBound = new BlockPos(tag.getInt("min_x"), tag.getInt("min_y"), tag.getInt("min_z"));
        BlockPos maxBound = new BlockPos(tag.getInt("max_x"), tag.getInt("max_y"), tag.getInt("max_z"));

        return new WorksiteRecord(
                jobId,
                dimension,
                controllerPos,
                blueprintId,
                ownerUuid,
                settlementId,
                facing,
                creativeBypass,
                state,
                cursorIndex,
                totalBlocks,
                minBound,
                maxBound
        );
    }
}
