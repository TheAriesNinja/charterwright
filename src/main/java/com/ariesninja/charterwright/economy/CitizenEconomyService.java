package com.ariesninja.charterwright.economy;

import com.ariesninja.charterwright.block.CityPlannerBlockEntity;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.CitizenProfession;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Coordinates living settlement citizen production work cycles, shared settlement stockpile
 * deposits, housing/bed linkage, and morale-driven speed & trade price improvements.
 */
public final class CitizenEconomyService {

    public static final int BASE_WORK_INTERVAL_TICKS = 600;
    public static final int HOUSED_WORK_INTERVAL_TICKS = 360;
    public static final int MORALE_BASE = 50;
    public static final int MORALE_WORKSTATION_BONUS = 10;
    public static final int MORALE_HOUSED_BONUS = 25;
    public static final int MORALE_HIGH_THRESHOLD = 75;

    private static final List<String> HOUSING_STRUCTURE_KEYWORDS = List.of(
            "cottage", "cabin", "townhouse", "duplex", "boarding", "villa",
            "tavern", "inn", "manor", "guildhall", "castle_keep",
            "barracks", "farmhouse", "apothecary", "blacksmith", "bakery", "hunter",
            "lighthouse", "watchtower", "watchpost"
    );

    public record StockpileDepositResult(int itemsInserted, int itemsOverflowed, List<ItemStack> depositedStacks) {
        public StockpileDepositResult {
            depositedStacks = depositedStacks == null ? List.of() : List.copyOf(depositedStacks);
        }
    }

    public record WorkCycleOutcome(
            boolean produced,
            int itemsDeposited,
            int morale,
            int nextIntervalTicks,
            List<ItemStack> stacks
    ) {
        public WorkCycleOutcome {
            stacks = stacks == null ? List.of() : List.copyOf(stacks);
        }
    }

    private CitizenEconomyService() {
    }

    public static int computeMorale(boolean housed, boolean hasWorkstation) {
        int score = MORALE_BASE
                + (housed ? MORALE_HOUSED_BONUS : 0)
                + (hasWorkstation ? MORALE_WORKSTATION_BONUS : 0);
        return Math.max(0, Math.min(100, score));
    }

    public static int computeWorkIntervalTicks(int morale) {
        return morale >= MORALE_HIGH_THRESHOLD ? HOUSED_WORK_INTERVAL_TICKS : BASE_WORK_INTERVAL_TICKS;
    }

    public static List<ItemStack> produceForProfession(
            CitizenProfession profession,
            int cycleIndex,
            boolean highMorale
    ) {
        Objects.requireNonNull(profession, "profession");
        int bonus = highMorale ? 1 : 0;
        List<ItemStack> out = new ArrayList<>();
        switch (profession) {
            case FARMER -> {
                out.add(new ItemStack(Items.WHEAT, 4 + bonus));
                out.add(new ItemStack((cycleIndex % 2 == 0) ? Items.CARROT : Items.POTATO, 2 + bonus));
            }
            case HERDER -> {
                out.add(new ItemStack(Items.COOKED_BEEF, 2 + bonus));
                out.add(new ItemStack(Items.LEATHER, 2 + bonus));
                out.add(new ItemStack(Items.WHITE_WOOL, 1));
            }
            case WOODCUTTER -> {
                out.add(new ItemStack(Items.OAK_LOG, 4 + bonus));
                out.add(new ItemStack(Items.OAK_PLANKS, 4 + bonus));
            }
            case MASON -> {
                out.add(new ItemStack(Items.COBBLESTONE, 6 + bonus));
                out.add(new ItemStack(Items.STONE, 4 + bonus));
            }
            case BLACKSMITH -> {
                out.add(new ItemStack(Items.IRON_INGOT, 1 + bonus));
                out.add(new ItemStack(Items.IRON_NUGGET, 4 + bonus));
                if (cycleIndex % 5 == 0) {
                    out.add(new ItemStack(Items.IRON_PICKAXE, 1));
                }
            }
            case ALCHEMIST -> {
                out.add(new ItemStack(Items.GLOWSTONE_DUST, 2 + bonus));
                out.add(new ItemStack(Items.REDSTONE, 3 + bonus));
                if (cycleIndex % 4 == 0) {
                    out.add(PotionContents.createItemStack(Items.POTION, Potions.HEALING));
                }
            }
            case BAKER -> {
                out.add(new ItemStack(Items.BREAD, 3 + bonus));
                out.add(new ItemStack(Items.PUMPKIN_PIE, 1 + bonus));
            }
            case MERCHANT -> {
                out.add(new ItemStack(Items.EMERALD, 1 + bonus));
                out.add(new ItemStack(Items.TERRACOTTA, 4 + bonus));
            }
            case HUNTER -> {
                out.add(new ItemStack(Items.LEATHER, 2 + bonus));
                out.add(new ItemStack(Items.ARROW, 4 + bonus));
            }
            case INNKEEPER -> {
                out.add(new ItemStack(Items.BREAD, 2 + bonus));
                out.add(new ItemStack(Items.GOLDEN_CARROT, 1 + bonus));
            }
            case SCRIBE -> {
                out.add(new ItemStack(Items.PAPER, 4 + bonus));
                out.add(new ItemStack(Items.BOOK, 1 + bonus));
            }
            case STABLEMASTER -> {
                out.add(new ItemStack(Items.HAY_BLOCK, 2 + bonus));
                out.add(new ItemStack(Items.LEATHER, 1 + bonus));
            }
            case RESIDENT -> {
                // Residential townsfolk do not run commercial production cycles
            }
            case FIRE_WARDEN -> {
                out.add(new ItemStack(Items.CLAY_BALL, 2 + bonus));
                out.add(new ItemStack(Items.LADDER, 1 + bonus));
            }
        }
        return List.copyOf(out);
    }

    public static StockpileDepositResult depositToSettlementStockpile(
            @Nullable List<IItemHandler> handlers,
            @Nullable List<ItemStack> produced
    ) {
        if (produced == null || produced.isEmpty()) {
            return new StockpileDepositResult(0, 0, List.of());
        }
        if (handlers == null || handlers.isEmpty()) {
            int total = 0;
            for (ItemStack s : produced) {
                if (s != null && !s.isEmpty()) {
                    total += s.getCount();
                }
            }
            return new StockpileDepositResult(0, total, List.of());
        }
        int inserted = 0;
        int overflow = 0;
        List<ItemStack> insertedStacks = new ArrayList<>();
        for (ItemStack raw : produced) {
            if (raw == null || raw.isEmpty()) {
                continue;
            }
            int originalCount = raw.getCount();
            ItemStack remaining = raw.copy();
            for (IItemHandler handler : handlers) {
                if (handler == null) {
                    continue;
                }
                remaining = ItemHandlerHelper.insertItemStacked(handler, remaining, false);
                if (remaining.isEmpty()) {
                    break;
                }
            }
            int kept = originalCount - remaining.getCount();
            if (kept > 0) {
                inserted += kept;
                ItemStack depositedCopy = raw.copy();
                depositedCopy.setCount(kept);
                insertedStacks.add(depositedCopy);
            }
            overflow += remaining.getCount();
        }
        return new StockpileDepositResult(inserted, overflow, insertedStacks);
    }

    public static List<IItemHandler> querySettlementStockpileHandlers(
            ServerLevel level,
            @Nullable UUID settlementId,
            @Nullable BlockPos fallbackAnchor
    ) {
        if (level == null) {
            return List.of();
        }
        Set<BlockPos> anchorCandidates = new LinkedHashSet<>();
        if (settlementId != null && level.getServer() != null) {
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
            zoneData.getById(settlementId).ifPresent(zone -> {
                if (zone.controllerPos() != null) {
                    anchorCandidates.add(zone.controllerPos());
                }
                anchorCandidates.add(zone.charterStonePos());
            });
            CharterSavedData.get(level.getServer()).getById(settlementId).ifPresent(s ->
                    anchorCandidates.add(s.charterStonePos()));
        }
        if (fallbackAnchor != null) {
            anchorCandidates.add(fallbackAnchor);
        }

        List<IItemHandler> collected = new ArrayList<>();
        Set<IItemHandler> seenHandlers = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        Set<BlockPos> scannedContainerPositions = new LinkedHashSet<>();
        for (BlockPos anchor : anchorCandidates) {
            if (anchor == null || !level.isLoaded(anchor)) {
                continue;
            }
            if (level.getBlockEntity(anchor) instanceof ConstructionControllerBlockEntity ctrl) {
                scannedContainerPositions.add(anchor.immutable());
                for (IItemHandler h : ctrl.querySupplyInventories(level)) {
                    if (h != null && seenHandlers.add(h)) {
                        collected.add(h);
                    }
                }
                for (Direction dir : Direction.values()) {
                    scannedContainerPositions.add(anchor.relative(dir).immutable());
                }
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        scannedContainerPositions.add(anchor.offset(dx, 0, dz).immutable());
                    }
                }
                continue;
            } else if (level.getBlockEntity(anchor) instanceof CityPlannerBlockEntity planner) {
                if (scannedContainerPositions.add(anchor.immutable())) {
                    IItemHandler internal = planner.getInternalInventory();
                    if (seenHandlers.add(internal)) {
                        collected.add(internal);
                    }
                }
            }
            for (Direction dir : Direction.values()) {
                BlockPos neighbor = anchor.relative(dir).immutable();
                if (!level.isLoaded(neighbor) || !scannedContainerPositions.add(neighbor)) {
                    continue;
                }
                IItemHandler cap = level.getCapability(Capabilities.ItemHandler.BLOCK, neighbor, dir.getOpposite());
                if (cap != null) {
                    if (seenHandlers.add(cap)) {
                        collected.add(cap);
                    }
                } else if (level.getBlockEntity(neighbor) instanceof Container container) {
                    collected.add(SupplyInventoryService.wrapContainer(container));
                }
            }
        }
        return List.copyOf(collected);
    }

    public static Optional<BlockPos> findHousingBedPos(
            @Nullable BuilderNpcEntity.BlockGridView grid,
            @Nullable BlockPos searchOrigin,
            @Nullable List<ZoneStructureRecord> structures
    ) {
        if (grid != null && searchOrigin != null) {
            for (int r = 0; r <= 12; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                            continue;
                        }
                        for (int dy = -1; dy <= 4; dy++) {
                            BlockPos candidate = searchOrigin.offset(dx, dy, dz);
                            if (grid.isLoaded(candidate)
                                    && grid.getBlockState(candidate).getBlock() instanceof BedBlock) {
                                return Optional.of(candidate.immutable());
                            }
                        }
                    }
                }
            }
        }
        if (structures != null) {
            for (ZoneStructureRecord st : structures) {
                if (st.status() != ZoneStructureStatus.COMPLETED) {
                    continue;
                }
                String path = st.blueprintId().getPath().toLowerCase(Locale.ROOT);
                for (String kw : HOUSING_STRUCTURE_KEYWORDS) {
                    if (path.contains(kw)) {
                        BoundingBox b = st.bounds();
                        BlockPos c = b.getCenter();
                        return Optional.of(new BlockPos(c.getX(), b.minY() + 1, c.getZ()));
                    }
                }
            }
        }
        return Optional.empty();
    }

    public static WorkCycleOutcome executeWorkCycle(
            CitizenProfession profession,
            int cycleIndex,
            boolean housed,
            boolean hasWorkstation,
            @Nullable List<IItemHandler> stockpileHandlers
    ) {
        int morale = computeMorale(housed, hasWorkstation);
        int nextInterval = computeWorkIntervalTicks(morale);
        boolean highMorale = morale >= MORALE_HIGH_THRESHOLD;
        List<ItemStack> produced = produceForProfession(profession, cycleIndex, highMorale);
        StockpileDepositResult deposit = depositToSettlementStockpile(stockpileHandlers, produced);
        return new WorkCycleOutcome(
                deposit.itemsInserted() > 0,
                deposit.itemsInserted(),
                morale,
                nextInterval,
                produced
        );
    }
}
