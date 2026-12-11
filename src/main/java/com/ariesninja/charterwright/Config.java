package com.ariesninja.charterwright;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.ariesninja.charterwright.ai.AiProviderConfig;
import com.ariesninja.charterwright.ai.AiProviderMode;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.engine.ExteriorPolishConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

// An example config class. This is not required, but it's a good idea to have one to keep your config organized.
// Demonstrates how to use Neo's config APIs
public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue LOG_DIRT_BLOCK = BUILDER
            .comment("Whether to log the dirt block on common setup")
            .define("logDirtBlock", true);

    public static final ModConfigSpec.IntValue MAGIC_NUMBER = BUILDER
            .comment("A magic number")
            .defineInRange("magicNumber", 42, 0, Integer.MAX_VALUE);

    public static final ModConfigSpec.ConfigValue<String> MAGIC_NUMBER_INTRODUCTION = BUILDER
            .comment("What you want the introduction message to be for the magic number")
            .define("magicNumberIntroduction", "The magic number is... ");

    // a list of strings that are treated as resource locations for items
    public static final ModConfigSpec.ConfigValue<List<? extends String>> ITEM_STRINGS = BUILDER
            .comment("A list of items to log on common setup.")
            .defineListAllowEmpty("items", List.of("minecraft:iron_ingot"), () -> "", Config::validateItemName);

    static final ModConfigSpec SPEC = BUILDER.build();

    private static final ModConfigSpec.Builder SERVER_BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.EnumValue<AiProviderMode> AI_MODE;
    public static final ModConfigSpec.ConfigValue<String> AI_BASE_URL;
    public static final ModConfigSpec.ConfigValue<String> AI_MODEL;
    public static final ModConfigSpec.ConfigValue<String> AI_API_KEY;
    public static final ModConfigSpec.IntValue AI_REQUEST_TIMEOUT_SECONDS;
    public static final ModConfigSpec.IntValue AI_MAX_CONCURRENT_REQUESTS;
    public static final ModConfigSpec.IntValue AI_PER_PLAYER_COOLDOWN_SECONDS;
    public static final ModConfigSpec.IntValue AI_MAX_FOOTPRINT_WIDTH;
    public static final ModConfigSpec.IntValue AI_MAX_FOOTPRINT_LENGTH;
    public static final ModConfigSpec.IntValue AI_MAX_FLOORS;
    public static final ModConfigSpec.BooleanValue AI_ALLOW_LOCAL_LAN;

    public static final ModConfigSpec.IntValue SETTLEMENT_OUTPOST_WIDTH;
    public static final ModConfigSpec.IntValue SETTLEMENT_HAMLET_WIDTH;
    public static final ModConfigSpec.IntValue SETTLEMENT_VILLAGE_WIDTH;
    public static final ModConfigSpec.IntValue SETTLEMENT_TOWN_WIDTH;
    public static final ModConfigSpec.IntValue SETTLEMENT_MAX_PER_PLAYER;

    public static final ModConfigSpec.BooleanValue SETTLEMENT_ENFORCE_TIER_BLUEPRINT_SCALE;
    public static final ModConfigSpec.BooleanValue SETTLEMENT_ENABLE_HOSTILE_SPAWN_REDUCTION;
    public static final ModConfigSpec.IntValue SETTLEMENT_OUTPOST_MAX_BUILDERS;
    public static final ModConfigSpec.IntValue SETTLEMENT_HAMLET_MAX_BUILDERS;
    public static final ModConfigSpec.IntValue SETTLEMENT_VILLAGE_MAX_BUILDERS;
    public static final ModConfigSpec.IntValue SETTLEMENT_TOWN_MAX_BUILDERS;
    public static final ModConfigSpec.IntValue SETTLEMENT_OUTPOST_MAX_BLUEPRINT_SIZE;
    public static final ModConfigSpec.IntValue SETTLEMENT_HAMLET_MAX_BLUEPRINT_SIZE;
    public static final ModConfigSpec.IntValue SETTLEMENT_VILLAGE_MAX_BLUEPRINT_SIZE;
    public static final ModConfigSpec.IntValue SETTLEMENT_TOWN_MAX_BLUEPRINT_SIZE;
    public static final ModConfigSpec.DoubleValue SETTLEMENT_OUTPOST_HOSTILE_SPAWN_REDUCTION;
    public static final ModConfigSpec.DoubleValue SETTLEMENT_HAMLET_HOSTILE_SPAWN_REDUCTION;
    public static final ModConfigSpec.DoubleValue SETTLEMENT_VILLAGE_HOSTILE_SPAWN_REDUCTION;
    public static final ModConfigSpec.DoubleValue SETTLEMENT_TOWN_HOSTILE_SPAWN_REDUCTION;
    public static final ModConfigSpec.IntValue SETTLEMENT_OUTPOST_MAX_RESIDENTS;
    public static final ModConfigSpec.IntValue SETTLEMENT_HAMLET_MAX_RESIDENTS;
    public static final ModConfigSpec.IntValue SETTLEMENT_VILLAGE_MAX_RESIDENTS;
    public static final ModConfigSpec.IntValue SETTLEMENT_TOWN_MAX_RESIDENTS;

    public static final ModConfigSpec.BooleanValue SETTLERS_AUTO_SPAWN_ON_COMPLETION;

    public static final ModConfigSpec.BooleanValue POLISH_ENABLE_EXTERIOR;
    public static final ModConfigSpec.BooleanValue POLISH_ENABLE_STREETLAMP_POSTS;
    public static final ModConfigSpec.BooleanValue POLISH_ENABLE_BUILDING_NAMEPLATE;
    public static final ModConfigSpec.BooleanValue POLISH_ENABLE_PERIMETER_FENCING;

    public static final ModConfigSpec.IntValue CITY_BLOCKS_PER_TICK;
    public static final ModConfigSpec.IntValue CITY_MAX_CONCURRENT_BUILDERS;
    public static final ModConfigSpec.IntValue CITY_DEFAULT_ROAD_WIDTH;
    public static final ModConfigSpec.IntValue CITY_LOT_SPACING;
    public static final ModConfigSpec.ConfigValue<String> CITY_AI_THEME_MODEL;

    public static final ModConfigSpec.IntValue CONSTRUCTION_BLOCKS_PER_TICK;
    public static final ModConfigSpec.IntValue CONSTRUCTION_MAX_CONCURRENT_JOBS;
    public static final ModConfigSpec.BooleanValue CONSTRUCTION_AUTO_CLEAR_TERRAIN;
    public static final ModConfigSpec.IntValue CONSTRUCTION_MAX_FOUNDATION_FILL_DEPTH;
    public static final ModConfigSpec.ConfigValue<String> CONSTRUCTION_FOUNDATION_FILL_BLOCK;

    public static final ModConfigSpec.BooleanValue BUILDER_AUTO_SPAWN_FOR_WORKSITES;
    public static final ModConfigSpec.BooleanValue BUILDER_DISMISS_ON_COMPLETION;
    public static final ModConfigSpec.IntValue BUILDER_MAX_VISIBLE;

    public static final ModConfigSpec.BooleanValue GUARDS_ENABLE_AUTO_SETTLEMENT;
    public static final ModConfigSpec.IntValue GUARDS_RESPAWN_SECONDS;

    public static final ModConfigSpec.BooleanValue CITIZENS_ENABLE_AUTO_SETTLEMENT;
    public static final ModConfigSpec.IntValue CITIZENS_RESPAWN_SECONDS;

    public static final ModConfigSpec.BooleanValue LEADERS_ENABLE_AUTO_SETTLEMENT;
    public static final ModConfigSpec.IntValue LEADERS_RESPAWN_SECONDS;

    public static final ModConfigSpec.BooleanValue PERF_ENABLE_OVERLOAD_WARNINGS;
    public static final ModConfigSpec.BooleanValue PERF_ENABLE_AUTO_THROTTLING;
    public static final ModConfigSpec.DoubleValue PERF_WARNING_MSPT_THRESHOLD;
    public static final ModConfigSpec.DoubleValue PERF_CRITICAL_MSPT_THRESHOLD;
    public static final ModConfigSpec.IntValue PERF_MAX_TOTAL_QUEUED_BLOCKS;

    public static final ModConfigSpec.BooleanValue RAIDS_ENABLED;
    public static final ModConfigSpec.BooleanValue RAIDS_ALLOW_OUTPOST_SCHEDULED;
    public static final ModConfigSpec.IntValue RAIDS_INTERVAL_MINUTES;
    public static final ModConfigSpec.IntValue RAIDS_WARNING_SECONDS;
    public static final ModConfigSpec.IntValue RAIDS_MAX_DURATION_SECONDS;
    public static final ModConfigSpec.BooleanValue RAIDS_AUTO_REPAIR_AFTER_RAID;

    static {
        SERVER_BUILDER.comment("AI architectural planner settings (server-side only)").push("ai");
        AI_MODE = SERVER_BUILDER
                .comment("AI provider mode: DISABLED, OPENAI_COMPATIBLE, or OLLAMA")
                .defineEnum("mode", AiProviderConfig.DEFAULT_MODE);
        AI_BASE_URL = SERVER_BUILDER
                .comment("Base URL for the configured AI provider endpoint")
                .define("baseUrl", AiProviderConfig.DEFAULT_BASE_URL);
        AI_MODEL = SERVER_BUILDER
                .comment("Model identifier sent to the AI provider")
                .define("model", AiProviderConfig.DEFAULT_MODEL);
        AI_API_KEY = SERVER_BUILDER
                .comment("Optional API key for remote OpenAI-compatible endpoints (never logged or sent to chat)")
                .define("apiKey", "");
        AI_ALLOW_LOCAL_LAN = SERVER_BUILDER
                .comment("Explicitly allow private RFC1918/LAN HTTPS endpoints (metadata/link-local IPs remain blocked)")
                .define("allowLocalLan", AiProviderConfig.DEFAULT_ALLOW_LOCAL_LAN);
        AI_REQUEST_TIMEOUT_SECONDS = SERVER_BUILDER
                .comment("HTTP request timeout in seconds")
                .defineInRange("requestTimeoutSeconds", AiProviderConfig.DEFAULT_REQUEST_TIMEOUT_SECONDS, 1, 120);
        AI_MAX_CONCURRENT_REQUESTS = SERVER_BUILDER
                .comment("Maximum concurrent in-flight AI generation requests")
                .defineInRange("maxConcurrentRequests", AiProviderConfig.DEFAULT_MAX_CONCURRENT_REQUESTS, 1, 16);
        AI_PER_PLAYER_COOLDOWN_SECONDS = SERVER_BUILDER
                .comment("Per-player cooldown between AI generation requests in seconds")
                .defineInRange("perPlayerCooldownSeconds", AiProviderConfig.DEFAULT_PER_PLAYER_COOLDOWN_SECONDS, 0, 3600);
        AI_MAX_FOOTPRINT_WIDTH = SERVER_BUILDER
                .comment("Maximum allowed semantic building width in blocks")
                .defineInRange("maxFootprintWidth", AiProviderConfig.DEFAULT_MAX_FOOTPRINT_WIDTH, 5, 64);
        AI_MAX_FOOTPRINT_LENGTH = SERVER_BUILDER
                .comment("Maximum allowed semantic building length in blocks")
                .defineInRange("maxFootprintLength", AiProviderConfig.DEFAULT_MAX_FOOTPRINT_LENGTH, 5, 64);
        AI_MAX_FLOORS = SERVER_BUILDER
                .comment("Maximum allowed semantic building floor count")
                .defineInRange("maxFloors", AiProviderConfig.DEFAULT_MAX_FLOORS, 1, 8);
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("Settlement territory widths and tier progression perks").push("settlement");
        SETTLEMENT_OUTPOST_WIDTH = SERVER_BUILDER
                .comment("Total XZ width in blocks for OUTPOST tier (default 48 = 3x3 chunks, half-extent 24)")
                .defineInRange("outpostBlockWidth", SettlementTier.OUTPOST.defaultBlockWidth(), 16, 512);
        SETTLEMENT_HAMLET_WIDTH = SERVER_BUILDER
                .comment("Total XZ width in blocks for HAMLET tier (default 80 = 5x5 chunks, half-extent 40)")
                .defineInRange("hamletBlockWidth", SettlementTier.HAMLET.defaultBlockWidth(), 16, 512);
        SETTLEMENT_VILLAGE_WIDTH = SERVER_BUILDER
                .comment("Total XZ width in blocks for VILLAGE tier (default 112 = 7x7 chunks, half-extent 56)")
                .defineInRange("villageBlockWidth", SettlementTier.VILLAGE.defaultBlockWidth(), 16, 512);
        SETTLEMENT_TOWN_WIDTH = SERVER_BUILDER
                .comment("Total XZ width in blocks for TOWN tier (default 144 = 9x9 chunks, half-extent 72)")
                .defineInRange("townBlockWidth", SettlementTier.TOWN.defaultBlockWidth(), 16, 512);
        SETTLEMENT_MAX_PER_PLAYER = SERVER_BUILDER
                .comment("Maximum Charter Stone settlements a single player may own (-1 = unlimited)")
                .defineInRange("maxSettlementsPerPlayer", -1, -1, 1000);
        SETTLEMENT_ENFORCE_TIER_BLUEPRINT_SCALE = SERVER_BUILDER
                .comment("Enforce maximum blueprint footprint width/length inside settlements according to settlement tier")
                .define("enforceTierBlueprintScale", true);
        SETTLEMENT_ENABLE_HOSTILE_SPAWN_REDUCTION = SERVER_BUILDER
                .comment("Suppress natural/chunk/patrol hostile mob spawns within claimed settlement territory based on tier")
                .define("enableHostileSpawnReduction", true);
        SETTLEMENT_OUTPOST_MAX_BUILDERS = SERVER_BUILDER
                .comment("Maximum concurrent active Builder NPCs allowed inside an OUTPOST settlement")
                .defineInRange("outpostMaxConcurrentBuilders", SettlementTier.OUTPOST.defaultMaxConcurrentBuilders(), 1, 16);
        SETTLEMENT_HAMLET_MAX_BUILDERS = SERVER_BUILDER
                .comment("Maximum concurrent active Builder NPCs allowed inside a HAMLET settlement")
                .defineInRange("hamletMaxConcurrentBuilders", SettlementTier.HAMLET.defaultMaxConcurrentBuilders(), 1, 16);
        SETTLEMENT_VILLAGE_MAX_BUILDERS = SERVER_BUILDER
                .comment("Maximum concurrent active Builder NPCs allowed inside a VILLAGE settlement")
                .defineInRange("villageMaxConcurrentBuilders", SettlementTier.VILLAGE.defaultMaxConcurrentBuilders(), 1, 16);
        SETTLEMENT_TOWN_MAX_BUILDERS = SERVER_BUILDER
                .comment("Maximum concurrent active Builder NPCs allowed inside a TOWN settlement")
                .defineInRange("townMaxConcurrentBuilders", SettlementTier.TOWN.defaultMaxConcurrentBuilders(), 1, 16);
        SETTLEMENT_OUTPOST_MAX_BLUEPRINT_SIZE = SERVER_BUILDER
                .comment("Maximum horizontal blueprint footprint (width/length in blocks) inside an OUTPOST settlement")
                .defineInRange("outpostMaxBlueprintSize", SettlementTier.OUTPOST.defaultMaxBlueprintFootprint(), 5, 64);
        SETTLEMENT_HAMLET_MAX_BLUEPRINT_SIZE = SERVER_BUILDER
                .comment("Maximum horizontal blueprint footprint (width/length in blocks) inside a HAMLET settlement")
                .defineInRange("hamletMaxBlueprintSize", SettlementTier.HAMLET.defaultMaxBlueprintFootprint(), 5, 64);
        SETTLEMENT_VILLAGE_MAX_BLUEPRINT_SIZE = SERVER_BUILDER
                .comment("Maximum horizontal blueprint footprint (width/length in blocks) inside a VILLAGE settlement")
                .defineInRange("villageMaxBlueprintSize", SettlementTier.VILLAGE.defaultMaxBlueprintFootprint(), 5, 64);
        SETTLEMENT_TOWN_MAX_BLUEPRINT_SIZE = SERVER_BUILDER
                .comment("Maximum horizontal blueprint footprint (width/length in blocks) inside a TOWN settlement")
                .defineInRange("townMaxBlueprintSize", SettlementTier.TOWN.defaultMaxBlueprintFootprint(), 5, 64);
        SETTLEMENT_OUTPOST_HOSTILE_SPAWN_REDUCTION = SERVER_BUILDER
                .comment("Probability (0.0-1.0) to suppress eligible hostile mob spawns inside an OUTPOST settlement")
                .defineInRange("outpostHostileSpawnReduction", SettlementTier.OUTPOST.defaultHostileSpawnReduction(), 0.0D, 1.0D);
        SETTLEMENT_HAMLET_HOSTILE_SPAWN_REDUCTION = SERVER_BUILDER
                .comment("Probability (0.0-1.0) to suppress eligible hostile mob spawns inside a HAMLET settlement")
                .defineInRange("hamletHostileSpawnReduction", SettlementTier.HAMLET.defaultHostileSpawnReduction(), 0.0D, 1.0D);
        SETTLEMENT_VILLAGE_HOSTILE_SPAWN_REDUCTION = SERVER_BUILDER
                .comment("Probability (0.0-1.0) to suppress eligible hostile mob spawns inside a VILLAGE settlement")
                .defineInRange("villageHostileSpawnReduction", SettlementTier.VILLAGE.defaultHostileSpawnReduction(), 0.0D, 1.0D);
        SETTLEMENT_TOWN_HOSTILE_SPAWN_REDUCTION = SERVER_BUILDER
                .comment("Probability (0.0-1.0) to suppress eligible hostile mob spawns inside a TOWN settlement")
                .defineInRange("townHostileSpawnReduction", SettlementTier.TOWN.defaultHostileSpawnReduction(), 0.0D, 1.0D);
        SETTLEMENT_OUTPOST_MAX_RESIDENTS = SERVER_BUILDER
                .comment("Maximum themed resident/guard NPCs inside an OUTPOST settlement")
                .defineInRange("outpostMaxResidents", SettlementTier.OUTPOST.defaultMaxResidents(), 0, 64);
        SETTLEMENT_HAMLET_MAX_RESIDENTS = SERVER_BUILDER
                .comment("Maximum themed resident/guard NPCs inside a HAMLET settlement")
                .defineInRange("hamletMaxResidents", SettlementTier.HAMLET.defaultMaxResidents(), 0, 64);
        SETTLEMENT_VILLAGE_MAX_RESIDENTS = SERVER_BUILDER
                .comment("Maximum themed resident/guard NPCs inside a VILLAGE settlement")
                .defineInRange("villageMaxResidents", SettlementTier.VILLAGE.defaultMaxResidents(), 0, 64);
        SETTLEMENT_TOWN_MAX_RESIDENTS = SERVER_BUILDER
                .comment("Maximum themed resident/guard NPCs inside a TOWN settlement")
                .defineInRange("townMaxResidents", SettlementTier.TOWN.defaultMaxResidents(), 0, 64);
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("Construction controller execution settings").push("construction");
        CONSTRUCTION_BLOCKS_PER_TICK = SERVER_BUILDER
                .comment("Maximum blocks placed per server tick by a Construction Controller")
                .defineInRange("blocksPerTick", 32, 1, 256);
        CONSTRUCTION_MAX_CONCURRENT_JOBS = SERVER_BUILDER
                .comment("Maximum concurrent queued build jobs processed per server tick")
                .defineInRange("maxConcurrentJobs", 16, 1, 128);
        CONSTRUCTION_AUTO_CLEAR_TERRAIN = SERVER_BUILDER
                .comment("Automatically clear obstructing terrain/vegetation and fill low spots below anchorY before building")
                .define("autoClearTerrain", true);
        CONSTRUCTION_MAX_FOUNDATION_FILL_DEPTH = SERVER_BUILDER
                .comment("Maximum vertical depth in blocks below anchorY to fill low spots, pits, and water during site prep")
                .defineInRange("maxFoundationFillDepth", 12, 1, 128);
        CONSTRUCTION_FOUNDATION_FILL_BLOCK = SERVER_BUILDER
                .comment("Block ID used to fill subsurface voids below anchorY during pre-build site preparation")
                .define("foundationFillBlock", "minecraft:dirt", Config::validateBlockName);
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("Builder NPC lifecycle settings").push("builder");
        BUILDER_AUTO_SPAWN_FOR_WORKSITES = SERVER_BUILDER
                .comment("Automatically spawn or assign a Builder NPC when a Construction Controller starts")
                .define("autoSpawnForWorksites", true);
        BUILDER_DISMISS_ON_COMPLETION = SERVER_BUILDER
                .comment("Dismiss auto-assigned Builder NPCs when their job completes (false leaves them IDLE)")
                .define("dismissOnCompletion", false);
        BUILDER_MAX_VISIBLE = SERVER_BUILDER
                .comment("Maximum physical Builder NPC entities spawned simultaneously per zone/settlement")
                .defineInRange("maxVisibleBuilders", 4, 1, 32);
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("Themed settlement resident and guard NPC settings").push("settlers");
        SETTLERS_AUTO_SPAWN_ON_COMPLETION = SERVER_BUILDER
                .comment("Automatically spawn role-appropriate resident and guard NPCs when buildings complete")
                .define("autoSpawnOnCompletion", true);
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("Exterior completion polish settings (streetlamps, signs, perimeter fencing)").push("polish");
        POLISH_ENABLE_EXTERIOR = SERVER_BUILDER
                .comment("Master toggle for optional exterior polish added after building completion")
                .define("enableExteriorPolish", true);
        POLISH_ENABLE_STREETLAMP_POSTS = SERVER_BUILDER
                .comment("Place flanking lantern streetlamp posts outside completed building entrances")
                .define("enableStreetlamps", true);
        POLISH_ENABLE_BUILDING_NAMEPLATE = SERVER_BUILDER
                .comment("Place a formatted nameplate sign displaying the building name near the entrance")
                .define("enableBuildingNameplate", true);
        POLISH_ENABLE_PERIMETER_FENCING = SERVER_BUILDER
                .comment("Place palette-matched perimeter fencing with an entrance fence gate around completed buildings")
                .define("enablePerimeterFencing", false);
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("City planner and staged district construction settings").push("city");
        CITY_BLOCKS_PER_TICK = SERVER_BUILDER
                .comment("Maximum blocks placed/cleared per server tick by the Staged City Build Queue")
                .defineInRange("blocksPerTick", 32, 1, 256);
        CITY_MAX_CONCURRENT_BUILDERS = SERVER_BUILDER
                .comment("Maximum concurrent Builder NPCs and parallel lots processed during city construction")
                .defineInRange("maxConcurrentBuilders", 4, 1, 16);
        CITY_DEFAULT_ROAD_WIDTH = SERVER_BUILDER
                .comment("Default width in blocks for main city avenues")
                .defineInRange("defaultRoadWidth", 3, 2, 5);
        CITY_LOT_SPACING = SERVER_BUILDER
                .comment("Default minimum spacing in blocks separating zoned city lots")
                .defineInRange("lotSpacing", 4, 2, 12);
        CITY_AI_THEME_MODEL = SERVER_BUILDER
                .comment("Default model identifier used when optional AI city theme customization runs")
                .define("aiThemeModel", "gemini-3.5-flash-lite");
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("Server performance monitoring and adaptive build throttling settings").push("performance");
        PERF_ENABLE_OVERLOAD_WARNINGS = SERVER_BUILDER
                .comment("Emit rate-limited overload warnings when server MSPT or queued block volume exceeds safe thresholds")
                .define("enableOverloadWarnings", true);
        PERF_ENABLE_AUTO_THROTTLING = SERVER_BUILDER
                .comment("Automatically throttle effective blocksPerTick (e.g. 32 -> 16 -> 8) when MSPT exceeds warningMsptThreshold")
                .define("enableAutoBuildThrottling", true);
        PERF_WARNING_MSPT_THRESHOLD = SERVER_BUILDER
                .comment("Average tick duration (MSPT) triggering overload warnings and adaptive throttling")
                .defineInRange("warningMsptThreshold", 40.0D, 10.0D, 100.0D);
        PERF_CRITICAL_MSPT_THRESHOLD = SERVER_BUILDER
                .comment("Average tick duration (MSPT) triggering High Risk status and steep throttling")
                .defineInRange("criticalMsptThreshold", 48.0D, 15.0D, 150.0D);
        PERF_MAX_TOTAL_QUEUED_BLOCKS = SERVER_BUILDER
                .comment("Safe cap of total queued Charterwright blocks before pre-build High Risk confirmation is required")
                .defineInRange("maxTotalActiveQueuedBlocks", 250000, 1000, 5000000);
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("Tier-scaled automatic settlement guard garrison settings").push("guards");
        GUARDS_ENABLE_AUTO_SETTLEMENT = SERVER_BUILDER
                .comment("Automatically spawn, upgrade, and maintain tier-scaled settlement guards around Charter Stones")
                .define("enableAutoSettlementGuards", true);
        GUARDS_RESPAWN_SECONDS = SERVER_BUILDER
                .comment("Cooldown in seconds before a slain automatic settlement guard respawns at its settlement post")
                .defineInRange("guardRespawnSeconds", 300, 10, 3600);
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("Tier-scaled functional settlement citizen townsfolk settings").push("citizens");
        CITIZENS_ENABLE_AUTO_SETTLEMENT = SERVER_BUILDER
                .comment("Automatically spawn and maintain tier-scaled trading citizens tied to Charter Stones")
                .define("enableSettlementCitizens", true);
        CITIZENS_RESPAWN_SECONDS = SERVER_BUILDER
                .comment("Cooldown in seconds before a slain automatic settlement citizen respawns at its settlement post")
                .defineInRange("citizenRespawnSeconds", 300, 10, 3600);
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("Tier-scaled automatic settlement leader nobility settings").push("leaders");
        LEADERS_ENABLE_AUTO_SETTLEMENT = SERVER_BUILDER
                .comment("Automatically spawn and maintain tier-scaled settlement leaders around Charter Stones")
                .define("enableSettlementLeaders", true);
        LEADERS_RESPAWN_SECONDS = SERVER_BUILDER
                .comment("Cooldown in seconds before a slain settlement leader respawns at its settlement post")
                .defineInRange("leaderRespawnSeconds", 300, 10, 3600);
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("Tier-scaled settlement raid waves and post-raid auto-repair settings").push("raids");
        RAIDS_ENABLED = SERVER_BUILDER
                .comment("Enable periodic and tactical settlement raids against active settlements")
                .define("enableRaids", true);
        RAIDS_ALLOW_OUTPOST_SCHEDULED = SERVER_BUILDER
                .comment("Allow automatic periodic raids against OUTPOST settlements (false keeps outposts safe unless manually triggered)")
                .define("allowOutpostScheduledRaids", false);
        RAIDS_INTERVAL_MINUTES = SERVER_BUILDER
                .comment("Interval in minutes between scheduled settlement raid warnings")
                .defineInRange("raidIntervalMinutes", 25, 1, 240);
        RAIDS_WARNING_SECONDS = SERVER_BUILDER
                .comment("Warning countdown in seconds before raider waves begin spawning outside gates")
                .defineInRange("raidWarningSeconds", 10, 3, 120);
        RAIDS_MAX_DURATION_SECONDS = SERVER_BUILDER
                .comment("Maximum active raid duration in seconds before the siege times out as DEFEATED")
                .defineInRange("raidMaxDurationSeconds", 300, 60, 1800);
        RAIDS_AUTO_REPAIR_AFTER_RAID = SERVER_BUILDER
                .comment("Automatically trigger post-raid repair restoration when a raid finishes with logged damage")
                .define("autoRepairAfterRaid", true);
        SERVER_BUILDER.pop();
    }

    public static final ModConfigSpec SERVER_SPEC = SERVER_BUILDER.build();

    public static int getBlocksPerTick() {
        if (!SERVER_SPEC.isLoaded()) {
            return 32;
        }
        return Math.max(1, CONSTRUCTION_BLOCKS_PER_TICK.get());
    }

    public static int getMaxConcurrentJobs() {
        if (!SERVER_SPEC.isLoaded()) {
            return 16;
        }
        return Math.max(1, CONSTRUCTION_MAX_CONCURRENT_JOBS.get());
    }

    public static boolean isAutoClearTerrainEnabled() {
        if (!SERVER_SPEC.isLoaded()) {
            return true;
        }
        return CONSTRUCTION_AUTO_CLEAR_TERRAIN.get();
    }

    public static int getMaxFoundationFillDepth() {
        if (!SERVER_SPEC.isLoaded()) {
            return 12;
        }
        return clampFoundationDepth(CONSTRUCTION_MAX_FOUNDATION_FILL_DEPTH.get());
    }

    public static int clampFoundationDepth(int depth) {
        return Math.max(1, Math.min(128, depth));
    }

    public static String getFoundationFillBlockId() {
        if (!SERVER_SPEC.isLoaded()) {
            return "minecraft:dirt";
        }
        String raw = CONSTRUCTION_FOUNDATION_FILL_BLOCK.get();
        return (raw == null || raw.isBlank()) ? "minecraft:dirt" : raw.trim();
    }

    public static BlockState getFoundationFillBlockState() {
        ResourceLocation id = ResourceLocation.tryParse(getFoundationFillBlockId());
        if (id != null) {
            Block block = BuiltInRegistries.BLOCK.getOptional(id).orElse(Blocks.DIRT);
            BlockState state = block.defaultBlockState();
            if (!state.isAir() && state.getBlock().defaultDestroyTime() >= 0.0F && !state.hasBlockEntity()) {
                return state;
            }
        }
        return Blocks.DIRT.defaultBlockState();
    }

    public static boolean isBuilderAutoSpawnEnabled() {
        if (!SERVER_SPEC.isLoaded()) {
            return true;
        }
        return BUILDER_AUTO_SPAWN_FOR_WORKSITES.get();
    }

    public static boolean isBuilderDismissOnCompletion() {
        if (!SERVER_SPEC.isLoaded()) {
            return false;
        }
        return BUILDER_DISMISS_ON_COMPLETION.get();
    }

    public static int getTierBlockWidth(SettlementTier tier) {
        if (tier == null) {
            return SettlementTier.OUTPOST.defaultBlockWidth();
        }
        if (!SERVER_SPEC.isLoaded()) {
            return tier.defaultBlockWidth();
        }
        return switch (tier) {
            case OUTPOST -> SETTLEMENT_OUTPOST_WIDTH.get();
            case HAMLET -> SETTLEMENT_HAMLET_WIDTH.get();
            case VILLAGE -> SETTLEMENT_VILLAGE_WIDTH.get();
            case TOWN -> SETTLEMENT_TOWN_WIDTH.get();
        };
    }

    public static boolean isTierBlueprintScaleEnforced() {
        return !SERVER_SPEC.isLoaded() || SETTLEMENT_ENFORCE_TIER_BLUEPRINT_SCALE.get();
    }

    public static boolean isHostileSpawnReductionEnabled() {
        return !SERVER_SPEC.isLoaded() || SETTLEMENT_ENABLE_HOSTILE_SPAWN_REDUCTION.get();
    }

    public static int getTierMaxConcurrentBuilders(SettlementTier tier) {
        if (tier == null) {
            return SettlementTier.OUTPOST.defaultMaxConcurrentBuilders();
        }
        if (!SERVER_SPEC.isLoaded()) {
            return tier.defaultMaxConcurrentBuilders();
        }
        return switch (tier) {
            case OUTPOST -> Math.max(1, SETTLEMENT_OUTPOST_MAX_BUILDERS.get());
            case HAMLET -> Math.max(1, SETTLEMENT_HAMLET_MAX_BUILDERS.get());
            case VILLAGE -> Math.max(1, SETTLEMENT_VILLAGE_MAX_BUILDERS.get());
            case TOWN -> Math.max(1, SETTLEMENT_TOWN_MAX_BUILDERS.get());
        };
    }

    public static int getTierMaxBlueprintFootprint(SettlementTier tier) {
        if (tier == null) {
            return SettlementTier.OUTPOST.defaultMaxBlueprintFootprint();
        }
        if (!SERVER_SPEC.isLoaded()) {
            return tier.defaultMaxBlueprintFootprint();
        }
        return switch (tier) {
            case OUTPOST -> Math.max(5, SETTLEMENT_OUTPOST_MAX_BLUEPRINT_SIZE.get());
            case HAMLET -> Math.max(5, SETTLEMENT_HAMLET_MAX_BLUEPRINT_SIZE.get());
            case VILLAGE -> Math.max(5, SETTLEMENT_VILLAGE_MAX_BLUEPRINT_SIZE.get());
            case TOWN -> Math.max(5, SETTLEMENT_TOWN_MAX_BLUEPRINT_SIZE.get());
        };
    }

    public static double getTierHostileSpawnReduction(SettlementTier tier) {
        if (tier == null) {
            return SettlementTier.OUTPOST.defaultHostileSpawnReduction();
        }
        if (!SERVER_SPEC.isLoaded()) {
            return tier.defaultHostileSpawnReduction();
        }
        double raw = switch (tier) {
            case OUTPOST -> SETTLEMENT_OUTPOST_HOSTILE_SPAWN_REDUCTION.get();
            case HAMLET -> SETTLEMENT_HAMLET_HOSTILE_SPAWN_REDUCTION.get();
            case VILLAGE -> SETTLEMENT_VILLAGE_HOSTILE_SPAWN_REDUCTION.get();
            case TOWN -> SETTLEMENT_TOWN_HOSTILE_SPAWN_REDUCTION.get();
        };
        return Math.max(0.0D, Math.min(1.0D, raw));
    }

    public static int getTierMaxResidents(SettlementTier tier) {
        if (tier == null) {
            return SettlementTier.OUTPOST.defaultMaxResidents();
        }
        if (!SERVER_SPEC.isLoaded()) {
            return tier.defaultMaxResidents();
        }
        return switch (tier) {
            case OUTPOST -> Math.max(0, SETTLEMENT_OUTPOST_MAX_RESIDENTS.get());
            case HAMLET -> Math.max(0, SETTLEMENT_HAMLET_MAX_RESIDENTS.get());
            case VILLAGE -> Math.max(0, SETTLEMENT_VILLAGE_MAX_RESIDENTS.get());
            case TOWN -> Math.max(0, SETTLEMENT_TOWN_MAX_RESIDENTS.get());
        };
    }

    public static boolean isAutoSpawnSettlersEnabled() {
        return !SERVER_SPEC.isLoaded() || SETTLERS_AUTO_SPAWN_ON_COMPLETION.get();
    }

    public static boolean isExteriorPolishEnabled() {
        return !SERVER_SPEC.isLoaded() || POLISH_ENABLE_EXTERIOR.get();
    }

    public static boolean isStreetlampsEnabled() {
        return !SERVER_SPEC.isLoaded() || POLISH_ENABLE_STREETLAMP_POSTS.get();
    }

    public static boolean isBuildingNameplateEnabled() {
        return !SERVER_SPEC.isLoaded() || POLISH_ENABLE_BUILDING_NAMEPLATE.get();
    }

    public static boolean isPerimeterFencingEnabled() {
        return SERVER_SPEC.isLoaded() && POLISH_ENABLE_PERIMETER_FENCING.get();
    }

    public static ExteriorPolishConfig getExteriorPolishConfig() {
        return new ExteriorPolishConfig(
                isExteriorPolishEnabled(),
                isStreetlampsEnabled(),
                isBuildingNameplateEnabled(),
                isPerimeterFencingEnabled()
        );
    }

    public static int getCityBlocksPerTick() {
        if (!SERVER_SPEC.isLoaded()) {
            return 32;
        }
        return Math.max(1, CITY_BLOCKS_PER_TICK.get());
    }

    public static int getCityMaxConcurrentBuilders() {
        if (!SERVER_SPEC.isLoaded()) {
            return 4;
        }
        return Math.max(1, CITY_MAX_CONCURRENT_BUILDERS.get());
    }

    public static int getCityDefaultRoadWidth() {
        if (!SERVER_SPEC.isLoaded()) {
            return 3;
        }
        return Math.max(2, Math.min(5, CITY_DEFAULT_ROAD_WIDTH.get()));
    }

    public static int getCityLotSpacing() {
        if (!SERVER_SPEC.isLoaded()) {
            return 4;
        }
        return Math.max(2, Math.min(12, CITY_LOT_SPACING.get()));
    }

    public static String getCityAiThemeModel() {
        if (!SERVER_SPEC.isLoaded()) {
            return "gemini-3.5-flash-lite";
        }
        String raw = CITY_AI_THEME_MODEL.get();
        return (raw == null || raw.isBlank()) ? "gemini-3.5-flash-lite" : raw.trim();
    }

    public static int getMaxSettlementsPerPlayer() {
        if (!SERVER_SPEC.isLoaded()) {
            return -1;
        }
        return SETTLEMENT_MAX_PER_PLAYER.get();
    }

    public static int getMaxVisibleBuilders() {
        if (!SERVER_SPEC.isLoaded()) {
            return 4;
        }
        return Math.max(1, BUILDER_MAX_VISIBLE.get());
    }

    public static boolean isOverloadWarningsEnabled() {
        return !SERVER_SPEC.isLoaded() || PERF_ENABLE_OVERLOAD_WARNINGS.get();
    }

    public static boolean isAutoBuildThrottlingEnabled() {
        return !SERVER_SPEC.isLoaded() || PERF_ENABLE_AUTO_THROTTLING.get();
    }

    public static double getWarningMsptThreshold() {
        if (!SERVER_SPEC.isLoaded()) {
            return 40.0D;
        }
        return PERF_WARNING_MSPT_THRESHOLD.get();
    }

    public static double getCriticalMsptThreshold() {
        if (!SERVER_SPEC.isLoaded()) {
            return 48.0D;
        }
        return PERF_CRITICAL_MSPT_THRESHOLD.get();
    }

    public static int getMaxTotalActiveQueuedBlocks() {
        if (!SERVER_SPEC.isLoaded()) {
            return 250000;
        }
        return Math.max(1000, PERF_MAX_TOTAL_QUEUED_BLOCKS.get());
    }

    public static boolean isAutoSettlementGuardsEnabled() {
        return !SERVER_SPEC.isLoaded() || GUARDS_ENABLE_AUTO_SETTLEMENT.get();
    }

    public static int getGuardRespawnSeconds() {
        if (!SERVER_SPEC.isLoaded()) {
            return 300;
        }
        return Math.max(10, GUARDS_RESPAWN_SECONDS.get());
    }

    public static boolean isSettlementCitizensEnabled() {
        return !SERVER_SPEC.isLoaded() || CITIZENS_ENABLE_AUTO_SETTLEMENT.get();
    }

    public static int getCitizenRespawnSeconds() {
        if (!SERVER_SPEC.isLoaded()) {
            return 300;
        }
        return Math.max(10, CITIZENS_RESPAWN_SECONDS.get());
    }

    public static boolean isSettlementLeadersEnabled() {
        return !SERVER_SPEC.isLoaded() || LEADERS_ENABLE_AUTO_SETTLEMENT.get();
    }

    public static int getLeaderRespawnSeconds() {
        if (!SERVER_SPEC.isLoaded()) {
            return 300;
        }
        return Math.max(10, LEADERS_RESPAWN_SECONDS.get());
    }

    public static boolean isRaidsEnabled() {
        return !SERVER_SPEC.isLoaded() || RAIDS_ENABLED.get();
    }

    public static boolean isOutpostScheduledRaidsEnabled() {
        return SERVER_SPEC.isLoaded() && RAIDS_ALLOW_OUTPOST_SCHEDULED.get();
    }

    public static int getRaidIntervalMinutes() {
        if (!SERVER_SPEC.isLoaded()) {
            return 25;
        }
        return Math.max(1, RAIDS_INTERVAL_MINUTES.get());
    }

    public static int getRaidWarningSeconds() {
        if (!SERVER_SPEC.isLoaded()) {
            return 10;
        }
        return Math.max(3, RAIDS_WARNING_SECONDS.get());
    }

    public static int getRaidMaxDurationSeconds() {
        if (!SERVER_SPEC.isLoaded()) {
            return 300;
        }
        return Math.max(60, RAIDS_MAX_DURATION_SECONDS.get());
    }

    public static boolean isAutoRepairAfterRaidEnabled() {
        return !SERVER_SPEC.isLoaded() || RAIDS_AUTO_REPAIR_AFTER_RAID.get();
    }

    public static AiProviderConfig fromServerConfig() {
        if (!SERVER_SPEC.isLoaded()) {
            return AiProviderConfig.defaults();
        }
        return new AiProviderConfig(
                AI_MODE.get(),
                AI_BASE_URL.get(),
                AI_MODEL.get(),
                AI_API_KEY.get(),
                AI_REQUEST_TIMEOUT_SECONDS.get(),
                AI_MAX_CONCURRENT_REQUESTS.get(),
                AI_PER_PLAYER_COOLDOWN_SECONDS.get(),
                AI_MAX_FOOTPRINT_WIDTH.get(),
                AI_MAX_FOOTPRINT_LENGTH.get(),
                AI_MAX_FLOORS.get(),
                AI_ALLOW_LOCAL_LAN.get()
        );
    }

    public static AiProviderConfig toAiProviderConfig() {
        return fromServerConfig();
    }

    private static boolean validateItemName(final Object obj) {
        if (!(obj instanceof String itemName)) {
            return false;
        }
        ResourceLocation id = ResourceLocation.tryParse(itemName);
        return id != null && BuiltInRegistries.ITEM.containsKey(id);
    }

    private static boolean validateBlockName(final Object obj) {
        if (!(obj instanceof String blockName)) {
            return false;
        }
        ResourceLocation id = ResourceLocation.tryParse(blockName);
        return id != null && BuiltInRegistries.BLOCK.containsKey(id);
    }
}
