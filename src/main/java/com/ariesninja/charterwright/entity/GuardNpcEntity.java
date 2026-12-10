package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.entity.goal.GuardPatrolGoal;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.RangedAttackGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.UUID;

/**
 * Dedicated tier-scaled Charterwright guard NPC supporting automatic settlement garrisons
 * (Outpost 2, Hamlet 4, Village 6, Town 8) and manual Spawn Egg deployment with Patrol/Hold toggle.
 */
public class GuardNpcEntity extends PathfinderMob implements RangedAttackMob {

    public static final int DEFAULT_MANUAL_PATROL_RADIUS = 20;
    public static final int ORPHAN_WATCHDOG_INTERVAL_TICKS = 40;

    private static final EntityDataAccessor<String> DATA_TIER =
            SynchedEntityData.defineId(GuardNpcEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_COMBAT_STYLE =
            SynchedEntityData.defineId(GuardNpcEntity.class, EntityDataSerializers.STRING);

    /**
     * Serializable state holder enabling deterministic NBT & promotion testing offline or live.
     */
    public static final class GuardNpcData {
        private SettlementTier tier = SettlementTier.OUTPOST;
        private GuardCombatStyle combatStyle = GuardCombatStyle.MELEE;
        private GuardPosture posture = GuardPosture.PATROL_POST;
        private boolean manualSpawn = false;
        private String guardName = "";
        @Nullable
        private UUID settlementId;
        @Nullable
        private BlockPos homePost;
        @Nullable
        private BlockPos holdPos;
        private int patrolRadius = DEFAULT_MANUAL_PATROL_RADIUS;

        public void writeToNbt(CompoundTag tag) {
            Objects.requireNonNull(tag, "tag");
            tag.putString("GuardTier", this.tier.name());
            tag.putString("CombatStyle", this.combatStyle.name());
            tag.putString("Posture", this.posture.name());
            tag.putBoolean("HoldPosition", this.posture == GuardPosture.HOLD_POSITION);
            tag.putBoolean("ManualSpawn", this.manualSpawn);
            if (!this.guardName.isBlank()) {
                tag.putString("GuardName", this.guardName);
            }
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
            if (this.holdPos != null) {
                tag.putBoolean("HasHoldPos", true);
                tag.putInt("HoldX", this.holdPos.getX());
                tag.putInt("HoldY", this.holdPos.getY());
                tag.putInt("HoldZ", this.holdPos.getZ());
            } else {
                tag.putBoolean("HasHoldPos", false);
            }
            tag.putInt("PatrolRadius", this.patrolRadius);
        }

        public void readFromNbt(CompoundTag tag) {
            Objects.requireNonNull(tag, "tag");
            if (tag.contains("GuardTier", Tag.TAG_STRING)) {
                try {
                    this.tier = SettlementTier.fromString(tag.getString("GuardTier"));
                } catch (IllegalArgumentException ignored) {
                    this.tier = SettlementTier.OUTPOST;
                }
            }
            this.combatStyle = GuardCombatStyle.fromString(
                    tag.contains("CombatStyle", Tag.TAG_STRING) ? tag.getString("CombatStyle") : null);
            if (tag.contains("Posture", Tag.TAG_STRING)) {
                this.posture = GuardPosture.fromString(tag.getString("Posture"));
            } else if (tag.contains("HoldPosition")) {
                this.posture = tag.getBoolean("HoldPosition") ? GuardPosture.HOLD_POSITION : GuardPosture.PATROL_POST;
            } else {
                this.posture = GuardPosture.PATROL_POST;
            }
            this.manualSpawn = tag.getBoolean("ManualSpawn");
            this.guardName = tag.contains("GuardName", Tag.TAG_STRING)
                    ? tag.getString("GuardName").trim()
                    : "";
            this.settlementId = tag.hasUUID("SettlementId") ? tag.getUUID("SettlementId") : null;
            if (tag.getBoolean("HasHomePost")) {
                this.homePost = new BlockPos(tag.getInt("HomeX"), tag.getInt("HomeY"), tag.getInt("HomeZ"));
            } else {
                this.homePost = null;
            }
            if (tag.getBoolean("HasHoldPos")) {
                this.holdPos = new BlockPos(tag.getInt("HoldX"), tag.getInt("HoldY"), tag.getInt("HoldZ"));
            } else {
                this.holdPos = null;
            }
            this.patrolRadius = tag.contains("PatrolRadius", Tag.TAG_INT)
                    ? Math.max(4, tag.getInt("PatrolRadius"))
                    : DEFAULT_MANUAL_PATROL_RADIUS;
        }

        public SettlementTier getTier() {
            return tier;
        }

        public void setTier(SettlementTier tier) {
            this.tier = tier == null ? SettlementTier.OUTPOST : tier;
        }

        public GuardCombatStyle getCombatStyle() {
            return combatStyle;
        }

        public void setCombatStyle(GuardCombatStyle combatStyle) {
            this.combatStyle = combatStyle == null ? GuardCombatStyle.MELEE : combatStyle;
        }

        public GuardPosture getPosture() {
            return posture;
        }

        public void setPosture(GuardPosture posture) {
            this.posture = posture == null ? GuardPosture.PATROL_POST : posture;
        }

        public GuardPosture togglePosture() {
            return togglePostureAt(null);
        }

        public GuardPosture togglePostureAt(@Nullable BlockPos currentPos) {
            this.posture = this.posture.toggle();
            if (this.posture == GuardPosture.HOLD_POSITION && currentPos != null) {
                this.holdPos = currentPos.immutable();
            } else if (this.posture == GuardPosture.PATROL_POST) {
                this.holdPos = null;
            }
            return this.posture;
        }

        public String formatStanceToggleMessage() {
            String display = this.guardName.isBlank() ? (this.tier.displayName() + " Guard") : this.guardName;
            return this.posture == GuardPosture.HOLD_POSITION
                    ? display + ": Holding position."
                    : display + ": Patrolling post.";
        }

        @Nullable
        public BlockPos getHoldPos() {
            return holdPos;
        }

        public void setHoldPos(@Nullable BlockPos holdPos) {
            this.holdPos = holdPos != null ? holdPos.immutable() : null;
        }

        public boolean isManualSpawn() {
            return manualSpawn;
        }

        public void setManualSpawn(boolean manualSpawn) {
            this.manualSpawn = manualSpawn;
        }

        public String getGuardName() {
            return guardName;
        }

        public void setGuardName(@Nullable String guardName) {
            this.guardName = guardName == null ? "" : guardName.trim();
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

        public int getPatrolRadius() {
            return patrolRadius;
        }

        public void setPatrolRadius(int patrolRadius) {
            this.patrolRadius = Math.max(4, patrolRadius);
        }

        public boolean tryPromoteAutomatic(SettlementTier nextTier, GuardCombatStyle nextStyle) {
            if (this.manualSpawn) {
                return false;
            }
            GuardLoadout loadout = GuardLoadout.forTier(nextTier, nextStyle);
            this.tier = loadout.tier();
            this.combatStyle = loadout.combatStyle();
            return true;
        }
    }

    private final GuardNpcData guardData = new GuardNpcData();
    private int orphanWatchdogTicks = 0;

    public GuardNpcEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        zeroEquipmentDropChances();
        this.setPersistenceRequired();
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level() instanceof ServerLevel serverLevel && this.isAlive() && !this.isManualSpawn()) {
            if (++this.orphanWatchdogTicks >= ORPHAN_WATCHDOG_INTERVAL_TICKS) {
                this.orphanWatchdogTicks = 0;
                if (!CharterZoneSavedData.isSettlementStillValid(
                        serverLevel, this.guardData.getSettlementId(), this.guardData.getHomePost())) {
                    this.discard();
                }
            }
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_TIER, SettlementTier.OUTPOST.name());
        builder.define(DATA_COMBAT_STYLE, GuardCombatStyle.MELEE.name());
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new RangedAttackGoal(this, 1.0D, 30, 15.0F) {
            @Override
            public boolean canUse() {
                return GuardNpcEntity.this.getCombatStyle() == GuardCombatStyle.RANGED && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return GuardNpcEntity.this.getCombatStyle() == GuardCombatStyle.RANGED && super.canContinueToUse();
            }
        });
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.15D, true) {
            @Override
            public boolean canUse() {
                return GuardNpcEntity.this.getCombatStyle() == GuardCombatStyle.MELEE && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return GuardNpcEntity.this.getCombatStyle() == GuardCombatStyle.MELEE && super.canContinueToUse();
            }
        });
        this.goalSelector.addGoal(3, new GuardPatrolGoal(this, 0.9D));
        this.goalSelector.addGoal(4, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(5, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Monster.class, true));
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.30D)
                .add(Attributes.FOLLOW_RANGE, 28.0D)
                .add(Attributes.ATTACK_DAMAGE, 4.0D)
                .add(Attributes.ARMOR, 2.0D);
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

    public void applyTierLoadout(SettlementTier tier, @Nullable GuardCombatStyle requestedStyle, boolean healToFull) {
        GuardLoadout loadout = GuardLoadout.forTier(tier, requestedStyle);
        this.guardData.setTier(loadout.tier());
        this.guardData.setCombatStyle(loadout.combatStyle());
        this.entityData.set(DATA_TIER, loadout.tier().name());
        this.entityData.set(DATA_COMBAT_STYLE, loadout.combatStyle().name());

        AttributeInstance maxHpAttr = this.getAttribute(Attributes.MAX_HEALTH);
        if (maxHpAttr != null) {
            maxHpAttr.setBaseValue(loadout.maxHealth());
        }
        AttributeInstance atkAttr = this.getAttribute(Attributes.ATTACK_DAMAGE);
        if (atkAttr != null) {
            atkAttr.setBaseValue(loadout.attackDamage());
        }
        if (healToFull || this.getHealth() > (float) loadout.maxHealth()) {
            this.setHealth((float) loadout.maxHealth());
        }

        if (!this.level().isClientSide()) {
            this.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(loadout.mainHand()));
            this.setItemSlot(EquipmentSlot.OFFHAND,
                    loadout.offHand() != null ? new ItemStack(loadout.offHand()) : ItemStack.EMPTY);
            this.setItemSlot(EquipmentSlot.HEAD, new ItemStack(loadout.helmet()));
            this.setItemSlot(EquipmentSlot.CHEST, new ItemStack(loadout.chestplate()));
            this.setItemSlot(EquipmentSlot.LEGS, new ItemStack(loadout.leggings()));
            this.setItemSlot(EquipmentSlot.FEET, new ItemStack(loadout.boots()));
            zeroEquipmentDropChances();
            refreshCustomName();
        }
    }

    public void initializeFromSpawnEgg(SettlementTier tier, BlockPos homePost) {
        this.guardData.setManualSpawn(true);
        this.guardData.setSettlementId(null);
        this.guardData.setHomePost(homePost);
        this.guardData.setPatrolRadius(DEFAULT_MANUAL_PATROL_RADIUS);
        this.guardData.setPosture(GuardPosture.PATROL_POST);
        if (this.guardData.getGuardName().isBlank()) {
            this.guardData.setGuardName(SettlementNameGenerator.pickUniqueName(
                    null, "manual_guard", 0, null, null, false));
        }
        applyTierLoadout(tier, GuardCombatStyle.MELEE, true);
        this.setPersistenceRequired();
    }

    public void initializeGarrisonAssignment(
            UUID settlementId,
            BlockPos charterStonePos,
            SettlementTier tier,
            GuardCombatStyle style,
            int patrolRadius
    ) {
        initializeGarrisonAssignment(settlementId, charterStonePos, tier, style, patrolRadius, null);
    }

    public void initializeGarrisonAssignment(
            UUID settlementId,
            BlockPos charterStonePos,
            SettlementTier tier,
            GuardCombatStyle style,
            int patrolRadius,
            @Nullable String guardName
    ) {
        this.guardData.setManualSpawn(false);
        this.guardData.setSettlementId(settlementId);
        this.guardData.setHomePost(charterStonePos);
        this.guardData.setPatrolRadius(patrolRadius);
        this.guardData.setPosture(GuardPosture.PATROL_POST);
        if (guardName != null && !guardName.isBlank()) {
            this.guardData.setGuardName(guardName);
        } else if (this.guardData.getGuardName().isBlank()) {
            this.guardData.setGuardName(SettlementNameGenerator.pickUniqueName(
                    settlementId, "guard", 0, null, null, false));
        }
        applyTierLoadout(tier, style, true);
        this.setPersistenceRequired();
    }

    public boolean promoteAutomaticGuard(SettlementTier nextTier, GuardCombatStyle nextStyle, int nextPatrolRadius) {
        if (!this.guardData.tryPromoteAutomatic(nextTier, nextStyle)) {
            return false;
        }
        this.guardData.setPatrolRadius(nextPatrolRadius);
        applyTierLoadout(nextTier, nextStyle, true);
        return true;
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand == InteractionHand.MAIN_HAND
                && !(player.getItemInHand(hand).getItem() instanceof net.minecraft.world.item.SpawnEggItem)) {
            if (!this.level().isClientSide()) {
                GuardPosture next = this.guardData.togglePostureAt(this.blockPosition());
                if (next == GuardPosture.HOLD_POSITION) {
                    this.getNavigation().stop();
                }
                if (!this.guardData.isManualSpawn()
                        && this.guardData.getSettlementId() != null
                        && this.level() instanceof ServerLevel serverLevel
                        && serverLevel.getServer() != null) {
                    CharterZoneSavedData.get(serverLevel.getServer())
                            .updateGuardPosture(this.guardData.getSettlementId(), this.getUUID(), next);
                }
                player.displayClientMessage(Component.literal(
                        "[Charterwright] " + this.guardData.formatStanceToggleMessage()), true);
            }
            return InteractionResult.sidedSuccess(this.level().isClientSide());
        }
        return super.mobInteract(player, hand);
    }

    @Override
    public void performRangedAttack(LivingEntity target, float distanceFactor) {
        ItemStack weapon = this.getItemBySlot(EquipmentSlot.MAINHAND);
        ItemStack ammo = new ItemStack(Items.ARROW);
        AbstractArrow arrow = ProjectileUtil.getMobArrow(this, ammo, distanceFactor, weapon);
        double dx = target.getX() - this.getX();
        double dy = target.getY(0.3333333333333333D) - arrow.getY();
        double dz = target.getZ() - this.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        arrow.shoot(dx, dy + horiz * 0.2D, dz, 1.6F, 8.0F);
        arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
        this.playSound(SoundEvents.SKELETON_SHOOT, 1.0F, 1.0F / (this.getRandom().nextFloat() * 0.4F + 0.8F));
        this.level().addFreshEntity(arrow);
    }

    private void refreshCustomName() {
        String baseTag = getGuardTier().displayName() + " Guard";
        String guardName = this.guardData.getGuardName();
        String tag = guardName.isBlank() ? baseTag : guardName + " (" + baseTag + ")";
        this.setCustomName(Component.literal(tag));
        this.setCustomNameVisible(false);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        this.guardData.writeToNbt(tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.guardData.readFromNbt(tag);
        this.orphanWatchdogTicks = ORPHAN_WATCHDOG_INTERVAL_TICKS;
        this.entityData.set(DATA_TIER, this.guardData.getTier().name());
        this.entityData.set(DATA_COMBAT_STYLE, this.guardData.getCombatStyle().name());
        AttributeInstance maxHpAttr = this.getAttribute(Attributes.MAX_HEALTH);
        double tierMaxHp = GuardLoadout.maxHealthForTier(this.guardData.getTier());
        if (maxHpAttr != null) {
            maxHpAttr.setBaseValue(tierMaxHp);
        }
        zeroEquipmentDropChances();
        if (!this.level().isClientSide()) {
            refreshCustomName();
        }
    }

    public GuardNpcData getGuardData() {
        return guardData;
    }

    public SettlementTier getGuardTier() {
        try {
            return SettlementTier.fromString(this.entityData.get(DATA_TIER));
        } catch (IllegalArgumentException ex) {
            return this.guardData.getTier();
        }
    }

    public GuardCombatStyle getCombatStyle() {
        return GuardCombatStyle.fromString(this.entityData.get(DATA_COMBAT_STYLE));
    }

    public GuardPosture getPosture() {
        return guardData.getPosture();
    }

    public boolean isManualSpawn() {
        return guardData.isManualSpawn();
    }

    @Nullable
    public UUID getSettlementId() {
        return guardData.getSettlementId();
    }

    @Nullable
    public BlockPos getHomePost() {
        return guardData.getHomePost();
    }

    @Nullable
    public BlockPos getHoldPos() {
        return guardData.getHoldPos();
    }

    public int getPatrolRadius() {
        return guardData.getPatrolRadius();
    }
}
