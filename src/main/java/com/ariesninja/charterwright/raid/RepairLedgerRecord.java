package com.ariesninja.charterwright.raid;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Tracks blocks damaged during active settlement raids so they can be restored cleanly
 * back to their original blueprint or infrastructure {@link BlockState} after the raid.
 */
public record RepairLedgerRecord(
        UUID zoneId,
        ResourceKey<Level> dimension,
        List<DamagedBlockEntry> entries
) {
    public record DamagedBlockEntry(
            BlockPos pos,
            BlockState originalState,
            boolean infrastructure
    ) {
        public DamagedBlockEntry {
            pos = Objects.requireNonNull(pos, "pos").immutable();
            Objects.requireNonNull(originalState, "originalState");
        }
    }

    public RepairLedgerRecord {
        Objects.requireNonNull(zoneId, "zoneId");
        Objects.requireNonNull(dimension, "dimension");
        entries = entries == null ? List.of() : List.copyOf(entries);
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int size() {
        return entries.size();
    }

    /**
     * Records damage at {@code pos} while preserving the first recorded intact non-air {@link BlockState}.
     */
    public RepairLedgerRecord withLoggedDamage(BlockPos pos, BlockState state, boolean infrastructure) {
        if (pos == null || state == null || state.isAir()) {
            return this;
        }
        BlockPos immutable = pos.immutable();
        for (DamagedBlockEntry existing : entries) {
            if (existing.pos().equals(immutable)) {
                return this;
            }
        }
        Map<BlockPos, DamagedBlockEntry> dedup = new LinkedHashMap<>();
        for (DamagedBlockEntry existing : entries) {
            dedup.put(existing.pos(), existing);
        }
        dedup.put(immutable, new DamagedBlockEntry(immutable, state, infrastructure));
        return new RepairLedgerRecord(zoneId, dimension, new ArrayList<>(dedup.values()));
    }

    public RepairLedgerRecord withoutPositions(@Nullable Collection<BlockPos> repairedPositions) {
        if (repairedPositions == null || repairedPositions.isEmpty() || entries.isEmpty()) {
            return this;
        }
        Set<BlockPos> done = new HashSet<>();
        for (BlockPos p : repairedPositions) {
            if (p != null) {
                done.add(p.immutable());
            }
        }
        List<DamagedBlockEntry> remaining = new ArrayList<>();
        for (DamagedBlockEntry e : entries) {
            if (!done.contains(e.pos())) {
                remaining.add(e);
            }
        }
        return new RepairLedgerRecord(zoneId, dimension, remaining);
    }
}
