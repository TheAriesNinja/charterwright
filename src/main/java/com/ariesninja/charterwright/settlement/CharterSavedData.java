package com.ariesninja.charterwright.settlement;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Overworld {@link SavedData} persistence backing all Charterwright {@link SettlementRecord} entries.
 */
public class CharterSavedData extends SavedData {

    public static final String DATA_NAME = "charterwright_settlements";
    public static final int SCHEMA_VERSION = 1;

    private final Map<UUID, SettlementRecord> settlements = new LinkedHashMap<>();

    public CharterSavedData() {}

    public static SavedData.Factory<CharterSavedData> factory() {
        return new SavedData.Factory<>(CharterSavedData::new, CharterSavedData::load);
    }

    /**
     * Retrieves or creates the Overworld {@link CharterSavedData} instance on {@code server}.
     */
    public static CharterSavedData get(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    public synchronized Collection<SettlementRecord> all() {
        return List.copyOf(settlements.values());
    }

    public synchronized Optional<SettlementRecord> getById(UUID settlementId) {
        if (settlementId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(settlements.get(settlementId));
    }

    public synchronized void put(SettlementRecord record) {
        Objects.requireNonNull(record, "record");
        settlements.put(record.settlementId(), record);
        setDirty();
    }

    public synchronized Optional<SettlementRecord> remove(UUID settlementId) {
        if (settlementId == null) {
            return Optional.empty();
        }
        SettlementRecord removed = settlements.remove(settlementId);
        if (removed != null) {
            setDirty();
        }
        return Optional.ofNullable(removed);
    }

    public synchronized int size() {
        return settlements.size();
    }

    public synchronized void clear() {
        if (!settlements.isEmpty()) {
            settlements.clear();
            setDirty();
        }
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", SCHEMA_VERSION);
        ListTag list = new ListTag();
        for (SettlementRecord record : settlements.values()) {
            list.add(writeRecord(record));
        }
        tag.put("settlements", list);
        return tag;
    }

    public static CharterSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        CharterSavedData data = new CharterSavedData();
        if (tag == null || !tag.contains("settlements", Tag.TAG_LIST)) {
            return data;
        }
        ListTag list = tag.getList("settlements", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            try {
                SettlementRecord record = readRecord(entry);
                data.settlements.put(record.settlementId(), record);
            } catch (RuntimeException ex) {
                Charterwright.LOGGER.warn("Skipping malformed settlement entry at index {}: {}", i, ex.getMessage());
            }
        }
        return data;
    }

    static CompoundTag writeRecord(SettlementRecord record) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("settlement_id", record.settlementId());
        tag.putString("name", record.name());
        tag.putUUID("owner_uuid", record.ownerUuid());

        ListTag members = new ListTag();
        for (UUID member : record.authorizedPlayers()) {
            members.add(StringTag.valueOf(member.toString()));
        }
        tag.put("authorized_players", members);

        tag.putString("dimension", record.dimension().location().toString());
        tag.putInt("charter_stone_x", record.charterStonePos().getX());
        tag.putInt("charter_stone_y", record.charterStonePos().getY());
        tag.putInt("charter_stone_z", record.charterStonePos().getZ());
        tag.putString("tier", record.tier().name());
        tag.putInt("min_x", record.minX());
        tag.putInt("min_z", record.minZ());
        tag.putInt("max_x", record.maxX());
        tag.putInt("max_z", record.maxZ());
        record.parentNationId().ifPresent(nationId -> tag.putUUID("parent_nation_id", nationId));
        tag.putLong("created_epoch_millis", record.createdEpochMillis());
        return tag;
    }

    static SettlementRecord readRecord(CompoundTag tag) {
        if (!tag.hasUUID("settlement_id") || !tag.hasUUID("owner_uuid")) {
            throw new IllegalArgumentException("Missing settlement_id or owner_uuid");
        }
        UUID settlementId = tag.getUUID("settlement_id");
        String name = tag.contains("name", Tag.TAG_STRING) ? tag.getString("name") : "";
        if (name.isBlank()) {
            name = "Settlement-" + settlementId.toString().substring(0, 8);
        }
        UUID ownerUuid = tag.getUUID("owner_uuid");

        Set<UUID> authorized = new LinkedHashSet<>();
        if (tag.contains("authorized_players", Tag.TAG_LIST)) {
            ListTag members = tag.getList("authorized_players", Tag.TAG_STRING);
            for (int i = 0; i < members.size(); i++) {
                String rawUuid = members.getString(i);
                if (!rawUuid.isBlank()) {
                    try {
                        authorized.add(UUID.fromString(rawUuid.trim()));
                    } catch (IllegalArgumentException ignored) {
                        Charterwright.LOGGER.warn("Ignoring invalid authorized_player UUID '{}' in settlement {}", rawUuid, settlementId);
                    }
                }
            }
        }

        String rawDim = tag.contains("dimension", Tag.TAG_STRING) ? tag.getString("dimension") : "minecraft:overworld";
        ResourceLocation dimId = ResourceLocation.tryParse(rawDim);
        if (dimId == null) {
            dimId = Level.OVERWORLD.location();
        }
        ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, dimId);

        BlockPos charterStonePos = new BlockPos(
                tag.getInt("charter_stone_x"),
                tag.getInt("charter_stone_y"),
                tag.getInt("charter_stone_z")
        );

        SettlementTier tier = tag.contains("tier", Tag.TAG_STRING)
                ? SettlementTier.fromString(tag.getString("tier"))
                : SettlementTier.OUTPOST;

        int minX = tag.getInt("min_x");
        int minZ = tag.getInt("min_z");
        int maxX = tag.getInt("max_x");
        int maxZ = tag.getInt("max_z");

        Optional<UUID> parentNationId = tag.hasUUID("parent_nation_id")
                ? Optional.of(tag.getUUID("parent_nation_id"))
                : Optional.empty();

        long createdEpochMillis = tag.contains("created_epoch_millis", Tag.TAG_ANY_NUMERIC)
                ? tag.getLong("created_epoch_millis")
                : 0L;

        return new SettlementRecord(
                settlementId,
                name,
                ownerUuid,
                authorized,
                dimension,
                charterStonePos,
                tier,
                minX,
                minZ,
                maxX,
                maxZ,
                parentNationId,
                createdEpochMillis
        );
    }
}
