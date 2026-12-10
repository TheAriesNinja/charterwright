package com.ariesninja.charterwright;

import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.FoundationMode;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.PlacedBlock;
import com.ariesninja.charterwright.api.TerrainPolicy;
import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.blueprint.BlueprintReloadListener;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.command.ArchitectCommands;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.ExteriorPolishConfig;
import com.ariesninja.charterwright.engine.ExteriorPolishPlanner;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.entity.SettlerActivity;
import com.ariesninja.charterwright.entity.SettlerNpcEntity;
import com.ariesninja.charterwright.entity.SettlerRole;
import com.ariesninja.charterwright.entity.SettlementPopulationCoordinator;
import com.ariesninja.charterwright.entity.WorksiteBuilderCoordinator;
import com.ariesninja.charterwright.entity.goal.SettlerRoutineGoal;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.registry.CWItems;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.settlement.SettlementMobSpawnHandler;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Charterwright v1.3.0 features:
 * 1. Charter Stone tier perks (scale limits, builder caps, hostile spawn suppression, shift upgrade).
 * 2. Themed Resident & Guard NPCs (role mapping, daily routines, patrols, stuck recovery, NBT).
 * 3. Exterior Settlement Polish (streetlamps, nameplate signs, perimeter fencing & gates, config toggles).
 */
class Milestone130FeaturesTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    @AfterEach
    void reset() {
        ActiveReservationTracker.clearAll();
        TemplateRegistry.registerDefaults();
    }

    @Test
    void charterStoneTierPerksScaleCleanlyAndEnforceFootprintBuilderCapsAndSpawnSuppression() {
        // 1. Default progression across all 4 tiers
        assertEquals(1, SettlementTier.OUTPOST.configuredMaxConcurrentBuilders());
        assertEquals(2, SettlementTier.HAMLET.configuredMaxConcurrentBuilders());
        assertEquals(4, SettlementTier.VILLAGE.configuredMaxConcurrentBuilders());
        assertEquals(6, SettlementTier.TOWN.configuredMaxConcurrentBuilders());

        assertEquals(12, SettlementTier.OUTPOST.configuredMaxBlueprintFootprint());
        assertEquals(16, SettlementTier.HAMLET.configuredMaxBlueprintFootprint());
        assertEquals(20, SettlementTier.VILLAGE.configuredMaxBlueprintFootprint());
        assertEquals(24, SettlementTier.TOWN.configuredMaxBlueprintFootprint());

        assertEquals(0.35D, SettlementTier.OUTPOST.configuredHostileSpawnReduction(), 1e-6);
        assertEquals(0.60D, SettlementTier.HAMLET.configuredHostileSpawnReduction(), 1e-6);
        assertEquals(0.85D, SettlementTier.VILLAGE.configuredHostileSpawnReduction(), 1e-6);
        assertEquals(1.00D, SettlementTier.TOWN.configuredHostileSpawnReduction(), 1e-6);

        assertEquals(4, SettlementTier.OUTPOST.configuredMaxResidents());
        assertEquals(8, SettlementTier.HAMLET.configuredMaxResidents());
        assertEquals(14, SettlementTier.VILLAGE.configuredMaxResidents());
        assertEquals(24, SettlementTier.TOWN.configuredMaxResidents());

        // 2. Charter Stone status message + Shift+Right-Click upgrade
        CharterSavedData data = new CharterSavedData();
        UUID owner = UUID.randomUUID();
        UUID outsider = UUID.randomUUID();
        BlockPos stonePos = new BlockPos(0, 64, 0);
        SettlementRecord outpost = SettlementManager.foundSettlement(
                data, "Frontier Keep", owner, Level.OVERWORLD, stonePos).settlement();
        assertNotNull(outpost);

        String status = CharterStoneBlock.formatStatusMessage(outpost);
        assertTrue(status.contains("Frontier Keep"));
        assertTrue(status.contains("OUTPOST"));
        assertTrue(status.contains("Max Builders: 1"));
        assertTrue(status.contains("Max Blueprint: 12x12"));

        assertFalse(CharterStoneBlock.handleShiftUpgrade(data, Level.OVERWORLD, stonePos, outsider).success());
        SettlementRecord hamlet = CharterStoneBlock.handleShiftUpgrade(
                data, Level.OVERWORLD, stonePos, owner).settlement();
        assertNotNull(hamlet);
        assertEquals(SettlementTier.HAMLET, hamlet.tier());

        // 3. Blueprint scale enforcement inside settlement vs unrestricted wilderness
        FakeSanitizerWorld world = new FakeSanitizerWorld();
        BlueprintDefinition oversizedForHamlet = boxBlueprint("grand_manor", 20, 4, 20); // exceeds HAMLET 16x16
        StructuralSanitizer.SanitizationResult rejectedInHamlet = StructuralSanitizer.sanitize(
                world, new BlockPos(-10, 64, -10), oversizedForHamlet, TerrainPolicy.STRICT_AIR_ONLY, owner, data);
        assertFalse(rejectedInHamlet.valid());
        assertTrue(rejectedInHamlet.reason().contains("exceeds Hamlet tier limit (16x16)"));

        // Wilderness allows 20x20 freely
        StructuralSanitizer.SanitizationResult wildernessOk = StructuralSanitizer.sanitize(
                world, new BlockPos(500, 64, 500), oversizedForHamlet, TerrainPolicy.STRICT_AIR_ONLY, owner, data);
        assertTrue(wildernessOk.valid(), () -> "Expected wilderness to allow 20x20: " + wildernessOk.reason());

        // Upgrade HAMLET -> VILLAGE (20x20 allowed!)
        SettlementRecord village = CharterStoneBlock.handleShiftUpgrade(
                data, Level.OVERWORLD, stonePos, owner).settlement();
        assertNotNull(village);
        assertEquals(SettlementTier.VILLAGE, village.tier());

        StructuralSanitizer.SanitizationResult allowedInVillage = StructuralSanitizer.sanitize(
                world, new BlockPos(-10, 64, -10), oversizedForHamlet, TerrainPolicy.STRICT_AIR_ONLY, owner, data);
        assertTrue(allowedInVillage.valid(), () -> "Expected VILLAGE to allow 20x20: " + allowedInVillage.reason());

        // 4. Hostile spawn reduction rules
        assertTrue(SettlementMobSpawnHandler.isEligibleSpawnType(MobSpawnType.NATURAL));
        assertTrue(SettlementMobSpawnHandler.isEligibleSpawnType(MobSpawnType.PATROL));
        assertFalse(SettlementMobSpawnHandler.isEligibleSpawnType(MobSpawnType.SPAWNER));
        assertTrue(SettlementMobSpawnHandler.shouldSuppressHostileSpawn(outpost, 0.10D, true));
        assertFalse(SettlementMobSpawnHandler.shouldSuppressHostileSpawn(outpost, 0.90D, true));
        assertFalse(SettlementMobSpawnHandler.shouldSuppressHostileSpawn(outpost, 0.10D, false));
        SettlementRecord town = CharterStoneBlock.handleShiftUpgrade(
                data, Level.OVERWORLD, stonePos, owner).settlement();
        assertTrue(SettlementMobSpawnHandler.shouldSuppressHostileSpawn(town, 0.9999D, true));

        // 5. Concurrent builder cap enforcement in WorksiteBuilderCoordinator
        UUID job1 = UUID.randomUUID();
        UUID job2 = UUID.randomUUID();
        List<MockBuilder> activeBuilders = new ArrayList<>();
        WorksiteBuilderCoordinator.CoordinatorWorld<MockBuilder> mockCoordinatorWorld =
                new WorksiteBuilderCoordinator.CoordinatorWorld<>() {
                    @Override
                    public List<MockBuilder> findRelevantBuilders(UUID id, BlockPos pos, double idleRadius) {
                        return activeBuilders;
                    }

                    @Override
                    public Optional<BlockPos> findSafeSpawnPos(BlockPos controllerPos) {
                        return Optional.of(controllerPos.above());
                    }

                    @Override
                    public MockBuilder spawnBuilderAt(BlockPos spawnPos) {
                        MockBuilder created = new MockBuilder();
                        activeBuilders.add(created);
                        return created;
                    }

                    @Override
                    public int countActiveBuildersForSettlement(UUID settlementId) {
                        return (int) activeBuilders.stream()
                                .filter(b -> b.assignedJob != null && settlementId.equals(b.settlementId))
                                .count();
                    }
                };

        // OUTPOST allows max 1 concurrent builder -> job1 succeeds, job2 blocked at cap 1
        assertTrue(WorksiteBuilderCoordinator.ensureBuilderAssigned(
                mockCoordinatorWorld, job1, new BlockPos(0, 64, 0), owner, outpost.settlementId(), true, 1).isPresent());
        assertTrue(WorksiteBuilderCoordinator.ensureBuilderAssigned(
                mockCoordinatorWorld, job2, new BlockPos(10, 64, 0), owner, outpost.settlementId(), true, 1).isEmpty());
        // HAMLET cap 2 allows job2
        assertTrue(WorksiteBuilderCoordinator.ensureBuilderAssigned(
                mockCoordinatorWorld, job2, new BlockPos(10, 64, 0), owner, outpost.settlementId(), true, 2).isPresent());
    }

    @Test
    void themedSettlerRolesRoutinesNbtAndRegistryWorkCleanly() throws Exception {
        // 1. Verify registry holders + Brigadier resident command
        assertEquals(
                ResourceLocation.fromNamespaceAndPath("charterwright", "settler_npc"),
                CWEntities.SETTLER_NPC.getId()
        );
        assertEquals(
                ResourceLocation.fromNamespaceAndPath("charterwright", "settler_npc_spawn_egg"),
                CWItems.SETTLER_NPC_SPAWN_EGG.getId()
        );
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        ArchitectCommands.register(dispatcher);
        assertNotNull(dispatcher.getRoot().getChild("charterwright").getChild("resident"));
        assertNotNull(dispatcher.getRoot().getChild("charterwright").getChild("resident").getChild("list"));

        // 2. Role mapping across all 20 built-in blueprints
        BlueprintReloadListener loader = new BlueprintReloadListener(BuiltInRegistries.BLOCK.asLookup());
        Map<String, SettlerRole> expectedMapping = Map.ofEntries(
                Map.entry("watchpost_starter", SettlerRole.GUARD),
                Map.entry("guard_tower", SettlerRole.GUARD),
                Map.entry("gatehouse_fort", SettlerRole.GUARD),
                Map.entry("barracks_hall", SettlerRole.GUARD),
                Map.entry("castle_keep", SettlerRole.GUARD),
                Map.entry("blacksmith_forge", SettlerRole.BLACKSMITH),
                Map.entry("tavern_inn", SettlerRole.INNKEEPER),
                Map.entry("bakery_mill", SettlerRole.BAKER),
                Map.entry("farmhouse_barn", SettlerRole.FARMER),
                Map.entry("granary_silo", SettlerRole.FARMER),
                Map.entry("stables_yard", SettlerRole.FARMER),
                Map.entry("market_hall", SettlerRole.MERCHANT),
                Map.entry("storage_shed", SettlerRole.MERCHANT),
                Map.entry("apothecary_shop", SettlerRole.APOTHECARY),
                Map.entry("library_archive", SettlerRole.SCHOLAR),
                Map.entry("chapel_stone", SettlerRole.SCHOLAR),
                Map.entry("guildhall_manor", SettlerRole.SCHOLAR),
                Map.entry("woodcutter_shack", SettlerRole.WOODCUTTER),
                Map.entry("hunter_cabin", SettlerRole.HUNTER),
                Map.entry("cottage_oak", SettlerRole.VILLAGER)
        );
        Map<ResourceLocation, JsonElement> map = new LinkedHashMap<>();
        for (String name : expectedMapping.keySet()) {
            try (InputStream is = getClass().getClassLoader()
                    .getResourceAsStream("data/charterwright/charterwright_templates/" + name + ".json")) {
                assertNotNull(is, "Missing built-in template: " + name);
                map.put(ResourceLocation.fromNamespaceAndPath("charterwright", name),
                        JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)));
            }
        }
        loader.loadFromJsonMap(map);
        for (Map.Entry<String, SettlerRole> e : expectedMapping.entrySet()) {
            BlueprintDefinition bp = TemplateRegistry.get(
                    ResourceLocation.fromNamespaceAndPath("charterwright", e.getKey())).orElseThrow();
            assertEquals(e.getValue(), SettlerRole.resolveForBlueprint(bp),
                    "Unexpected SettlerRole for " + e.getKey());
        }

        // Large keep spawns 2 guards; guildhall spawns scholar + guard
        BlueprintDefinition keepBp = TemplateRegistry.get(
                ResourceLocation.fromNamespaceAndPath("charterwright", "castle_keep")).orElseThrow();
        assertEquals(List.of(SettlerRole.GUARD, SettlerRole.GUARD), SettlerRole.recommendedSpawnRoles(keepBp));
        BlueprintDefinition guildBp = TemplateRegistry.get(
                ResourceLocation.fromNamespaceAndPath("charterwright", "guildhall_manor")).orElseThrow();
        assertEquals(List.of(SettlerRole.SCHOLAR, SettlerRole.GUARD), SettlerRole.recommendedSpawnRoles(guildBp));

        // 3. Tier resident cap math
        assertEquals(1, SettlementPopulationCoordinator.computeAllowedSpawnCount(2, 3, 4));
        assertEquals(0, SettlementPopulationCoordinator.computeAllowedSpawnCount(2, 4, 4));

        // 4. Point extraction from completed forge blocks
        BlockPos buildOrigin = new BlockPos(10, 64, 10);
        BoundingBox forgeBounds = new BoundingBox(10, 64, 10, 14, 67, 14);
        List<PlacedBlock> forgeBlocks = List.of(
                new PlacedBlock(new BlockPos(2, 1, 2), Blocks.BLAST_FURNACE.defaultBlockState()),
                new PlacedBlock(new BlockPos(1, 1, 3),
                        Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.HEAD)),
                new PlacedBlock(new BlockPos(2, 2, 1), Blocks.LANTERN.defaultBlockState())
        );
        SettlementPopulationCoordinator.BuildingPoints pts = SettlementPopulationCoordinator.extractPoints(
                buildOrigin, forgeBounds, Direction.NORTH, forgeBlocks);
        assertEquals(new BlockPos(12, 64, 9), pts.homePos());
        assertEquals(new BlockPos(12, 65, 12), pts.workstationPos());
        assertEquals(new BlockPos(11, 65, 13), pts.bedPos());
        assertEquals(new BlockPos(12, 66, 11), pts.litGatherPos());
        assertEquals(5, pts.patrolWaypoints().size());

        // 5. Daily routine schedule (work -> socialize -> rest) & Guard patrol + stuck recovery
        var workDir = SettlerRoutineGoal.resolveRoutine(
                SettlerRole.BLACKSMITH, pts.homePos(), pts.workstationPos(), pts.litGatherPos(),
                pts.bedPos(), pts.patrolWaypoints(), 0, 3000L);
        assertEquals(SettlerActivity.WORKING, workDir.activity());
        assertEquals(pts.workstationPos(), workDir.targetPos());

        var socialDir = SettlerRoutineGoal.resolveRoutine(
                SettlerRole.BLACKSMITH, pts.homePos(), pts.workstationPos(), pts.litGatherPos(),
                pts.bedPos(), pts.patrolWaypoints(), 0, 12200L);
        assertEquals(SettlerActivity.SOCIALIZING, socialDir.activity());
        assertEquals(pts.litGatherPos(), socialDir.targetPos());

        var restDir = SettlerRoutineGoal.resolveRoutine(
                SettlerRole.BLACKSMITH, pts.homePos(), pts.workstationPos(), pts.litGatherPos(),
                pts.bedPos(), pts.patrolWaypoints(), 0, 18000L);
        assertEquals(SettlerActivity.RESTING, restDir.activity());
        assertEquals(pts.bedPos(), restDir.targetPos());

        var guardDir = SettlerRoutineGoal.resolveRoutine(
                SettlerRole.GUARD, pts.homePos(), null, pts.litGatherPos(),
                null, pts.patrolWaypoints(), 2, 18000L);
        assertEquals(SettlerActivity.PATROLLING, guardDir.activity());
        assertEquals(pts.patrolWaypoints().get(2), guardDir.targetPos());

        // Guard stuck recovery nudges at 40 ticks & advances patrol index at 100 ticks
        int[] patrolIdx = new int[]{0};
        int[] stuckTicks = new int[]{0};
        int[] nudges = new int[]{0};
        SettlerActivity[] actState = new SettlerActivity[]{SettlerActivity.IDLE};
        SettlerRoutineGoal.SettlerActor fakeGuard = new SettlerRoutineGoal.SettlerActor() {
            @Override public SettlerRole getRole() { return SettlerRole.GUARD; }
            @Override public SettlerActivity getActivity() { return actState[0]; }
            @Override public void setActivity(SettlerActivity activity) { actState[0] = activity; }
            @Override public BlockPos getHomePos() { return pts.homePos(); }
            @Override public BlockPos getBedPos() { return null; }
            @Override public BlockPos getWorkstationPos() { return null; }
            @Override public BlockPos getLitGatherPos() { return pts.litGatherPos(); }
            @Override public List<BlockPos> getPatrolWaypoints() { return pts.patrolWaypoints(); }
            @Override public int getPatrolIndex() { return patrolIdx[0]; }
            @Override public void setPatrolIndex(int index) { patrolIdx[0] = index; }
            @Override public Vec3 getPosition() { return new Vec3(0.5D, 64.0D, 0.5D); }
            @Override public long getDayTime() { return 6000L; }
            @Override public boolean hasActiveCombatTarget() { return false; }
            @Override public void moveTo(BlockPos target, double speedModifier) {}
            @Override public void stopNavigation() {}
            @Override public void lookAt(BlockPos target) {}
            @Override public void swingWorkHand() {}
            @Override public void nudgeToward(BlockPos target) { nudges[0]++; }
            @Override public int getStuckTicks() { return stuckTicks[0]; }
            @Override public void setStuckTicks(int ticks) { stuckTicks[0] = ticks; }
        };
        SettlerRoutineGoal goal = new SettlerRoutineGoal(fakeGuard, 0.85D);
        goal.start();
        for (int i = 0; i < 40; i++) {
            goal.tick();
        }
        assertEquals(1, nudges[0]);
        for (int i = 0; i < 60; i++) {
            goal.tick();
        }
        assertEquals(1, patrolIdx[0], "Guard should advance patrol waypoint after max stuck timeout");

        // 6. SettlerNpcData NBT serialization round-trip
        SettlerNpcEntity.SettlerNpcData npcData = new SettlerNpcEntity.SettlerNpcData();
        npcData.setRole(SettlerRole.BLACKSMITH);
        npcData.setActivity(SettlerActivity.WORKING);
        UUID sId = UUID.randomUUID();
        UUID jId = UUID.randomUUID();
        npcData.setSettlementId(sId);
        npcData.setSourceJobId(jId);
        npcData.setHomePos(pts.homePos());
        npcData.setWorkstationPos(pts.workstationPos());
        npcData.setBedPos(pts.bedPos());
        npcData.setLitGatherPos(pts.litGatherPos());
        npcData.setPatrolWaypoints(pts.patrolWaypoints());
        npcData.setPatrolIndex(3);

        CompoundTag tag = new CompoundTag();
        npcData.writeToNbt(tag);
        SettlerNpcEntity.SettlerNpcData reloaded = new SettlerNpcEntity.SettlerNpcData();
        reloaded.readFromNbt(tag);
        assertEquals(SettlerRole.BLACKSMITH, reloaded.getRole());
        assertEquals(SettlerActivity.WORKING, reloaded.getActivity());
        assertEquals(sId, reloaded.getSettlementId());
        assertEquals(jId, reloaded.getSourceJobId());
        assertEquals(pts.workstationPos(), reloaded.getWorkstationPos());
        assertEquals(pts.patrolWaypoints(), reloaded.getPatrolWaypoints());
        assertEquals(3, reloaded.getPatrolIndex());
    }

    @Test
    void exteriorPolishPlannerPlacesStreetlampsNameplateFencingAndHonorsToggles() {
        FakePolishWorld world = new FakePolishWorld();
        BoundingBox bounds = new BoundingBox(10, 64, 10, 16, 68, 16);
        BlockPos controllerPos = new BlockPos(13, 64, 9);
        world.solidFloorY = 63;

        ExteriorPolishPlanner.PolishPlan plan = ExteriorPolishPlanner.planPolish(
                world,
                bounds,
                controllerPos,
                Direction.NORTH,
                RegionalPalette.SPRUCE_DEEPSLATE,
                "Blacksmith Forge",
                "hamlet",
                ExteriorPolishConfig.defaults(),
                null
        );

        assertFalse(plan.isEmpty());
        assertNotNull(plan.nameplate());
        assertEquals(Blocks.SPRUCE_SIGN, plan.nameplate().state().getBlock());
        assertEquals(8, plan.nameplate().state().getValue(StandingSignBlock.ROTATION));
        assertTrue(plan.nameplate().lines().get(0).contains("Blacksmith"));
        assertTrue(plan.nameplate().lines().get(2).contains("[Hamlet]"));

        // Ensure controllerPos itself is never overwritten
        assertFalse(plan.nameplate().pos().equals(controllerPos));
        assertTrue(plan.blocks().stream().noneMatch(p -> p.pos().equals(controllerPos)));

        // Streetlamps (two 4-block posts topped with standing lanterns) + Fence Gate facing NORTH
        long lanterns = plan.blocks().stream()
                .filter(p -> p.state().getBlock() instanceof LanternBlock)
                .count();
        long fenceGates = plan.blocks().stream()
                .filter(p -> p.state().getBlock() instanceof FenceGateBlock
                        && p.state().getValue(FenceGateBlock.FACING) == Direction.NORTH)
                .count();
        long spruceFences = plan.blocks().stream()
                .filter(p -> p.state().is(Blocks.SPRUCE_FENCE))
                .count();
        assertEquals(2, lanterns);
        assertEquals(1, fenceGates);
        assertTrue(spruceFences >= 20);

        // Disabled config emits empty plan
        assertTrue(ExteriorPolishPlanner.planPolish(
                world, bounds, controllerPos, Direction.NORTH,
                RegionalPalette.DEFAULT, "Test", "outpost",
                ExteriorPolishConfig.disabled(), null
        ).isEmpty());

        // Individual toggles work independently (e.g. nameplate only)
        ExteriorPolishPlanner.PolishPlan signOnly = ExteriorPolishPlanner.planPolish(
                world, bounds, controllerPos, Direction.EAST,
                RegionalPalette.BIRCH_SANDSTONE, "Cottage", "outpost",
                new ExteriorPolishConfig(true, false, true, false), null
        );
        assertTrue(signOnly.blocks().isEmpty());
        assertNotNull(signOnly.nameplate());
        assertEquals(Blocks.BIRCH_SIGN, signOnly.nameplate().state().getBlock());
        assertEquals(12, signOnly.nameplate().state().getValue(StandingSignBlock.ROTATION));

        // Settlement XZ bounds clamping prevents placing perimeter fences outside claimed borders
        BoundingBox tightSettlement = new BoundingBox(9, -64, 9, 17, 319, 17);
        ExteriorPolishPlanner.PolishPlan clamped = ExteriorPolishPlanner.planPolish(
                world, bounds, controllerPos, Direction.NORTH,
                RegionalPalette.DARK_OAK_STONE_BRICK, "Hall", "village",
                ExteriorPolishConfig.defaults(), tightSettlement
        );
        for (ExteriorPolishPlanner.PolishPlacement p : clamped.blocks()) {
            assertTrue(p.pos().getX() >= tightSettlement.minX() && p.pos().getX() <= tightSettlement.maxX());
            assertTrue(p.pos().getZ() >= tightSettlement.minZ() && p.pos().getZ() <= tightSettlement.maxZ());
        }
    }

    private static BlueprintDefinition boxBlueprint(String path, int width, int height, int length) {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                for (int z = 0; z < length; z++) {
                    blocks.put(new BlockPos(x, y, z), Blocks.COBBLESTONE.defaultBlockState());
                }
            }
        }
        return new BlueprintDefinition(
                ResourceLocation.fromNamespaceAndPath("charterwright", path),
                path,
                "test",
                new Vec3i(width, height, length),
                BlockPos.ZERO,
                Direction.NORTH,
                TerrainPolicy.STRICT_AIR_ONLY,
                FoundationMode.NONE,
                blocks,
                Map.of()
        );
    }

    private static final class MockBuilder implements WorksiteBuilderCoordinator.BuilderHandle {
        @Nullable UUID assignedJob;
        @Nullable UUID settlementId;

        @Override
        public boolean isAssignedTo(UUID jobId) {
            return jobId.equals(assignedJob);
        }

        @Override
        public boolean isIdleAndUnassigned() {
            return assignedJob == null;
        }

        @Override
        public Vec3 position() {
            return Vec3.ZERO;
        }

        @Override
        public void assignToWorksite(UUID jobId, BlockPos controllerPos, @Nullable UUID ownerUuid, @Nullable UUID settlementId) {
            this.assignedJob = jobId;
            this.settlementId = settlementId;
        }

        @Override
        public void clearWorksiteAssignment() {
            this.assignedJob = null;
        }

        @Override
        public void dismiss() {
            this.assignedJob = null;
        }
    }

    private static final class FakeSanitizerWorld implements StructuralSanitizer.WorldView {
        @Override public ResourceKey<Level> dimension() { return Level.OVERWORLD; }
        @Override public int getMinBuildHeight() { return -64; }
        @Override public int getMaxBuildHeight() { return 320; }
        @Override public boolean isInWorldBounds(BlockPos pos) { return pos.getY() >= -64 && pos.getY() < 320; }
        @Override public boolean isWithinWorldBorder(BoundingBox box) { return true; }
        @Override public boolean hasChunksAt(BoundingBox box) { return true; }
        @Override public BlockState getBlockState(BlockPos pos) { return Blocks.AIR.defaultBlockState(); }
        @Override public boolean hasBlockEntity(BlockPos pos) { return false; }
    }

    private static final class FakePolishWorld implements ExteriorPolishPlanner.PolishWorldView {
        final Map<BlockPos, BlockState> overrides = new HashMap<>();
        int solidFloorY = 63;

        @Override public boolean isLoaded(BlockPos pos) { return true; }
        @Override public boolean isInWorldBounds(BlockPos pos) { return pos.getY() >= -64 && pos.getY() < 320; }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            if (overrides.containsKey(pos)) {
                return overrides.get(pos);
            }
            return pos.getY() <= solidFloorY ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.AIR.defaultBlockState();
        }

        @Override public boolean hasBlockEntity(BlockPos pos) { return getBlockState(pos).hasBlockEntity(); }
    }
}
