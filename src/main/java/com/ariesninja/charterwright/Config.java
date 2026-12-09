package com.ariesninja.charterwright;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.ariesninja.charterwright.ai.AiProviderConfig;
import com.ariesninja.charterwright.ai.AiProviderMode;
import com.ariesninja.charterwright.api.SettlementTier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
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

    public static final ModConfigSpec.IntValue CONSTRUCTION_BLOCKS_PER_TICK;
    public static final ModConfigSpec.IntValue CONSTRUCTION_MAX_CONCURRENT_JOBS;

    public static final ModConfigSpec.BooleanValue BUILDER_AUTO_SPAWN_FOR_WORKSITES;
    public static final ModConfigSpec.BooleanValue BUILDER_DISMISS_ON_COMPLETION;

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

        SERVER_BUILDER.comment("Settlement territory widths in blocks per tier").push("settlement");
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
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("Construction controller execution settings").push("construction");
        CONSTRUCTION_BLOCKS_PER_TICK = SERVER_BUILDER
                .comment("Maximum blocks placed per server tick by a Construction Controller")
                .defineInRange("blocksPerTick", 32, 1, 256);
        CONSTRUCTION_MAX_CONCURRENT_JOBS = SERVER_BUILDER
                .comment("Maximum concurrent queued build jobs processed per server tick")
                .defineInRange("maxConcurrentJobs", 16, 1, 128);
        SERVER_BUILDER.pop();

        SERVER_BUILDER.comment("Builder NPC lifecycle settings").push("builder");
        BUILDER_AUTO_SPAWN_FOR_WORKSITES = SERVER_BUILDER
                .comment("Automatically spawn or assign a Builder NPC when a Construction Controller starts")
                .define("autoSpawnForWorksites", true);
        BUILDER_DISMISS_ON_COMPLETION = SERVER_BUILDER
                .comment("Dismiss auto-assigned Builder NPCs when their job completes (false leaves them IDLE)")
                .define("dismissOnCompletion", false);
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
        return obj instanceof String itemName && BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(itemName));
    }
}
