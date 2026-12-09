package com.ariesninja.charterwright.economy;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SupplyInventoryServiceTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void checkMaterialsReportsExactMissingCountsAcrossMultipleHandlersWithoutMutating() {
        ItemStackHandler chestA = new ItemStackHandler(3);
        chestA.setStackInSlot(0, new ItemStack(Items.OAK_PLANKS, 10));
        chestA.setStackInSlot(1, new ItemStack(Items.COBBLESTONE, 5));

        SimpleContainer vanillaChestB = new SimpleContainer(3);
        vanillaChestB.setItem(0, new ItemStack(Items.OAK_PLANKS, 6));
        vanillaChestB.setItem(1, new ItemStack(Items.TORCH, 3));

        List<IItemHandler> handlers = List.of(chestA, SupplyInventoryService.wrapContainer(vanillaChestB));

        Map<Item, Integer> needs = new LinkedHashMap<>();
        needs.put(Items.OAK_PLANKS, 16);   // 10 + 6 = 16 (sufficient)
        needs.put(Items.COBBLESTONE, 12);  // 5 available (missing 7)
        needs.put(Items.GLASS_PANE, 4);    // 0 available (missing 4)

        SupplyInventoryService.MaterialCheckResult result = SupplyInventoryService.checkMaterials(handlers, needs);
        assertFalse(result.sufficient());
        assertEquals(2, result.missingItems().size());

        // Sorted by item registry key: cobblestone before glass_pane
        SupplyInventoryService.MissingMaterialEntry first = result.missingItems().get(0);
        assertEquals(Items.COBBLESTONE, first.item());
        assertEquals(12, first.required());
        assertEquals(5, first.available());
        assertEquals(7, first.missing());

        SupplyInventoryService.MissingMaterialEntry second = result.missingItems().get(1);
        assertEquals(Items.GLASS_PANE, second.item());
        assertEquals(4, second.required());
        assertEquals(0, second.available());
        assertEquals(4, second.missing());

        // Verify read-only behavior (zero mutation)
        assertEquals(10, chestA.getStackInSlot(0).getCount());
        assertEquals(5, chestA.getStackInSlot(1).getCount());
        assertEquals(6, vanillaChestB.getItem(0).getCount());
        assertEquals(3, vanillaChestB.getItem(1).getCount());
    }

    @Test
    void tryConsumeSingleItemExtractsAcrossMultipleSlotsAndHandlersCleanly() {
        ItemStackHandler chestA = new ItemStackHandler(3);
        chestA.setStackInSlot(0, new ItemStack(Items.OAK_PLANKS, 5));
        chestA.setStackInSlot(1, new ItemStack(Items.DIRT, 12));
        chestA.setStackInSlot(2, new ItemStack(Items.OAK_PLANKS, 4));

        ItemStackHandler chestB = new ItemStackHandler(2);
        chestB.setStackInSlot(0, new ItemStack(Items.OAK_PLANKS, 8));

        List<IItemHandler> handlers = List.of(chestA, chestB);

        // Request 13 oak planks: should take 5 + 4 from chestA, and 4 from chestB (leaving 4 in chestB)
        assertTrue(SupplyInventoryService.tryConsumeSingleItem(handlers, Items.OAK_PLANKS, 13));

        assertTrue(chestA.getStackInSlot(0).isEmpty());
        assertEquals(12, chestA.getStackInSlot(1).getCount(), "Unrelated items must stay untouched");
        assertTrue(chestA.getStackInSlot(2).isEmpty());
        assertEquals(4, chestB.getStackInSlot(0).getCount());
        assertEquals(4, SupplyInventoryService.countAvailable(handlers, Items.OAK_PLANKS));

        // Zero amount succeeds with no changes
        assertTrue(SupplyInventoryService.tryConsumeSingleItem(handlers, Items.OAK_PLANKS, 0));
        assertEquals(4, chestB.getStackInSlot(0).getCount());

        // Insufficient request fails cleanly without touching remaining items
        assertFalse(SupplyInventoryService.tryConsumeSingleItem(handlers, Items.OAK_PLANKS, 5));
        assertEquals(4, chestB.getStackInSlot(0).getCount());
    }

    @Test
    void tryConsumeSingleItemRollsBackPartialExtractionsOnUnexpectedLiveFailure() {
        ItemStackHandler chestA = new ItemStackHandler(1);
        chestA.setStackInSlot(0, new ItemStack(Items.STONE, 6));

        // Handler whose simulate=true reports 4 available, but live simulate=false refuses extraction
        IItemHandler flakyChestB = new IItemHandler() {
            final ItemStack stock = new ItemStack(Items.STONE, 4);

            @Override
            public int getSlots() {
                return 1;
            }

            @Override
            public ItemStack getStackInSlot(int slot) {
                return slot == 0 ? stock : ItemStack.EMPTY;
            }

            @Override
            public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                return stack;
            }

            @Override
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                if (slot != 0 || amount <= 0) {
                    return ItemStack.EMPTY;
                }
                if (simulate) {
                    return new ItemStack(Items.STONE, Math.min(amount, stock.getCount()));
                }
                return ItemStack.EMPTY; // unexpected live failure
            }

            @Override
            public int getSlotLimit(int slot) {
                return 64;
            }

            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return true;
            }
        };

        List<IItemHandler> handlers = List.of(chestA, flakyChestB);

        // Request 10 stone: simulation plans 6 from chestA + 4 from flakyChestB; live extraction on flakyChestB fails -> chestA rolled back
        assertFalse(SupplyInventoryService.tryConsumeSingleItem(handlers, Items.STONE, 10));
        assertEquals(6, chestA.getStackInSlot(0).getCount(), "Previously extracted items must be restored on failure");
        assertEquals(4, flakyChestB.getStackInSlot(0).getCount());
    }
}
