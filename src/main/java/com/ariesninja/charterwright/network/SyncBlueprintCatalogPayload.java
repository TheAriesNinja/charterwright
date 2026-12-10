package com.ariesninja.charterwright.network;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.ai.AiProviderConfig;
import com.ariesninja.charterwright.ai.AiProviderMode;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Server -> Client packet synchronizing registered blueprint summaries, AI toggle status,
 * and current Architect's Blueprint Book selection. Never includes API credentials.
 */
public record SyncBlueprintCatalogPayload(
        List<BlueprintCatalogEntry> entries,
        boolean aiEnabled,
        BlueprintBookSelection selection
) implements CustomPacketPayload {

    public static final Type<SyncBlueprintCatalogPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "sync_blueprint_catalog"));

    public static final StreamCodec<FriendlyByteBuf, SyncBlueprintCatalogPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeVarInt(payload.entries().size());
                for (BlueprintCatalogEntry entry : payload.entries()) {
                    BlueprintCatalogEntry.STREAM_CODEC.encode(buf, entry);
                }
                buf.writeBoolean(payload.aiEnabled());
                BlueprintBookSelection.STREAM_CODEC.encode(buf, payload.selection());
            },
            buf -> {
                int size = buf.readVarInt();
                List<BlueprintCatalogEntry> entries = new ArrayList<>(Math.max(0, size));
                for (int i = 0; i < size; i++) {
                    entries.add(BlueprintCatalogEntry.STREAM_CODEC.decode(buf));
                }
                boolean aiEnabled = buf.readBoolean();
                BlueprintBookSelection selection = BlueprintBookSelection.STREAM_CODEC.decode(buf);
                return new SyncBlueprintCatalogPayload(entries, aiEnabled, selection);
            }
    );

    public SyncBlueprintCatalogPayload {
        entries = entries == null ? List.of() : List.copyOf(entries);
        selection = selection != null ? selection : BlueprintBookSelection.DEFAULT;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static SyncBlueprintCatalogPayload fromCurrentRegistry(BlueprintBookSelection selection) {
        Objects.requireNonNull(selection, "selection");
        List<BlueprintCatalogEntry> catalog = TemplateRegistry.all().values().stream()
                .filter(bp -> !TemplateRegistry.isCityExclusive(bp))
                .sorted(Comparator.comparing(bp -> bp.id().toString()))
                .map(BlueprintCatalogEntry::fromBlueprint)
                .toList();
        boolean aiEnabled = AiProviderConfig.fromServerConfig().mode() != AiProviderMode.DISABLED;
        return new SyncBlueprintCatalogPayload(catalog, aiEnabled, selection);
    }
}
