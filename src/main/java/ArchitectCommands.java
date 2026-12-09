package com.ariesninja.charterwright.command;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.ai.AiBlueprintGenerator;
import com.ariesninja.charterwright.ai.AiGenerationResult;
import com.ariesninja.charterwright.ai.AiProviderConfig;
import com.ariesninja.charterwright.api.BlueprintDefinition;
import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.block.ConstructionControllerBlockEntity;
import com.ariesninja.charterwright.blueprint.BlueprintTransformer;
import com.ariesninja.charterwright.economy.BlueprintMaterialCalculator;
import com.ariesninja.charterwright.economy.ConstructionSavedData;
import com.ariesninja.charterwright.economy.MaterialRequirement;
import com.ariesninja.charterwright.economy.WorksiteRecord;
import com.ariesninja.charterwright.engine.ActiveReservationTracker;
import com.ariesninja.charterwright.engine.BuildQueueManager;
import com.ariesninja.charterwright.engine.JobType;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.WorksiteBuilderCoordinator;
import com.ariesninja.charterwright.registry.CWEntities;
import com.ariesninja.charterwright.settlement.CharterSavedData;
import com.ariesninja.charterwright.settlement.SettlementManager;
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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import javax.annotation.Nullable;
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

    private static final AiBlueprintGenerator AI_GENERATOR = new AiBlueprintGenerator();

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
                .then(Commands.literal("builder")
                        .then(Commands.literal("list")
                                .executes(ctx -> executeBuilderList(ctx.getSource())))
                        .then(Commands.literal("spawn")
                                .executes(ctx -> executeBuilderSpawn(ctx.getSource())))
                        .then(Commands.literal("recall")
                                .executes(ctx -> executeBuilderRecall(ctx.getSource())))));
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
        src.sendSuccess(
                () -> Component.literal(
                        "Cleared " + clearedJobs + " queued/active job(s) and "
                                + reservationsBefore + " active reservation(s)."),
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
        BlockPos origin = BlockPos.containing(src.getPosition()).above();
        ServerPlayer player = src.getPlayer();
        @Nullable UUID requesterId = player != null ? player.getUUID() : null;
        UUID ownerId = player != null ? player.getUUID() : BuildQueueManager.SYSTEM_OWNER_ID;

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
        BlockPos targetOrigin = BlockPos.containing(src.getPosition()).above();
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
                "Settlement '%s' [%s] | Tier: %s | Owner: %s | Members: %d | Charter Stone: (%s) | Bounds: X[%d..%d], Z[%d..%d]",
                record.name(),
                record.settlementId(),
                record.tier().displayName(),
                record.ownerUuid(),
                record.authorizedPlayers().size(),
                record.charterStonePos().toShortString(),
                record.minX(),
                record.maxX(),
                record.minZ(),
                record.maxZ()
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
        String msg = String.format(
                "%s New bounds: X[%d..%d], Z[%d..%d].",
                result.message(),
                upgraded.minX(),
                upgraded.maxX(),
                upgraded.minZ(),
                upgraded.maxZ()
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
        return executeSettlementAbandon(
                src,
                CharterSavedData.get(server),
                level.dimension(),
                BlockPos.containing(src.getPosition()),
                actorUuid,
                true
        );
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

    static Optional<BlueprintDefinition> resolveTemplate(ResourceLocation rawId) {
        if (rawId == null) {
            return Optional.empty();
        }
        Optional<BlueprintDefinition> direct = TemplateRegistry.get(rawId);
        if (direct.isPresent()) {
            return direct;
        }
        if (ResourceLocation.DEFAULT_NAMESPACE.equals(rawId.getNamespace())) {
            return TemplateRegistry.get(ResourceLocation.fromNamespaceAndPath(Charterwright.MODID, rawId.getPath()));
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
                    && (ctrl.getState() == com.ariesninja.charterwright.block.ControllerState.BUILDING
                    || ctrl.getState() == com.ariesninja.charterwright.block.ControllerState.WAITING_FOR_RESOURCES)) {
                bestDistSq = distSq;
                best = ctrl;
            }
        }
        return best;
    }
}
