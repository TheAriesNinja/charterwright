package com.ariesninja.charterwright.entity.goal;

import com.ariesninja.charterwright.entity.GuardNpcEntity;
import com.ariesninja.charterwright.entity.GuardPosture;
import com.ariesninja.charterwright.entity.GuardRaidTactics;
import com.ariesninja.charterwright.raid.SettlementRaidManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;
import java.util.Objects;

/**
 * AI goal controlling Charterwright guards between {@link GuardPosture#PATROL_POST}
 * (~20-block patrol loop around home post) and {@link GuardPosture#HOLD_POSITION}.
 */
public class GuardPatrolGoal extends Goal {

    private static final int RECALC_TICKS = 20;
    private static final int PAUSE_AT_WAYPOINT_TICKS = 40;

    private final GuardNpcEntity guard;
    private final double speedModifier;
    private int waypointIndex = 0;
    private int pauseTicks = 0;
    private int recalcTicks = 0;

    public GuardPatrolGoal(GuardNpcEntity guard, double speedModifier) {
        this.guard = Objects.requireNonNull(guard, "guard");
        this.speedModifier = speedModifier;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        return guard.getTarget() == null && guard.getHomePost() != null;
    }

    @Override
    public boolean canContinueToUse() {
        return guard.getTarget() == null && guard.getHomePost() != null;
    }

    @Override
    public void tick() {
        BlockPos home = guard.getHomePost();
        if (home == null) {
            return;
        }

        if (guard.getPosture() == GuardPosture.HOLD_POSITION) {
            BlockPos holdTarget = GuardRaidTactics.computeTacticalDestination(
                    GuardPosture.HOLD_POSITION, home, guard.getHoldPos(), null, false);
            if (holdTarget == null) {
                holdTarget = home;
            }
            double distSq = guard.blockPosition().distSqr(holdTarget);
            if (distSq <= 2.25D) {
                guard.getNavigation().stop();
            } else if (--recalcTicks <= 0) {
                recalcTicks = RECALC_TICKS;
                guard.getNavigation().moveTo(holdTarget.getX() + 0.5D, holdTarget.getY(), holdTarget.getZ() + 0.5D, speedModifier);
            }
            return;
        }

        if (guard.level() instanceof ServerLevel serverLevel && guard.getSettlementId() != null) {
            BlockPos rallyPos = SettlementRaidManager.getActiveRallyPoint(serverLevel, guard.getSettlementId());
            if (rallyPos != null) {
                BlockPos dest = GuardRaidTactics.computeTacticalDestination(
                        GuardPosture.PATROL_POST, home, guard.getHoldPos(), rallyPos, true);
                if (dest != null) {
                    if (guard.blockPosition().distSqr(dest) <= 16.0D) {
                        guard.getNavigation().stop();
                    } else if (--recalcTicks <= 0 || guard.getNavigation().isDone()) {
                        recalcTicks = RECALC_TICKS;
                        guard.getNavigation().moveTo(
                                dest.getX() + 0.5D, dest.getY(), dest.getZ() + 0.5D,
                                Math.max(speedModifier, 1.15D));
                    }
                    return;
                }
            }
        }

        int radius = Math.max(4, guard.getPatrolRadius());
        int patrolOffset = Math.max(4, Math.min(12, radius - 4));
        BlockPos[] ring = new BlockPos[]{
                home.offset(patrolOffset, 0, 0),
                home.offset(0, 0, patrolOffset),
                home.offset(-patrolOffset, 0, 0),
                home.offset(0, 0, -patrolOffset)
        };

        // Immediately steer back toward home post if guard wandered beyond configured patrol radius
        if (guard.blockPosition().distSqr(home) > (double) radius * radius) {
            if (--recalcTicks <= 0) {
                recalcTicks = RECALC_TICKS;
                guard.getNavigation().moveTo(home.getX() + 0.5D, home.getY(), home.getZ() + 0.5D, speedModifier);
            }
            return;
        }

        BlockPos target = ring[Math.floorMod(waypointIndex, ring.length)];
        if (guard.blockPosition().distSqr(target) <= 6.25D) {
            guard.getNavigation().stop();
            if (pauseTicks <= 0) {
                pauseTicks = PAUSE_AT_WAYPOINT_TICKS;
            } else {
                pauseTicks--;
                if (pauseTicks == 0) {
                    waypointIndex = (waypointIndex + 1) % ring.length;
                }
            }
        } else if (--recalcTicks <= 0 || guard.getNavigation().isDone()) {
            recalcTicks = RECALC_TICKS;
            guard.getNavigation().moveTo(target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D, speedModifier);
        }
    }
}
