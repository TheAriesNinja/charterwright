package com.ariesninja.charterwright.entity.goal;

import com.ariesninja.charterwright.entity.CitizenProfession;
import com.ariesninja.charterwright.entity.HazardResponseService;
import com.ariesninja.charterwright.entity.HazardResponseService.HazardKind;
import com.ariesninja.charterwright.entity.HazardResponseService.HazardTarget;
import com.ariesninja.charterwright.entity.SettlementCitizenEntity;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

/**
 * Active AI emergency response goal for {@link CitizenProfession#FIRE_WARDEN} citizens:
 * suppresses active fires, cools exposed hazard lava, drains encroaching floodwater, and grants
 * temporary Water Breathing to submerged settlement residents and players.
 */
public class FireWardenHazardGoal extends Goal {

    private static final int SCAN_INTERVAL_TICKS = 40;
    private static final int SCAN_RADIUS = 24;
    private static final double SUPPRESS_REACH_SQ = 12.25D; // 3.5 blocks

    private final SettlementCitizenEntity citizen;
    private final double speedModifier;
    private int scanCooldown = 0;
    @Nullable
    private HazardTarget activeHazard;

    public FireWardenHazardGoal(SettlementCitizenEntity citizen, double speedModifier) {
        this.citizen = citizen;
        this.speedModifier = speedModifier;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (citizen.level().isClientSide() || citizen.getProfession() != CitizenProfession.FIRE_WARDEN) {
            return false;
        }
        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        scanCooldown = SCAN_INTERVAL_TICKS;
        if (!(citizen.level() instanceof ServerLevel serverLevel)) {
            return false;
        }
        rescueSubmergedNearby(serverLevel);
        Optional<HazardTarget> found = scanSettlementHazards(serverLevel);
        if (found.isEmpty()) {
            return false;
        }
        this.activeHazard = found.get();
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (citizen.level().isClientSide() || citizen.getProfession() != CitizenProfession.FIRE_WARDEN) {
            return false;
        }
        if (activeHazard == null) {
            return false;
        }
        if (!(citizen.level() instanceof ServerLevel serverLevel)) {
            return false;
        }
        return HazardResponseService.classifyHazard(
                HazardResponseService.HazardWorldView.fromLevel(serverLevel),
                activeHazard.pos()
        ).isPresent();
    }

    @Override
    public void start() {
        if (activeHazard != null) {
            BlockPos p = activeHazard.pos();
            citizen.getNavigation().moveTo(p.getX() + 0.5D, p.getY(), p.getZ() + 0.5D, speedModifier);
        }
    }

    @Override
    public void tick() {
        if (activeHazard == null || !(citizen.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        BlockPos hp = activeHazard.pos();
        citizen.getLookControl().setLookAt(hp.getX() + 0.5D, hp.getY() + 0.5D, hp.getZ() + 0.5D);
        double distSq = citizen.distanceToSqr(hp.getX() + 0.5D, hp.getY() + 0.5D, hp.getZ() + 0.5D);
        if (distSq > SUPPRESS_REACH_SQ) {
            if ((citizen.tickCount % 15) == 0 || citizen.getNavigation().isDone()) {
                citizen.getNavigation().moveTo(hp.getX() + 0.5D, hp.getY(), hp.getZ() + 0.5D, speedModifier);
            }
            return;
        }

        citizen.getNavigation().stop();
        citizen.swing(InteractionHand.MAIN_HAND);
        serverLevel.setBlock(hp, activeHazard.replacementState(), Block.UPDATE_ALL);

        if (activeHazard.kind() == HazardKind.FIRE || activeHazard.kind() == HazardKind.LAVA) {
            serverLevel.sendParticles(
                    ParticleTypes.SPLASH,
                    hp.getX() + 0.5D, hp.getY() + 0.6D, hp.getZ() + 0.5D,
                    10, 0.3D, 0.3D, 0.3D, 0.05D
            );
            serverLevel.playSound(null, hp, SoundEvents.FIRE_EXTINGUISH, SoundSource.NEUTRAL, 0.6F, 1.1F);
        } else {
            serverLevel.sendParticles(
                    ParticleTypes.BUBBLE_POP,
                    hp.getX() + 0.5D, hp.getY() + 0.6D, hp.getZ() + 0.5D,
                    8, 0.3D, 0.2D, 0.3D, 0.04D
            );
            serverLevel.playSound(null, hp, SoundEvents.BUCKET_FILL, SoundSource.NEUTRAL, 0.5F, 1.2F);
        }

        rescueSubmergedNearby(serverLevel);
        this.activeHazard = scanSettlementHazards(serverLevel).orElse(null);
    }

    @Override
    public void stop() {
        this.activeHazard = null;
        this.scanCooldown = 10;
        citizen.getNavigation().stop();
    }

    private Optional<HazardTarget> scanSettlementHazards(ServerLevel serverLevel) {
        BoundingBox zoneBounds = null;
        if (citizen.getSettlementId() != null && serverLevel.getServer() != null) {
            Optional<CivicZoneRecord> zoneOpt = CharterZoneSavedData.get(serverLevel.getServer())
                    .getById(citizen.getSettlementId());
            if (zoneOpt.isPresent()) {
                zoneBounds = zoneOpt.get().cubeBounds();
            }
        }
        return HazardResponseService.scanNearestHazard(
                HazardResponseService.HazardWorldView.fromLevel(serverLevel),
                zoneBounds,
                citizen.blockPosition(),
                SCAN_RADIUS
        );
    }

    private void rescueSubmergedNearby(ServerLevel serverLevel) {
        AABB rescueBox = citizen.getBoundingBox().inflate(6.0D, 3.0D, 6.0D);
        List<LivingEntity> nearby = serverLevel.getEntitiesOfClass(LivingEntity.class, rescueBox);
        for (LivingEntity living : nearby) {
            if ((living instanceof Player || living instanceof SettlementCitizenEntity)
                    && living.isInWater()
                    && !living.hasEffect(MobEffects.WATER_BREATHING)) {
                living.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 200, 0, false, true));
            }
        }
    }
}
