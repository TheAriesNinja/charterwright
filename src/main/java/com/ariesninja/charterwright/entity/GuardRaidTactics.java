package com.ariesninja.charterwright.entity;

import net.minecraft.core.BlockPos;

import javax.annotation.Nullable;

/**
 * Pure tactical helpers governing Charterwright guard target selection, engagement leashes,
 * and gate/Civic Core rallying during settlement raids while strictly respecting guard stance.
 */
public final class GuardRaidTactics {

    public static final double HOLD_MELEE_ENGAGE_RANGE = 8.0D;
    public static final double HOLD_RANGED_ENGAGE_RANGE = 16.0D;
    public static final double PATROL_RAID_ENGAGE_RANGE = 48.0D;

    private GuardRaidTactics() {
    }

    public static boolean shouldEngageTarget(
            GuardPosture posture,
            GuardCombatStyle style,
            @Nullable BlockPos anchorPos,
            @Nullable BlockPos targetPos,
            int patrolRadius,
            boolean raidActive
    ) {
        if (targetPos == null) {
            return false;
        }
        if (anchorPos == null) {
            return true;
        }
        double maxRange;
        if (posture == GuardPosture.HOLD_POSITION) {
            maxRange = style == GuardCombatStyle.RANGED ? HOLD_RANGED_ENGAGE_RANGE : HOLD_MELEE_ENGAGE_RANGE;
        } else {
            double patrolDefault = Math.max(24.0D, patrolRadius + 8.0D);
            maxRange = raidActive ? Math.max(PATROL_RAID_ENGAGE_RANGE, patrolDefault) : patrolDefault;
        }
        return anchorPos.distSqr(targetPos) <= maxRange * maxRange;
    }

    /**
     * Higher return value indicates higher combat target priority:
     * tagged raid mobs near the gate rally point or Charter Stone rank above stray ambient mobs.
     */
    public static double scoreThreat(
            BlockPos targetPos,
            BlockPos guardPos,
            @Nullable BlockPos corePos,
            @Nullable BlockPos rallyPos,
            boolean isTaggedRaider
    ) {
        double score = isTaggedRaider ? 1000.0D : 0.0D;
        if (rallyPos != null) {
            double rallyDist = Math.sqrt(targetPos.distSqr(rallyPos));
            score += Math.max(0.0D, 200.0D - rallyDist * 4.0D);
        }
        if (corePos != null) {
            double coreDist = Math.sqrt(targetPos.distSqr(corePos));
            score += Math.max(0.0D, 250.0D - coreDist * 5.0D);
        }
        double guardDist = Math.sqrt(targetPos.distSqr(guardPos));
        score -= guardDist;
        return score;
    }

    @Nullable
    public static BlockPos computeTacticalDestination(
            GuardPosture posture,
            @Nullable BlockPos homePost,
            @Nullable BlockPos holdPos,
            @Nullable BlockPos raidRallyPos,
            boolean raidActive
    ) {
        if (posture == GuardPosture.HOLD_POSITION) {
            return holdPos != null ? holdPos : homePost;
        }
        if (raidActive && raidRallyPos != null) {
            return raidRallyPos;
        }
        return homePost;
    }
}
