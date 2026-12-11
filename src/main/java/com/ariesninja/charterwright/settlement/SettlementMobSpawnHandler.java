package com.ariesninja.charterwright.settlement;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.raid.SettlementRaidManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ServerLevelAccessor;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * Applies settlement tier hostile-mob spawn suppression within claimed settlement borders.
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class SettlementMobSpawnHandler {

    private SettlementMobSpawnHandler() {
    }

    @SubscribeEvent
    public static void onMobSpawnPositionCheck(MobSpawnEvent.PositionCheck event) {
        if (!Config.isHostileSpawnReductionEnabled()) {
            return;
        }
        if (!(event.getEntity() instanceof Enemy)) {
            return;
        }
        if (event.getEntity().getTags().contains(SettlementRaidManager.RAIDER_TAG)) {
            return;
        }
        if (!isEligibleSpawnType(event.getSpawnType())) {
            return;
        }
        ServerLevelAccessor levelAccessor = event.getLevel();
        if (levelAccessor == null || !(levelAccessor.getLevel() instanceof ServerLevel serverLevel)
                || serverLevel.getServer() == null) {
            return;
        }

        BlockPos spawnPos = BlockPos.containing(event.getX(), event.getY(), event.getZ());
        CharterSavedData savedData = CharterSavedData.get(serverLevel.getServer());
        Optional<SettlementRecord> settlement = SettlementManager.findAt(savedData, serverLevel.dimension(), spawnPos);
        if (settlement.isEmpty()) {
            return;
        }

        if (shouldSuppressHostileSpawn(settlement.get(), serverLevel.getRandom().nextDouble(), true)) {
            event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
        }
    }

    public static boolean isEligibleSpawnType(@Nullable MobSpawnType spawnType) {
        return spawnType == MobSpawnType.NATURAL
                || spawnType == MobSpawnType.CHUNK_GENERATION
                || spawnType == MobSpawnType.PATROL;
    }

    public static boolean shouldSuppressHostileSpawn(
            @Nullable SettlementRecord settlement,
            double randomRollZeroToOne,
            boolean featureEnabled
    ) {
        if (!featureEnabled || settlement == null) {
            return false;
        }
        double chance = settlement.tier().configuredHostileSpawnReduction();
        if (chance <= 0.0D) {
            return false;
        }
        if (chance >= 1.0D) {
            return true;
        }
        return randomRollZeroToOne < chance;
    }
}
