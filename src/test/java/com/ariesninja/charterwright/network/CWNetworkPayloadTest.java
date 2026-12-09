package com.ariesninja.charterwright.network;

import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CWNetworkPayloadTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void resetTemplates() {
        TemplateRegistry.registerDefaults();
    }

    @Test
    void syncBlueprintCatalogPayloadStreamCodecRoundTripsCleanly() {
        BlueprintBookSelection selection = new BlueprintBookSelection(
                ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter"),
                2,
                MirrorMode.X,
                TerrainPolicy.SURFACE_CLEARING
        );
        SyncBlueprintCatalogPayload original = SyncBlueprintCatalogPayload.fromCurrentRegistry(selection);
        assertFalse(original.entries().isEmpty());
        assertFalse(original.aiEnabled(), "Server config defaults to AI DISABLED");

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        SyncBlueprintCatalogPayload.STREAM_CODEC.encode(buf, original);
        SyncBlueprintCatalogPayload decoded = SyncBlueprintCatalogPayload.STREAM_CODEC.decode(buf);

        assertEquals(original.aiEnabled(), decoded.aiEnabled());
        assertEquals(original.selection(), decoded.selection());
        assertEquals(original.entries().size(), decoded.entries().size());
        BlueprintCatalogEntry firstOrig = original.entries().getFirst();
        BlueprintCatalogEntry firstDec = decoded.entries().getFirst();
        assertEquals(firstOrig.id(), firstDec.id());
        assertEquals(firstOrig.displayName(), firstDec.displayName());
        assertEquals(firstOrig.width(), firstDec.width());
        assertEquals(firstOrig.height(), firstDec.height());
        assertEquals(firstOrig.length(), firstDec.length());
        assertEquals(firstOrig.materialCounts(), firstDec.materialCounts());
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void updateAndRequestAiPayloadsStreamCodecRoundTripAndSanitizePrompt() {
        BlueprintBookSelection selection = new BlueprintBookSelection(
                ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter"),
                1,
                MirrorMode.Z,
                TerrainPolicy.TERRAIN_REPLACEMENT
        );
        UpdateBlueprintBookPayload updateOrig = new UpdateBlueprintBookPayload(selection);

        FriendlyByteBuf updateBuf = new FriendlyByteBuf(Unpooled.buffer());
        UpdateBlueprintBookPayload.STREAM_CODEC.encode(updateBuf, updateOrig);
        UpdateBlueprintBookPayload updateDecoded = UpdateBlueprintBookPayload.STREAM_CODEC.decode(updateBuf);
        assertEquals(updateOrig, updateDecoded);
        assertEquals(0, updateBuf.readableBytes());

        String longControlPrompt = "\n  stone\t blacksmith forge " + "a".repeat(300) + "\r";
        RequestAiBlueprintPayload aiOrig = new RequestAiBlueprintPayload(longControlPrompt);
        assertEquals(RequestAiBlueprintPayload.MAX_PROMPT_LENGTH, aiOrig.prompt().length());
        assertFalse(aiOrig.prompt().contains("\n"));
        assertFalse(aiOrig.prompt().contains("\t"));

        FriendlyByteBuf aiBuf = new FriendlyByteBuf(Unpooled.buffer());
        RequestAiBlueprintPayload.STREAM_CODEC.encode(aiBuf, aiOrig);
        RequestAiBlueprintPayload aiDecoded = RequestAiBlueprintPayload.STREAM_CODEC.decode(aiBuf);
        assertEquals(aiOrig, aiDecoded);
        assertEquals(0, aiBuf.readableBytes());
    }

    @Test
    void applyBookUpdateRequiresHeldBookAndValidRegistryBlueprint() {
        BlueprintBookSelection validSelection = new BlueprintBookSelection(
                ResourceLocation.fromNamespaceAndPath("charterwright", "watchpost_starter"),
                1,
                MirrorMode.X,
                TerrainPolicy.STRICT_AIR_ONLY
        );

        // Non-book item in hand rejected by default BlueprintBookItem check
        ItemStack stick = new ItemStack(Items.STICK);
        CWNetwork.BookUpdateOutcome nonBookFail = CWNetwork.applyBookUpdate(stick, ItemStack.EMPTY, validSelection);
        assertFalse(nonBookFail.applied());
        assertTrue(nonBookFail.message().contains("Blueprint Book"));

        // Unknown blueprint rejected even when book stack predicate matches
        ItemStack offHandBook = new ItemStack(Items.BOOK);
        BlueprintBookSelection bogusSelection = validSelection.withSelectedBlueprint(
                ResourceLocation.fromNamespaceAndPath("charterwright", "non_existent"));
        CWNetwork.BookUpdateOutcome unknownFail = CWNetwork.applyBookUpdate(
                ItemStack.EMPTY, offHandBook, bogusSelection, stack -> stack == offHandBook);
        assertFalse(unknownFail.applied());
        assertTrue(unknownFail.message().contains("Unknown template"));

        // Valid held book in offhand is updated cleanly
        CWNetwork.BookUpdateOutcome success = CWNetwork.applyBookUpdate(
                ItemStack.EMPTY, offHandBook, validSelection, stack -> stack == offHandBook);
        assertTrue(success.applied());
        assertEquals(validSelection, BlueprintBookItem.getSelection(offHandBook));
    }
}
