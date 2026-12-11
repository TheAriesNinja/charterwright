package com.ariesninja.charterwright.command;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.Config;
import com.ariesninja.charterwright.ai.AiBlueprintGenerator;
import com.ariesninja.charterwright.ai.AiCityThemePlanner;
import com.ariesninja.charterwright.ai.AiGenerationResult;
import com.ariesninja.charterwright.ai.AiProviderConfig;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.block.CityPlannerBlockEntity;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.blueprint.BlueprintShareCodec;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.blueprint.CustomBlueprintStorage;
import com.ariesninja.charterwright.blueprint.MirrorMode;
import com.ariesninja.charterwright.blueprint.RegionalPalette;
import com.ariesninja.charterwright.blueprint.StructureScannerService;
import com.ariesninja.charterwright.city.CityBuildQueueManager;
import com.ariesninja.charterwright.city.CityLayoutPlan;
import com.ariesninja.charterwright.city.CityLayoutPlanner;
import com.ariesninja.charterwright.city.CityPreset;
import com.ariesninja.charterwright.city.ZonedLot;
import com.ariesninja.charterwright.economy.BlueprintMaterialCalculator;
import com.ariesninja.charterwright.economy.ConstructionSavedData;
import com.ariesninja.charterwright.economy.MaterialRequirement;
import com.ariesninja.charterwright.economy.WorksiteRecord;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.BuildQueueManager;
import com.ariesninja.charterwright.engine.JobType;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.engine.ZoneBuildJobEngine;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.LeaderGender;
import com.ariesninja.charterwright.entity.LeaderRank;
import com.ariesninja.charterwright.entity.SettlementCitizenManager;
import com.ariesninja.charterwright.entity.SettlementGarrisonManager;
import com.ariesninja.charterwright.entity.SettlementLeaderManager;
import com.ariesninja.charterwright.entity.SettlerNpcEntity;
import com.ariesninja.charterwright.entity.WorksiteBuilderCoordinator;
import com.ariesninja.charterwright.item.BlueprintBookItem;
import com.ariesninja.charterwright.item.BlueprintBookSelection;
import com.ariesninja.charterwright.network.CWNetwork;
import com.ariesninja.charterwright.network.SyncBlueprintCatalogPayload;
import com.ariesninja.charterwright.raid.RaidRecord;
import com.ariesninja.charterwright.raid.RepairLedgerRecord;
import com.ariesninja.charterwright.raid.SettlementRaidManager;
import com.ariesninja.charterwright.raid.SettlementRepairEngine;
import com.ariesninja.charterwright.registry.CWBlocks;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
import com.ariesninja.charterwright.zone.CharterZoneSavedData;
import com.ariesninja.charterwright.zone.CivicCorePairingService;
import com.ariesninja.charterwright.zone.CivicZoneRecord;
import com.ariesninja.charterwright.zone.ZoneStructureRecord;
import com.ariesninja.charterwright.zone.ZoneStructureStatus;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Brigadier command registration for {@code /charterwright}.
 */
@EventBusSubscriber(modid = Charterwright.MODID)
public final class ArchitectCommands {

    public static final SuggestionProvider<CommandSourceStack> TEMPLATE_SUGGESTIONS = (ctx, builder) -> {
        Set<String> suggestions = new TreeSet<>();
        for (ResourceLocation id : TemplateRegistry.all().keySet()) {
            suggestions.add(id.toString());
            if (Charterwright.MODID.equals(id.getNamespace())) {
                suggestions.add(id.getPath());
            }
        }
        return SharedSuggestionProvider.suggest(suggestions, builder);
    };

    public static final SuggestionProvider<CommandSourceStack> FACING_SUGGESTIONS = (ctx, builder) ->
            SharedSuggestionProvider.suggest(List.of("north", "south", "east", "west"), builder);

    public static final SuggestionProvider<CommandSourceStack> MIRROR_SUGGESTIONS = (ctx, builder) ->
            SharedSuggestionProvider.suggest(List.of("none", "left_right", "front_back"), builder);

    public static final SuggestionProvider<CommandSourceStack> CITY_PRESET_SUGGESTIONS = (ctx, builder) ->
            SharedSuggestionProvider.suggest(
                    List.of("medieval_market_town", "fortified_border_keep", "timberland_hamlet"), builder);

    public static final SuggestionProvider<CommandSourceStack> TIER_SUGGESTIONS = (ctx, builder) ->
            SharedSuggestionProvider.suggest(List.of("outpost", "hamlet", "village", "town"), builder);

    public static final SuggestionProvider<CommandSourceStack> TITLE_RANK_SUGGESTIONS = (ctx, builder) ->
            SharedSuggestionProvider.suggest(List.of(
                    "lord", "lady", "knight", "dame", "baron", "baroness",
                    "viscount", "viscountess", "count", "earl", "countess",
                    "marquess", "marchioness", "prince", "princess",
                    "duke", "duchess", "king", "queen", "emperor", "empress"
            ), builder);

    public static final SuggestionProvider<CommandSourceStack> GENDER_SUGGESTIONS = (ctx, builder) ->
            SharedSuggestionProvider.suggest(List.of("male", "female"), builder);

    private static final AiBlueprintGenerator AI_GENERATOR = new AiBlueprintGenerator();
    private static final AiCityThemePlanner AI_CITY_PLANNER = new AiCityThemePlanner();

    record ResolvedBlueprint(
            @Nullable BlueprintDefinition transformed,
            @Nullable Direction targetFacing,
            @Nullable Mirror mirror,
            @Nullable String error
    ) {
        static ResolvedBlueprint ok(BlueprintDefinition transformed, Direction targetFacing, Mirror mirror) {
            return new ResolvedBlueprint(transformed, targetFacing, mirror, null);
        }

        static ResolvedBlueprint fail(String error) {
            return new ResolvedBlueprint(null, null, null, error);
        }

        boolean valid() {
            return error == null && transformed != null;
        }
    }

    private ArchitectCommands() {}

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("charterwright")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("status")
                        .executes(ctx -> executeStatus(ctx.getSource())))
                .then(Commands.literal("list")
                        .executes(ctx -> executeList(ctx.getSource())))
                .then(Commands.literal("clear")
                        .executes(ctx -> executeClear(ctx.getSource())))
                .then(Commands.literal("deconstruct")
                        .executes(ctx -> executeDeconstruct(ctx.getSource(), null))
                        .then(Commands.argument("structure_id", StringArgumentType.word())
                                .executes(ctx -> executeDeconstruct(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "structure_id")))))
                .then(Commands.literal("upgrade")
                        .executes(ctx -> executeUpgrade(ctx.getSource(), null))
                        .then(Commands.argument("tier", StringArgumentType.word())
                                .suggests(TIER_SUGGESTIONS)
                                .executes(ctx -> executeUpgrade(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "tier")))))
                .then(Commands.literal("title")
                        .then(Commands.argument("rank", StringArgumentType.word())
                                .suggests(TITLE_RANK_SUGGESTIONS)
                                .executes(ctx -> executeTitle(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "rank"),
                                        null))
                                .then(Commands.argument("gender", StringArgumentType.word())
                                        .suggests(GENDER_SUGGESTIONS)
                                        .executes(ctx -> executeTitle(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "rank"),
                                                StringArgumentType.getString(ctx, "gender"))))))
                .then(Commands.literal("validate")
                        .then(buildTemplateBranch(false)))
                .then(Commands.literal("build")
                        .then(buildTemplateBranch(true)))
                .then(Commands.literal("generate")
                        .then(Commands.argument("prompt", StringArgumentType.greedyString())
                                .executes(ctx -> executeGenerate(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "prompt"),
                                        AiProviderConfig.fromServerConfig(),
                                        AI_GENERATOR))))
                .then(Commands.literal("settlement")
                        .then(Commands.literal("info")
                                .executes(ctx -> executeSettlementInfo(ctx.getSource())))
                        .then(Commands.literal("list")
                                .executes(ctx -> executeSettlementList(ctx.getSource())))
                        .then(Commands.literal("upgrade")
                                .executes(ctx -> executeSettlementUpgrade(ctx.getSource())))
                        .then(Commands.literal("abandon")
                                .executes(ctx -> executeSettlementAbandonPrompt(ctx.getSource()))
                                .then(Commands.literal("confirm")
                                        .executes(ctx -> executeSettlementAbandonConfirm(ctx.getSource())))))
                .then(Commands.literal("materials")
                        .then(Commands.argument("template", ResourceLocationArgument.id())
                                .suggests(TEMPLATE_SUGGESTIONS)
                                .executes(ctx -> executeMaterials(
                                        ctx.getSource(),
                                        ResourceLocationArgument.getId(ctx, "template")))))
                .then(Commands.literal("worksites")
                        .executes(ctx -> executeWorksites(ctx.getSource())))
                .then(Commands.literal("export")
                        .then(Commands.argument("template", ResourceLocationArgument.id())
                                .suggests(TEMPLATE_SUGGESTIONS)
                                .executes(ctx -> executeExport(
                                        ctx.getSource(),
                                        ResourceLocationArgument.getId(ctx, "template")))))
                .then(Commands.literal("import")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("share_code", StringArgumentType.greedyString())
                                        .executes(ctx -> executeImport(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "name"),
                                                StringArgumentType.getString(ctx, "share_code"))))))
                .then(Commands.literal("builder")
                        .then(Commands.literal("list")
                                .executes(ctx -> executeBuilderList(ctx.getSource())))
                        .then(Commands.literal("spawn")
                                .executes(ctx -> executeBuilderSpawn(ctx.getSource())))
                        .then(Commands.literal("recall")
                                .executes(ctx -> executeBuilderRecall(ctx.getSource()))))
                .then(Commands.literal("resident")
                        .then(Commands.literal("list")
                                .executes(ctx -> executeResidentList(ctx.getSource()))))
                .then(Commands.literal("raid")
                        .then(Commands.literal("status")
                                .executes(ctx -> executeRaidStatus(ctx.getSource())))
                        .then(Commands.literal("stop")
                                .executes(ctx -> executeRaidStop(ctx.getSource())))
                        .then(Commands.literal("trigger")
                                .executes(ctx -> executeRaidTrigger(ctx.getSource(), null))
                                .then(Commands.argument("tier", StringArgumentType.word())
                                        .suggests(TIER_SUGGESTIONS)
                                        .executes(ctx -> executeRaidTrigger(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "tier"))))))
                .then(Commands.literal("repair")
                        .executes(ctx -> executeRepair(ctx.getSource())))
                .then(Commands.literal("scan")
                        .then(Commands.literal("pos1")
                                .executes(ctx -> executeScanCorner(ctx.getSource(), true)))
                        .then(Commands.literal("pos2")
                                .executes(ctx -> executeScanCorner(ctx.getSource(), false)))
                        .then(Commands.literal("clear")
                                .executes(ctx -> executeScanClear(ctx.getSource())))
                        .then(Commands.literal("save")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> executeScanSave(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "name"),
                                                "custom"))
                                        .then(Commands.argument("category", StringArgumentType.word())
                                                .executes(ctx -> executeScanSave(
                                                        ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "name"),
                                                        StringArgumentType.getString(ctx, "category")))))))
                .then(Commands.literal("city")
                        .then(Commands.literal("presets")
                                .executes(ctx -> executeCityPresets(ctx.getSource())))
                        .then(Commands.literal("status")
                                .executes(ctx -> executeCityStatus(ctx.getSource())))
                        .then(Commands.literal("cancel")
                                .executes(ctx -> executeCityCancel(ctx.getSource())))
                        .then(Commands.literal("demolish")
                                .executes(ctx -> executeCityDemolish(ctx.getSource())))
                        .then(Commands.literal("plan")
                                .then(Commands.argument("preset", StringArgumentType.word())
                                        .suggests(CITY_PRESET_SUGGESTIONS)
                                        .executes(ctx -> executeCityPlan(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "preset")))))
                        .then(Commands.literal("build")
                                .then(Commands.argument("preset", StringArgumentType.word())
                                        .suggests(CITY_PRESET_SUGGESTIONS)
                                        .executes(ctx -> executeCityBuild(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "preset"),
                                                null))
                                        .then(Commands.argument("theme_prompt", StringArgumentType.greedyString())
                                                .executes(ctx -> executeCityBuild(
                                                        ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "preset"),
                                                        StringArgumentType.getString(ctx, "theme_prompt"))))))
                        .then(Commands.argument("preset", StringArgumentType.word())
                                .suggests(CITY_PRESET_SUGGESTIONS)
                                .executes(ctx -> executeCityBuild(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "preset"),
                                        null))
                                .then(Commands.argument("theme_prompt", StringArgumentType.greedyString())
                                        .executes(ctx -> executeCityBuild(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "preset"),
                                                StringArgumentType.getString(ctx, "theme_prompt")))))));
    }

    private static ArgumentBuilder<CommandSourceStack, ?> buildTemplateBranch(boolean isBuild) {
        return Commands.argument("template", ResourceLocationArgument.id())
                .suggests(TEMPLATE_SUGGESTIONS)
                .executes(ctx -> executeTransformCommand(
                        ctx.getSource(),
                        ResourceLocationArgument.getId(ctx, "template"),
                        null,
                        null,
                        isBuild))
                .then(Commands.argument("facing", StringArgumentType.word())
                        .suggests(FACING_SUGGESTIONS)
                        .executes(ctx -> executeTransformCommand(
                                ctx.getSource(),
                                ResourceLocationArgument.getId(ctx, "template"),
                                StringArgumentType.getString(ctx, "facing"),
                                null,
                                isBuild))
                        .then(Commands.argument("mirror", StringArgumentType.word())
                                .suggests(MIRROR_SUGGESTIONS)
                                .executes(ctx -> executeTransformCommand(
                                        ctx.getSource(),
                                        ResourceLocationArgument.getId(ctx, "template"),
                                        StringArgumentType.getString(ctx, "facing"),
                                        StringArgumentType.getString(ctx, "mirror"),
                                        isBuild))));
    }

    private static int executeStatus(CommandSourceStack src) {
        String message = formatStatusMessage(
                TemplateRegistry.all().size(),
                BuildQueueManager.pendingJobCount(),
                ActiveReservationTracker.count(),
                BuildQueueManager.getBlocksPerTick()
        );
        src.sendSuccess(() -> Component.literal(message), false);
        return 1;
    }

    private static int executeList(CommandSourceStack src) {
        List<BlueprintDefinition> blueprints = TemplateRegistry.all().values().stream()
                .sorted(Comparator.comparing(bp -> bp.id().toString()))
                .toList();

        if (blueprints.isEmpty()) {
            src.sendSuccess(() -> Component.literal("No Charterwright templates registered."), false);
            return 1;
        }

        src.sendSuccess(() -> Component.literal("Charterwright Templates (" + blueprints.size() + "):"), false);
        for (BlueprintDefinition bp : blueprints) {
            String line = formatTemplateEntry(bp);
            src.sendSuccess(() -> Component.literal(line), false);
        }
        return blueprints.size();
    }

    private static int executeClear(CommandSourceStack src) {
        int reservationsBefore = ActiveReservationTracker.count();
        int clearedJobs = BuildQueueManager.clearQueue();
        int cancelledCities = src.getServer() != null ? CityBuildQueueManager.cancelAll(src.getServer()) : 0;
        int deconstructed = 0;
        if (src.getLevel() != null && src.getServer() != null) {
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(src.getServer());
            List<ZoneBuildJobEngine.ActiveZoneJob> activeJobs = ZoneBuildJobEngine.activeJobs();
            for (ZoneBuildJobEngine.ActiveZoneJob activeJob : activeJobs) {
                ZoneStructureRecord st = activeJob.structure();
                if (st.status() == ZoneStructureStatus.SITE_PREP
                        || st.status() == ZoneStructureStatus.BUILDING
                        || st.status() == ZoneStructureStatus.WAITING_FOR_RESOURCES) {
                    Optional<CivicZoneRecord> zoneOpt = zoneData.getById(activeJob.zoneId());
                    if (zoneOpt.isPresent()) {
                        ZoneBuildJobEngine.EnqueueResult res = ZoneBuildJobEngine.startDeconstruct(zoneOpt.get(), st, zoneData);
                        if (res.started()) {
                            deconstructed++;
                        }
                    }
                }
            }
        }
        final int finalCities = cancelledCities;
        final int finalDeconstructed = deconstructed;
        src.sendSuccess(
                () -> Component.literal(
                        "Cleared " + clearedJobs + " queued/active job(s) and "
                                + reservationsBefore + " active reservation(s)."
                                + (finalCities > 0 || finalDeconstructed > 0
                                ? " Cancelled " + finalCities + " city build(s) and queued "
                                + finalDeconstructed + " zone teardown(s)."
                                : "")),
                true
        );
        return 1;
    }

    private static int executeTransformCommand(
            CommandSourceStack src,
            ResourceLocation rawId,
            @Nullable String rawFacing,
            @Nullable String rawMirror,
            boolean isBuild
    ) {
        return isBuild
                ? executeBuild(src, rawId, rawFacing, rawMirror)
                : executeValidate(src, rawId, rawFacing, rawMirror);
    }

    static int executeValidate(
            CommandSourceStack src,
            ResourceLocation rawId,
            @Nullable String rawFacing,
            @Nullable String rawMirror
    ) {
        ResolvedBlueprint resolved = prepareTransformedBlueprint(
                rawId, rawFacing, rawMirror, resolveDefaultFacing(src));
        if (!resolved.valid()) {
            src.sendFailure(Component.literal(resolved.error()));
            return 0;
        }

        ServerLevel level = src.getLevel();
        if (level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }

        BlueprintDefinition transformed = resolved.transformed();
        BlockPos origin = BlockPos.containing(src.getPosition()).above();
        ServerPlayer player = src.getPlayer();
        @Nullable UUID requesterId = player != null ? player.getUUID() : null;
        StructuralSanitizer.SanitizationResult result = StructuralSanitizer.sanitize(
                level, origin, transformed, transformed.defaultTerrainPolicy(), requesterId);

        if (!result.valid()) {
            src.sendFailure(Component.literal(
                    "Validation FAILED for '" + transformed.id() + "': " + result.reason()));
            return 0;
        }

        src.sendSuccess(() -> Component.literal(
                "Validation PASSED for '" + transformed.id() + "' [facing="
                        + resolved.targetFacing().getName()
                        + ", mirror=" + resolved.mirror().getSerializedName()
                        + "] at " + origin.toShortString()
                        + " | Blocks: " + result.safeBlocks().size()
                        + " | Clearable clutter: " + result.clearablePositions().size()
                        + (result.settlementId().isPresent() ? " | Settlement: " + result.settlementId().get() : "")
        ), false);
        return 1;
    }

    static int executeBuild(
            CommandSourceStack src,
            ResourceLocation rawId,
            @Nullable String rawFacing,
            @Nullable String rawMirror
    ) {
        ResolvedBlueprint resolved = prepareTransformedBlueprint(
                rawId, rawFacing, rawMirror, resolveDefaultFacing(src));
        if (!resolved.valid()) {
            src.sendFailure(Component.literal(resolved.error()));
            return 0;
        }

        ServerLevel level = src.getLevel();
        if (level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }

        BlueprintDefinition transformed = resolved.transformed();
        BlueprintDefinition baseBlueprint = resolveTemplate(rawId).orElse(transformed);
        BlockPos origin = BlockPos.containing(src.getPosition());
        ServerPlayer player = src.getPlayer();
        @Nullable UUID requesterId = player != null ? player.getUUID() : null;
        UUID ownerId = player != null ? player.getUUID() : BuildQueueManager.SYSTEM_OWNER_ID;
        String ownerName = player != null ? player.getName().getString() : "Architect";
        boolean creativeMode = player == null || player.getAbilities().instabuild;

        if (src.getServer() != null) {
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(src.getServer());
            Optional<CivicZoneRecord> zoneOpt = zoneData.findContainingPos(level.dimension(), origin);
            boolean autoPlaced = false;
            CivicZoneRecord zone;

            if (zoneOpt.isPresent()) {
                zone = zoneOpt.get();
            } else {
                BoundingBox localBox = StructuralSanitizer.computeBoundingBox(BlockPos.ZERO, transformed);
                BlockPos adjustedOrigin = new BlockPos(
                        origin.getX() - localBox.minX(),
                        origin.getY() - localBox.minY(),
                        origin.getZ() - localBox.minZ()
                );
                BoundingBox worldBox = StructuralSanitizer.computeBoundingBox(adjustedOrigin, transformed);
                CivicCorePairingService.PairingResult pairing = CivicCorePairingService.autoPlaceCivicCoreForBuild(
                        level, worldBox, resolved.targetFacing(), ownerId, ownerName, true);
                if (!pairing.paired() || pairing.zone() == null) {
                    src.sendFailure(Component.literal("Failed to auto-place Civic Core: " + pairing.message()));
                    return 0;
                }
                zone = pairing.zone();
                autoPlaced = true;
            }

            ZoneBuildJobEngine.EnqueueResult enqueue = ZoneBuildJobEngine.startZoneBuild(
                    zone,
                    baseBlueprint,
                    origin,
                    resolved.targetFacing(),
                    MirrorMode.fromVanillaMirror(resolved.mirror()),
                    RegionalPalette.DEFAULT,
                    baseBlueprint.defaultTerrainPolicy(),
                    creativeMode,
                    StructuralSanitizer.WorldView.fromServerLevel(level),
                    zoneData
            );
            if (!enqueue.started()) {
                src.sendFailure(Component.literal("Build rejected: " + enqueue.message()));
                return 0;
            }
            final boolean wasAutoPlaced = autoPlaced;
            src.sendSuccess(() -> Component.literal(
                    (wasAutoPlaced ? "[Civic Core Auto-Placed] " : "") + enqueue.message()), true);
            return 1;
        }

        StructuralSanitizer.SanitizationResult result = StructuralSanitizer.sanitize(
                level, origin, transformed, transformed.defaultTerrainPolicy(), requesterId);

        if (!result.valid()) {
            src.sendFailure(Component.literal("Sanitizer rejected build: " + result.reason()));
            return 0;
        }

        try {
            var job = BuildQueueManager.enqueue(
                    level,
                    ownerId,
                    result.settlementId(),
                    origin,
                    transformed,
                    result,
                    JobType.BUILD
            );
            src.sendSuccess(() -> Component.literal(
                    "Queued '" + transformed.id() + "' [facing=" + resolved.targetFacing().getName()
                            + ", mirror=" + resolved.mirror().getSerializedName()
                            + "] (" + job.totalBlocks + " blocks, "
                            + result.clearablePositions().size() + " clearable) at " + origin.toShortString()
            ), true);
            return 1;
        } catch (IllegalStateException | IllegalArgumentException ex) {
            src.sendFailure(Component.literal("Failed to enqueue build: " + ex.getMessage()));
            return 0;
        }
    }

    static int executeGenerate(
            CommandSourceStack src,
            String prompt,
            AiProviderConfig config,
            AiBlueprintGenerator generator
    ) {
        if (config == null || config.mode() == com.ariesninja.charterwright.ai.AiProviderMode.DISABLED) {
            src.sendFailure(Component.literal(
                    "AI blueprint generation is DISABLED in server config (ai.mode = DISABLED)."));
            return 0;
        }
        if (prompt == null || prompt.isBlank()) {
            src.sendFailure(Component.literal("Generation prompt must not be blank."));
            return 0;
        }

        ServerPlayer player = src.getPlayer();
        @Nullable UUID sanitizerRequesterId = player != null ? player.getUUID() : null;
        UUID jobOwnerId = player != null ? player.getUUID() : BuildQueueManager.SYSTEM_OWNER_ID;
        BlockPos targetOrigin = BlockPos.containing(src.getPosition());
        Direction targetFacing = resolveDefaultFacing(src);
        ServerLevel level = src.getLevel();
        MinecraftServer server = src.getServer();

        src.sendSuccess(() -> Component.literal(
                "Generating blueprint asynchronously (" + config.mode() + " / " + config.model() + ")..."), false);

        generator.generateAsync(jobOwnerId, prompt, config).whenComplete((result, throwable) -> {
            Runnable completionTask = () -> handleGenerationCompletion(
                    src, level, jobOwnerId, sanitizerRequesterId, targetOrigin, targetFacing, config, result, throwable);
            if (server != null) {
                server.execute(completionTask);
            } else {
                completionTask.run();
            }
        });
        return 1;
    }

    static void handleGenerationCompletion(
            CommandSourceStack src,
            @Nullable ServerLevel level,
            UUID jobOwnerId,
            @Nullable UUID sanitizerRequesterId,
            BlockPos targetOrigin,
            Direction targetFacing,
            AiProviderConfig config,
            @Nullable AiGenerationResult result,
            @Nullable Throwable throwable
    ) {
        if (throwable != null) {
            String msg = throwable.getMessage() != null
                    ? throwable.getMessage()
                    : throwable.getClass().getSimpleName();
            src.sendFailure(Component.literal("AI generation error: " + config.redactSecret(msg)));
            return;
        }
        if (result == null || !result.success() || result.blueprint() == null) {
            String err = result != null && result.errorMessage() != null
                    ? config.redactSecret(result.errorMessage())
                    : "Unknown generation failure.";
            src.sendFailure(Component.literal("AI generation failed: " + err));
            return;
        }

        BlueprintDefinition generated = result.blueprint();
        TemplateRegistry.registerRuntime(generated);

        Rotation rotation = BlueprintTransformer.rotationForFacing(generated.defaultFacing(), targetFacing);
        BlueprintDefinition transformed = BlueprintTransformer.transform(generated, rotation, Mirror.NONE);

        if (level == null) {
            src.sendSuccess(() -> Component.literal(
                    "Generated & registered '" + generated.id() + "' (" + generated.blocks().size()
                            + " blocks). Run /charterwright build " + generated.id().getPath() + " in a world."), false);
            return;
        }

        if (level.getServer() != null) {
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
            Optional<CivicZoneRecord> zoneOpt = zoneData.findContainingPos(level.dimension(), targetOrigin);
            CivicZoneRecord zone;
            boolean autoPlaced = false;
            if (zoneOpt.isPresent()) {
                zone = zoneOpt.get();
            } else {
                BoundingBox localBox = StructuralSanitizer.computeBoundingBox(BlockPos.ZERO, transformed);
                BlockPos adjustedOrigin = new BlockPos(
                        targetOrigin.getX() - localBox.minX(),
                        targetOrigin.getY() - localBox.minY(),
                        targetOrigin.getZ() - localBox.minZ()
                );
                BoundingBox worldBox = StructuralSanitizer.computeBoundingBox(adjustedOrigin, transformed);
                String ownerName = sanitizerRequesterId != null ? "Architect" : "System";
                if (src.getPlayer() != null) {
                    ownerName = src.getPlayer().getName().getString();
                }
                CivicCorePairingService.PairingResult pairing = CivicCorePairingService.autoPlaceCivicCoreForBuild(
                        level, worldBox, targetFacing, jobOwnerId, ownerName, true);
                if (!pairing.paired() || pairing.zone() == null) {
                    src.sendFailure(Component.literal(
                            "Generated template '" + generated.id() + "' registered, but Civic Core auto-placement failed: "
                                    + config.redactSecret(pairing.message())));
                    return;
                }
                zone = pairing.zone();
                autoPlaced = true;
            }
            boolean creativeMode = src.getPlayer() == null || src.getPlayer().getAbilities().instabuild;
            ZoneBuildJobEngine.EnqueueResult enqueue = ZoneBuildJobEngine.startZoneBuild(
                    zone,
                    generated,
                    targetOrigin,
                    targetFacing,
                    MirrorMode.NONE,
                    RegionalPalette.DEFAULT,
                    generated.defaultTerrainPolicy(),
                    creativeMode,
                    StructuralSanitizer.WorldView.fromServerLevel(level),
                    zoneData
            );
            if (!enqueue.started()) {
                src.sendFailure(Component.literal(
                        "Generated template '" + generated.id() + "' registered, but build failed: "
                                + config.redactSecret(enqueue.message())));
                return;
            }
            final boolean wasAutoPlaced = autoPlaced;
            src.sendSuccess(() -> Component.literal(
                    (wasAutoPlaced ? "[Civic Core Auto-Placed] " : "") + enqueue.message()), true);
            return;
        }

        StructuralSanitizer.SanitizationResult sanitized = StructuralSanitizer.sanitize(
                level, targetOrigin, transformed, transformed.defaultTerrainPolicy(), sanitizerRequesterId);
        if (!sanitized.valid()) {
            src.sendFailure(Component.literal(
                    "Generated template '" + generated.id() + "' was registered, but site validation failed at "
                            + targetOrigin.toShortString() + ": " + sanitized.reason()
                            + ". Run '/charterwright build " + generated.id().getPath() + "' at a clear site."));
            return;
        }

        try {
            var job = BuildQueueManager.enqueue(
                    level, jobOwnerId, sanitized.settlementId(), targetOrigin, transformed, sanitized, JobType.BUILD);
            src.sendSuccess(() -> Component.literal(
                    "Generated & queued '" + generated.id() + "' [facing=" + targetFacing.getName()
                            + "] (" + job.totalBlocks + " blocks, "
                            + sanitized.clearablePositions().size() + " clearable) at "
                            + targetOrigin.toShortString()
            ), true);
        } catch (IllegalStateException | IllegalArgumentException ex) {
            src.sendFailure(Component.literal(
                    "Generated template '" + generated.id() + "' was registered, but enqueue failed: "
                            + config.redactSecret(ex.getMessage())
                            + ". Run '/charterwright build " + generated.id().getPath() + "' elsewhere."));
        }
    }

    private static int executeSettlementInfo(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        if (server == null || level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        return executeSettlementInfo(src, CharterSavedData.get(server), level.dimension(), BlockPos.containing(src.getPosition()));
    }

    public static int executeSettlementInfo(
            CommandSourceStack src,
            CharterSavedData data,
            ResourceKey<Level> dimension,
            BlockPos pos
    ) {
        Optional<SettlementRecord> found = SettlementManager.findAt(data, dimension, pos);
        if (found.isEmpty()) {
            src.sendFailure(Component.literal("No settlement found at " + pos.toShortString() + "."));
            return 0;
        }
        SettlementRecord record = found.get();
        String message = String.format(
                "Settlement '%s' [%s] | Tier: %s | Owner: %s | Members: %d | Charter Stone: (%s) | Bounds: X[%d..%d], Z[%d..%d] | Perks: %s",
                record.name(),
                record.settlementId(),
                record.tier().displayName(),
                record.ownerUuid(),
                record.authorizedPlayers().size(),
                record.charterStonePos().toShortString(),
                record.minX(),
                record.maxX(),
                record.minZ(),
                record.maxZ(),
                record.tier().formatPerksSummary()
        );
        src.sendSuccess(() -> Component.literal(message), false);
        return 1;
    }

    private static int executeSettlementList(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        if (server == null) {
            src.sendFailure(Component.literal("No server available."));
            return 0;
        }
        return executeSettlementList(src, CharterSavedData.get(server));
    }

    public static int executeSettlementList(CommandSourceStack src, CharterSavedData data) {
        List<SettlementRecord> settlements = SettlementManager.all(data).stream()
                .sorted(Comparator.comparing(SettlementRecord::name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(SettlementRecord::settlementId))
                .toList();

        if (settlements.isEmpty()) {
            src.sendSuccess(() -> Component.literal("No Charterwright settlements registered."), false);
            return 1;
        }

        src.sendSuccess(() -> Component.literal("Charterwright Settlements (" + settlements.size() + "):"), false);
        for (SettlementRecord record : settlements) {
            String line = String.format(
                    " - %s | Tier: %s | Dim: %s | Bounds: X[%d..%d], Z[%d..%d]",
                    record.name(),
                    record.tier().displayName(),
                    record.dimension().location(),
                    record.minX(),
                    record.maxX(),
                    record.minZ(),
                    record.maxZ()
            );
            src.sendSuccess(() -> Component.literal(line), false);
        }
        return settlements.size();
    }

    private static int executeSettlementUpgrade(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        if (server == null || level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        ServerPlayer player = src.getPlayer();
        @Nullable UUID actorUuid = player != null ? player.getUUID() : null;
        return executeSettlementUpgrade(
                src,
                CharterSavedData.get(server),
                level.dimension(),
                BlockPos.containing(src.getPosition()),
                actorUuid
        );
    }

    public static int executeSettlementUpgrade(
            CommandSourceStack src,
            CharterSavedData data,
            ResourceKey<Level> dimension,
            BlockPos pos,
            @Nullable UUID actorUuid
    ) {
        if (actorUuid == null) {
            src.sendFailure(Component.literal("Only the settlement owner can upgrade a settlement."));
            return 0;
        }
        Optional<SettlementRecord> found = SettlementManager.findAt(data, dimension, pos);
        if (found.isEmpty()) {
            src.sendFailure(Component.literal("No settlement found at " + pos.toShortString() + "."));
            return 0;
        }
        SettlementRecord current = found.get();
        if (!current.ownerUuid().equals(actorUuid)) {
            src.sendFailure(Component.literal("Only the owner of '" + current.name() + "' can upgrade it."));
            return 0;
        }

        SettlementManager.OperationResult result = SettlementManager.upgradeTier(data, current.settlementId());
        if (!result.success() || result.settlement() == null) {
            src.sendFailure(Component.literal(result.message()));
            return 0;
        }

        SettlementRecord upgraded = result.settlement();
        zoneDataSyncIfServer(src, upgraded);
        String msg = String.format(
                "%s New bounds: X[%d..%d], Z[%d..%d]. Perks: %s.",
                result.message(),
                upgraded.minX(),
                upgraded.maxX(),
                upgraded.minZ(),
                upgraded.maxZ(),
                upgraded.tier().formatPerksSummary()
        );
        src.sendSuccess(() -> Component.literal(msg), true);
        return 1;
    }

    public static int executeSettlementAbandonPrompt(CommandSourceStack src) {
        src.sendFailure(Component.literal(
                "To permanently abandon the settlement at your position, type: /charterwright settlement abandon confirm"));
        return 0;
    }

    private static int executeSettlementAbandonConfirm(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        if (server == null || level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        ServerPlayer player = src.getPlayer();
        @Nullable UUID actorUuid = player != null ? player.getUUID() : null;
        BlockPos abandonPos = BlockPos.containing(src.getPosition());
        CharterSavedData settlementData = CharterSavedData.get(server);
        Optional<UUID> targetSettlementId = SettlementManager.findAt(settlementData, level.dimension(), abandonPos)
                .map(SettlementRecord::settlementId);
        int res = executeSettlementAbandon(
                src,
                settlementData,
                level.dimension(),
                abandonPos,
                actorUuid,
                true
        );
        if (res == 1) {
            targetSettlementId.ifPresent(id -> {
                SettlementGarrisonManager.despawnForServerLevel(level, id);
                SettlementLeaderManager.despawnForServerLevel(level, id);
                SettlementCitizenManager.despawnForServerLevel(level, id);
            });
        }
        return res;
    }

    public static int executeSettlementAbandon(
            CommandSourceStack src,
            CharterSavedData data,
            ResourceKey<Level> dimension,
            BlockPos pos,
            @Nullable UUID actorUuid,
            boolean confirmed
    ) {
        if (!confirmed) {
            return executeSettlementAbandonPrompt(src);
        }
        if (actorUuid == null) {
            src.sendFailure(Component.literal("Only the settlement owner can abandon a settlement."));
            return 0;
        }
        Optional<SettlementRecord> found = SettlementManager.findAt(data, dimension, pos);
        if (found.isEmpty()) {
            src.sendFailure(Component.literal("No settlement found at " + pos.toShortString() + "."));
            return 0;
        }

        SettlementManager.OperationResult result = SettlementManager.abandonSettlement(
                data, found.get().settlementId(), actorUuid, false);
        if (!result.success()) {
            src.sendFailure(Component.literal(result.message()));
            return 0;
        }
        src.sendSuccess(() -> Component.literal(result.message()), true);
        return 1;
    }

    static ResolvedBlueprint prepareTransformedBlueprint(
            @Nullable ResourceLocation rawTemplateId,
            @Nullable String rawFacing,
            @Nullable String rawMirror,
            Direction defaultFacing
    ) {
        if (rawTemplateId == null) {
            return ResolvedBlueprint.fail("Template ID must not be empty.");
        }

        Optional<BlueprintDefinition> found = resolveTemplate(rawTemplateId);
        if (found.isEmpty()) {
            ResourceLocation displayId = ResourceLocation.DEFAULT_NAMESPACE.equals(rawTemplateId.getNamespace())
                    ? ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, rawTemplateId.getPath())
                    : rawTemplateId;
            return ResolvedBlueprint.fail("Unknown template: " + displayId);
        }

        Direction targetFacing;
        if (rawFacing == null) {
            targetFacing = (defaultFacing == null || defaultFacing.getAxis() == Direction.Axis.Y)
                    ? Direction.NORTH
                    : defaultFacing;
        } else {
            Optional<Direction> parsedFacing = parseFacing(rawFacing);
            if (parsedFacing.isEmpty()) {
                return ResolvedBlueprint.fail(
                        "Invalid facing '" + rawFacing + "'. Expected: north, south, east, west.");
            }
            targetFacing = parsedFacing.get();
        }

        Mirror mirror;
        if (rawMirror == null) {
            mirror = Mirror.NONE;
        } else {
            Optional<Mirror> parsedMirror = parseMirror(rawMirror);
            if (parsedMirror.isEmpty()) {
                return ResolvedBlueprint.fail(
                        "Invalid mirror '" + rawMirror + "'. Expected: none, left_right, front_back.");
            }
            mirror = parsedMirror.get();
        }

        BlueprintDefinition base = found.get();
        Rotation rotation = BlueprintTransformer.rotationForFacing(base.defaultFacing(), targetFacing);
        BlueprintDefinition transformed = BlueprintTransformer.transform(base, rotation, mirror);
        return ResolvedBlueprint.ok(transformed, targetFacing, mirror);
    }

    static Optional<ResourceLocation> parseTemplateId(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String trimmed = raw.trim();
        String normalized = trimmed.contains(":") ? trimmed : Charterwright.MODID + ":" + trimmed;
        return Optional.ofNullable(ResourceLocation.tryParse(normalized));
    }

    public static Optional<BlueprintDefinition> resolveTemplate(ResourceLocation rawId) {
        if (rawId == null) {
            return Optional.empty();
        }
        Optional<BlueprintDefinition> direct = TemplateRegistry.get(rawId);
        if (direct.isPresent()) {
            return direct;
        }
        if (ResourceLocation.DEFAULT_NAMESPACE.equals(rawId.getNamespace())) {
            Optional<BlueprintDefinition> modPrefixed =
                    TemplateRegistry.get(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, rawId.getPath()));
            if (modPrefixed.isPresent()) {
                return modPrefixed;
            }
        }
        if ("grand_library".equals(rawId.getPath())) {
            return TemplateRegistry.get(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, "library_archive"));
        }
        return Optional.empty();
    }

    static Optional<Direction> parseFacing(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "north" -> Optional.of(Direction.NORTH);
            case "south" -> Optional.of(Direction.SOUTH);
            case "east" -> Optional.of(Direction.EAST);
            case "west" -> Optional.of(Direction.WEST);
            default -> Optional.empty();
        };
    }

    static Optional<Mirror> parseMirror(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "none" -> Optional.of(Mirror.NONE);
            case "left_right" -> Optional.of(Mirror.LEFT_RIGHT);
            case "front_back" -> Optional.of(Mirror.FRONT_BACK);
            default -> Optional.empty();
        };
    }

    static Direction resolveDefaultFacing(@Nullable CommandSourceStack source) {
        if (source == null) {
            return Direction.NORTH;
        }
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return Direction.NORTH;
        }
        return resolveDefaultFacingFromLook(player.getDirection());
    }

    static Direction resolveDefaultFacingFromLook(@Nullable Direction playerLook) {
        if (playerLook == null || playerLook.getAxis() == Direction.Axis.Y) {
            return Direction.NORTH;
        }
        return playerLook.getOpposite();
    }

    static String formatStatusMessage(int templates, int queuedJobs, int reservations, int blocksPerTick) {
        return "Charterwright | Templates: " + templates
                + " | Queued Jobs: " + queuedJobs
                + " | Active Reservations: " + reservations
                + " | Blocks/Tick: " + blocksPerTick;
    }

    static String formatTemplateEntry(BlueprintDefinition bp) {
        Vec3i size = bp.size();
        return " - " + bp.id()
                + " | " + bp.displayName()
                + " | category=" + bp.category()
                + " | size=" + size.getX() + "x" + size.getY() + "x" + size.getZ();
    }

    public static int executeMaterials(CommandSourceStack src, ResourceLocation rawId) {
        Optional<BlueprintDefinition> found = resolveTemplate(rawId);
        if (found.isEmpty()) {
            ResourceLocation displayId = ResourceLocation.DEFAULT_NAMESPACE.equals(rawId.getNamespace())
                    ? ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, rawId.getPath())
                    : rawId;
            src.sendFailure(Component.literal("Unknown template: " + displayId));
            return 0;
        }

        BlueprintDefinition bp = found.get();
        Map<Item, Integer> reqs = BlueprintMaterialCalculator.calculateRequirements(bp);
        List<MaterialRequirement> ordered = BlueprintMaterialCalculator.toRequirementList(reqs);
        if (ordered.isEmpty()) {
            src.sendSuccess(() -> Component.literal("Template '" + bp.id() + "' requires no survival materials."), false);
            return 1;
        }

        int totalItems = ordered.stream().mapToInt(MaterialRequirement::count).sum();
        src.sendSuccess(() -> Component.literal(
                "Materials for '" + bp.id() + "' (" + bp.displayName() + ") | "
                        + ordered.size() + " item type(s), " + totalItems + " total item(s):"
        ), false);

        for (MaterialRequirement req : ordered) {
            String itemName = req.item().getDescription().getString();
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(req.item());
            String line = " - " + itemName + " (" + itemId + "): " + req.count();
            src.sendSuccess(() -> Component.literal(line), false);
        }
        return ordered.size();
    }

    private static int executeWorksites(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        if (server == null) {
            src.sendFailure(Component.literal("No server available."));
            return 0;
        }
        return executeWorksites(src, ConstructionSavedData.get(server));
    }

    public static int executeWorksites(CommandSourceStack src, ConstructionSavedData data) {
        List<WorksiteRecord> active = data.listActiveWorksites();
        if (active.isEmpty()) {
            src.sendSuccess(() -> Component.literal("No active or waiting Charterwright worksites."), false);
            return 1;
        }

        src.sendSuccess(() -> Component.literal("Active Construction Worksites (" + active.size() + "):"), false);
        for (WorksiteRecord record : active) {
            String line = String.format(
                    Locale.ROOT,
                    " - %s | At (%s) in %s | State: %s | Progress: %d/%d (%.1f%%)",
                    record.blueprintId(),
                    record.controllerPos().toShortString(),
                    record.dimension().location(),
                    record.state().name(),
                    record.cursorIndex(),
                    record.totalBlocks(),
                    record.progressPercent()
            );
            src.sendSuccess(() -> Component.literal(line), false);
        }
        return active.size();
    }

    public static int executeBuilderList(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        if (level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        List<? extends BuilderNpcEntity> builders = level.getEntities(CWEntities.BUILDER_NPC.get(), Entity::isAlive);
        if (builders.isEmpty()) {
            src.sendSuccess(() -> Component.literal("No Charterwright builders present in this dimension."), false);
            return 1;
        }

        src.sendSuccess(() -> Component.literal("Charterwright Builders (" + builders.size() + "):"), false);
        for (BuilderNpcEntity builder : builders) {
            BlockPos controllerPos = builder.getAssignedControllerPos();
            String siteText = controllerPos != null ? "(" + controllerPos.toShortString() + ")" : "Unassigned";
            String line = " - (" + builder.blockPosition().toShortString() + ")"
                    + " | State: " + builder.getBuilderState().name()
                    + " | Controller: " + siteText;
            src.sendSuccess(() -> Component.literal(line), false);
        }
        return builders.size();
    }

    public static int executeBuilderSpawn(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        if (level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        Vec3 spawnVec = src.getPosition();
        BuilderNpcEntity builder = CWEntities.BUILDER_NPC.get().create(level);
        if (builder == null) {
            src.sendFailure(Component.literal("Failed to instantiate Charterwright Builder entity."));
            return 0;
        }
        builder.moveTo(spawnVec.x, spawnVec.y, spawnVec.z, 0.0F, 0.0F);
        level.addFreshEntity(builder);

        BlockPos originPos = BlockPos.containing(spawnVec);
        ConstructionControllerBlockEntity nearestController = findNearestActiveController(level, originPos);
        if (nearestController != null) {
            builder.assignToWorksite(
                    nearestController.getJobId(),
                    nearestController.getBlockPos(),
                    nearestController.getOwnerUuid(),
                    nearestController.getSettlementId()
            );
            src.sendSuccess(() -> Component.literal(
                    "Spawned Charterwright Builder at (" + originPos.toShortString()
                            + ") and assigned to worksite (" + nearestController.getBlockPos().toShortString() + ")."
            ), true);
        } else {
            src.sendSuccess(() -> Component.literal(
                    "Spawned IDLE Charterwright Builder at (" + originPos.toShortString() + ")."
            ), true);
        }
        return 1;
    }

    public static int executeBuilderRecall(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        if (level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        List<? extends BuilderNpcEntity> builders = level.getEntities(
                CWEntities.BUILDER_NPC.get(),
                entity -> entity.isAlive() && entity.getAssignedControllerPos() != null
        );
        int recalled = 0;
        for (BuilderNpcEntity builder : builders) {
            BlockPos controllerPos = builder.getAssignedControllerPos();
            if (controllerPos == null) {
                continue;
            }
            BlockPos safePos = builder.findSafePerimeterStandPos(level, controllerPos)
                    .orElse(controllerPos.above());
            builder.getNavigation().stop();
            builder.setStuckTicks(0);
            builder.teleportTo(safePos.getX() + 0.5D, safePos.getY(), safePos.getZ() + 0.5D);
            recalled++;
        }
        final int recalledCount = recalled;
        src.sendSuccess(() -> Component.literal(
                "Recalled " + recalledCount + " assigned Charterwright builder(s) to their worksites."
        ), true);
        return recalledCount;
    }

    public static int executeResidentList(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        if (level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        List<? extends SettlerNpcEntity> residents = level.getEntities(CWEntities.SETTLER_NPC.get(), Entity::isAlive);
        if (residents.isEmpty()) {
            src.sendSuccess(() -> Component.literal("No Charterwright residents or guards present in this dimension."), false);
            return 1;
        }

        src.sendSuccess(() -> Component.literal("Charterwright Residents & Guards (" + residents.size() + "):"), false);
        for (SettlerNpcEntity npc : residents) {
            BlockPos homePos = npc.getHomePos();
            String homeText = homePos != null ? "(" + homePos.toShortString() + ")" : "Unassigned";
            String line = " - (" + npc.blockPosition().toShortString() + ")"
                    + " | Role: " + npc.getRole().displayName()
                    + " | Activity: " + npc.getActivity().displayName()
                    + " | Home: " + homeText;
            src.sendSuccess(() -> Component.literal(line), false);
        }
        return residents.size();
    }

    public static int executeCityPresets(CommandSourceStack src) {
        src.sendSuccess(() -> Component.literal("Charterwright City Presets (" + CityPreset.values().length + "):"), false);
        for (CityPreset preset : CityPreset.values()) {
            String line = String.format(
                    " - %s (%s) | Width: %dx%d | Palette: %s | Wall: %s",
                    preset.id(),
                    preset.displayName(),
                    preset.defaultCityWidth(),
                    preset.defaultCityWidth(),
                    preset.defaultPalette().displayName(),
                    preset.includePerimeterWall() ? "Yes" : "No"
            );
            src.sendSuccess(() -> Component.literal(line), false);
        }
        return CityPreset.values().length;
    }

    public static int executeCityStatus(CommandSourceStack src) {
        String summary = CityBuildQueueManager.formatStatusSummary();
        src.sendSuccess(() -> Component.literal(summary), false);
        return 1;
    }

    public static int executeCityCancel(CommandSourceStack src) {
        int cancelled = CityBuildQueueManager.cancelAll(src.getServer());
        src.sendSuccess(() -> Component.literal(
                "[Charterwright] Cancelled " + cancelled + " active city build(s) and released reservations."), true);
        return 1;
    }

    public static int executeCityDemolish(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        if (server == null || level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        BlockPos pos = BlockPos.containing(src.getPosition());
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        Optional<CivicZoneRecord> targetZoneOpt = zoneData.findContainingPos(level.dimension(), pos)
                .filter(CivicZoneRecord::cityPlannerZone)
                .or(() -> zoneData.findNearestZone(level.dimension(), pos).filter(CivicZoneRecord::cityPlannerZone));
        if (targetZoneOpt.isEmpty()) {
            src.sendFailure(Component.literal("No Charterwright City Planner zone found in this dimension."));
            return 0;
        }
        CivicZoneRecord zone = targetZoneOpt.get();
        if (level.isLoaded(zone.charterStonePos())
                && level.getBlockEntity(zone.charterStonePos()) instanceof CityPlannerBlockEntity planner) {
            String msg = planner.demolishCity(level);
            src.sendSuccess(() -> Component.literal(msg), true);
            return 1;
        }
        CityBuildQueueManager.cancelJobsForZone(level, zone.zoneId());
        zoneData.markDemolishing(zone.zoneId());
        SettlementGarrisonManager.despawnForServerLevel(level, zone.zoneId());
        SettlementLeaderManager.despawnForServerLevel(level, zone.zoneId());
        SettlementCitizenManager.despawnForServerLevel(level, zone.zoneId());
        int queued = 0;
        for (ZoneStructureRecord st : zone.structures()) {
            if (st.status() != ZoneStructureStatus.CANCELLED
                    && ZoneBuildJobEngine.startCityStructureDeconstruct(zone, st).started()) {
                queued++;
            }
        }
        if (!zone.cityInfrastructureBlocks().isEmpty()
                && ZoneBuildJobEngine.startCityInfrastructureDeconstruct(zone, zone.cityInfrastructureBlocks()).started()) {
            queued++;
        }
        if (queued == 0) {
            ZoneBuildJobEngine.finalizeCityDemolition(level, zone.zoneId(), zone.charterStonePos());
        }
        final int finalQueued = queued;
        src.sendSuccess(() -> Component.literal(
                "[Charterwright] Demolishing city '" + zone.name() + "' (" + finalQueued + " teardown job(s) queued)."),
                true);
        return 1;
    }

    public static int executeCityPlan(CommandSourceStack src, String rawPreset) {
        Optional<CityPreset> presetOpt = CityPreset.fromString(rawPreset);
        if (presetOpt.isEmpty()) {
            src.sendFailure(Component.literal(
                    "Unknown city preset '" + rawPreset + "'. Expected: medieval_market_town, fortified_border_keep, timberland_hamlet."));
            return 0;
        }
        CityPreset preset = presetOpt.get();
        BlockPos centerOrigin = BlockPos.containing(src.getPosition());
        CityLayoutPlanner.PlanningOptions opts = CityLayoutPlanner.PlanningOptions.fromPreset(preset);
        CityLayoutPlan plan = CityLayoutPlanner.planCity(
                centerOrigin, preset, opts, TemplateRegistry.all(), null);

        String summary = String.format(
                "[Charterwright] Dry-Run City Plan '%s' at (%s) | Bounds: X[%d..%d], Z[%d..%d] | Lots: %d | Road Blocks: %d | Lamps: %d | Wall Blocks: %d",
                plan.presetName(),
                centerOrigin.toShortString(),
                plan.cityBounds().minX(),
                plan.cityBounds().maxX(),
                plan.cityBounds().minZ(),
                plan.cityBounds().maxZ(),
                plan.lots().size(),
                plan.roadNetwork().roadBlocks().size(),
                plan.roadNetwork().lampBlocks().size(),
                plan.roadNetwork().perimeterWallBlocks().size()
        );
        src.sendSuccess(() -> Component.literal(summary), false);
        return 1;
    }

    public static int executeCityBuild(CommandSourceStack src, String rawPreset, @Nullable String themePrompt) {
        Optional<CityPreset> presetOpt = CityPreset.fromString(rawPreset);
        if (presetOpt.isEmpty()) {
            src.sendFailure(Component.literal(
                    "Unknown city preset '" + rawPreset + "'. Expected: medieval_market_town, fortified_border_keep, timberland_hamlet."));
            return 0;
        }
        ServerLevel level = src.getLevel();
        if (level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        CityPreset preset = presetOpt.get();
        BlockPos centerOrigin = BlockPos.containing(src.getPosition());
        ServerPlayer player = src.getPlayer();
        UUID actorUuid = player != null ? player.getUUID() : BuildQueueManager.SYSTEM_OWNER_ID;
        String actorName = player != null ? player.getName().getString() : "Architect";
        CityLayoutPlanner.PlanningOptions baseOpts = CityLayoutPlanner.PlanningOptions.fromPreset(preset);

        BlockPos plannerPos = ensureCityPlannerPlaced(level, centerOrigin, actorUuid, actorName, preset);

        if (themePrompt == null || themePrompt.isBlank()) {
            CityBuildQueueManager.CityLaunchResult result = CityBuildQueueManager.planAndLaunchCity(
                    level, plannerPos, actorUuid, preset, baseOpts, preset.displayName());
            if (!result.success()) {
                src.sendFailure(Component.literal(result.message()));
                return 0;
            }
            registerCityLotsInZoneData(level, plannerPos, result, actorUuid, actorName, player);
            src.sendSuccess(() -> Component.literal(result.message()), true);
            return 1;
        }

        AiProviderConfig aiConfig = AiProviderConfig.fromServerConfig();
        if (aiConfig.mode() == com.ariesninja.charterwright.ai.AiProviderMode.DISABLED) {
            src.sendFailure(Component.literal(
                    "[Charterwright] AI city theme customization is disabled in charterwright-server.toml; run without theme prompt for offline presets."));
            return 0;
        }

        src.sendSuccess(() -> Component.literal(
                "[Charterwright] Requesting AI city theme (" + Config.getCityAiThemeModel() + ") for '" + preset.displayName() + "'..."
        ), false);

        AI_CITY_PLANNER.customizeAsync(actorUuid, preset, themePrompt, aiConfig, Config.getCityAiThemeModel())
                .whenComplete((aiResult, err) -> {
                    MinecraftServer server = src.getServer();
                    if (server == null) {
                        return;
                    }
                    server.execute(() -> {
                        if (err != null || aiResult == null || !aiResult.success() || aiResult.themePlan() == null) {
                            String reason = err != null
                                    ? err.getMessage()
                                    : (aiResult != null ? aiResult.errorMessage() : "Unknown error");
                            src.sendFailure(Component.literal(
                                    "[Charterwright] AI city theme failed: " + reason));
                            return;
                        }
                        var themePlan = aiResult.themePlan();
                        CityLayoutPlanner.PlanningOptions themedOpts = themePlan.toPlanningOptions(baseOpts);
                        CityBuildQueueManager.CityLaunchResult launch = CityBuildQueueManager.planAndLaunchCity(
                                level, plannerPos, actorUuid, preset, themedOpts, themePlan.themeName());
                        if (!launch.success()) {
                            src.sendFailure(Component.literal(launch.message()));
                        } else {
                            registerCityLotsInZoneData(level, plannerPos, launch, actorUuid, actorName, player);
                            src.sendSuccess(() -> Component.literal(launch.message()), true);
                        }
                    });
                });
        return 1;
    }

    private static BlockPos ensureCityPlannerPlaced(
            ServerLevel level,
            BlockPos centerOrigin,
            UUID actorUuid,
            String actorName,
            CityPreset preset
    ) {
        BlockPos chosen = centerOrigin;
        if (!(level.getBlockState(chosen).getBlock() instanceof com.ariesninja.charterwright.block.CityPlannerBlock)) {
            BlockPos[] candidates = {
                    centerOrigin,
                    centerOrigin.west(),
                    centerOrigin.east(),
                    centerOrigin.north(),
                    centerOrigin.south()
            };
            for (BlockPos candidate : candidates) {
                if (!level.isInWorldBounds(candidate) || !level.isLoaded(candidate)) {
                    continue;
                }
                BlockState existing = level.getBlockState(candidate);
                if (level.getBlockEntity(candidate) == null
                        && !StructuralSanitizer.isProtectedCoreBlock(existing)
                        && (existing.isAir() || existing.canBeReplaced())) {
                    chosen = candidate;
                    break;
                }
            }
            if (level.isInWorldBounds(chosen.below()) && level.isLoaded(chosen.below())) {
                BlockState belowState = level.getBlockState(chosen.below());
                if (belowState.isAir() || !belowState.blocksMotion()) {
                    level.setBlock(chosen.below(), Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
            if (level.isInWorldBounds(chosen) && level.isLoaded(chosen)) {
                level.setBlock(chosen, CWBlocks.CITY_PLANNER.get().defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        if (level.getBlockEntity(chosen) instanceof CityPlannerBlockEntity planner) {
            planner.setSelectedPreset(preset);
            planner.ensureZoneRegistered(level, actorUuid, actorName);
        }
        return chosen;
    }

    private static void registerCityLotsInZoneData(
            ServerLevel level,
            BlockPos plannerPos,
            CityBuildQueueManager.CityLaunchResult launch,
            UUID actorUuid,
            String actorName,
            @Nullable ServerPlayer player
    ) {
        if (level.getServer() == null || launch.job() == null || launch.plan() == null) {
            return;
        }
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(level.getServer());
        UUID resolvedZoneId = (level.getBlockEntity(plannerPos) instanceof CityPlannerBlockEntity planner)
                ? planner.ensureZoneRegistered(level, actorUuid, actorName)
                : zoneData.findByAnchorPos(level.dimension(), plannerPos).map(CivicZoneRecord::zoneId).orElse(UUID.randomUUID());
        boolean creative = player == null || player.getAbilities().instabuild;
        for (ZonedLot lot : launch.plan().lots()) {
            UUID lotStructId = UUID.nameUUIDFromBytes(
                    (launch.job().cityJobId() + ":" + lot.lotId()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            ZoneStructureRecord st = new ZoneStructureRecord(
                    lotStructId,
                    resolvedZoneId,
                    lot.templateId(),
                    lot.lotId(),
                    lot.palette(),
                    lot.worldOrigin(),
                    lot.facing(),
                    MirrorMode.NONE,
                    lot.footprint(),
                    ZoneStructureStatus.QUEUED,
                    0,
                    1,
                    creative,
                    Map.of()
            );
            zoneData.upsertStructure(st);
        }
        zoneData.setCityInfrastructureBlocks(resolvedZoneId, launch.job().infrastructureManifest());
        if (level.getBlockEntity(plannerPos) instanceof CityPlannerBlockEntity planner) {
            planner.setActiveCityJobId(launch.job().cityJobId());
            planner.activateCityAndSpawnNpcs(level, resolvedZoneId);
        } else {
            zoneData.getById(resolvedZoneId).ifPresent(rec -> {
                if (!rec.cityStarted()) {
                    zoneData.upsertZone(rec.withCityStarted(true));
                }
            });
            CharterSavedData.get(level.getServer()).getById(resolvedZoneId).ifPresent(s -> {
                SettlementLeaderManager.syncForServerLevel(level, s, false);
                SettlementGarrisonManager.syncForServerLevel(level, s);
                SettlementCitizenManager.syncForServerLevel(level, s);
            });
        }
    }

    public static int executeUpgrade(CommandSourceStack src, @Nullable String rawTier) {
        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        if (server == null || level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }

        @Nullable SettlementTier targetTier = null;
        if (rawTier != null && !rawTier.isBlank()) {
            try {
                targetTier = SettlementTier.fromString(rawTier);
            } catch (IllegalArgumentException ex) {
                src.sendFailure(Component.literal(
                        "Invalid tier '" + rawTier + "'. Expected: outpost, hamlet, village, town."));
                return 0;
            }
        }

        BlockPos pos = BlockPos.containing(src.getPosition());
        CharterSavedData settlementData = CharterSavedData.get(server);
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        Optional<SettlementRecord> settlementOpt = SettlementManager.findAt(settlementData, level.dimension(), pos);
        if (settlementOpt.isEmpty()) {
            Optional<CivicZoneRecord> zoneOpt = zoneData.findContainingPos(level.dimension(), pos);
            if (zoneOpt.isPresent()) {
                settlementOpt = settlementData.getById(zoneOpt.get().zoneId());
            }
        }
        if (settlementOpt.isEmpty()) {
            src.sendFailure(Component.literal("No settlement or Civic Core found at " + pos.toShortString() + "."));
            return 0;
        }

        SettlementRecord current = settlementOpt.get();
        ServerPlayer player = src.getPlayer();
        if (player != null && !current.ownerUuid().equals(player.getUUID())) {
            src.sendFailure(Component.literal("Only the owner of '" + current.name() + "' can upgrade it."));
            return 0;
        }

        SettlementManager.OperationResult res = targetTier != null
                ? SettlementManager.upgradeToTier(settlementData, current.settlementId(), targetTier)
                : SettlementManager.upgradeTier(settlementData, current.settlementId());
        if (!res.success() || res.settlement() == null) {
            src.sendFailure(Component.literal(res.message()));
            return 0;
        }

        SettlementRecord upgraded = res.settlement();
        zoneData.getById(upgraded.settlementId()).ifPresent(z -> zoneData.upsertZone(z.withTier(upgraded.tier())));
        SettlementGarrisonManager.syncForServerLevel(level, upgraded);
        SettlementLeaderManager.syncForServerLevel(level, upgraded, true);
        SettlementCitizenManager.syncForServerLevel(level, upgraded);
        src.sendSuccess(() -> Component.literal(String.format(
                "%s New bounds: X[%d..%d], Z[%d..%d]. Perks: %s.",
                res.message(),
                upgraded.minX(),
                upgraded.maxX(),
                upgraded.minZ(),
                upgraded.maxZ(),
                upgraded.tier().formatPerksSummary()
        )), true);
        return 1;
    }

    public static int executeDeconstruct(CommandSourceStack src, @Nullable String rawStructureId) {
        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        if (server == null || level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }

        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        BlockPos pos = BlockPos.containing(src.getPosition());
        Optional<ZoneStructureRecord> found = Optional.empty();
        if (rawStructureId != null && !rawStructureId.isBlank()) {
            try {
                found = zoneData.findStructureById(UUID.fromString(rawStructureId.trim()));
            } catch (IllegalArgumentException ignored) {
                String needle = rawStructureId.trim().toLowerCase(Locale.ROOT);
                for (CivicZoneRecord z : zoneData.findInDimension(level.dimension())) {
                    for (ZoneStructureRecord st : z.structures()) {
                        if (st.status().isOccupant() && (st.structureId().toString().startsWith(needle)
                                || st.blueprintId().getPath().equalsIgnoreCase(needle)
                                || st.displayName().equalsIgnoreCase(needle))) {
                            found = Optional.of(st);
                            break;
                        }
                    }
                    if (found.isPresent()) {
                        break;
                    }
                }
            }
        } else {
            found = zoneData.findNearestStructure(level.dimension(), pos);
        }

        if (found.isEmpty()) {
            src.sendFailure(Component.literal("No active or completed zone structure found to deconstruct."));
            return 0;
        }
        ZoneStructureRecord target = found.get();
        Optional<CivicZoneRecord> zoneOpt = zoneData.getById(target.zoneId());
        if (zoneOpt.isEmpty()) {
            src.sendFailure(Component.literal("Parent Civic Core zone not found for structure '" + target.displayName() + "'."));
            return 0;
        }

        ZoneBuildJobEngine.EnqueueResult res = ZoneBuildJobEngine.startDeconstruct(zoneOpt.get(), target, zoneData);
        if (!res.started()) {
            src.sendFailure(Component.literal(res.message()));
            return 0;
        }
        src.sendSuccess(() -> Component.literal(res.message()), true);
        return 1;
    }

    private static void zoneDataSyncIfServer(CommandSourceStack src, SettlementRecord upgraded) {
        if (src.getServer() != null && src.getLevel() != null) {
            CharterZoneSavedData zoneData = CharterZoneSavedData.get(src.getServer());
            zoneData.getById(upgraded.settlementId()).ifPresent(z -> zoneData.upsertZone(z.withTier(upgraded.tier())));
            SettlementGarrisonManager.syncForServerLevel(src.getLevel(), upgraded);
            SettlementLeaderManager.syncForServerLevel(src.getLevel(), upgraded, true);
            SettlementCitizenManager.syncForServerLevel(src.getLevel(), upgraded);
        }
    }

    public static int executeTitle(
            CommandSourceStack src,
            String rawRank,
            @Nullable String rawGender
    ) {
        Optional<LeaderRank> rankOpt = LeaderRank.parseOptional(rawRank);
        if (rankOpt.isEmpty()) {
            src.sendFailure(Component.literal(
                    "Unknown nobility title '" + rawRank
                            + "'. Expected: lord/lady, knight/dame, baron/baroness, viscount/viscountess, "
                            + "count/earl/countess, marquess/marchioness, prince/princess, duke/duchess, king/queen, emperor/empress."));
            return 0;
        }
        LeaderGender gender = (rawGender != null && !rawGender.isBlank())
                ? LeaderGender.fromString(rawGender)
                : LeaderRank.inferGenderFromToken(rawRank);

        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        if (server == null || level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }

        BlockPos pos = BlockPos.containing(src.getPosition());
        CharterSavedData settlementData = CharterSavedData.get(server);
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);

        Optional<SettlementRecord> settlementOpt = SettlementManager.findAt(settlementData, level.dimension(), pos);
        UUID targetId = null;
        BlockPos anchorPos = null;
        if (settlementOpt.isPresent()) {
            targetId = settlementOpt.get().settlementId();
            anchorPos = settlementOpt.get().charterStonePos();
        } else {
            Optional<CivicZoneRecord> zoneOpt = zoneData.findContainingPos(level.dimension(), pos)
                    .or(() -> zoneData.findNearestZone(level.dimension(), pos));
            if (zoneOpt.isPresent()) {
                targetId = zoneOpt.get().zoneId();
                anchorPos = zoneOpt.get().charterStonePos();
            }
        }
        if (targetId == null || anchorPos == null) {
            src.sendFailure(Component.literal("No settlement found near " + pos.toShortString() + "."));
            return 0;
        }

        var updated = SettlementLeaderManager.setTitleForServerLevel(level, targetId, anchorPos, rankOpt.get(), gender);
        src.sendSuccess(() -> Component.literal(
                "[Charterwright] Settlement leader promoted to '" + updated.formattedTitleName() + "'."), true);
        return 1;
    }

    public static int executeExport(CommandSourceStack src, ResourceLocation rawId) {
        Optional<BlueprintDefinition> found = resolveTemplate(rawId);
        if (found.isEmpty()) {
            ResourceLocation displayId = ResourceLocation.DEFAULT_NAMESPACE.equals(rawId.getNamespace())
                    ? ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, rawId.getPath())
                    : rawId;
            src.sendFailure(Component.literal("Unknown template: " + displayId));
            return 0;
        }
        BlueprintDefinition bp = found.get();
        String shareCode = BlueprintShareCodec.encodeShareCode(bp);

        Path exportPath = Path.of("charterwright_exports",
                BlueprintShareCodec.sanitizeBlueprintPathName(bp.id().getPath()) + ".json");
        try {
            BlueprintShareCodec.exportToFile(bp, exportPath);
        } catch (IOException ex) {
            src.sendFailure(Component.literal("Exported share code, but failed to write JSON file: " + ex.getMessage()));
        }

        Component copyable = Component.literal("[Charterwright] Exported '" + bp.id() + "' ("
                        + shareCode.length() + " chars) -> Click to copy share code! File: " + exportPath)
                .withStyle(style -> style
                        .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, shareCode))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                Component.literal("Click to copy CW1 share code to clipboard"))));
        src.sendSuccess(() -> copyable, false);
        return 1;
    }

    public static int executeImport(CommandSourceStack src, String name, String shareCode) {
        String safeName = BlueprintShareCodec.sanitizeBlueprintPathName(name);
        ResourceLocation targetId = ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, safeName);
        try {
            BlueprintDefinition imported = BlueprintShareCodec.decodeShareCode(targetId, shareCode);
            TemplateRegistry.registerRuntime(imported);
            src.sendSuccess(() -> Component.literal(
                    "[Charterwright] Imported blueprint '" + imported.displayName() + "' as "
                            + imported.id() + " (" + imported.size().getX() + "x"
                            + imported.size().getY() + "x" + imported.size().getZ() + ")."
            ), true);
            return 1;
        } catch (Exception ex) {
            src.sendFailure(Component.literal("[Charterwright] Failed to import blueprint: " + ex.getMessage()));
            return 0;
        }
    }

    @Nullable
    private static ConstructionControllerBlockEntity findNearestActiveController(ServerLevel level, BlockPos origin) {
        MinecraftServer server = level.getServer();
        if (server == null) {
            return null;
        }
        double bestDistSq = WorksiteBuilderCoordinator.IDLE_REUSE_RADIUS_SQ;
        ConstructionControllerBlockEntity best = null;
        for (WorksiteRecord record : ConstructionSavedData.get(server).listActiveWorksites()) {
            if (!record.dimension().equals(level.dimension()) || !level.isLoaded(record.controllerPos())) {
                continue;
            }
            double distSq = record.controllerPos().distSqr(origin);
            if (distSq <= bestDistSq
                    && level.getBlockEntity(record.controllerPos()) instanceof ConstructionControllerBlockEntity ctrl
                    && (ctrl.getState() == com.ariesninja.charterwright.block.ControllerState.SITE_PREP
                    || ctrl.getState() == com.ariesninja.charterwright.block.ControllerState.BUILDING
                    || ctrl.getState() == com.ariesninja.charterwright.block.ControllerState.WAITING_FOR_RESOURCES)) {
                bestDistSq = distSq;
                best = ctrl;
            }
        }
        return best;
    }

    public static int executeRaidTrigger(CommandSourceStack src, @Nullable String rawTier) {
        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        if (server == null || level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        SettlementTier overrideTier = null;
        if (rawTier != null && !rawTier.isBlank()) {
            try {
                overrideTier = SettlementTier.fromString(rawTier);
            } catch (IllegalArgumentException ex) {
                src.sendFailure(Component.literal("[Charterwright] Unknown raid tier '" + rawTier + "'."));
                return 0;
            }
        }
        BlockPos pos = BlockPos.containing(src.getPosition());
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        CharterSavedData settlementData = CharterSavedData.get(server);
        Optional<CivicZoneRecord> zoneOpt = zoneData.findContainingPos(level.dimension(), pos)
                .or(() -> zoneData.findNearestZone(level.dimension(), pos));
        if (zoneOpt.isEmpty()) {
            src.sendFailure(Component.literal("[Charterwright] No settlement found near " + pos.toShortString() + "."));
            return 0;
        }
        var res = SettlementRaidManager.triggerManualRaid(
                SettlementRaidManager.RaidWorld.fromServerLevel(level),
                zoneData,
                settlementData,
                zoneOpt.get().zoneId(),
                overrideTier,
                System.currentTimeMillis()
        );
        if (!res.triggered()) {
            src.sendFailure(Component.literal(res.message()));
            return 0;
        }
        src.sendSuccess(() -> Component.literal("[Charterwright] " + res.message()), true);
        return 1;
    }

    public static int executeRaidStatus(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        if (server == null || level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        BlockPos pos = BlockPos.containing(src.getPosition());
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        Optional<CivicZoneRecord> zoneOpt = zoneData.findContainingPos(level.dimension(), pos)
                .or(() -> zoneData.findNearestZone(level.dimension(), pos));
        if (zoneOpt.isEmpty()) {
            src.sendFailure(Component.literal("[Charterwright] No settlement found in this dimension."));
            return 0;
        }
        CivicZoneRecord zone = zoneOpt.get();
        RaidRecord raid = zoneData.getRaid(zone.zoneId()).orElse(null);
        int damaged = zoneData.getRepairLedger(zone.zoneId()).map(RepairLedgerRecord::size).orElse(0);
        String msg = raid == null
                ? String.format("[Charterwright] '%s': Raid IDLE | Damaged blocks: %d", zone.name(), damaged)
                : String.format("[Charterwright] '%s': Raid %s (%s, wave %d/%d, alive raiders=%d) | Damaged blocks: %d",
                        zone.name(), raid.status().displayName(), raid.raidTier().displayName(),
                        raid.currentWave(), raid.totalWaves(), raid.remainingRaiders(), damaged);
        src.sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }

    public static int executeRaidStop(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        if (server == null || level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        BlockPos pos = BlockPos.containing(src.getPosition());
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        Optional<CivicZoneRecord> zoneOpt = zoneData.findContainingPos(level.dimension(), pos)
                .or(() -> zoneData.findNearestZone(level.dimension(), pos));
        if (zoneOpt.isEmpty()) {
            src.sendFailure(Component.literal("[Charterwright] No settlement found in this dimension."));
            return 0;
        }
        boolean stopped = SettlementRaidManager.cancelRaid(
                SettlementRaidManager.RaidWorld.fromServerLevel(level),
                zoneData,
                zoneOpt.get().zoneId()
        );
        src.sendSuccess(() -> Component.literal(stopped
                ? "[Charterwright] Stopped active raid at '" + zoneOpt.get().name() + "'."
                : "[Charterwright] No active raid to stop at '" + zoneOpt.get().name() + "'."), true);
        return stopped ? 1 : 0;
    }

    public static int executeRepair(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        if (server == null || level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        BlockPos pos = BlockPos.containing(src.getPosition());
        CharterZoneSavedData zoneData = CharterZoneSavedData.get(server);
        Optional<CivicZoneRecord> zoneOpt = zoneData.findContainingPos(level.dimension(), pos)
                .or(() -> zoneData.findNearestZone(level.dimension(), pos));
        if (zoneOpt.isEmpty()) {
            src.sendFailure(Component.literal("[Charterwright] No settlement found in this dimension."));
            return 0;
        }
        boolean creative = src.getEntity() instanceof ServerPlayer player && player.isCreative();
        var res = SettlementRepairEngine.enqueueRepair(level, zoneOpt.get().zoneId(), creative);
        src.sendSuccess(() -> Component.literal(res.message()), true);
        return 1;
    }

    private static final java.util.Map<UUID, BlockPos> COMMAND_SCAN_C1 = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<UUID, BlockPos> COMMAND_SCAN_C2 = new java.util.concurrent.ConcurrentHashMap<>();

    public static int executeScanCorner(CommandSourceStack src, boolean firstCorner) {
        BlockPos pos = BlockPos.containing(src.getPosition());
        UUID actor = src.getEntity() != null ? src.getEntity().getUUID() : new UUID(0L, 0L);
        if (firstCorner) {
            COMMAND_SCAN_C1.put(actor, pos);
        } else {
            COMMAND_SCAN_C2.put(actor, pos);
        }
        if (src.getEntity() instanceof ServerPlayer player) {
            ItemStack book = CWNetwork.findHeldBook(
                    player.getItemInHand(InteractionHand.MAIN_HAND),
                    player.getItemInHand(InteractionHand.OFF_HAND));
            if (!book.isEmpty()) {
                BlueprintBookSelection sel = BlueprintBookItem.getSelection(book).withScanMode(true);
                sel = firstCorner ? sel.withScanCorner1(pos) : sel.withScanCorner2(pos);
                BlueprintBookItem.setSelection(book, sel);
            }
        }
        src.sendSuccess(() -> Component.literal("[Charterwright] Scan Corner " + (firstCorner ? "1" : "2") + " set to " + pos.toShortString() + "."), false);
        return 1;
    }

    public static int executeScanClear(CommandSourceStack src) {
        UUID actor = src.getEntity() != null ? src.getEntity().getUUID() : new UUID(0L, 0L);
        COMMAND_SCAN_C1.remove(actor);
        COMMAND_SCAN_C2.remove(actor);
        if (src.getEntity() instanceof ServerPlayer player) {
            ItemStack book = CWNetwork.findHeldBook(
                    player.getItemInHand(InteractionHand.MAIN_HAND),
                    player.getItemInHand(InteractionHand.OFF_HAND));
            if (!book.isEmpty()) {
                BlueprintBookItem.setSelection(book, BlueprintBookItem.getSelection(book).clearScanCorners());
            }
        }
        src.sendSuccess(() -> Component.literal("[Charterwright] Cleared blueprint scan selection."), false);
        return 1;
    }

    public static int executeScanSave(CommandSourceStack src, String name, String category) {
        ServerLevel level = src.getLevel();
        if (level == null) {
            src.sendFailure(Component.literal("No target server level available."));
            return 0;
        }
        UUID actor = src.getEntity() != null ? src.getEntity().getUUID() : new UUID(0L, 0L);
        BlockPos c1 = COMMAND_SCAN_C1.get(actor);
        BlockPos c2 = COMMAND_SCAN_C2.get(actor);
        ItemStack book = ItemStack.EMPTY;
        if (src.getEntity() instanceof ServerPlayer player) {
            book = CWNetwork.findHeldBook(
                    player.getItemInHand(InteractionHand.MAIN_HAND),
                    player.getItemInHand(InteractionHand.OFF_HAND));
            if (!book.isEmpty()) {
                BlueprintBookSelection sel = BlueprintBookItem.getSelection(book);
                if (sel.scanCorner1() != null) c1 = sel.scanCorner1();
                if (sel.scanCorner2() != null) c2 = sel.scanCorner2();
            }
        }
        StructureScannerService.ScanResult res = StructureScannerService.scanRegion(
                StructureScannerService.BlockGridSource.fromLevel(level),
                c1, c2, name, category
        );
        if (!res.success() || res.blueprint() == null) {
            src.sendFailure(Component.literal("[Charterwright] " + res.message()));
            return 0;
        }
        try {
            CustomBlueprintStorage.saveAndRegister(res.blueprint());
        } catch (IOException ex) {
            src.sendFailure(Component.literal("[Charterwright] Failed writing blueprint JSON: " + ex.getMessage()));
            return 0;
        }
        if (src.getEntity() instanceof ServerPlayer player && !book.isEmpty()) {
            BlueprintBookSelection updated = BlueprintBookItem.getSelection(book)
                    .withSelectedBlueprint(res.blueprint().id())
                    .withScanMode(false)
                    .clearScanCorners();
            BlueprintBookItem.setSelection(book, updated);
            PacketDistributor.sendToPlayer(player, SyncBlueprintCatalogPayload.fromCurrentRegistry(updated));
        }
        src.sendSuccess(() -> Component.literal("[Charterwright] " + res.message() + " Saved as " + res.blueprint().id()), true);
        return 1;
    }
}
