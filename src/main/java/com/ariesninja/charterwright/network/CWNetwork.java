package com.ariesninja.charterwright.network;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.ai.AiBlueprintGenerator;
import com.ariesninja.charterwright.ai.AiProviderConfig;
import com.ariesninja.charterwright.ai.AiProviderMode;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.blueprint.BlueprintShareCodec;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * NeoForge 1.21.1 CustomPacketPayload registration and server-authoritative handlers.
 */
public final class CWNetwork {

    public static final String PROTOCOL_VERSION = "1";

    private static final AiBlueprintGenerator AI_GENERATOR = new AiBlueprintGenerator();

    @Nullable
    private static volatile SyncBlueprintCatalogPayload lastSyncedCatalog;
    @Nullable
    private static volatile Consumer<SyncBlueprintCatalogPayload> clientCatalogListener;

    public record BookUpdateOutcome(boolean applied, String message, @Nullable BlueprintBookSelection selection) {
        public static BookUpdateOutcome ok(BlueprintBookSelection selection, String message) {
            return new BookUpdateOutcome(true, message, selection);
        }

        public static BookUpdateOutcome fail(String message) {
            return new BookUpdateOutcome(false, message, null);
        }
    }

    private CWNetwork() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(CWNetwork::onRegisterPayloadHandlers);
    }

    public static void onRegisterPayloadHandlers(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(Charterwright.MODID).versioned(PROTOCOL_VERSION);

        registrar.playToClient(
                SyncBlueprintCatalogPayload.TYPE,
                SyncBlueprintCatalogPayload.STREAM_CODEC,
                CWNetwork::handleSyncCatalogClient
        );
        registrar.playToServer(
                UpdateBlueprintBookPayload.TYPE,
                UpdateBlueprintBookPayload.STREAM_CODEC,
                CWNetwork::handleUpdateBookServer
        );
        registrar.playToServer(
                RequestAiBlueprintPayload.TYPE,
                RequestAiBlueprintPayload.STREAM_CODEC,
                CWNetwork::handleRequestAiBlueprintServer
        );
        registrar.playToServer(
                ImportBlueprintPayload.TYPE,
                ImportBlueprintPayload.STREAM_CODEC,
                CWNetwork::handleImportBlueprintServer
        );
    }

    public static void setClientCatalogListener(@Nullable Consumer<SyncBlueprintCatalogPayload> listener) {
        clientCatalogListener = listener;
    }

    @Nullable
    public static SyncBlueprintCatalogPayload getLastSyncedCatalog() {
        return lastSyncedCatalog;
    }

    private static void handleSyncCatalogClient(SyncBlueprintCatalogPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            lastSyncedCatalog = payload;
            Consumer<SyncBlueprintCatalogPayload> listener = clientCatalogListener;
            if (listener != null) {
                listener.accept(payload);
            }
        });
    }

    private static void handleUpdateBookServer(UpdateBlueprintBookPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer serverPlayer)) {
                return;
            }
            BookUpdateOutcome outcome = applyBookUpdate(
                    serverPlayer.getItemInHand(InteractionHand.MAIN_HAND),
                    serverPlayer.getItemInHand(InteractionHand.OFF_HAND),
                    payload.selection()
            );
            if (!outcome.applied()) {
                serverPlayer.sendSystemMessage(Component.literal("[Charterwright] " + outcome.message()));
            }
        });
    }

    /**
     * Validates that the caller holds a {@link BlueprintBookItem} in main or off hand
     * and that the selected blueprint exists in {@link TemplateRegistry} before writing {@code CUSTOM_DATA}.
     */
    public static BookUpdateOutcome applyBookUpdate(
            ItemStack mainHand,
            ItemStack offHand,
            BlueprintBookSelection requested
    ) {
        return applyBookUpdate(
                mainHand,
                offHand,
                requested,
                stack -> stack != null && !stack.isEmpty() && stack.getItem() instanceof BlueprintBookItem
        );
    }

    public static BookUpdateOutcome applyBookUpdate(
            ItemStack mainHand,
            ItemStack offHand,
            BlueprintBookSelection requested,
            Predicate<ItemStack> isValidBookStack
    ) {
        ItemStack heldBook = findHeldBook(mainHand, offHand, isValidBookStack);
        if (heldBook.isEmpty()) {
            return BookUpdateOutcome.fail("Hold an Architect's Blueprint Book in your main or off hand.");
        }
        if (requested == null) {
            return BookUpdateOutcome.fail("Invalid blueprint book selection.");
        }
        ResourceLocation requestedId = requested.selectedBlueprintId();
        Optional<BlueprintDefinition> found = requestedId != null ? TemplateRegistry.get(requestedId) : Optional.empty();
        if (found.isEmpty()) {
            return BookUpdateOutcome.fail("Unknown template ID: " + requestedId);
        }

        BlueprintBookSelection normalized = new BlueprintBookSelection(
                found.get().id(),
                requested.rotationSteps(),
                requested.mirrorMode(),
                requested.terrainPolicy(),
                requested.palette()
        );
        BlueprintBookItem.setSelection(heldBook, normalized);
        return BookUpdateOutcome.ok(normalized, "Updated Architect's Blueprint Book.");
    }

    private static void handleRequestAiBlueprintServer(RequestAiBlueprintPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer serverPlayer)) {
                return;
            }
            ItemStack heldBook = findHeldBook(
                    serverPlayer.getItemInHand(InteractionHand.MAIN_HAND),
                    serverPlayer.getItemInHand(InteractionHand.OFF_HAND)
            );
            if (heldBook.isEmpty()) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Hold an Architect's Blueprint Book to generate an AI blueprint."));
                return;
            }

            AiProviderConfig config = AiProviderConfig.fromServerConfig();
            if (config.mode() == AiProviderMode.DISABLED) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] AI blueprint generation is DISABLED on this server."));
                return;
            }

            String prompt = payload.prompt();
            if (prompt.isBlank()) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Enter a non-empty prompt to generate a blueprint."));
                return;
            }

            serverPlayer.sendSystemMessage(Component.literal(
                    "[Charterwright] Generating AI blueprint (" + config.model() + ")..."));

            MinecraftServer server = serverPlayer.getServer();
            AI_GENERATOR.generateAsync(serverPlayer.getUUID(), prompt, config).whenComplete((result, throwable) -> {
                if (server == null) {
                    return;
                }
                server.execute(() -> {
                    if (serverPlayer.hasDisconnected()) {
                        return;
                    }
                    if (throwable != null) {
                        String msg = throwable.getMessage() != null
                                ? throwable.getMessage()
                                : throwable.getClass().getSimpleName();
                        serverPlayer.sendSystemMessage(Component.literal(
                                "[Charterwright] AI generation failed: " + config.redactSecret(msg)));
                        return;
                    }
                    if (result == null || !result.success() || result.blueprint() == null) {
                        String err = (result != null && result.errorMessage() != null)
                                ? config.redactSecret(result.errorMessage())
                                : "Unknown generation error.";
                        serverPlayer.sendSystemMessage(Component.literal(
                                "[Charterwright] AI generation failed: " + err));
                        return;
                    }

                    BlueprintDefinition compiled = result.blueprint();
                    TemplateRegistry.registerRuntime(compiled);

                    ItemStack currentBook = findHeldBook(
                            serverPlayer.getItemInHand(InteractionHand.MAIN_HAND),
                            serverPlayer.getItemInHand(InteractionHand.OFF_HAND)
                    );
                    BlueprintBookSelection updatedSelection;
                    if (!currentBook.isEmpty()) {
                        updatedSelection = BlueprintBookItem.getSelection(currentBook)
                                .withSelectedBlueprint(compiled.id());
                        BlueprintBookItem.setSelection(currentBook, updatedSelection);
                    } else {
                        updatedSelection = BlueprintBookSelection.DEFAULT.withSelectedBlueprint(compiled.id());
                    }

                    PacketDistributor.sendToPlayer(
                            serverPlayer,
                            SyncBlueprintCatalogPayload.fromCurrentRegistry(updatedSelection)
                    );
                    serverPlayer.sendSystemMessage(Component.literal(
                            "[Charterwright] Generated & selected '" + compiled.displayName()
                                    + "' (" + compiled.id() + ")."));
                });
            });
        });
    }

    private static void handleImportBlueprintServer(ImportBlueprintPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer serverPlayer)) {
                return;
            }
            ItemStack heldBook = findHeldBook(
                    serverPlayer.getItemInHand(InteractionHand.MAIN_HAND),
                    serverPlayer.getItemInHand(InteractionHand.OFF_HAND)
            );
            if (heldBook.isEmpty()) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Hold an Architect's Blueprint Book to import a blueprint."));
                return;
            }
            String shareCode = payload.shareCode();
            if (shareCode.isBlank()) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Paste a valid CW1: share code or Schema v1 JSON first."));
                return;
            }

            ResourceLocation targetId = ResourceLocation.fromNamespaceAndPath(
                    Charterwright.MODID,
                    "shared_" + BlueprintShareCodec.sanitizeBlueprintPathName(payload.name())
            );
            try {
                BlueprintDefinition imported = BlueprintShareCodec.decodeShareCode(targetId, shareCode);
                TemplateRegistry.registerRuntime(imported);

                BlueprintBookSelection updatedSelection = BlueprintBookItem.getSelection(heldBook)
                        .withSelectedBlueprint(imported.id());
                BlueprintBookItem.setSelection(heldBook, updatedSelection);

                PacketDistributor.sendToPlayer(
                        serverPlayer,
                        SyncBlueprintCatalogPayload.fromCurrentRegistry(updatedSelection)
                );
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Imported blueprint '" + imported.displayName()
                                + "' as " + imported.id() + "."));
            } catch (Exception ex) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "[Charterwright] Blueprint import failed: " + ex.getMessage()));
            }
        });
    }

    public static ItemStack findHeldBook(ItemStack mainHand, ItemStack offHand) {
        return findHeldBook(
                mainHand,
                offHand,
                stack -> stack != null && !stack.isEmpty() && stack.getItem() instanceof BlueprintBookItem
        );
    }

    public static ItemStack findHeldBook(
            ItemStack mainHand,
            ItemStack offHand,
            Predicate<ItemStack> isValidBookStack
    ) {
        if (mainHand != null && !mainHand.isEmpty() && isValidBookStack.test(mainHand)) {
            return mainHand;
        }
        if (offHand != null && !offHand.isEmpty() && isValidBookStack.test(offHand)) {
            return offHand;
        }
        return ItemStack.EMPTY;
    }
}
