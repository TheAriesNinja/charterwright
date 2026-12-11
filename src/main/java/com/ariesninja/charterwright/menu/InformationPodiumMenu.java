package com.ariesninja.charterwright.menu;

import com.ariesninja.charterwright.registry.CWMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

import java.util.Objects;

/**
 * Container menu backing {@code charterwright:information_podium}.
 */
public class InformationPodiumMenu extends AbstractContainerMenu {

    private final BlockPos blockPos;

    public InformationPodiumMenu(int containerId, Inventory playerInventory, FriendlyByteBuf extraData) {
        this(containerId, playerInventory, extraData.readBlockPos());
    }

    public InformationPodiumMenu(int containerId, Inventory playerInventory, BlockPos blockPos) {
        super(CWMenus.INFORMATION_PODIUM.get(), containerId);
        this.blockPos = Objects.requireNonNull(blockPos, "blockPos").immutable();
    }

    public BlockPos getBlockPos() {
        return blockPos;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.distanceToSqr(
                blockPos.getX() + 0.5D,
                blockPos.getY() + 0.5D,
                blockPos.getZ() + 0.5D
        ) <= 64.0D;
    }
}
