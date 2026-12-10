package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.entity.goal.SettlerRoutineGoal;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Role-appropriate themed resident and guard NPC spawned for completed Charterwright buildings.
 */
public class SettlerNpcEntity extends PathfinderMob {

    private static final EntityDataAccessor<String> DATA_ROLE =
            SynchedEntityData.defineId(SettlerNpcEntity.class, EntityDataSerializers.STRING);

    /**
     * Serializable settler state and home/routine coordinates shared between entity runtime and unit tests.
     */
    public static final class SettlerNpcData {
        private SettlerRole role = SettlerRole.VILLAGER;
        private SettlerActivity activity = SettlerActivity.IDLE;
        @Nullable
        private UUID settlementId;
        @Nullable
        private UUID sourceJobId;
        @Nullable
        private BlockPos homePos;
        @Nullable
        private BlockPos bedPos;
        @Nullable
        private BlockPos workstationPos;
        @Nullable
        private BlockPos litGatherPos;
        private List<BlockPos> patrolWaypoints = List.of();
        private int patrolIndex = 0;
        private int stuckTicks = 0;

        public void writeToNbt(CompoundTag tag) {
            Objects.requireNonNull(tag, "tag");
            tag.putString("SettlerRole", this.role.name());
            tag.putString("SettlerActivity", this.activity.name());
            if (this.settlementId != null) {
                tag.putUUID("SettlementId", this.settlementId);
            }
            if (this.sourceJobId != null) {
                tag.putUUID("SourceJobId", this.sourceJobId);
            }
            writeOptionalPos(tag, "Home", this.homePos);
            writeOptionalPos(tag, "Bed", this.bedPos);
            writeOptionalPos(tag, "Workstation", this.workstationPos);
            writeOptionalPos(tag, "LitGather", this.litGatherPos);

            ListTag waypointsTag = new ListTag();
            for (BlockPos wp : this.patrolWaypoints) {
                CompoundTag pTag = new CompoundTag();
                pTag.putInt("X", wp.getX());
                pTag.putInt("Y", wp.getY());
                pTag.putInt("Z", wp.getZ());
                waypointsTag.add(pTag);
            }
            tag.put("PatrolWaypoints", waypointsTag);
            tag.putInt("PatrolIndex", this.patrolIndex);
        }

        public void readFromNbt(CompoundTag tag) {
            Objects.requireNonNull(tag, "tag");
            this.role = SettlerRole.fromString(
                    tag.contains("SettlerRole", Tag.TAG_STRING) ? tag.getString("SettlerRole") : null);
            this.activity = SettlerActivity.fromString(
                    tag.contains("SettlerActivity", Tag.TAG_STRING) ? tag.getString("SettlerActivity") : null);
            this.settlementId = tag.hasUUID("SettlementId") ? tag.getUUID("SettlementId") : null;
            this.sourceJobId = tag.hasUUID("SourceJobId") ? tag.getUUID("SourceJobId") : null;
            this.homePos = readOptionalPos(tag, "Home");
            this.bedPos = readOptionalPos(tag, "Bed");
            this.workstationPos = readOptionalPos(tag, "Workstation");
            this.litGatherPos = readOptionalPos(tag, "LitGather");

            List<BlockPos> loadedWaypoints = new ArrayList<>();
            if (tag.contains("PatrolWaypoints", Tag.TAG_LIST)) {
                ListTag list = tag.getList("PatrolWaypoints", Tag.TAG_COMPOUND);
                for (int i = 0; i < list.size(); i++) {
                    CompoundTag pTag = list.getCompound(i);
                    loadedWaypoints.add(new BlockPos(pTag.getInt("X"), pTag.getInt("Y"), pTag.getInt("Z")));
                }
            }
            this.patrolWaypoints = List.copyOf(loadedWaypoints);
            this.patrolIndex = Math.max(0, tag.getInt("PatrolIndex"));
            if (!this.patrolWaypoints.isEmpty() && this.patrolIndex >= this.patrolWaypoints.size()) {
                this.patrolIndex = this.patrolIndex % this.patrolWaypoints.size();
            }
            this.stuckTicks = 0;
        }

        private static void writeOptionalPos(CompoundTag tag, String prefix, @Nullable BlockPos pos) {
            if (pos != null) {
                tag.putBoolean("Has" + prefix, true);
                tag.putInt(prefix + "X", pos.getX());
                tag.putInt(prefix + "Y", pos.getY());
                tag.putInt(prefix + "Z", pos.getZ());
            } else {
                tag.putBoolean("Has" + prefix, false);
            }
        }

        @Nullable
        private static BlockPos readOptionalPos(CompoundTag tag, String prefix) {
            if (!tag.getBoolean("Has" + prefix)) {
                return null;
            }
            return new BlockPos(tag.getInt(prefix + "X"), tag.getInt(prefix + "Y"), tag.getInt(prefix + "Z"));
        }

        public String formatStatusMessage() {
            String homeText = this.homePos != null ? "(" + this.homePos.toShortString() + ")" : "Unassigned";
            return "[Charterwright] Role: " + this.role.displayName()
                    + " | Activity: " + this.activity.displayName()
                    + " | Home: " + homeText;
        }

        public SettlerRole getRole() {
            return role;
        }

        public void setRole(SettlerRole role) {
            this.role = Objects.requireNonNull(role, "role");
        }

        public SettlerActivity getActivity() {
            return activity;
        }

        public void setActivity(SettlerActivity activity) {
            this.activity = Objects.requireNonNull(activity, "activity");
        }

        @Nullable
        public UUID getSettlementId() {
            return settlementId;
        }

        public void setSettlementId(@Nullable UUID settlementId) {
            this.settlementId = settlementId;
        }

        @Nullable
        public UUID getSourceJobId() {
            return sourceJobId;
        }

        public void setSourceJobId(@Nullable UUID sourceJobId) {
            this.sourceJobId = sourceJobId;
        }

        @Nullable
        public BlockPos getHomePos() {
            return homePos;
        }

        public void setHomePos(@Nullable BlockPos homePos) {
            this.homePos = homePos != null ? homePos.immutable() : null;
        }

        @Nullable
        public BlockPos getBedPos() {
            return bedPos;
        }

        public void setBedPos(@Nullable BlockPos bedPos) {
            this.bedPos = bedPos != null ? bedPos.immutable() : null;
        }

        @Nullable
        public BlockPos getWorkstationPos() {
            return workstationPos;
        }

        public void setWorkstationPos(@Nullable BlockPos workstationPos) {
            this.workstationPos = workstationPos != null ? workstationPos.immutable() : null;
        }

        @Nullable
        public BlockPos getLitGatherPos() {
            return litGatherPos;
        }

        public void setLitGatherPos(@Nullable BlockPos litGatherPos) {
            this.litGatherPos = litGatherPos != null ? litGatherPos.immutable() : null;
        }

        public List<BlockPos> getPatrolWaypoints() {
            return patrolWaypoints;
        }

        public void setPatrolWaypoints(@Nullable List<BlockPos> patrolWaypoints) {
            if (patrolWaypoints == null || patrolWaypoints.isEmpty()) {
                this.patrolWaypoints = List.of();
            } else {
                this.patrolWaypoints = Collections.unmodifiableList(
                        patrolWaypoints.stream().filter(Objects::nonNull).map(BlockPos::immutable).toList()
                );
            }
            this.patrolIndex = 0;
        }

        public int getPatrolIndex() {
            return patrolIndex;
        }

        public void setPatrolIndex(int patrolIndex) {
            this.patrolIndex = Math.max(0, patrolIndex);
        }

        public int getStuckTicks() {
            return stuckTicks;
        }

        public void setStuckTicks(int stuckTicks) {
            this.stuckTicks = Math.max(0, stuckTicks);
        }
    }

    private final SettlerNpcData settlerData = new SettlerNpcData();

    public SettlerNpcEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_ROLE, SettlerRole.VILLAGER.name());
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.15D, true) {
            @Override
            public boolean canUse() {
                return SettlerNpcEntity.this.isGuard() && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return SettlerNpcEntity.this.isGuard() && super.canContinueToUse();
            }
        });
        this.goalSelector.addGoal(2, new SettlerRoutineGoal(this, 0.85D));
        this.goalSelector.addGoal(3, new WaterAvoidingRandomStrollGoal(this, 0.65D));
        this.goalSelector.addGoal(4, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(5, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(
                this,
                Monster.class,
                10,
                true,
                false,
                target -> SettlerNpcEntity.this.isGuard()
        ));
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 24.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.28D)
                .add(Attributes.FOLLOW_RANGE, 28.0D)
                .add(Attributes.ATTACK_DAMAGE, 5.0D);
    }

    public static boolean shouldRemoveWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return shouldRemoveWhenFarAway(distanceToClosestPlayer);
    }

    public void configureRole(SettlerRole role) {
        Objects.requireNonNull(role, "role");
        this.settlerData.setRole(role);
        this.entityData.set(DATA_ROLE, role.name());
        if (!this.level().isClientSide()) {
            if (role.isGuard()) {
                if (this.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()) {
                    this.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                }
                this.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
                if (this.settlerData.getActivity() == SettlerActivity.IDLE) {
                    this.settlerData.setActivity(SettlerActivity.PATROLLING);
                }
            }
            refreshNametag();
        }
    }

    public void configureHomeAssignment(
            SettlerRole role,
            @Nullable UUID settlementId,
            @Nullable UUID sourceJobId,
            SettlementPopulationCoordinator.BuildingPoints points
    ) {
        Objects.requireNonNull(points, "points");
        this.settlerData.setSettlementId(settlementId);
        this.settlerData.setSourceJobId(sourceJobId);
        this.settlerData.setHomePos(points.homePos());
        this.settlerData.setBedPos(points.bedPos());
        this.settlerData.setWorkstationPos(points.workstationPos());
        this.settlerData.setLitGatherPos(points.litGatherPos());
        this.settlerData.setPatrolWaypoints(points.patrolWaypoints());
        configureRole(role);
    }

    public void swingWorkHand() {
        this.swing(InteractionHand.MAIN_HAND, true);
    }

    public void nudgeToward(@Nullable BlockPos target) {
        if (target == null) {
            return;
        }
        double dx = (target.getX() + 0.5D) - this.getX();
        double dz = (target.getZ() + 0.5D) - this.getZ();
        double horiz = Math.hypot(dx, dz);
        double vx = horiz > 0.05D ? (dx / horiz) * 0.25D : 0.18D;
        double vz = horiz > 0.05D ? (dz / horiz) * 0.25D : 0.0D;
        this.setDeltaMovement(vx, Math.max(0.30D, this.getDeltaMovement().y), vz);
        this.hasImpulse = true;
    }

    private void refreshNametag() {
        if (this.level().isClientSide()) {
            return;
        }
        SettlerRole currentRole = getRole();
        SettlerActivity currentActivity = getActivity();
        this.setCustomName(Component.literal(currentRole.displayName() + " [" + currentActivity.displayName() + "]"));
        this.setCustomNameVisible(true);
    }

    public SettlerRole getRole() {
        if (this.level() != null && this.level().isClientSide()) {
            return SettlerRole.fromString(this.entityData.get(DATA_ROLE));
        }
        return this.settlerData.getRole();
    }

    public boolean isGuard() {
        return getRole().isGuard();
    }

    public SettlerActivity getActivity() {
        return this.settlerData.getActivity();
    }

    public void setActivity(SettlerActivity activity) {
        SettlerActivity previous = this.settlerData.getActivity();
        this.settlerData.setActivity(activity);
        if (previous != activity && !this.level().isClientSide()) {
            refreshNametag();
        }
    }

    @Nullable
    public UUID getSettlementId() {
        return this.settlerData.getSettlementId();
    }

    @Nullable
    public UUID getSourceJobId() {
        return this.settlerData.getSourceJobId();
    }

    @Nullable
    public BlockPos getHomePos() {
        return this.settlerData.getHomePos();
    }

    @Nullable
    public BlockPos getBedPos() {
        return this.settlerData.getBedPos();
    }

    @Nullable
    public BlockPos getWorkstationPos() {
        return this.settlerData.getWorkstationPos();
    }

    @Nullable
    public BlockPos getLitGatherPos() {
        return this.settlerData.getLitGatherPos();
    }

    public List<BlockPos> getPatrolWaypoints() {
        return this.settlerData.getPatrolWaypoints();
    }

    public int getPatrolIndex() {
        return this.settlerData.getPatrolIndex();
    }

    public void setPatrolIndex(int patrolIndex) {
        this.settlerData.setPatrolIndex(patrolIndex);
    }

    public int getStuckTicks() {
        return this.settlerData.getStuckTicks();
    }

    public void setStuckTicks(int stuckTicks) {
        this.settlerData.setStuckTicks(stuckTicks);
    }

    public String formatStatusMessage() {
        return this.settlerData.formatStatusMessage();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        this.settlerData.writeToNbt(tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.settlerData.readFromNbt(tag);
        this.entityData.set(DATA_ROLE, this.settlerData.getRole().name());
        if (!this.level().isClientSide()) {
            refreshNametag();
        }
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (this.level().isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        player.sendSystemMessage(Component.literal(this.settlerData.formatStatusMessage()));
        return InteractionResult.CONSUME;
    }
}
