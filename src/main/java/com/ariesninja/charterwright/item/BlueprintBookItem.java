package com.ariesninja.charterwright.item;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.CityPlannerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.block.GarrisonCommandPostBlock;
import com.ariesninja.charterwright.blueprint.StructureScannerService;
import com.ariesninja.charterwright.engine.ServerHealthMonitor;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.engine.ZoneBuildJobEngine;
import com.ariesninja.charterwright.network.SyncBlueprintCatalogPayload;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Architect's Blueprint Book holding persistent {@link BlueprintBookSelection} settings
 * via {@link DataComponents#CUSTOM_DATA}.
 */
public class BlueprintBookItem extends Item {

    public static final String BOOK_TAG_KEY = "CharterwrightBook";

    public BlueprintBookItem(Properties properties) {
        super(properties);
    }

    public static BlueprintBookSelection getSelection(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return BlueprintBookSelection.DEFAULT;
        }
        CustomData customData = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag root = customData.copyTag();
        if (!root.contains(BOOK_TAG_KEY)) {
            return BlueprintBookSelection.DEFAULT;
        }
        return BlueprintBookSelection.fromTag(root.getCompound(BOOK_TAG_KEY));
    }

    public static void setSelection(ItemStack stack, BlueprintBookSelection selection) {
        Objects.requireNonNull(stack, "stack");
        Objects.requireNonNull(selection, "selection");
        if (stack.isEmpty()) {
            return;
        }
        CompoundTag selectionTag = selection.toTag();
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.put(BOOK_TAG_KEY, selectionTag));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos clickedPos = context.getClickedPos();
        Block clickedBlock = level.getBlockState(clickedPos).getBlock();
        if (clickedBlock instanceof CharterStoneBlock
                || clickedBlock instanceof ConstructionControllerBlock
                || clickedBlock instanceof CityPlannerBlock
                || clickedBlock instanceof GarrisonCommandPostBlock) {
            return InteractionResult.PASS;
        }
        ItemStack heldStack = context.getItemInHand();
        BlueprintBookSelection currentSelection = getSelection(heldStack);
        if (currentSelection.scanMode()) {
            if (level.isClientSide() || !(context.getPlayer() instanceof ServerPlayer serverPlayer)) {
                return InteractionResult.sidedSuccess(level.isClientSide());
            }
            BlueprintBookSelection updated;
            if (serverPlayer.isShiftKeyDown()) {
                updated = currentSelection.withScanCorner2(clickedPos);
            } else if (currentSelection.scanCorner1() != null && currentSelection.scanCorner2() == null) {
                updated = currentSelection.withScanCorner2(clickedPos);
            } else if (currentSelection.scanCorner1() == null && currentSelection.scanCorner2() != null) {
                updated = currentSelection.withScanCorner1(clickedPos);
            } else {
                updated = currentSelection.withScanCorner1(clickedPos).withScanCorner2(null);
            }
            setSelection(heldStack, updated);
            String feedback = formatScanSelectionFeedback(updated);
            serverPlayer.displayClientMessage(Component.literal("[Charterwright] " + feedback), true);
            return InteractionResult.sidedSuccess(false);
        }
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)
                || !(context.getPlayer() instanceof ServerPlayer serverPlayer)
                || serverLevel.getServer() == null) {
            return InteractionResult.PASS;
        }
        if (serverPlayer.isShiftKeyDown()) {
            return InteractionResult.PASS;
        }

        BlockPos anchorPos = clickedPos.above();
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(serverLevel.getServer());
        Optional<CivicZoneRecord> zoneOpt = zoneData.findContainingPos(serverLevel.dimension(), anchorPos)
                .filter(z -> z.paired() || z.controllerPos() != null);
        if (zoneOpt.isEmpty()) {
            // Outside a paired 144x144x144 zone: pass through so use() opens BlueprintBookScreen normally
            return InteractionResult.PASS;
        }

        CivicZoneRecord zone = zoneOpt.get();
        if (!zone.ownerUuid().equals(serverPlayer.getUUID()) && !serverPlayer.hasPermissions(2)) {
            serverPlayer.sendSystemMessage(Component.literal(
                    "[Charterwright] You are not authorized to build inside Civic Core '" + zone.name() + "'."));
            return InteractionResult.FAIL;
        }

        ItemStack stack = context.getItemInHand();
        BlueprintBookSelection selection = getSelection(stack);
        ResourceLocation bpId = selection.selectedBlueprintId();
        Optional<BlueprintDefinition> bpOpt = bpId != null ? TemplateRegistry.get(bpId) : Optional.empty();
        if (bpOpt.isEmpty()) {
            serverPlayer.sendSystemMessage(Component.literal(
                    "[Charterwright] Blueprint '" + bpId + "' is not registered."));
            return InteractionResult.FAIL;
        }

        BlueprintDefinition blueprint = bpOpt.get();
        Direction facing = ConstructionControllerBlockEntity.computeEffectiveFacing(
                serverPlayer.getDirection().getOpposite(), selection.rotationSteps());
        ServerHealthMonitor.ServerLoadSnapshot snapshot = ServerHealthMonitor.sampleServer(serverLevel.getServer());

        ZoneBuildJobEngine.EnqueueResult res = ZoneBuildJobEngine.startZoneBuild(
                zone,
                blueprint,
                anchorPos,
                facing,
                selection.mirrorMode(),
                selection.palette(),
                selection.terrainPolicy(),
                serverPlayer.getAbilities().instabuild,
                StructuralSanitizer.WorldView.fromServerLevel(serverLevel),
                zoneData
        );
        serverPlayer.sendSystemMessage(Component.literal("[Charterwright] " + res.message()));
        if (res.started()) {
            if (snapshot.level() != ServerHealthMonitor.ServerLoadLevel.LOW) {
                ServerHealthMonitor.notifyOverloadIfAllowed(serverPlayer, snapshot);
            }
            PacketDistributor.sendToPlayer(serverPlayer, SyncCivicGuiStatePayload.captureForDimension(serverLevel));
        }
        return InteractionResult.sidedSuccess(false);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand usedHand) {
        ItemStack stack = player.getItemInHand(usedHand);
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer) {
                BlueprintBookSelection next = getSelection(stack).toggleScanMode();
                setSelection(stack, next);
                String modeMsg = next.scanMode()
                        ? "[Charterwright] Blueprint Book: SCAN MODE (Right-click Corner 1 & Corner 2, Shift+Click air for Build Mode)"
                        : "[Charterwright] Blueprint Book: BUILD MODE";
                serverPlayer.displayClientMessage(Component.literal(modeMsg), true);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
            SyncBlueprintCatalogPayload payload =
                    SyncBlueprintCatalogPayload.fromCurrentRegistry(getSelection(stack));
            PacketDistributor.sendToPlayer(serverPlayer, payload);
            PacketDistributor.sendToPlayer(serverPlayer, SyncCivicGuiStatePayload.captureForDimension(serverLevel));
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    public static String formatScanSelectionFeedback(BlueprintBookSelection sel) {
        if (sel.scanCorner1() != null && sel.scanCorner2() == null) {
            return "Scan Corner 1 set to " + sel.scanCorner1().toShortString() + ". Click Corner 2 next.";
        }
        if (sel.scanCorner1() == null && sel.scanCorner2() != null) {
            return "Scan Corner 2 set to " + sel.scanCorner2().toShortString() + ". Click Corner 1 next.";
        }
        var boxOpt = sel.scanBoundingBox();
        if (boxOpt.isPresent()) {
            var box = boxOpt.get();
            String dims = box.getXSpan() + "x" + box.getYSpan() + "x" + box.getZSpan();
            if (!sel.isScanVolumeValid()) {
                return "Scan Box " + dims + " exceeds max " + StructureScannerService.MAX_SCAN_DIM + "^3!";
            }
            return "Scan Box ready (" + dims + "): open Book -> Save Scan or /charterwright scan save <name>";
        }
        return "Scan mode ready.";
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            List<Component> tooltipComponents,
            TooltipFlag tooltipFlag
    ) {
        tooltipComponents.addAll(formatTooltipLines(getSelection(stack)));
        tooltipComponents.add(CWItems.modTagTooltip());
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
    }

    public static List<Component> formatTooltipLines(BlueprintBookSelection selection) {
        BlueprintBookSelection effective = selection != null ? selection : BlueprintBookSelection.DEFAULT;
        if (effective.scanMode()) {
            String c1 = effective.scanCorner1() != null ? effective.scanCorner1().toShortString() : "unset";
            String c2 = effective.scanCorner2() != null ? effective.scanCorner2().toShortString() : "unset";
            return List.of(
                    Component.literal("Mode: SCANNER (C1: " + c1 + " | C2: " + c2 + ")")
                            .withStyle(ChatFormatting.AQUA),
                    Component.literal("Blueprint: " + effective.selectedBlueprintId())
                            .withStyle(ChatFormatting.GOLD),
                    Component.literal("Rotation: " + effective.rotationDegrees() + "° | Mirror: "
                                    + effective.mirrorMode().name())
                            .withStyle(ChatFormatting.GRAY),
                    Component.literal("Terrain Policy: " + effective.terrainPolicy().name()
                                    + " | Palette: " + effective.palette().displayName())
                            .withStyle(ChatFormatting.DARK_GRAY)
            );
        }
        return List.of(
                Component.literal("Blueprint: " + effective.selectedBlueprintId())
                        .withStyle(ChatFormatting.GOLD),
                Component.literal("Rotation: " + effective.rotationDegrees() + "° | Mirror: "
                                + effective.mirrorMode().name())
                        .withStyle(ChatFormatting.GRAY),
                Component.literal("Terrain Policy: " + effective.terrainPolicy().name()
                                + " | Palette: " + effective.palette().displayName())
                        .withStyle(ChatFormatting.DARK_GRAY)
        );
    }
}
