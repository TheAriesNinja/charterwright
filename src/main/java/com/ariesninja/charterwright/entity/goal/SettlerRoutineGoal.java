package com.ariesninja.charterwright.entity.goal;

import com.ariesninja.charterwright.entity.SettlerActivity;
import com.ariesninja.charterwright.entity.SettlerNpcEntity;
import com.ariesninja.charterwright.entity.SettlerRole;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

/**
 * Daily routine AI goal driving settler pathing between workstations, lit gathering areas, beds,
 * and perimeter patrol waypoints for guards.
 */
public class SettlerRoutineGoal extends Goal {

    public static final double TARGET_REACH_DIST_SQ = 4.0D;
    public static final double MIN_HORIZONTAL_DISPLACEMENT_SQ = 0.04D * 0.04D;
    public static final int PATH_RECALC_INTERVAL_TICKS = 20;
    public static final int PATROL_PAUSE_TICKS = 40;
    public static final int WORK_SWING_INTERVAL_TICKS = 25;
    public static final int STUCK_NUDGE_TICKS = 40;
    public static final int STUCK_SKIP_TICKS = 100;

    public static final long WORK_END_TIME = 11500L;
    public static final long EVENING_END_TIME = 13000L;
    public static final long NIGHT_END_TIME = 23500L;

    public record RoutineDirective(SettlerActivity activity, @Nullable BlockPos targetPos) {
    }

    /**
     * Abstraction isolating routine decision logic from live Minecraft entities for deterministic testing.
     */
    public interface SettlerActor {
        SettlerRole getRole();

        SettlerActivity getActivity();

        void setActivity(SettlerActivity activity);

        @Nullable
        BlockPos getHomePos();

        @Nullable
        BlockPos getBedPos();

        @Nullable
        BlockPos getWorkstationPos();

        @Nullable
        BlockPos getLitGatherPos();

        List<BlockPos> getPatrolWaypoints();

        int getPatrolIndex();

        void setPatrolIndex(int index);

        Vec3 getPosition();

        long getDayTime();

        boolean hasActiveCombatTarget();

        void moveTo(BlockPos target, double speedModifier);

        void stopNavigation();

        void lookAt(BlockPos target);

        void swingWorkHand();

        void nudgeToward(BlockPos target);

        int getStuckTicks();

        void setStuckTicks(int ticks);

        static SettlerActor fromEntity(SettlerNpcEntity entity) {
            return new SettlerActor() {
                @Override
                public SettlerRole getRole() {
                    return entity.getRole();
                }

                @Override
                public SettlerActivity getActivity() {
                    return entity.getActivity();
                }

                @Override
                public void setActivity(SettlerActivity activity) {
                    entity.setActivity(activity);
                }

                @Override
                @Nullable
                public BlockPos getHomePos() {
                    return entity.getHomePos();
                }

                @Override
                @Nullable
                public BlockPos getBedPos() {
                    return entity.getBedPos();
                }

                @Override
                @Nullable
                public BlockPos getWorkstationPos() {
                    return entity.getWorkstationPos();
                }

                @Override
                @Nullable
                public BlockPos getLitGatherPos() {
                    return entity.getLitGatherPos();
                }

                @Override
                public List<BlockPos> getPatrolWaypoints() {
                    return entity.getPatrolWaypoints();
                }

                @Override
                public int getPatrolIndex() {
                    return entity.getPatrolIndex();
                }

                @Override
                public void setPatrolIndex(int index) {
                    entity.setPatrolIndex(index);
                }

                @Override
                public Vec3 getPosition() {
                    return entity.position();
                }

                @Override
                public long getDayTime() {
                    return entity.level().getDayTime();
                }

                @Override
                public boolean hasActiveCombatTarget() {
                    return entity.getTarget() != null && entity.getTarget().isAlive();
                }

                @Override
                public void moveTo(BlockPos target, double speedModifier) {
                    entity.getNavigation().moveTo(
                            target.getX() + 0.5D,
                            target.getY(),
                            target.getZ() + 0.5D,
                            speedModifier
                    );
                }

                @Override
                public void stopNavigation() {
                    entity.getNavigation().stop();
                }

                @Override
                public void lookAt(BlockPos target) {
                    entity.getLookControl().setLookAt(
                            target.getX() + 0.5D,
                            target.getY() + 0.5D,
                            target.getZ() + 0.5D
                    );
                }

                @Override
                public void swingWorkHand() {
                    entity.swingWorkHand();
                }

                @Override
                public void nudgeToward(BlockPos target) {
                    entity.nudgeToward(target);
                }

                @Override
                public int getStuckTicks() {
                    return entity.getStuckTicks();
                }

                @Override
                public void setStuckTicks(int ticks) {
                    entity.setStuckTicks(ticks);
                }
            };
        }
    }

    private final SettlerActor actor;
    private final double speedModifier;
    private int tickCounter = 0;
    private int patrolPauseTicks = 0;
    private double lastX = Double.NaN;
    private double lastZ = Double.NaN;

    public SettlerRoutineGoal(SettlerNpcEntity entity, double speedModifier) {
        this(SettlerActor.fromEntity(entity), speedModifier);
    }

    public SettlerRoutineGoal(SettlerActor actor, double speedModifier) {
        this.actor = Objects.requireNonNull(actor, "actor");
        this.speedModifier = speedModifier;
        setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (actor.hasActiveCombatTarget()) {
            return false;
        }
        return actor.getHomePos() != null
                || actor.getWorkstationPos() != null
                || actor.getBedPos() != null
                || !actor.getPatrolWaypoints().isEmpty();
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void start() {
        this.tickCounter = 0;
        this.patrolPauseTicks = 0;
        Vec3 pos = actor.getPosition();
        this.lastX = pos.x;
        this.lastZ = pos.z;
    }

    @Override
    public void stop() {
        actor.stopNavigation();
        actor.setStuckTicks(0);
    }

    @Override
    public void tick() {
        this.tickCounter++;

        if (actor.hasActiveCombatTarget()) {
            actor.setActivity(SettlerActivity.DEFENDING);
            return;
        }

        RoutineDirective directive = resolveRoutine(
                actor.getRole(),
                actor.getHomePos(),
                actor.getWorkstationPos(),
                actor.getLitGatherPos(),
                actor.getBedPos(),
                actor.getPatrolWaypoints(),
                actor.getPatrolIndex(),
                actor.getDayTime()
        );

        actor.setActivity(directive.activity());
        BlockPos target = directive.targetPos();
        if (target == null) {
            actor.setStuckTicks(0);
            return;
        }

        Vec3 currentPos = actor.getPosition();
        double dxTarget = (target.getX() + 0.5D) - currentPos.x;
        double dyTarget = target.getY() - currentPos.y;
        double dzTarget = (target.getZ() + 0.5D) - currentPos.z;
        double distSq = dxTarget * dxTarget + dyTarget * dyTarget + dzTarget * dzTarget;

        if (distSq > TARGET_REACH_DIST_SQ) {
            this.patrolPauseTicks = 0;
            if (this.tickCounter % PATH_RECALC_INTERVAL_TICKS == 1) {
                actor.moveTo(target, this.speedModifier);
            }

            if (!Double.isNaN(this.lastX) && !Double.isNaN(this.lastZ)) {
                double movedX = currentPos.x - this.lastX;
                double movedZ = currentPos.z - this.lastZ;
                if ((movedX * movedX + movedZ * movedZ) < MIN_HORIZONTAL_DISPLACEMENT_SQ) {
                    int stuck = actor.getStuckTicks() + 1;
                    actor.setStuckTicks(stuck);
                    if (stuck == STUCK_NUDGE_TICKS) {
                        actor.nudgeToward(target);
                        actor.moveTo(target, this.speedModifier);
                    } else if (stuck >= STUCK_SKIP_TICKS) {
                        actor.setStuckTicks(0);
                        actor.stopNavigation();
                        if (directive.activity() == SettlerActivity.PATROLLING && !actor.getPatrolWaypoints().isEmpty()) {
                            actor.setPatrolIndex((actor.getPatrolIndex() + 1) % actor.getPatrolWaypoints().size());
                        }
                    }
                } else {
                    actor.setStuckTicks(0);
                }
            }
            this.lastX = currentPos.x;
            this.lastZ = currentPos.z;
            return;
        }

        // Arrived at routine target
        actor.setStuckTicks(0);
        actor.stopNavigation();
        actor.lookAt(target);
        this.lastX = currentPos.x;
        this.lastZ = currentPos.z;

        if (directive.activity() == SettlerActivity.WORKING && this.tickCounter % WORK_SWING_INTERVAL_TICKS == 0) {
            actor.swingWorkHand();
        } else if (directive.activity() == SettlerActivity.PATROLLING && !actor.getPatrolWaypoints().isEmpty()) {
            this.patrolPauseTicks++;
            if (this.patrolPauseTicks >= PATROL_PAUSE_TICKS) {
                this.patrolPauseTicks = 0;
                actor.setPatrolIndex((actor.getPatrolIndex() + 1) % actor.getPatrolWaypoints().size());
            }
        }
    }

    /**
     * Pure deterministic routine resolver mapping role + Minecraft time-of-day to activity & destination.
     */
    public static RoutineDirective resolveRoutine(
            SettlerRole role,
            @Nullable BlockPos homePos,
            @Nullable BlockPos workstationPos,
            @Nullable BlockPos litGatherPos,
            @Nullable BlockPos bedPos,
            List<BlockPos> patrolWaypoints,
            int patrolIndex,
            long dayTime
    ) {
        if (role != null && role.isGuard()) {
            if (patrolWaypoints != null && !patrolWaypoints.isEmpty()) {
                int idx = Math.floorMod(patrolIndex, patrolWaypoints.size());
                return new RoutineDirective(SettlerActivity.PATROLLING, patrolWaypoints.get(idx));
            }
            return new RoutineDirective(SettlerActivity.PATROLLING, firstNonNull(litGatherPos, homePos));
        }

        long tod = Math.floorMod(dayTime, 24000L);
        if (tod < WORK_END_TIME || tod >= NIGHT_END_TIME) {
            BlockPos dest = firstNonNull(workstationPos, litGatherPos, homePos);
            return new RoutineDirective(dest != null ? SettlerActivity.WORKING : SettlerActivity.IDLE, dest);
        }
        if (tod < EVENING_END_TIME) {
            BlockPos dest = firstNonNull(litGatherPos, homePos, workstationPos);
            return new RoutineDirective(dest != null ? SettlerActivity.SOCIALIZING : SettlerActivity.IDLE, dest);
        }
        BlockPos dest = firstNonNull(bedPos, homePos, litGatherPos);
        return new RoutineDirective(dest != null ? SettlerActivity.RESTING : SettlerActivity.IDLE, dest);
    }

    @Nullable
    private static BlockPos firstNonNull(@Nullable BlockPos a, @Nullable BlockPos b) {
        return a != null ? a : b;
    }

    @Nullable
    private static BlockPos firstNonNull(@Nullable BlockPos a, @Nullable BlockPos b, @Nullable BlockPos c) {
        if (a != null) {
            return a;
        }
        return b != null ? b : c;
    }
}
