package com.ariesninja.charterwright.entity;

import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.registry.CWItems;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BuilderNpcEntityTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void builderDataNbtRoundTripPreservesAllFieldsAndResetsTransientStuckTicks() {
        BuilderNpcEntity.BuilderNpcData original = new BuilderNpcEntity.BuilderNpcData();
        UUID jobId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID settlementId = UUID.randomUUID();
        BlockPos controllerPos = new BlockPos(24, 65, -18);

        original.assignToWorksite(jobId, controllerPos, ownerId, settlementId);
        original.setBuilderState(BuilderState.WAITING_FOR_RESOURCES);
        original.setStuckTicks(15);

        CompoundTag tag = new CompoundTag();
        original.writeToNbt(tag);

        BuilderNpcEntity.BuilderNpcData reloaded = new BuilderNpcEntity.BuilderNpcData();
        reloaded.setStuckTicks(99);
        reloaded.readFromNbt(tag);

        assertEquals(jobId, reloaded.getAssignedJobId());
        assertEquals(controllerPos, reloaded.getAssignedControllerPos());
        assertEquals(ownerId, reloaded.getOwnerUuid());
        assertEquals(settlementId, reloaded.getSettlementId());
        assertEquals(BuilderState.WAITING_FOR_RESOURCES, reloaded.getBuilderState());
        assertEquals(0, reloaded.getStuckTicks(), "Transient stuckTicks must reset on NBT load");
        assertTrue(reloaded.isAssignedTo(jobId));

        // Verify optional fields (settlementId, assignedControllerPos) handle omission gracefully
        CompoundTag sparseTag = new CompoundTag();
        BuilderNpcEntity.BuilderNpcData sparse = new BuilderNpcEntity.BuilderNpcData();
        sparse.readFromNbt(sparseTag);
        assertNull(sparse.getAssignedJobId());
        assertNull(sparse.getAssignedControllerPos());
        assertNull(sparse.getOwnerUuid());
        assertNull(sparse.getSettlementId());
        assertEquals(BuilderState.IDLE, sparse.getBuilderState());
    }

    @Test
    void worksiteAssignmentClearingStatusFormattingAndPersistenceRules() {
        BuilderNpcEntity.BuilderNpcData data = new BuilderNpcEntity.BuilderNpcData();
        assertEquals(BuilderState.IDLE, data.getBuilderState());
        assertFalse(data.isAssignedTo(UUID.randomUUID()));
        assertTrue(data.formatStatusMessage().contains("Unassigned"));
        assertTrue(data.formatStatusMessage().contains("IDLE"));

        UUID jobId = UUID.randomUUID();
        UUID otherJobId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        BlockPos pos = new BlockPos(12, 70, -4);

        data.assignToWorksite(jobId, pos, ownerId, null);
        assertEquals(BuilderState.MOVING_TO_SITE, data.getBuilderState());
        assertTrue(data.isAssignedTo(jobId));
        assertFalse(data.isAssignedTo(otherJobId));
        assertEquals(pos, data.getAssignedControllerPos());
        assertEquals(ownerId, data.getOwnerUuid());
        assertNull(data.getSettlementId());
        assertTrue(data.formatStatusMessage().contains("MOVING_TO_SITE"));
        assertTrue(data.formatStatusMessage().contains("12, 70, -4"));

        data.clearWorksiteAssignment();
        assertEquals(BuilderState.IDLE, data.getBuilderState());
        assertNull(data.getAssignedJobId());
        assertNull(data.getAssignedControllerPos());
        assertNull(data.getOwnerUuid());
        assertNull(data.getSettlementId());
        assertFalse(data.isAssignedTo(jobId));

        assertFalse(BuilderNpcEntity.shouldRemoveWhenFarAway(1000.0D),
                "Active builders must remain persistent even when far from players");
        assertTrue(PathfinderMob.class.isAssignableFrom(BuilderNpcEntity.class));
    }

    @Test
    void attributesRegistryHoldersAndSpawnEggAssetsAreValid() throws Exception {
        AttributeSupplier supplier = BuilderNpcEntity.createAttributes().build();
        assertEquals(20.0D, supplier.getBaseValue(Attributes.MAX_HEALTH), 1e-6);
        assertEquals(0.30D, supplier.getBaseValue(Attributes.MOVEMENT_SPEED), 1e-6);
        assertEquals(32.0D, supplier.getBaseValue(Attributes.FOLLOW_RANGE), 1e-6);

        assertEquals(
                ResourceLocation.fromNamespaceAndPath("charterwright", "builder_npc"),
                CWEntities.BUILDER_NPC.getId()
        );
        assertEquals(
                ResourceLocation.fromNamespaceAndPath("charterwright", "builder_npc_spawn_egg"),
                CWItems.BUILDER_NPC_SPAWN_EGG.getId()
        );

        try (InputStream modelStream = getClass().getClassLoader()
                .getResourceAsStream("assets/charterwright/models/item/builder_npc_spawn_egg.json")) {
            assertNotNull(modelStream, "Missing builder_npc_spawn_egg item model");
            JsonObject model = JsonParser.parseReader(new InputStreamReader(modelStream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertEquals("minecraft:item/template_spawn_egg", model.get("parent").getAsString());
        }

        try (InputStream langStream = getClass().getClassLoader()
                .getResourceAsStream("assets/charterwright/lang/en_us.json")) {
            assertNotNull(langStream, "Missing en_us.json");
            JsonObject lang = JsonParser.parseReader(new InputStreamReader(langStream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertTrue(lang.has("entity.charterwright.builder_npc"));
            assertTrue(lang.has("item.charterwright.builder_npc_spawn_egg"));
        }
    }
}
