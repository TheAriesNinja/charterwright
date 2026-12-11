package com.ariesninja.charterwright.block;

import com.ariesninja.charterwright.menu.InformationPodiumMenu;
import com.ariesninja.charterwright.registry.CWBlockEntities;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;

/**
 * BlockEntity backing {@link InformationPodiumBlock}, binding non-destructively to the nearest
 * or enclosing {@link CivicZoneRecord}.
 */
public class InformationPodiumBlockEntity extends BlockEntity implements MenuProvider {

    @Nullable
    private UUID boundZoneId;

    public InformationPodiumBlockEntity(BlockPos pos, BlockState state) {
        super(CWBlockEntities.INFORMATION_PODIUM.get(), pos, state);
    }

    @Override
    public Component getDisplayName() {
        return Component.literal("Civic Information Podium");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new InformationPodiumMenu(containerId, playerInventory, this.worldPosition);
    }

    public Optional<CivicZoneRecord> bindToBestZone(ServerLevel level) {
        if (level == null || level.getServer() == null) {
            return Optional.empty();
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        Optional<CivicZoneRecord> resolved =
                GarrisonCommandPostBlockEntity.resolveTargetZone(zoneData, level.dimension(), this.worldPosition);
        UUID nextId = resolved.map(CivicZoneRecord::zoneId).orElse(null);
        if ((this.boundZoneId == null && nextId != null)
                || (this.boundZoneId != null && !this.boundZoneId.equals(nextId))) {
            this.boundZoneId = nextId;
            setChanged();
        }
        return resolved;
    }

    @Nullable
    public UUID getBoundZoneId() {
        return boundZoneId;
    }

    public void setBoundZoneId(@Nullable UUID boundZoneId) {
        this.boundZoneId = boundZoneId;
        setChanged();
    }

    public void clearBinding() {
        this.boundZoneId = null;
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (this.boundZoneId != null) {
            tag.putUUID("BoundZoneId", this.boundZoneId);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.boundZoneId = tag.hasUUID("BoundZoneId") ? tag.getUUID("BoundZoneId") : null;
    }
}
