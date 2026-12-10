package com.ariesninja.charterwright.engine;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.city.CityBuildQueueManager;
import com.ariesninja.charterwright.economy.ConstructionSavedData;
import com.ariesninja.charterwright.economy.WorksiteRecord;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight server health monitor sampling MSPT, JVM heap usage, and active Charterwright
 * queued blocks/NPCs, driving adaptive {@code blocksPerTick} throttling and rate-limited warnings.
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class ServerHealthMonitor {

    public static final long WARNING_COOLDOWN_MILLIS = 30_000L;
    public static final double RECOVERY_MSPT_THRESHOLD = 32.0D;

    public enum ServerLoadLevel {
        LOW("Low"),
        MODERATE("Moderate"),
        HIGH_RISK("High Risk");

        private final String displayName;

        ServerLoadLevel(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }

    public record ServerLoadSnapshot(
            double mspt,
            double heapUsagePercent,
            int totalQueuedBlocks,
            int activeNpcCount,
            int effectiveBlocksPerTick,
            ServerLoadLevel level
    ) {
        public static ServerLoadSnapshot nominal() {
            return new ServerLoadSnapshot(5.0D, 25.0D, 0, 0, Config.getBlocksPerTick(), ServerLoadLevel.LOW);
        }

        public String formatBadgeText() {
            return String.format(
                    Locale.ROOT,
                    "Load: %s (%.1f ms | Heap %.0f%% | Queued %,d | Speed %d/t)",
                    level.displayName(),
                    mspt,
                    heapUsagePercent,
                    totalQueuedBlocks,
                    effectiveBlocksPerTick
            );
        }
    }

    private static final Map<UUID, Long> LAST_WARNING_TIMES = new ConcurrentHashMap<>();
    private static volatile int effectiveBlocksPerTick = 32;
    private static volatile ServerLoadSnapshot latestSnapshot = ServerLoadSnapshot.nominal();
    private static int tickCounter = 0;

    private ServerHealthMonitor() {
    }

    public static ServerLoadSnapshot getLatestSnapshot() {
        return latestSnapshot;
    }

    public static int getEffectiveBlocksPerTick() {
        return Math.max(1, effectiveBlocksPerTick);
    }

    public static void resetState() {
        LAST_WARNING_TIMES.clear();
        effectiveBlocksPerTick = Config.getBlocksPerTick();
        latestSnapshot = ServerLoadSnapshot.nominal();
        tickCounter = 0;
    }

    @SubscribeEvent
    public static void onServerTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server == null) {
            return;
        }
        tickCounter++;
        if ((tickCounter % 20) != 0) {
            return;
        }
        ServerLoadSnapshot sampled = sampleServer(server);
        latestSnapshot = sampled;
        effectiveBlocksPerTick = sampled.effectiveBlocksPerTick();

        if (Config.isOverloadWarningsEnabled() && sampled.level() == ServerLoadLevel.HIGH_RISK) {
            long now = System.currentTimeMillis();
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (player.hasPermissions(2) && shouldNotifyPlayer(player.getUUID(), now)) {
                    player.sendSystemMessage(Component.literal(buildWarningMessage(sampled)));
                }
            }
        }
    }

    public static ServerLoadSnapshot sampleServer(@Nullable MinecraftServer server) {
        int baseBudget = Config.getBlocksPerTick();
        double warnMspt = Config.getWarningMsptThreshold();
        double critMspt = Config.getCriticalMsptThreshold();
        int maxQueued = Config.getMaxTotalActiveQueuedBlocks();
        boolean autoThrottle = Config.isAutoBuildThrottlingEnabled();

        Runtime rt = Runtime.getRuntime();
        long maxMem = Math.max(1L, rt.maxMemory());
        long usedMem = Math.max(0L, rt.totalMemory() - rt.freeMemory());
        double heapPct = Math.min(100.0D, (100.0D * usedMem) / maxMem);

        double mspt = 5.0D;
        int queuedBlocks = 0;
        int npcCount = 0;

        if (server != null) {
            mspt = Math.max(0.0D, server.getAverageTickTimeNanos() / 1_000_000.0D);
            queuedBlocks += CharterZoneSavedData.get(server).totalQueuedOrActiveBlocks();
            for (WorksiteRecord rec : ConstructionSavedData.get(server).listActiveWorksites()) {
                queuedBlocks += Math.max(0, rec.totalBlocks() - rec.cursorIndex());
            }
            for (CityBuildQueueManager.ActiveCityJob cityJob : CityBuildQueueManager.activeJobs()) {
                queuedBlocks += Math.max(0, cityJob.totalOps() - cityJob.completedOps());
            }
            for (BuildQueueManager.ActiveBuildJob qJob : BuildQueueManager.activeJobs()) {
                queuedBlocks += Math.max(0, qJob.remainingCount());
            }
            for (ServerLevel level : server.getAllLevels()) {
                npcCount += level.getEntities(CWEntities.BUILDER_NPC.get(), entity -> entity.isAlive()).size();
                npcCount += level.getEntities(CWEntities.SETTLER_NPC.get(), entity -> entity.isAlive()).size();
                npcCount += level.getEntities(CWEntities.GUARD_NPC.get(), entity -> entity.isAlive()).size();
                npcCount += level.getEntities(CWEntities.SETTLEMENT_LEADER.get(), entity -> entity.isAlive()).size();
                npcCount += level.getEntities(CWEntities.SETTLEMENT_CITIZEN.get(), entity -> entity.isAlive()).size();
            }
        }

        int nextEffective = computeAdaptiveBlocksPerTick(
                baseBudget, effectiveBlocksPerTick, mspt, autoThrottle, warnMspt, critMspt);
        ServerLoadLevel loadLevel = classifyLoad(mspt, heapPct, queuedBlocks, warnMspt, critMspt, maxQueued);

        return new ServerLoadSnapshot(mspt, heapPct, queuedBlocks, npcCount, nextEffective, loadLevel);
    }

    public static ServerLoadLevel classifyLoad(
            double mspt,
            double heapUsagePercent,
            int totalQueuedBlocks,
            double warningMspt,
            double criticalMspt,
            int maxTotalQueuedBlocks
    ) {
        int safeMax = Math.max(1, maxTotalQueuedBlocks);
        if (mspt >= criticalMspt || totalQueuedBlocks >= safeMax || heapUsagePercent >= 92.0D) {
            return ServerLoadLevel.HIGH_RISK;
        }
        if (mspt >= warningMspt
                || totalQueuedBlocks >= (int) (safeMax * 0.70D)
                || heapUsagePercent >= 80.0D) {
            return ServerLoadLevel.MODERATE;
        }
        return ServerLoadLevel.LOW;
    }

    public static ServerLoadLevel assessPreBuildRisk(
            ServerLoadSnapshot snapshot,
            int additionalBlocks,
            double warningMspt,
            int maxTotalQueuedBlocks
    ) {
        if (snapshot == null) {
            return ServerLoadLevel.LOW;
        }
        int safeMax = Math.max(1, maxTotalQueuedBlocks);
        int projected = Math.max(0, snapshot.totalQueuedBlocks()) + Math.max(0, additionalBlocks);
        if (snapshot.level() == ServerLoadLevel.HIGH_RISK
                || snapshot.mspt() >= warningMspt
                || projected > safeMax) {
            return ServerLoadLevel.HIGH_RISK;
        }
        if (snapshot.level() == ServerLoadLevel.MODERATE
                || projected > (int) (safeMax * 0.75D)) {
            return ServerLoadLevel.MODERATE;
        }
        return ServerLoadLevel.LOW;
    }

    public static int computeAdaptiveBlocksPerTick(
            int baseBudget,
            int currentEffective,
            double mspt,
            boolean autoThrottleEnabled,
            double warningMspt,
            double criticalMspt
    ) {
        int cleanBase = Math.max(1, baseBudget);
        if (!autoThrottleEnabled) {
            return cleanBase;
        }
        int current = Math.max(1, Math.min(cleanBase, currentEffective));
        int floor = Math.min(cleanBase, 8);
        if (mspt >= criticalMspt) {
            return Math.max(1, Math.min(cleanBase, Math.max(floor, current / 2)));
        }
        if (mspt >= warningMspt) {
            return Math.max(1, Math.min(cleanBase, Math.max(floor, current > 16 ? current / 2 : floor)));
        }
        if (mspt < RECOVERY_MSPT_THRESHOLD && current < cleanBase) {
            return Math.min(cleanBase, Math.max(current * 2, current + 4));
        }
        return current;
    }

    public static boolean shouldNotifyPlayer(@Nullable UUID playerId, long nowMillis) {
        if (playerId == null) {
            return false;
        }
        Long previous = LAST_WARNING_TIMES.get(playerId);
        if (previous != null && (nowMillis - previous) < WARNING_COOLDOWN_MILLIS) {
            return false;
        }
        LAST_WARNING_TIMES.put(playerId, nowMillis);
        return true;
    }

    public static void notifyOverloadIfAllowed(@Nullable ServerPlayer player, ServerLoadSnapshot snapshot) {
        if (player == null || !Config.isOverloadWarningsEnabled()) {
            return;
        }
        if (shouldNotifyPlayer(player.getUUID(), System.currentTimeMillis())) {
            player.sendSystemMessage(Component.literal(buildWarningMessage(snapshot)));
        }
    }

    public static String buildWarningMessage(ServerLoadSnapshot snapshot) {
        return String.format(
                Locale.ROOT,
                "[Charterwright] Server Performance Warning: MSPT=%.1f ms, Heap=%.0f%%, Queued=%,d blocks (throttled to %d blocks/tick).",
                snapshot.mspt(),
                snapshot.heapUsagePercent(),
                snapshot.totalQueuedBlocks(),
                snapshot.effectiveBlocksPerTick()
        );
    }
}
