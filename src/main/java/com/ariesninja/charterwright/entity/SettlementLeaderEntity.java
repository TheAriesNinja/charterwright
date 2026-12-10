package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.entity.goal.CitizenWorkGoal;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.Objects;
import java.util.UUID;

/**
 * Sovereign / noble settlement leader entity whose {@link LeaderRank} and {@link LeaderGender}
 * synchronize via {@link SynchedEntityData} to render 10 rank-specific outfits and 3D regalia.
 */
public class SettlementLeaderEntity extends PathfinderMob {

    public static final int ORPHAN_WATCHDOG_INTERVAL_TICKS = 40;

    private static final EntityDataAccessor<String> DATA_LEADER_RANK =
            SynchedEntityData.defineId(SettlementLeaderEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_LEADER_GENDER =
            SynchedEntityData.defineId(SettlementLeaderEntity.class, EntityDataSerializers.STRING);

    /**
     * Serializable state holder shared between live entities and headless tests.
     */
    public static final class LeaderNpcData {
        private LeaderRank rank = LeaderRank.LORD;
        private LeaderGender gender = LeaderGender.MALE;
        private String baseName = "Regent";
        @Nullable
        private UUID settlementId;
        @Nullable
        private BlockPos homePost;
        @Nullable
        private BlockPos charterStonePos;
        private boolean customRankLocked = false;

        public void writeToNbt(CompoundTag tag) {
            Objects.requireNonNull(tag, "tag");
            tag.putString("LeaderRank", this.rank.name());
            tag.putString("LeaderGender", this.gender.name());
            tag.putString("LeaderBaseName", this.baseName);
            tag.putBoolean("CustomRankLocked", this.customRankLocked);
            if (this.settlementId != null) {
                tag.putUUID("SettlementId", this.settlementId);
            }
            if (this.homePost != null) {
                tag.putBoolean("HasHomePost", true);
                tag.putInt("HomeX", this.homePost.getX());
                tag.putInt("HomeY", this.homePost.getY());
                tag.putInt("HomeZ", this.homePost.getZ());
            } else {
                tag.putBoolean("HasHomePost", false);
            }
            if (this.charterStonePos != null) {
                tag.putBoolean("HasCharterStone", true);
                tag.putInt("CharterStoneX", this.charterStonePos.getX());
                tag.putInt("CharterStoneY", this.charterStonePos.getY());
                tag.putInt("CharterStoneZ", this.charterStonePos.getZ());
            } else {
                tag.putBoolean("HasCharterStone", false);
            }
        }

        public void readFromNbt(CompoundTag tag) {
            Objects.requireNonNull(tag, "tag");
            this.rank = LeaderRank.fromString(
                    tag.contains("LeaderRank", Tag.TAG_STRING) ? tag.getString("LeaderRank") : null);
            this.gender = LeaderGender.fromString(
                    tag.contains("LeaderGender", Tag.TAG_STRING) ? tag.getString("LeaderGender") : null);
            this.baseName = tag.contains("LeaderBaseName", Tag.TAG_STRING) && !tag.getString("LeaderBaseName").isBlank()
                    ? tag.getString("LeaderBaseName")
                    : "Regent";
            this.customRankLocked = tag.getBoolean("CustomRankLocked");
            this.settlementId = tag.hasUUID("SettlementId") ? tag.getUUID("SettlementId") : null;
            if (tag.getBoolean("HasHomePost")) {
                this.homePost = new BlockPos(tag.getInt("HomeX"), tag.getInt("HomeY"), tag.getInt("HomeZ"));
            } else {
                this.homePost = null;
            }
            if (tag.getBoolean("HasCharterStone")) {
                this.charterStonePos = new BlockPos(
                        tag.getInt("CharterStoneX"), tag.getInt("CharterStoneY"), tag.getInt("CharterStoneZ"));
            } else {
                this.charterStonePos = null;
            }
        }

        public LeaderRank getRank() {
            return rank;
        }

        public void setRank(LeaderRank rank) {
            this.rank = rank == null ? LeaderRank.LORD : rank;
        }

        public LeaderGender getGender() {
            return gender;
        }

        public void setGender(LeaderGender gender) {
            this.gender = gender == null ? LeaderGender.MALE : gender;
        }

        public String getBaseName() {
            return baseName;
        }

        public void setBaseName(@Nullable String baseName) {
            this.baseName = (baseName == null || baseName.isBlank()) ? "Regent" : baseName.trim();
        }

        @Nullable
        public UUID getSettlementId() {
            return settlementId;
        }

        public void setSettlementId(@Nullable UUID settlementId) {
            this.settlementId = settlementId;
        }

        @Nullable
        public BlockPos getHomePost() {
            return homePost;
        }

        public void setHomePost(@Nullable BlockPos homePost) {
            this.homePost = homePost != null ? homePost.immutable() : null;
        }

        @Nullable
        public BlockPos getCharterStonePos() {
            return charterStonePos;
        }

        public void setCharterStonePos(@Nullable BlockPos charterStonePos) {
            this.charterStonePos = charterStonePos != null ? charterStonePos.immutable() : null;
        }

        public boolean isCustomRankLocked() {
            return customRankLocked;
        }

        public void setCustomRankLocked(boolean customRankLocked) {
            this.customRankLocked = customRankLocked;
        }

        public String formattedDisplayName() {
            return rank.titleFor(gender) + " " + baseName;
        }

        public boolean applyTierPromotion(SettlementTier tier) {
            LeaderRank tierDefault = LeaderRank.defaultForTier(tier);
            if (customRankLocked && this.rank.ordinal() >= tierDefault.ordinal()) {
                return false;
            }
            if (this.rank != tierDefault) {
                this.rank = tierDefault;
                return true;
            }
            return false;
        }
    }

    private final LeaderNpcData leaderData = new LeaderNpcData();
    private int orphanWatchdogTicks = 0;

    public SettlementLeaderEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        zeroEquipmentDropChances();
        this.setPersistenceRequired();
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level() instanceof ServerLevel serverLevel && this.isAlive()) {
            if (++this.orphanWatchdogTicks >= ORPHAN_WATCHDOG_INTERVAL_TICKS) {
                this.orphanWatchdogTicks = 0;
                if (!CharterZoneSavedData.isSettlementStillValid(
                        serverLevel, this.leaderData.getSettlementId(), this.leaderData.getHomePost())) {
                    this.discard();
                }
            }
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_LEADER_RANK, LeaderRank.LORD.name());
        builder.define(DATA_LEADER_GENDER, LeaderGender.MALE.name());
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new LeaderCourtRoamGoal(this, 0.75D));
        this.goalSelector.addGoal(2, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(3, new RandomLookAroundGoal(this));
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 30.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.26D)
                .add(Attributes.FOLLOW_RANGE, 16.0D);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    protected boolean shouldDropLoot() {
        return false;
    }

    @Override
    public boolean shouldDropExperience() {
        return false;
    }

    public void zeroEquipmentDropChances() {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            this.setDropChance(slot, 0.0F);
        }
    }

    public void initializeLeader(
            UUID settlementId,
            BlockPos charterStonePos,
            LeaderRank rank,
            LeaderGender gender,
            String baseName,
            boolean customRankLocked
    ) {
        initializeLeader(settlementId, charterStonePos, charterStonePos, rank, gender, baseName, customRankLocked);
    }

    public void initializeLeader(
            UUID settlementId,
            BlockPos homePost,
            @Nullable BlockPos charterStonePos,
            LeaderRank rank,
            LeaderGender gender,
            String baseName,
            boolean customRankLocked
    ) {
        this.leaderData.setSettlementId(settlementId);
        this.leaderData.setHomePost(homePost);
        this.leaderData.setCharterStonePos(charterStonePos != null ? charterStonePos : homePost);
        this.leaderData.setCustomRankLocked(customRankLocked);
        applyRankAppearance(rank, gender, baseName, false);
        this.setPersistenceRequired();
    }

    public void updateHomeAnchor(BlockPos homePost, @Nullable BlockPos charterStonePos) {
        this.leaderData.setHomePost(homePost);
        if (charterStonePos != null) {
            this.leaderData.setCharterStonePos(charterStonePos);
        }
    }

    public void applyRankAppearance(
            LeaderRank rank,
            LeaderGender gender,
            @Nullable String baseName,
            boolean emitGoldPulse
    ) {
        LeaderRank safeRank = rank == null ? LeaderRank.LORD : rank;
        LeaderGender safeGender = gender == null ? LeaderGender.MALE : gender;
        this.leaderData.setRank(safeRank);
        this.leaderData.setGender(safeGender);
        if (baseName != null && !baseName.isBlank()) {
            this.leaderData.setBaseName(baseName);
        }

        this.entityData.set(DATA_LEADER_RANK, safeRank.name());
        this.entityData.set(DATA_LEADER_GENDER, safeGender.name());

        if (!this.level().isClientSide()) {
            if (safeRank == LeaderRank.KNIGHT) {
                this.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            } else {
                this.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            }
            this.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            this.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
            this.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            this.setItemSlot(EquipmentSlot.LEGS, ItemStack.EMPTY);
            this.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
            zeroEquipmentDropChances();

            this.setCustomName(Component.literal(this.leaderData.formattedDisplayName()));
            this.setCustomNameVisible(true);

            if (emitGoldPulse && this.level() instanceof ServerLevel serverLevel) {
                emitCeremonialGoldPulse(serverLevel);
            }
        }
    }

    public void emitCeremonialGoldPulse(ServerLevel serverLevel) {
        DustParticleOptions goldDust = new DustParticleOptions(new Vector3f(0.96F, 0.78F, 0.22F), 1.15F);
        serverLevel.sendParticles(goldDust, this.getX(), this.getY() + 1.35D, this.getZ(), 18, 0.45D, 0.55D, 0.45D, 0.02D);
        serverLevel.sendParticles(ParticleTypes.END_ROD, this.getX(), this.getY() + 1.85D, this.getZ(), 8, 0.3D, 0.3D, 0.3D, 0.02D);
        this.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.65F, 1.15F);
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand == InteractionHand.MAIN_HAND && !this.level().isClientSide()) {
            player.displayClientMessage(Component.literal(
                    "[Charterwright] " + this.leaderData.formattedDisplayName()
                            + " (Rank: " + getLeaderRank().titleFor(getLeaderGender()) + ")"), true);
        }
        return InteractionResult.sidedSuccess(this.level().isClientSide());
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        this.leaderData.writeToNbt(tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.leaderData.readFromNbt(tag);
        this.orphanWatchdogTicks = ORPHAN_WATCHDOG_INTERVAL_TICKS;
        this.entityData.set(DATA_LEADER_RANK, this.leaderData.getRank().name());
        this.entityData.set(DATA_LEADER_GENDER, this.leaderData.getGender().name());
        zeroEquipmentDropChances();
    }

    public LeaderNpcData getLeaderData() {
        return leaderData;
    }

    public LeaderRank getLeaderRank() {
        return LeaderRank.fromString(this.entityData.get(DATA_LEADER_RANK));
    }

    public LeaderGender getLeaderGender() {
        return LeaderGender.fromString(this.entityData.get(DATA_LEADER_GENDER));
    }

    @Nullable
    public UUID getSettlementId() {
        return leaderData.getSettlementId();
    }

    @Nullable
    public BlockPos getHomePost() {
        return leaderData.getHomePost();
    }

    @Nullable
    public BlockPos getCharterStonePos() {
        return leaderData.getCharterStonePos();
    }

    private static final class LeaderCourtRoamGoal extends Goal {
        private final SettlementLeaderEntity leader;
        private final double speedModifier;
        private int cooldownTicks = 0;
        private int huddleTicks = 0;
        private int roamCycle = 0;

        LeaderCourtRoamGoal(SettlementLeaderEntity leader, double speedModifier) {
            this.leader = leader;
            this.speedModifier = speedModifier;
            this.setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            return leader.getHomePost() != null;
        }

        @Override
        public void tick() {
            BlockPos home = leader.getHomePost();
            if (home == null) {
                return;
            }
            if (++huddleTicks >= CitizenWorkGoal.ANTI_HUDDLE_INTERVAL_TICKS) {
                huddleTicks = 0;
                if (CitizenWorkGoal.runAntiHuddleCheck(
                        leader,
                        leader.getSettlementId(),
                        home,
                        home,
                        leader.getCharterStonePos(),
                        speedModifier)) {
                    cooldownTicks = 40;
                    return;
                }
            }
            if (--cooldownTicks > 0) {
                return;
            }
            cooldownTicks = 80;
            roamCycle++;

            double distSq = leader.blockPosition().distSqr(home);
            if (distSq > (CitizenWorkGoal.ROAM_MAX_RADIUS * CitizenWorkGoal.ROAM_MAX_RADIUS)) {
                leader.getNavigation().moveTo(home.getX() + 0.5D, home.getY(), home.getZ() + 0.5D, speedModifier);
                return;
            }
            BlockPos stonePos = leader.getCharterStonePos();
            BlockPos target;
            if ((roamCycle % 6) == 0 && stonePos != null && !stonePos.equals(home)) {
                double angle = Math.toRadians(Math.floorMod(leader.getId() * 41 + roamCycle * 37, 360));
                int dist = 5 + leader.getRandom().nextInt(3);
                target = stonePos.offset(
                        (int) Math.round(Math.cos(angle) * dist),
                        0,
                        (int) Math.round(Math.sin(angle) * dist));
            } else {
                double angle = leader.getRandom().nextDouble() * Math.PI * 2.0D;
                int dist = CitizenWorkGoal.ROAM_MIN_RADIUS + leader.getRandom().nextInt(9);
                target = home.offset(
                        (int) Math.round(Math.cos(angle) * dist),
                        0,
                        (int) Math.round(Math.sin(angle) * dist));
            }
            if (leader.level() instanceof ServerLevel serverLevel) {
                target = BuilderNpcEntity.findSafePerimeterStandPos(
                                BuilderNpcEntity.BlockGridView.fromLevel(serverLevel), target)
                        .orElse(target);
            }
            leader.getNavigation().moveTo(target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D, speedModifier);
        }
    }
}
