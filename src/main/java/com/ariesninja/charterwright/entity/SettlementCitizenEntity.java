package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.economy.CitizenEconomyService;
import com.ariesninja.charterwright.entity.goal.CitizenWorkGoal;
import com.ariesninja.charterwright.entity.goal.FireWardenHazardGoal;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.npc.Npc;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.UUID;

/**
 * Tier-scaled functional settlement townsfolk entity providing curated profession {@link Merchant} trades
 * (`MerchantMenu`), building-bound workstation pathing, and lightweight 200-tick AI.
 */
public class SettlementCitizenEntity extends PathfinderMob implements Npc, Merchant {

    public static final int ORPHAN_WATCHDOG_INTERVAL_TICKS = 40;

    private static final EntityDataAccessor<String> DATA_PROFESSION =
            SynchedEntityData.defineId(SettlementCitizenEntity.class, EntityDataSerializers.STRING);

    /**
     * Serializable state container shared between live citizen entities and headless verification tests.
     */
    public static final class CitizenNpcData {
        private CitizenProfession profession = CitizenProfession.WOODCUTTER;
        private String citizenName = "Aldric";
        @Nullable
        private UUID settlementId;
        @Nullable
        private BlockPos homePost;
        @Nullable
        private BlockPos workstationPos;
        @Nullable
        private BlockPos charterStonePos;
        @Nullable
        private BlockPos bedPos;
        private boolean housed = false;
        private int morale = CitizenEconomyService.MORALE_BASE;
        private int workCycleCount = 0;

        public void writeToNbt(CompoundTag tag) {
            Objects.requireNonNull(tag, "tag");
            tag.putString("CitizenProfession", this.profession.name());
            tag.putString("CitizenName", this.citizenName);
            if (this.settlementId != null) {
                tag.putUUID("SettlementId", this.settlementId);
            }
            writeOptionalPos(tag, "Home", this.homePost);
            writeOptionalPos(tag, "Work", this.workstationPos);
            writeOptionalPos(tag, "CharterStone", this.charterStonePos);
            writeOptionalPos(tag, "Bed", this.bedPos);
            tag.putBoolean("Housed", this.housed);
            tag.putInt("Morale", this.morale);
            tag.putInt("WorkCycles", this.workCycleCount);
        }

        public void readFromNbt(CompoundTag tag) {
            Objects.requireNonNull(tag, "tag");
            this.profession = CitizenProfession.fromString(
                    tag.contains("CitizenProfession", Tag.TAG_STRING) ? tag.getString("CitizenProfession") : null);
            this.citizenName = tag.contains("CitizenName", Tag.TAG_STRING) && !tag.getString("CitizenName").isBlank()
                    ? tag.getString("CitizenName")
                    : "Aldric";
            this.settlementId = tag.hasUUID("SettlementId") ? tag.getUUID("SettlementId") : null;
            this.homePost = readOptionalPos(tag, "Home");
            this.workstationPos = readOptionalPos(tag, "Work");
            this.charterStonePos = readOptionalPos(tag, "CharterStone");
            this.bedPos = readOptionalPos(tag, "Bed");
            this.housed = tag.getBoolean("Housed") || this.bedPos != null;
            this.morale = tag.contains("Morale", Tag.TAG_INT)
                    ? Math.max(0, Math.min(100, tag.getInt("Morale")))
                    : CitizenEconomyService.computeMorale(this.housed, this.workstationPos != null);
            this.workCycleCount = Math.max(0, tag.getInt("WorkCycles"));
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

        public CitizenProfession getProfession() {
            return profession;
        }

        public void setProfession(CitizenProfession profession) {
            this.profession = profession == null ? CitizenProfession.WOODCUTTER : profession;
        }

        public String getCitizenName() {
            return citizenName;
        }

        public void setCitizenName(@Nullable String citizenName) {
            this.citizenName = (citizenName == null || citizenName.isBlank()) ? "Aldric" : citizenName.trim();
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
        public BlockPos getWorkstationPos() {
            return workstationPos;
        }

        public void setWorkstationPos(@Nullable BlockPos workstationPos) {
            this.workstationPos = workstationPos != null ? workstationPos.immutable() : null;
        }

        @Nullable
        public BlockPos getCharterStonePos() {
            return charterStonePos;
        }

        public void setCharterStonePos(@Nullable BlockPos charterStonePos) {
            this.charterStonePos = charterStonePos != null ? charterStonePos.immutable() : null;
        }

        @Nullable
        public BlockPos getBedPos() {
            return bedPos;
        }

        public void setBedPos(@Nullable BlockPos bedPos) {
            this.bedPos = bedPos != null ? bedPos.immutable() : null;
            this.housed = this.bedPos != null;
        }

        public boolean isHoused() {
            return housed;
        }

        public void setHoused(boolean housed) {
            this.housed = housed;
        }

        public int getMorale() {
            return morale;
        }

        public void setMorale(int morale) {
            this.morale = Math.max(0, Math.min(100, morale));
        }

        public int getWorkCycleCount() {
            return workCycleCount;
        }

        public void setWorkCycleCount(int workCycleCount) {
            this.workCycleCount = Math.max(0, workCycleCount);
        }

        public boolean applyHousingStatus(@Nullable BlockPos bedPos, boolean hasWorkstation) {
            boolean wasHigh = this.morale >= CitizenEconomyService.MORALE_HIGH_THRESHOLD;
            this.bedPos = bedPos != null ? bedPos.immutable() : null;
            this.housed = this.bedPos != null;
            this.morale = CitizenEconomyService.computeMorale(this.housed, hasWorkstation);
            return wasHigh != (this.morale >= CitizenEconomyService.MORALE_HIGH_THRESHOLD);
        }

        public String formattedDisplayName() {
            return citizenName + " (" + profession.displayName() + ")";
        }
    }

    private final CitizenNpcData citizenData = new CitizenNpcData();
    @Nullable
    private Player tradingPlayer;
    @Nullable
    private MerchantOffers offers;
    private int xp = 0;
    private int orphanWatchdogTicks = 0;

    public SettlementCitizenEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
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
                        serverLevel, this.citizenData.getSettlementId(), this.citizenData.getHomePost())) {
                    this.discard();
                }
            }
        }
    }

    public void zeroEquipmentDropChances() {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            this.setDropChance(slot, 0.0F);
        }
    }

    @Override
    protected boolean shouldDropLoot() {
        return false;
    }

    @Override
    public boolean shouldDropExperience() {
        return false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_PROFESSION, CitizenProfession.WOODCUTTER.name());
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new FireWardenHazardGoal(this, 0.95D));
        this.goalSelector.addGoal(2, new CitizenWorkGoal(this, 0.75D));
        this.goalSelector.addGoal(3, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(4, new RandomLookAroundGoal(this));
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.27D)
                .add(Attributes.FOLLOW_RANGE, 20.0D);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    public void initializeCitizen(
            UUID settlementId,
            BlockPos homePost,
            BlockPos workstationPos,
            CitizenProfession profession,
            String citizenName
    ) {
        initializeCitizen(settlementId, homePost, workstationPos, homePost, profession, citizenName);
    }

    public void initializeCitizen(
            UUID settlementId,
            BlockPos homePost,
            BlockPos workstationPos,
            @Nullable BlockPos charterStonePos,
            CitizenProfession profession,
            String citizenName
    ) {
        this.citizenData.setSettlementId(settlementId);
        this.citizenData.setHomePost(homePost);
        this.citizenData.setWorkstationPos(workstationPos);
        this.citizenData.setCharterStonePos(charterStonePos);
        this.citizenData.setProfession(profession);
        this.citizenData.setCitizenName(citizenName);
        this.entityData.set(DATA_PROFESSION, profession.name());
        this.offers = null;

        if (!this.level().isClientSide()) {
            this.setCustomName(Component.literal(this.citizenData.formattedDisplayName()));
            this.setCustomNameVisible(false);
        }
        this.setPersistenceRequired();
    }

    public void updateBinding(BlockPos homePost, BlockPos workstationPos, CitizenProfession profession, String citizenName) {
        updateBinding(homePost, workstationPos, this.citizenData.getCharterStonePos(), profession, citizenName);
    }

    public void updateBinding(
            BlockPos homePost,
            BlockPos workstationPos,
            @Nullable BlockPos charterStonePos,
            CitizenProfession profession,
            String citizenName
    ) {
        this.citizenData.setHomePost(homePost);
        this.citizenData.setWorkstationPos(workstationPos);
        if (charterStonePos != null) {
            this.citizenData.setCharterStonePos(charterStonePos);
        }
        if (this.citizenData.getProfession() != profession) {
            this.citizenData.setProfession(profession);
            this.entityData.set(DATA_PROFESSION, profession.name());
            this.offers = null;
        }
        this.citizenData.setCitizenName(citizenName);
        if (!this.level().isClientSide()) {
            this.setCustomName(Component.literal(this.citizenData.formattedDisplayName()));
        }
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (this.isAlive() && this.tradingPlayer == null) {
            if (!this.level().isClientSide()) {
                if (!this.getOffers().isEmpty()) {
                    this.setTradingPlayer(player);
                    this.openTradingScreen(player, Component.literal(this.citizenData.formattedDisplayName()), 1);
                }
            }
            return InteractionResult.sidedSuccess(this.level().isClientSide());
        }
        return super.mobInteract(player, hand);
    }

    @Override
    public void die(DamageSource damageSource) {
        this.tradingPlayer = null;
        super.die(damageSource);
    }

    @Override
    public void remove(RemovalReason reason) {
        this.tradingPlayer = null;
        super.remove(reason);
    }

    @Override
    public void setTradingPlayer(@Nullable Player tradingPlayer) {
        this.tradingPlayer = tradingPlayer;
    }

    @Nullable
    @Override
    public Player getTradingPlayer() {
        return tradingPlayer;
    }

    @Override
    public MerchantOffers getOffers() {
        if (this.offers == null) {
            this.offers = getProfession().createOffers(this.level().registryAccess(), this.getMorale());
        }
        return this.offers;
    }

    public boolean applyHousingStatus(@Nullable BlockPos bedPos, boolean hasWorkstation) {
        if (this.citizenData == null) {
            return false;
        }
        boolean tierChanged = this.citizenData.applyHousingStatus(bedPos, hasWorkstation);
        if (tierChanged) {
            this.offers = null;
        }
        return tierChanged;
    }

    public int getMorale() {
        return this.citizenData != null ? this.citizenData.getMorale() : CitizenEconomyService.MORALE_BASE;
    }

    public boolean isHoused() {
        return this.citizenData != null && this.citizenData.isHoused();
    }

    public int getWorkCycleCount() {
        return this.citizenData != null ? this.citizenData.getWorkCycleCount() : 0;
    }

    public void incrementWorkCycleCount() {
        if (this.citizenData != null) {
            this.citizenData.setWorkCycleCount(this.citizenData.getWorkCycleCount() + 1);
        }
    }

    @Override
    public void overrideOffers(MerchantOffers offers) {
        this.offers = offers;
    }

    @Override
    public void notifyTrade(MerchantOffer offer) {
        offer.increaseUses();
        this.ambientSoundTime = -this.getAmbientSoundInterval();
        this.xp += offer.getXp();
        this.playSound(getNotifyTradeSound(), 0.7F, 1.0F);
    }

    @Override
    public void notifyTradeUpdated(ItemStack stack) {
        if (!this.level().isClientSide() && this.ambientSoundTime > -this.getAmbientSoundInterval() + 20) {
            this.ambientSoundTime = -this.getAmbientSoundInterval();
            this.playSound(stack.isEmpty() ? SoundEvents.VILLAGER_NO : SoundEvents.VILLAGER_YES, 0.7F, 1.0F);
        }
    }

    @Override
    public int getVillagerXp() {
        return xp;
    }

    @Override
    public void overrideXp(int xp) {
        this.xp = xp;
    }

    @Override
    public boolean showProgressBar() {
        return false;
    }

    @Override
    public SoundEvent getNotifyTradeSound() {
        return SoundEvents.VILLAGER_YES;
    }

    @Override
    public boolean isClientSide() {
        return this.level().isClientSide();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        this.citizenData.writeToNbt(tag);
        tag.putInt("CitizenXp", this.xp);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.citizenData.readFromNbt(tag);
        this.orphanWatchdogTicks = ORPHAN_WATCHDOG_INTERVAL_TICKS;
        this.xp = Math.max(0, tag.getInt("CitizenXp"));
        this.entityData.set(DATA_PROFESSION, this.citizenData.getProfession().name());
        zeroEquipmentDropChances();
    }

    public CitizenNpcData getCitizenData() {
        return citizenData;
    }

    public CitizenProfession getProfession() {
        return CitizenProfession.fromString(this.entityData.get(DATA_PROFESSION));
    }

    @Nullable
    public UUID getSettlementId() {
        return this.citizenData != null ? this.citizenData.getSettlementId() : null;
    }

    @Nullable
    public BlockPos getHomePost() {
        return this.citizenData != null ? this.citizenData.getHomePost() : null;
    }

    @Nullable
    public BlockPos getWorkstationPos() {
        return this.citizenData != null ? this.citizenData.getWorkstationPos() : null;
    }

    @Nullable
    public BlockPos getCharterStonePos() {
        return this.citizenData != null ? this.citizenData.getCharterStonePos() : null;
    }
}
