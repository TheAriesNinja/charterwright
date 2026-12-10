package com.ariesninja.charterwright.item;

import com.ariesninja.charterwright.network.SyncBlueprintCatalogPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Objects;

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
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand usedHand) {
        ItemStack stack = player.getItemInHand(usedHand);
        if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer) {
            SyncBlueprintCatalogPayload payload =
                    SyncBlueprintCatalogPayload.fromCurrentRegistry(getSelection(stack));
            PacketDistributor.sendToPlayer(serverPlayer, payload);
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
