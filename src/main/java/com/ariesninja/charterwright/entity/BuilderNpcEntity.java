package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.entity.goal.BuilderWorksiteGoal;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Physical Charterwright Builder NPC entity assigned to Construction Controller worksites.
 */
public class BuilderNpcEntity extends PathfinderMob {

    /**
     * Serializable builder state & worksite assignment container shared by entity runtime and offline unit tests.
     */
    public static final class BuilderNpcData {
        @Nullable
        private UUID assignedJobId;
        @Nullable
        private BlockPos assignedControllerPos;
        @Nullable
        private UUID ownerUuid;
        @Nullable
        private UUID settlementId;
        private BuilderState builderState = BuilderState.IDLE;
        private BuilderWorkStage workStage = BuilderWorkStage.IDLE;
        private boolean virtualManaged = false;
        private int stuckTicks = 0;

        public void assignToWorksite(
                UUID jobId,
                BlockPos controllerPos,
                @Nullable UUID ownerUuid,
                @Nullable UUID settlementId
        ) {
            this.assignedJobId = Objects.requireNonNull(jobId, "jobId");
            this.assignedControllerPos = Objects.requireNonNull(controllerPos, "controllerPos").immutable();
            this.ownerUuid = ownerUuid;
            this.settlementId = settlementId;
            this.builderState = BuilderState.MOVING_TO_SITE;
            this.stuckTicks = 0;
        }

        public void clearWorksiteAssignment() {
            this.assignedJobId = null;
            this.assignedControllerPos = null;
            this.ownerUuid = null;
            this.settlementId = null;
            this.builderState = BuilderState.IDLE;
            this.workStage = BuilderWorkStage.IDLE;
            this.virtualManaged = false;
            this.stuckTicks = 0;
        }

        public boolean isAssignedTo(@Nullable UUID jobId) {
            return jobId != null && jobId.equals(this.assignedJobId);
        }

        public void writeToNbt(CompoundTag tag) {
            Objects.requireNonNull(tag, "tag");
            if (this.assignedJobId != null) {
                tag.putUUID("AssignedJobId", this.assignedJobId);
            }
            if (this.assignedControllerPos != null) {
                tag.putBoolean("HasAssignedController", true);
                tag.putInt("AssignedControllerX", this.assignedControllerPos.getX());
                tag.putInt("AssignedControllerY", this.assignedControllerPos.getY());
                tag.putInt("AssignedControllerZ", this.assignedControllerPos.getZ());
            } else {
                tag.putBoolean("HasAssignedController", false);
            }
            if (this.ownerUuid != null) {
                tag.putUUID("OwnerUuid", this.ownerUuid);
            }
            if (this.settlementId != null) {
                tag.putUUID("SettlementId", this.settlementId);
            }
            tag.putString("BuilderState", this.builderState.name());
            tag.putString("BuilderWorkStage", this.workStage.name());
            tag.putBoolean("VirtualManaged", this.virtualManaged);
        }

        public void readFromNbt(CompoundTag tag) {
            Objects.requireNonNull(tag, "tag");
            this.assignedJobId = tag.hasUUID("AssignedJobId") ? tag.getUUID("AssignedJobId") : null;
            boolean hasController = tag.getBoolean("HasAssignedController")
                    || (tag.contains("AssignedControllerX", Tag.TAG_ANY_NUMERIC)
                    && tag.contains("AssignedControllerY", Tag.TAG_ANY_NUMERIC)
                    && tag.contains("AssignedControllerZ", Tag.TAG_ANY_NUMERIC));
            if (hasController) {
                this.assignedControllerPos = new BlockPos(
                        tag.getInt("AssignedControllerX"),
                        tag.getInt("AssignedControllerY"),
                        tag.getInt("AssignedControllerZ")
                );
            } else {
                this.assignedControllerPos = null;
            }
            this.ownerUuid = tag.hasUUID("OwnerUuid") ? tag.getUUID("OwnerUuid") : null;
            this.settlementId = tag.hasUUID("SettlementId") ? tag.getUUID("SettlementId") : null;
            this.builderState = BuilderState.fromString(
                    tag.contains("BuilderState", Tag.TAG_STRING) ? tag.getString("BuilderState") : null);
            this.workStage = BuilderWorkStage.fromString(
                    tag.contains("BuilderWorkStage", Tag.TAG_STRING) ? tag.getString("BuilderWorkStage") : null);
            this.virtualManaged = tag.getBoolean("VirtualManaged");
            this.stuckTicks = 0;
        }

        public String formatStatusMessage() {
            String siteText = this.assignedControllerPos != null
                    ? "(" + this.assignedControllerPos.toShortString() + ")"
                    : "Unassigned";
            return "[Charterwright] Builder State: " + this.builderState.name()
                    + " | Stage: " + this.workStage.displayName()
                    + " | Controller: " + siteText;
        }

        @Nullable
        public UUID getAssignedJobId() {
            return assignedJobId;
        }

        @Nullable
        public BlockPos getAssignedControllerPos() {
            return assignedControllerPos;
        }

        @Nullable
        public UUID getOwnerUuid() {
            return ownerUuid;
        }

        @Nullable
        public UUID getSettlementId() {
            return settlementId;
        }

        public BuilderState getBuilderState() {
            return builderState;
        }

        public void setBuilderState(BuilderState builderState) {
            this.builderState = Objects.requireNonNull(builderState, "builderState");
        }

        public BuilderWorkStage getWorkStage() {
            return workStage;
        }

        public void setWorkStage(BuilderWorkStage workStage) {
            this.workStage = Objects.requireNonNull(workStage, "workStage");
        }

        public boolean isVirtualManaged() {
            return virtualManaged;
        }

        public void setVirtualManaged(boolean virtualManaged) {
            this.virtualManaged = virtualManaged;
        }

        public int getStuckTicks() {
            return stuckTicks;
        }

        public void setStuckTicks(int stuckTicks) {
            this.stuckTicks = Math.max(0, stuckTicks);
        }
    }

    /**
     * Read-only block grid view used to locate safe perimeter stand positions with 2-block headroom.
     */
    public interface BlockGridView {
        boolean isLoaded(BlockPos pos);

        BlockState getBlockState(BlockPos pos);

        static BlockGridView fromLevel(Level level) {
            return new BlockGridView() {
                @Override
                public boolean isLoaded(BlockPos pos) {
                    return level.isLoaded(pos);
                }

                @Override
                public BlockState getBlockState(BlockPos pos) {
                    return level.getBlockState(pos);
                }
            };
        }
    }

    public static final int WATCHDOG_INTERVAL_TICKS = 20;

    private static final int[] SAFE_STAND_DY_OFFSETS = {0, 1, -1, 2, -2};

    private final BuilderNpcData builderData = new BuilderNpcData();
    private int watchdogTickCounter = 0;
    private boolean validateOnNextTick = false;

    public BuilderNpcEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level() instanceof ServerLevel serverLevel && this.isAlive()) {
            if (this.validateOnNextTick || (++this.watchdogTickCounter >= WATCHDOG_INTERVAL_TICKS)) {
                this.validateOnNextTick = false;
                this.watchdogTickCounter = 0;
                if (!BuilderNpcManager.isBuilderJobActive(serverLevel, this)) {
                    BuilderNpcManager.untrackBuilder(this.getSettlementId(), this.getUUID());
                    this.clearWorksiteAssignment();
                    this.discard();
                }
            }
        }
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new BuilderWorksiteGoal(this, 1.0D));
        this.goalSelector.addGoal(2, new WaterAvoidingRandomStrollGoal(this, 0.7D) {
            @Override
            public boolean canUse() {
                return BuilderNpcEntity.this.getBuilderState() == BuilderState.IDLE && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return BuilderNpcEntity.this.getBuilderState() == BuilderState.IDLE && super.canContinueToUse();
            }
        });
        this.goalSelector.addGoal(3, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(4, new RandomLookAroundGoal(this));
    }

    public Optional<BlockPos> findSafePerimeterStandPos(Level level, BlockPos center) {
        if (level == null || center == null) {
            return Optional.empty();
        }
        return findSafePerimeterStandPos(BlockGridView.fromLevel(level), center);
    }

    public static Optional<BlockPos> findSafePerimeterStandPos(BlockGridView grid, BlockPos center) {
        if (grid == null || center == null) {
            return Optional.empty();
        }
        for (int radius = 1; radius <= 3; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    for (int dy : SAFE_STAND_DY_OFFSETS) {
                        BlockPos candidate = center.offset(dx, dy, dz);
                        if (isSafeStandPosition(grid, candidate)) {
                            return Optional.of(candidate.immutable());
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    public static boolean isSafeStandPosition(BlockGridView grid, BlockPos standPos) {
        BlockPos below = standPos.below();
        BlockPos head = standPos.above();
        if (!grid.isLoaded(below) || !grid.isLoaded(standPos) || !grid.isLoaded(head)) {
            return false;
        }
        BlockState floor = grid.getBlockState(below);
        BlockState feet = grid.getBlockState(standPos);
        BlockState headroom = grid.getBlockState(head);
        return floor.blocksMotion()
                && floor.getFluidState().isEmpty()
                && !feet.blocksMotion()
                && feet.getFluidState().isEmpty()
                && !headroom.blocksMotion()
                && headroom.getFluidState().isEmpty();
    }

    public void performWorkAnimation(@Nullable BlockPos lookTarget) {
        if (lookTarget != null) {
            this.getLookControl().setLookAt(
                    lookTarget.getX() + 0.5D,
                    lookTarget.getY() + 0.5D,
                    lookTarget.getZ() + 0.5D
            );
        }
        this.swing(InteractionHand.MAIN_HAND, true);
    }

    /**
     * Nudges the builder out of temporary obstructions with a directional hop impulse.
     */
    public void nudgeToward(@Nullable BlockPos target) {
        if (target == null) {
            return;
        }
        double dx = (target.getX() + 0.5D) - this.getX();
        double dz = (target.getZ() + 0.5D) - this.getZ();
        double horiz = Math.hypot(dx, dz);
        double vx = horiz > 0.05D ? (dx / horiz) * 0.28D : 0.20D;
        double vz = horiz > 0.05D ? (dz / horiz) * 0.28D : 0.0D;
        this.setDeltaMovement(vx, Math.max(0.32D, this.getDeltaMovement().y), vz);
        this.hasImpulse = true;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.30D)
                .add(Attributes.FOLLOW_RANGE, 32.0D);
    }

    public static boolean shouldRemoveWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return shouldRemoveWhenFarAway(distanceToClosestPlayer);
    }

    public void assignToWorksite(
            UUID jobId,
            BlockPos controllerPos,
            @Nullable UUID ownerUuid,
            @Nullable UUID settlementId
    ) {
        this.builderData.assignToWorksite(jobId, controllerPos, ownerUuid, settlementId);
    }

    public void clearWorksiteAssignment() {
        this.builderData.clearWorksiteAssignment();
        if (!this.level().isClientSide()) {
            this.setCustomName(null);
            this.setCustomNameVisible(false);
        }
    }

    public boolean isAssignedTo(@Nullable UUID jobId) {
        return this.builderData.isAssignedTo(jobId);
    }

    @Nullable
    public UUID getAssignedJobId() {
        return this.builderData.getAssignedJobId();
    }

    @Nullable
    public BlockPos getAssignedControllerPos() {
        return this.builderData.getAssignedControllerPos();
    }

    @Nullable
    public UUID getOwnerUuid() {
        return this.builderData.getOwnerUuid();
    }

    @Nullable
    public UUID getSettlementId() {
        return this.builderData.getSettlementId();
    }

    public BuilderState getBuilderState() {
        return this.builderData.getBuilderState();
    }

    public void setBuilderState(BuilderState builderState) {
        this.builderData.setBuilderState(builderState);
    }

    public BuilderWorkStage getWorkStage() {
        return this.builderData.getWorkStage();
    }

    public void setWorkStage(BuilderWorkStage stage) {
        this.builderData.setWorkStage(stage);
        if (!this.level().isClientSide()) {
            if (stage == BuilderWorkStage.IDLE) {
                this.setCustomName(null);
                this.setCustomNameVisible(false);
            } else {
                this.setCustomName(Component.literal("Builder [" + stage.displayName() + "]"));
                this.setCustomNameVisible(true);
            }
        }
    }

    public boolean isVirtualManaged() {
        return this.builderData.isVirtualManaged();
    }

    public void setVirtualManaged(boolean virtualManaged) {
        this.builderData.setVirtualManaged(virtualManaged);
    }

    public void markNeedsImmediateValidation() {
        this.validateOnNextTick = true;
    }

    public boolean isPendingImmediateValidation() {
        return validateOnNextTick;
    }

    public int getStuckTicks() {
        return this.builderData.getStuckTicks();
    }

    public void setStuckTicks(int stuckTicks) {
        this.builderData.setStuckTicks(stuckTicks);
    }

    public String formatStatusMessage() {
        return this.builderData.formatStatusMessage();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        this.builderData.writeToNbt(tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.builderData.readFromNbt(tag);
        this.validateOnNextTick = true;
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (this.level().isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        player.sendSystemMessage(Component.literal(this.builderData.formatStatusMessage()));
        return InteractionResult.CONSUME;
    }
}
