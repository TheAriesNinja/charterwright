package com.ariesninja.charterwright.item;

import com.ariesninja.charterwright.registry.CWItems;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;

import java.util.List;
import java.util.function.Supplier;

/**
 * Spawn egg subclass appending the Charterwright Creative search tooltip tag.
 */
public class CharterwrightSpawnEggItem extends DeferredSpawnEggItem {

    public CharterwrightSpawnEggItem(
            Supplier<? extends EntityType<? extends Mob>> type,
            int backgroundColor,
            int highlightColor,
            Item.Properties properties
    ) {
        super(type, backgroundColor, highlightColor, properties);
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            List<Component> tooltipComponents,
            TooltipFlag tooltipFlag
    ) {
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
        tooltipComponents.add(CWItems.modTagTooltip());
    }
}
