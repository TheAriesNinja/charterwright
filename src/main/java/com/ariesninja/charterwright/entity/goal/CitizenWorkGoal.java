package com.ariesninja.charterwright.entity.goal;

import com.ariesninja.charterwright.economy.CitizenEconomyService;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.CitizenProfession;
import com.ariesninja.charterwright.entity.SettlementCitizenEntity;
import com.ariesninja.charterwright.entity.SettlementLeaderEntity;
import com.ariesninja.charterwright.entity.SettlerNpcEntity;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Lightweight 200-tick (10-second) AI goal routing {@link SettlementCitizenEntity} naturally around
 * its assigned building/sector anchor (8-18 block roam radius) with occasional offset plaza visits,
 * Farm tending for Farmers, and a 20-tick anti-huddle check breaking crowds near the Charter Stone.
 */
public class CitizenWorkGoal extends Goal {

    public static final int SCAN_INTERVAL_TICKS = 200;
    public static final int ANTI_HUDDLE_INTERVAL_TICKS = 20;
    public static final double HUDDLE_CLUSTER_RADIUS = 3.0D;
    public static final int HUDDLE_MIN_CLUSTER_SIZE = 3;
    public static final int ROAM_MIN_RADIUS = 8;
    public static final int ROAM_MAX_RADIUS = 18;

    private final SettlementCitizenEntity citizen;
    private final double speedModifier;
    private int intervalTicks;
    private int huddleTicks;
    private int workCycleTicks = -1;
    private int roamCycle = 0;

    public CitizenWorkGoal(SettlementCitizenEntity citizen, double speedModifier) {
        this.citizen = Objects.requireNonNull(citizen, "citizen");
        this.speedModifier = speedModifier;
        this.setFlags(EnumSet.of(Flag.MOVE));
        this.intervalTicks = Math.floorMod(citizen.getId(), SCAN_INTERVAL_TICKS);
        this.huddleTicks = Math.floorMod(citizen.getId(), ANTI_HUDDLE_INTERVAL_TICKS);
    }

    @Override
    public boolean canUse() {
        return citizen.getTradingPlayer() == null
                && (citizen.getWorkstationPos() != null || citizen.getHomePost() != null);
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void start() {
        super.start();
        ensureWorkCycleInitialized();
    }

    public int getWorkCycleTicks() {
        return workCycleTicks;
    }

    private void ensureWorkCycleInitialized() {
        if (this.workCycleTicks < 0) {
            int baseInterval = CitizenEconomyService.computeWorkIntervalTicks(citizen.getMorale());
            this.workCycleTicks = Math.max(40, Math.floorMod(citizen.getId() * 37, baseInterval));
        }
    }

    @Override
    public void tick() {
        if (citizen.getTradingPlayer() != null) {
            citizen.getNavigation().stop();
            return;
        }
        ensureWorkCycleInitialized();
        if (++huddleTicks >= ANTI_HUDDLE_INTERVAL_TICKS) {
            huddleTicks = 0;
            if (runAntiHuddleCheck(
                    citizen,
                    citizen.getSettlementId(),
                    citizen.getHomePost(),
                    citizen.getWorkstationPos(),
                    citizen.getCharterStonePos(),
                    speedModifier)) {
                return;
            }
        }
        if (citizen.level() instanceof ServerLevel serverLevel && --workCycleTicks <= 0) {
            runCitizenEconomyWorkCycle(serverLevel);
        }
        if (intervalTicks > 0) {
            intervalTicks--;
            return;
        }
        intervalTicks = SCAN_INTERVAL_TICKS;
        roamCycle++;

        BlockPos anchor = citizen.getWorkstationPos() != null
                ? citizen.getWorkstationPos()
                : citizen.getHomePost();
        if (anchor == null) {
            return;
        }

        if (citizen.getProfession() == CitizenProfession.FARMER
                && citizen.level() instanceof ServerLevel serverLevel) {
            tendOneMatureCrop(serverLevel, anchor);
        }

        BlockPos bedHome = (citizen.getProfession().isResidentialOnly() && citizen.level().isNight()
                && citizen.getCitizenData() != null && citizen.getCitizenData().getBedPos() != null)
                ? citizen.getCitizenData().getBedPos()
                : null;
        if (bedHome != null) {
            BlockPos refinedHome = (citizen.level() instanceof ServerLevel serverLevel)
                    ? refineStandPos(serverLevel, bedHome)
                    : bedHome;
            if (citizen.blockPosition().distSqr(refinedHome) > 4.0D) {
                citizen.getNavigation().moveTo(
                        refinedHome.getX() + 0.5D, refinedHome.getY(), refinedHome.getZ() + 0.5D, speedModifier);
            }
            return;
        }

        BlockPos stonePos = citizen.getCharterStonePos();
        BlockPos roamTarget = selectNextRoamTarget(
                anchor, stonePos, roamCycle, citizen.getId(), citizen.getRandom());
        if (citizen.level() instanceof ServerLevel serverLevel) {
            roamTarget = refineStandPos(serverLevel, roamTarget);
        }
        if (citizen.blockPosition().distSqr(roamTarget) > 4.0D) {
            citizen.getNavigation().moveTo(
                    roamTarget.getX() + 0.5D, roamTarget.getY(), roamTarget.getZ() + 0.5D, speedModifier);
        }
    }

    private BlockPos selectNextRoamTarget(
            BlockPos anchor,
            @Nullable BlockPos charterStonePos,
            int cycle,
            int entitySeed,
            RandomSource random
    ) {
        // Every 7th cycle: brief visit to an offset market/plaza spot 5-7 blocks off the Charter Stone
        if ((cycle % 7) == 0 && charterStonePos != null && !charterStonePos.equals(anchor)) {
            double angle = Math.toRadians(Math.floorMod(entitySeed * 53 + cycle * 29, 360));
            int dist = 5 + random.nextInt(3);
            int dx = (int) Math.round(Math.cos(angle) * dist);
            int dz = (int) Math.round(Math.sin(angle) * dist);
            return charterStonePos.offset(dx, 0, dz);
        }
        // Indoor-to-doorway return every 4th cycle when straying far, otherwise roam 8..18 blocks around anchor
        if ((cycle % 4) == 0 && citizen.blockPosition().distSqr(anchor) > (ROAM_MAX_RADIUS * ROAM_MAX_RADIUS)) {
            return anchor;
        }
        double angle = random.nextDouble() * Math.PI * 2.0D;
        int dist = ROAM_MIN_RADIUS + random.nextInt(ROAM_MAX_RADIUS - ROAM_MIN_RADIUS + 1);
        int dx = (int) Math.round(Math.cos(angle) * dist);
        int dz = (int) Math.round(Math.sin(angle) * dist);
        return anchor.offset(dx, 0, dz);
    }

    /**
     * Pure/testable huddle detection: returns {@code true} when 3 or more non-guard settlement NPCs
     * (including {@code selfPos}) are clustered within 3 blocks of {@code selfPos} near the Charter Stone.
     */
    public static boolean isHuddleDetected(
            @Nullable BlockPos selfPos,
            @Nullable BlockPos charterStonePos,
            @Nullable List<BlockPos> nearbyNonGuardPositions
    ) {
        if (selfPos == null || nearbyNonGuardPositions == null || nearbyNonGuardPositions.isEmpty()) {
            return false;
        }
        if (charterStonePos != null && selfPos.distSqr(charterStonePos) > 144.0D) {
            return false;
        }
        int clusterCount = 0;
        double maxDistSq = HUDDLE_CLUSTER_RADIUS * HUDDLE_CLUSTER_RADIUS;
        for (BlockPos pos : nearbyNonGuardPositions) {
            if (pos != null && pos.distSqr(selfPos) <= maxDistSq) {
                clusterCount++;
            }
        }
        return clusterCount >= HUDDLE_MIN_CLUSTER_SIZE;
    }

    /**
     * Computes a dispersion pathfind target preferring the NPC's own building/sector anchor
     * (or an angled open sector point 10-14 blocks away if anchored on/too close to the huddle).
     */
    public static BlockPos pickDispersionTarget(
            BlockPos selfPos,
            @Nullable BlockPos homePos,
            @Nullable BlockPos workstationPos,
            @Nullable BlockPos charterStonePos,
            int entityIdSeed
    ) {
        if (workstationPos != null
                && !workstationPos.equals(charterStonePos)
                && workstationPos.distSqr(selfPos) >= 16.0D) {
            return workstationPos.immutable();
        }
        if (homePos != null
                && !homePos.equals(charterStonePos)
                && homePos.distSqr(selfPos) >= 16.0D) {
            return homePos.immutable();
        }
        BlockPos pivot = charterStonePos != null ? charterStonePos : selfPos;
        double angle = Math.toRadians(Math.floorMod(entityIdSeed * 67, 360));
        int dist = 10 + Math.floorMod(entityIdSeed, 5);
        int dx = (int) Math.round(Math.cos(angle) * dist);
        int dz = (int) Math.round(Math.sin(angle) * dist);
        return pivot.offset(dx, 0, dz).immutable();
    }

    /**
     * Shared 20-tick anti-huddle separation trigger used by non-guard settlement NPCs
     * ({@link SettlementCitizenEntity} and {@link SettlementLeaderEntity}).
     */
    public static boolean runAntiHuddleCheck(
            PathfinderMob mob,
            @Nullable UUID settlementId,
            @Nullable BlockPos homePos,
            @Nullable BlockPos workstationPos,
            @Nullable BlockPos charterStonePos,
            double speedModifier
    ) {
        if (mob == null || !mob.isAlive() || !(mob.level() instanceof ServerLevel serverLevel)) {
            return false;
        }
        BlockPos selfPos = mob.blockPosition();
        if (charterStonePos != null && selfPos.distSqr(charterStonePos) > 144.0D) {
            return false;
        }
        List<PathfinderMob> nearby = serverLevel.getEntitiesOfClass(
                PathfinderMob.class,
                mob.getBoundingBox().inflate(HUDDLE_CLUSTER_RADIUS),
                e -> e.isAlive() && isNonGuardSettlementNpc(e, settlementId)
        );
        List<BlockPos> positions = new ArrayList<>(nearby.size());
        for (PathfinderMob other : nearby) {
            positions.add(other.blockPosition());
        }
        if (!isHuddleDetected(selfPos, charterStonePos, positions)) {
            return false;
        }
        BlockPos target = pickDispersionTarget(selfPos, homePos, workstationPos, charterStonePos, mob.getId());
        BlockPos refined = refineStandPos(serverLevel, target);
        mob.getNavigation().moveTo(
                refined.getX() + 0.5D, refined.getY(), refined.getZ() + 0.5D, speedModifier * 1.15D);
        return true;
    }

    private static boolean isNonGuardSettlementNpc(PathfinderMob entity, @Nullable UUID settlementId) {
        if (entity instanceof SettlementCitizenEntity c) {
            return settlementId == null || settlementId.equals(c.getSettlementId());
        }
        if (entity instanceof SettlementLeaderEntity l) {
            return settlementId == null || settlementId.equals(l.getSettlementId());
        }
        if (entity instanceof SettlerNpcEntity s) {
            return !s.getRole().isGuard()
                    && (settlementId == null || settlementId.equals(s.getSettlementId()));
        }
        return false;
    }

    private static BlockPos refineStandPos(ServerLevel level, BlockPos target) {
        return BuilderNpcEntity.findSafePerimeterStandPos(
                        BuilderNpcEntity.BlockGridView.fromLevel(level), target)
                .orElse(target);
    }

    private void runCitizenEconomyWorkCycle(ServerLevel level) {
        UUID settlementId = citizen.getSettlementId();
        BlockPos anchor = citizen.getWorkstationPos() != null
                ? citizen.getWorkstationPos()
                : citizen.getHomePost();
        List<ZoneStructureRecord> structures = List.of();
        if (settlementId != null && level.getServer() != null) {
            structures = CharterZoneSavedData.get(level.getServer())
                    .getById(settlementId)
                    .map(CivicZoneRecord::structures)
                    .orElse(List.of());
        }
        BlockPos bedSearchOrigin = anchor != null ? anchor : citizen.blockPosition();
        BlockPos bedPos = CitizenEconomyService.findHousingBedPos(
                        BuilderNpcEntity.BlockGridView.fromLevel(level), bedSearchOrigin, structures)
                .orElse(null);
        boolean hasWorkstation = citizen.getProfession().isResidentialOnly()
                || (citizen.getWorkstationPos() != null
                && !citizen.getWorkstationPos().equals(citizen.getCharterStonePos()));
        citizen.applyHousingStatus(bedPos, hasWorkstation);

        if (citizen.getProfession().isResidentialOnly()) {
            this.workCycleTicks = 400;
            return;
        }

        var handlers = CitizenEconomyService.querySettlementStockpileHandlers(
                level, settlementId, citizen.getCharterStonePos());
        int nextCycle = citizen.getWorkCycleCount() + 1;
        CitizenEconomyService.WorkCycleOutcome outcome = CitizenEconomyService.executeWorkCycle(
                citizen.getProfession(),
                nextCycle,
                citizen.isHoused(),
                hasWorkstation,
                handlers
        );
        citizen.incrementWorkCycleCount();
        if (outcome.itemsDeposited() > 0) {
            citizen.swing(InteractionHand.MAIN_HAND, true);
        }
        this.workCycleTicks = outcome.nextIntervalTicks();
    }

    private void tendOneMatureCrop(ServerLevel level, @Nullable BlockPos origin) {
        if (origin == null || !level.isLoaded(origin)) {
            return;
        }
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (!level.isLoaded(pos)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(pos);
                    if (state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)) {
                        level.setBlock(pos, crop.getStateForAge(0), Block.UPDATE_ALL);
                        citizen.swing(InteractionHand.MAIN_HAND, true);
                        return;
                    }
                }
            }
        }
    }
}
