package com.ariesninja.charterwright.raid;

import com.ariesninja.charterwright.api.SettlementTier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Monster;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Tier-scaled raid wave composition across {@code OUTPOST}, {@code HAMLET}, {@code VILLAGE}, and {@code TOWN}.
 */
public record RaidWaveConfig(
        SettlementTier tier,
        List<WaveComposition> waves
) {
    public enum RaiderKind {
        PILLAGER(EntityType.PILLAGER),
        VINDICATOR(EntityType.VINDICATOR),
        WITCH(EntityType.WITCH),
        EVOKER(EntityType.EVOKER);

        private final EntityType<? extends Monster> entityType;

        RaiderKind(EntityType<? extends Monster> entityType) {
            this.entityType = entityType;
        }

        public EntityType<? extends Monster> entityType() {
            return entityType;
        }
    }

    public record WaveComposition(
            int waveNumber,
            Map<RaiderKind, Integer> counts
    ) {
        public WaveComposition {
            if (waveNumber < 1) {
                throw new IllegalArgumentException("waveNumber must be >= 1");
            }
            counts = counts == null ? Map.of() : Map.copyOf(counts);
        }

        public int totalRaiders() {
            int sum = 0;
            for (int c : counts.values()) {
                sum += Math.max(0, c);
            }
            return sum;
        }
    }

    public RaidWaveConfig {
        tier = tier == null ? SettlementTier.OUTPOST : tier;
        waves = waves == null ? List.of() : List.copyOf(waves);
    }

    public int totalWaves() {
        return waves.size();
    }

    public int totalRaiders() {
        int sum = 0;
        for (WaveComposition w : waves) {
            sum += w.totalRaiders();
        }
        return sum;
    }

    public WaveComposition wave(int oneBasedIndex) {
        int clamped = Math.max(1, Math.min(waves.size(), oneBasedIndex));
        return waves.get(clamped - 1);
    }

    public static RaidWaveConfig forTier(@Nullable SettlementTier tier) {
        SettlementTier effective = tier == null ? SettlementTier.OUTPOST : tier;
        return switch (effective) {
            case OUTPOST -> new RaidWaveConfig(effective, List.of(
                    new WaveComposition(1, counts(RaiderKind.PILLAGER, 2, RaiderKind.VINDICATOR, 1))
            ));
            case HAMLET -> new RaidWaveConfig(effective, List.of(
                    new WaveComposition(1, counts(RaiderKind.PILLAGER, 2, RaiderKind.VINDICATOR, 1)),
                    new WaveComposition(2, counts(RaiderKind.PILLAGER, 2, RaiderKind.VINDICATOR, 1))
            ));
            case VILLAGE -> new RaidWaveConfig(effective, List.of(
                    new WaveComposition(1, counts(RaiderKind.PILLAGER, 3, RaiderKind.VINDICATOR, 1)),
                    new WaveComposition(2, counts(RaiderKind.PILLAGER, 2, RaiderKind.VINDICATOR, 2)),
                    new WaveComposition(3, counts(RaiderKind.PILLAGER, 2, RaiderKind.WITCH, 1))
            ));
            case TOWN -> new RaidWaveConfig(effective, List.of(
                    new WaveComposition(1, counts(RaiderKind.PILLAGER, 3, RaiderKind.VINDICATOR, 1)),
                    new WaveComposition(2, counts(RaiderKind.PILLAGER, 3, RaiderKind.VINDICATOR, 2)),
                    new WaveComposition(3, counts(RaiderKind.PILLAGER, 3, RaiderKind.VINDICATOR, 1, RaiderKind.WITCH, 1)),
                    new WaveComposition(4, counts(RaiderKind.PILLAGER, 2, RaiderKind.VINDICATOR, 1, RaiderKind.EVOKER, 1))
            ));
        };
    }

    private static Map<RaiderKind, Integer> counts(RaiderKind k1, int c1, RaiderKind k2, int c2) {
        Map<RaiderKind, Integer> map = new LinkedHashMap<>();
        map.put(Objects.requireNonNull(k1), c1);
        map.put(Objects.requireNonNull(k2), c2);
        return map;
    }

    private static Map<RaiderKind, Integer> counts(
            RaiderKind k1, int c1, RaiderKind k2, int c2, RaiderKind k3, int c3) {
        Map<RaiderKind, Integer> map = new LinkedHashMap<>();
        map.put(Objects.requireNonNull(k1), c1);
        map.put(Objects.requireNonNull(k2), c2);
        map.put(Objects.requireNonNull(k3), c3);
        return map;
    }
}
