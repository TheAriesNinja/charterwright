package com.ariesninja.charterwright.network;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.economy.BlueprintMaterialCalculator;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Lightweight client-sync summary of a registered blueprint template and its survival material list.
 */
public record BlueprintCatalogEntry(
        ResourceLocation id,
        String displayName,
        int width,
        int height,
        int length,
        Map<Item, Integer> materialCounts
) {
    public static final StreamCodec<FriendlyByteBuf, BlueprintCatalogEntry> STREAM_CODEC = StreamCodec.of(
            (buf, entry) -> {
                buf.writeResourceLocation(entry.id());
                buf.writeUtf(entry.displayName(), 256);
                buf.writeVarInt(entry.width());
                buf.writeVarInt(entry.height());
                buf.writeVarInt(entry.length());
                buf.writeVarInt(entry.materialCounts().size());
                for (Map.Entry<Item, Integer> mat : entry.materialCounts().entrySet()) {
                    buf.writeResourceLocation(BuiltInRegistries.ITEM.getKey(mat.getKey()));
                    buf.writeVarInt(mat.getValue());
                }
            },
            buf -> {
                ResourceLocation id = buf.readResourceLocation();
                String displayName = buf.readUtf(256);
                int width = buf.readVarInt();
                int height = buf.readVarInt();
                int length = buf.readVarInt();
                int count = buf.readVarInt();
                Map<Item, Integer> materials = new LinkedHashMap<>(Math.max(0, count));
                for (int i = 0; i < count; i++) {
                    ResourceLocation itemId = buf.readResourceLocation();
                    int qty = buf.readVarInt();
                    BuiltInRegistries.ITEM.getOptional(itemId)
                            .filter(item -> item != Items.AIR && qty > 0)
                            .ifPresent(item -> materials.put(item, qty));
                }
                return new BlueprintCatalogEntry(id, displayName, width, height, length, materials);
            }
    );

    public BlueprintCatalogEntry {
        Objects.requireNonNull(id, "id");
        displayName = displayName != null ? displayName : id.toString();
        width = Math.max(1, width);
        height = Math.max(1, height);
        length = Math.max(1, length);
        Map<Item, Integer> copy = new LinkedHashMap<>();
        if (materialCounts != null) {
            for (Map.Entry<Item, Integer> e : materialCounts.entrySet()) {
                if (e.getKey() != null && e.getKey() != Items.AIR && e.getValue() != null && e.getValue() > 0) {
                    copy.put(e.getKey(), e.getValue());
                }
            }
        }
        materialCounts = Collections.unmodifiableMap(copy);
    }

    public static BlueprintCatalogEntry fromBlueprint(BlueprintDefinition blueprint) {
        Objects.requireNonNull(blueprint, "blueprint");
        return new BlueprintCatalogEntry(
                blueprint.id(),
                blueprint.displayName(),
                blueprint.size().getX(),
                blueprint.size().getY(),
                blueprint.size().getZ(),
                BlueprintMaterialCalculator.calculateRequirements(blueprint)
        );
    }
}
