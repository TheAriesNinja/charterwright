package com.ariesninja.charterwright.item;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.CityPlannerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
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
                || clickedBlock instanceof CityPlannerBlock) {
            return InteractionResult.PASS;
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
                .filter(CivicZoneRecord::paired);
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
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
            SyncBlueprintCatalogPayload payload =
                    SyncBlueprintCatalogPayload.fromCurrentRegistry(getSelection(stack));
            PacketDistributor.sendToPlayer(serverPlayer, payload);
            PacketDistributor.sendToPlayer(serverPlayer, SyncCivicGuiStatePayload.captureForDimension(serverLevel));
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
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
