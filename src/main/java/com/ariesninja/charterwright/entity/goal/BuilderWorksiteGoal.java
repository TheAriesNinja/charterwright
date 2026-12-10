package com.ariesninja.charterwright.entity.goal;

import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.ControllerState;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.BuilderState;
import com.ariesninja.charterwright.entity.BuilderWorkStage;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * AI goal driving assigned {@link BuilderNpcEntity} pathfinding to worksites, resource waiting,
 * swing animations, and stuck-recovery relocation.
 */
public class BuilderWorksiteGoal extends Goal {

    public static final double WORK_REACH_DIST_SQ = 16.0D;
    public static final double WAIT_REACH_DIST_SQ = 9.0D;
    public static final double MIN_HORIZONTAL_DISPLACEMENT_SQ = 0.05D * 0.05D;
    public static final int STUCK_NUDGE_THRESHOLD_TICKS = 40;
    public static final int STUCK_TELEPORT_THRESHOLD_TICKS = 100;
    public static final int PATH_RECALC_INTERVAL_TICKS = 15;
    public static final int SWING_INTERVAL_TICKS = 10;

    public record ControllerSnapshot(
            ControllerState state,
            @Nullable BlockPos currentTargetPos,
            BuilderWorkStage stage
    ) {
        public ControllerSnapshot(ControllerState state, @Nullable BlockPos currentTargetPos) {
            this(state, currentTargetPos, defaultStageForState(state));
        }

        private static BuilderWorkStage defaultStageForState(@Nullable ControllerState state) {
            if (state == null) {
                return BuilderWorkStage.IDLE;
            }
            return switch (state) {
                case SITE_PREP -> BuilderWorkStage.CLEARING;
                case BUILDING, WAITING_FOR_RESOURCES -> BuilderWorkStage.BUILDING;
                case DECONSTRUCTING -> BuilderWorkStage.DECONSTRUCTING;
                default -> BuilderWorkStage.IDLE;
            };
        }
    }

    /**
     * Abstraction isolating Goal decision logic from live Minecraft navigation/Level for deterministic unit testing.
     */
    public interface WorksiteActor {
        @Nullable
        UUID getAssignedJobId();

        @Nullable
        BlockPos getAssignedControllerPos();

        BuilderState getBuilderState();

        void setBuilderState(BuilderState state);

        int getStuckTicks();

        void setStuckTicks(int ticks);

        void clearWorksiteAssignment();

        Vec3 position();

        boolean isPositionLoaded(BlockPos pos);

        @Nullable
        ControllerSnapshot inspectController(BlockPos controllerPos);

        void moveTo(double x, double y, double z, double speed);

        void stopNavigation();

        void lookAt(BlockPos target);

        void performWorkAnimation(@Nullable BlockPos target);

        Optional<BlockPos> findSafePerimeterStandPos(BlockPos center);

        default void setWorkStage(BuilderWorkStage stage) {}

        default boolean isVirtualManaged() { return false; }

        default void nudgeToward(BlockPos target) {}

        void teleportToSafe(BlockPos standPos);

        static WorksiteActor fromEntity(BuilderNpcEntity builder) {
            return new WorksiteActor() {
                @Override
                @Nullable
                public UUID getAssignedJobId() {
                    return builder.getAssignedJobId();
                }

                @Override
                @Nullable
                public BlockPos getAssignedControllerPos() {
                    return builder.getAssignedControllerPos();
                }

                @Override
                public BuilderState getBuilderState() {
                    return builder.getBuilderState();
                }

                @Override
                public void setBuilderState(BuilderState state) {
                    builder.setBuilderState(state);
                }

                @Override
                public int getStuckTicks() {
                    return builder.getStuckTicks();
                }

                @Override
                public void setStuckTicks(int ticks) {
                    builder.setStuckTicks(ticks);
                }

                @Override
                public void clearWorksiteAssignment() {
                    builder.clearWorksiteAssignment();
                }

                @Override
                public Vec3 position() {
                    return builder.position();
                }

                @Override
                public boolean isPositionLoaded(BlockPos pos) {
                    return builder.level().isLoaded(pos);
                }

                @Override
                @Nullable
                public ControllerSnapshot inspectController(BlockPos controllerPos) {
                    Level level = builder.level();
                    if (!(level.getBlockEntity(controllerPos) instanceof ConstructionControllerBlockEntity controller)) {
                        return null;
                    }
                    return new ControllerSnapshot(
                            controller.getState(),
                            controller.getCurrentTargetPos(),
                            controller.getCurrentWorkStage()
                    );
                }

                @Override
                public void moveTo(double x, double y, double z, double speed) {
                    builder.getNavigation().moveTo(x, y, z, speed);
                }

                @Override
                public void stopNavigation() {
                    builder.getNavigation().stop();
                }

                @Override
                public void lookAt(BlockPos target) {
                    builder.getLookControl().setLookAt(
                            target.getX() + 0.5D,
                            target.getY() + 0.5D,
                            target.getZ() + 0.5D
                    );
                }

                @Override
                public void performWorkAnimation(@Nullable BlockPos target) {
                    builder.performWorkAnimation(target);
                }

                @Override
                public Optional<BlockPos> findSafePerimeterStandPos(BlockPos center) {
                    return builder.findSafePerimeterStandPos(builder.level(), center);
                }

                @Override
                public void setWorkStage(BuilderWorkStage stage) {
                    builder.setWorkStage(stage);
                }

                @Override
                public boolean isVirtualManaged() {
                    return builder.isVirtualManaged();
                }

                @Override
                public void nudgeToward(BlockPos target) {
                    builder.nudgeToward(target);
                }

                @Override
                public void teleportToSafe(BlockPos standPos) {
                    builder.teleportTo(standPos.getX() + 0.5D, standPos.getY(), standPos.getZ() + 0.5D);
                }
            };
        }
    }

    private final WorksiteActor actor;
    private final double moveSpeed;

    private int pathRecalcCooldown = 0;
    private int swingCooldown = 0;
    @Nullable
    private Vec3 lastPos;

    public BuilderWorksiteGoal(BuilderNpcEntity builder, double moveSpeed) {
        this(WorksiteActor.fromEntity(Objects.requireNonNull(builder, "builder")), moveSpeed);
    }

    public BuilderWorksiteGoal(WorksiteActor actor, double moveSpeed) {
        this.actor = Objects.requireNonNull(actor, "actor");
        this.moveSpeed = moveSpeed;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canUse() {
        if (actor.isVirtualManaged()) {
            return false;
        }
        return actor.getAssignedControllerPos() != null
                && actor.getAssignedJobId() != null
                && actor.getBuilderState() != BuilderState.IDLE;
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public void start() {
        this.pathRecalcCooldown = 0;
        this.swingCooldown = 0;
        this.lastPos = actor.position();
    }

    @Override
    public void stop() {
        actor.stopNavigation();
        this.pathRecalcCooldown = 0;
        this.swingCooldown = 0;
        this.lastPos = null;
    }

    @Override
    public void tick() {
        BlockPos controllerPos = actor.getAssignedControllerPos();
        UUID jobId = actor.getAssignedJobId();
        if (controllerPos == null || jobId == null) {
            actor.clearWorksiteAssignment();
            actor.stopNavigation();
            return;
        }

        if (!actor.isPositionLoaded(controllerPos)) {
            actor.stopNavigation();
            return;
        }

        ControllerSnapshot snapshot = actor.inspectController(controllerPos);
        if (snapshot == null
                || snapshot.state() == ControllerState.COMPLETED
                || snapshot.state() == ControllerState.CANCELLED) {
            actor.clearWorksiteAssignment();
            actor.stopNavigation();
            return;
        }

        Vec3 currentPos = actor.position();
        if (this.lastPos == null) {
            this.lastPos = currentPos;
        }

        if (snapshot.state() == ControllerState.WAITING_FOR_RESOURCES) {
            actor.setBuilderState(BuilderState.WAITING_FOR_RESOURCES);
            actor.setWorkStage(snapshot.stage());
            actor.setStuckTicks(0);

            if (distSqToBlockCenter(currentPos, controllerPos) > WAIT_REACH_DIST_SQ) {
                issueThrottledMoveTo(controllerPos);
            } else {
                actor.stopNavigation();
                actor.lookAt(controllerPos);
                this.pathRecalcCooldown = 0;
            }
            this.lastPos = currentPos;
            return;
        }

        if (snapshot.state() == ControllerState.BUILDING
                || snapshot.state() == ControllerState.SITE_PREP
                || snapshot.state() == ControllerState.DECONSTRUCTING) {
            actor.setWorkStage(snapshot.stage());
            BlockPos target = snapshot.currentTargetPos() != null ? snapshot.currentTargetPos() : controllerPos;
            if (distSqToBlockCenter(currentPos, target) > WORK_REACH_DIST_SQ) {
                actor.setBuilderState(BuilderState.MOVING_TO_SITE);
                issueThrottledMoveTo(target);

                double dx = currentPos.x - this.lastPos.x;
                double dz = currentPos.z - this.lastPos.z;
                if ((dx * dx + dz * dz) < MIN_HORIZONTAL_DISPLACEMENT_SQ) {
                    int nextStuck = actor.getStuckTicks() + 1;
                    actor.setStuckTicks(nextStuck);
                    if (nextStuck == STUCK_NUDGE_THRESHOLD_TICKS) {
                        actor.nudgeToward(target);
                        this.pathRecalcCooldown = 0;
                    } else if (nextStuck >= STUCK_TELEPORT_THRESHOLD_TICKS) {
                        actor.setStuckTicks(0);
                        Optional<BlockPos> safePos = actor.findSafePerimeterStandPos(target)
                                .or(() -> actor.findSafePerimeterStandPos(controllerPos));
                        if (safePos.isPresent()) {
                            actor.teleportToSafe(safePos.get());
                            this.pathRecalcCooldown = 0;
                        }
                    }
                } else {
                    actor.setStuckTicks(0);
                }
            } else {
                actor.setStuckTicks(0);
                actor.setBuilderState(BuilderState.WORKING);
                actor.stopNavigation();
                actor.lookAt(target);
                this.pathRecalcCooldown = 0;

                if (this.swingCooldown <= 0) {
                    actor.performWorkAnimation(target);
                    this.swingCooldown = SWING_INTERVAL_TICKS;
                } else {
                    this.swingCooldown--;
                }
            }
        }

        this.lastPos = actor.position();
    }

    private void issueThrottledMoveTo(BlockPos target) {
        if (this.pathRecalcCooldown <= 0) {
            actor.moveTo(target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D, this.moveSpeed);
            this.pathRecalcCooldown = PATH_RECALC_INTERVAL_TICKS;
        } else {
            this.pathRecalcCooldown--;
        }
    }

    private static double distSqToBlockCenter(Vec3 pos, BlockPos target) {
        double dx = pos.x - (target.getX() + 0.5D);
        double dy = pos.y - (target.getY() + 0.5D);
        double dz = pos.z - (target.getZ() + 0.5D);
        return dx * dx + dy * dy + dz * dz;
    }
}
