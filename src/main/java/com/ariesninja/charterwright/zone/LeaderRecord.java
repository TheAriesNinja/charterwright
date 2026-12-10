package com.ariesninja.charterwright.zone;

import com.ariesninja.charterwright.entity.LeaderGender;
import com.ariesninja.charterwright.entity.LeaderRank;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.UUID;

/**
 * Persistent record tracking each settlement's appointed {@code SettlementLeaderEntity},
 * nobility {@link LeaderRank}, {@link LeaderGender}, custom title lock, base name,
 * and respawn cooldown timestamp inside {@link CharterZoneSavedData}.
 */
public record LeaderRecord(
        UUID settlementId,
        ResourceKey<Level> dimension,
        BlockPos anchorPos,
        @Nullable UUID leaderEntityUuid,
        LeaderRank rank,
        LeaderGender gender,
        String baseName,
        boolean customRankLocked,
        long respawnAtMillis
) {
    public LeaderRecord(
            UUID settlementId,
            ResourceKey<Level> dimension,
            BlockPos anchorPos,
            @Nullable UUID leaderEntityUuid,
            LeaderRank rank,
            LeaderGender gender,
            String baseName,
            boolean customRankLocked
    ) {
        this(settlementId, dimension, anchorPos, leaderEntityUuid, rank, gender, baseName, customRankLocked, 0L);
    }

    public LeaderRecord {
        Objects.requireNonNull(settlementId, "settlementId");
        Objects.requireNonNull(dimension, "dimension");
        anchorPos = Objects.requireNonNull(anchorPos, "anchorPos").immutable();
        rank = rank == null ? LeaderRank.LORD : rank;
        gender = gender == null ? LeaderGender.MALE : gender;
        baseName = (baseName == null || baseName.isBlank()) ? "Alden" : baseName.trim();
        respawnAtMillis = Math.max(0L, respawnAtMillis);
    }

    public String formattedTitleName() {
        return rank.titleFor(gender) + " " + baseName;
    }

    public LeaderRecord withEntityUuid(@Nullable UUID entityUuid) {
        return new LeaderRecord(
                settlementId, dimension, anchorPos, entityUuid, rank, gender, baseName, customRankLocked, respawnAtMillis);
    }

    public LeaderRecord withTitle(LeaderRank nextRank, LeaderGender nextGender, boolean locked) {
        return new LeaderRecord(
                settlementId, dimension, anchorPos, leaderEntityUuid, nextRank, nextGender, baseName, locked, respawnAtMillis);
    }

    public LeaderRecord withRespawnAtMillis(long nextRespawnAtMillis) {
        return new LeaderRecord(
                settlementId, dimension, anchorPos, leaderEntityUuid, rank, gender, baseName, customRankLocked, nextRespawnAtMillis);
    }
}
