package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.menu.GarrisonCommandMenu;
import com.ariesninja.charterwright.registry.CWBlockEntities;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * BlockEntity backing {@link GarrisonCommandPostBlock}, holding a non-destructive link
 * to an enclosing, adjacent, or nearest active {@link CivicZoneRecord} and selected raid tier.
 */
public class GarrisonCommandPostBlockEntity extends BlockEntity implements MenuProvider {

    @Nullable
    private UUID boundZoneId;
    private SettlementTier selectedRaidTier = SettlementTier.OUTPOST;

    public GarrisonCommandPostBlockEntity(BlockPos pos, BlockState state) {
        super(CWBlockEntities.GARRISON_COMMAND_POST.get(), pos, state);
    }

    @Override
    public Component getDisplayName() {
        return Component.literal("Garrison Command Post");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new GarrisonCommandMenu(containerId, playerInventory, this.worldPosition);
    }

    /**
     * Resolves the best {@link CivicZoneRecord} to bind to for a Command Post at {@code postPos}:
     * 1. Orthogonally adjacent to a zone's Charter Stone or Construction Controller.
     * 2. Enclosing zone cube containing {@code postPos}.
     * 3. Nearest active non-demolishing zone in {@code dimension}.
     */
    public static Optional<CivicZoneRecord> resolveTargetZone(
            CharterZoneSavedData zoneData,
            ResourceKey<Level> dimension,
            BlockPos postPos
    ) {
        Objects.requireNonNull(zoneData, "zoneData");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(postPos, "postPos");

        for (CivicZoneRecord rec : zoneData.findInDimension(dimension)) {
            if (zoneData.isDemolishing(rec.zoneId())) {
                continue;
            }
            if (CivicZoneRecord.areOrthogonallyAdjacent(postPos, rec.charterStonePos())
                    || CivicZoneRecord.areOrthogonallyAdjacent(postPos, rec.controllerPos())) {
                return Optional.of(rec);
            }
        }

        Optional<CivicZoneRecord> enclosing = zoneData.findContainingPos(dimension, postPos)
                .filter(rec -> !zoneData.isDemolishing(rec.zoneId()));
        if (enclosing.isPresent()) {
            return enclosing;
        }

        CivicZoneRecord nearest = null;
        double bestDistSq = Double.MAX_VALUE;
        for (CivicZoneRecord rec : zoneData.findInDimension(dimension)) {
            if (zoneData.isDemolishing(rec.zoneId())) {
                continue;
            }
            double distSq = rec.centerPos().distSqr(postPos);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                nearest = rec;
            }
        }
        return Optional.ofNullable(nearest);
    }

    public Optional<CivicZoneRecord> bindToBestZone(ServerLevel level) {
        if (level == null || level.getServer() == null) {
            return Optional.empty();
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        if (this.boundZoneId != null) {
            Optional<CivicZoneRecord> current = zoneData.getById(this.boundZoneId)
                    .filter(z -> z.dimension().equals(level.dimension()) && !zoneData.isDemolishing(z.zoneId()));
            if (current.isPresent()) {
                return current;
            }
        }
        Optional<CivicZoneRecord> resolved = resolveTargetZone(zoneData, level.dimension(), this.worldPosition);
        if (resolved.isPresent()) {
            CivicZoneRecord zone = resolved.get();
            this.boundZoneId = zone.zoneId();
            this.selectedRaidTier = zone.tier();
            setChanged();
        } else if (this.boundZoneId != null) {
            this.boundZoneId = null;
            setChanged();
        }
        return resolved;
    }

    public void clearBinding() {
        if (this.boundZoneId != null) {
            this.boundZoneId = null;
            setChanged();
        }
    }

    @Nullable
    public UUID getBoundZoneId() {
        return boundZoneId;
    }

    public void setBoundZoneId(@Nullable UUID boundZoneId) {
        this.boundZoneId = boundZoneId;
        setChanged();
    }

    public SettlementTier getSelectedRaidTier() {
        return selectedRaidTier;
    }

    public void setSelectedRaidTier(@Nullable SettlementTier tier) {
        this.selectedRaidTier = tier == null ? SettlementTier.OUTPOST : tier;
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (this.boundZoneId != null) {
            tag.putUUID("BoundZoneId", this.boundZoneId);
        }
        tag.putString("SelectedRaidTier", this.selectedRaidTier.name());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.boundZoneId = tag.hasUUID("BoundZoneId") ? tag.getUUID("BoundZoneId") : null;
        if (tag.contains("SelectedRaidTier", Tag.TAG_STRING)) {
            try {
                this.selectedRaidTier = SettlementTier.fromString(tag.getString("SelectedRaidTier"));
            } catch (IllegalArgumentException ignored) {
                this.selectedRaidTier = SettlementTier.OUTPOST;
            }
        }
    }
}
