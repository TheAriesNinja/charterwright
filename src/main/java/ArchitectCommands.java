package com.ariesninja.charterwright.command;

import com.ariesninja.charterwright.api.TemplateRegistry;
import com.ariesninja.charterwright.api.TemplateRegistry.StructureTemplate;
import com.ariesninja.charterwright.engine.BuildQueueManager;
import com.ariesninja.charterwright.engine.StructuralSanitizer;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Optional;

@EventBusSubscriber(modid = "charterwright")
public final class ArchitectCommands {

    private ArchitectCommands() {}

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("charterwright")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("status")
                        .executes(ctx -> {
                            CommandSourceStack src = ctx.getSource();
                            src.sendSuccess(() -> Component.literal(
                                    "Charterwright | Templates: " + TemplateRegistry.all().size()
                                            + " | Queued Jobs: " + BuildQueueManager.pendingJobCount()
                                            + " | Blocks/Tick: " + BuildQueueManager.getBlocksPerTick()
                            ), false);
                            return 1;
                        }))
                .then(Commands.literal("clear")
                        .executes(ctx -> {
                            int cleared = BuildQueueManager.clearQueue();
                            ctx.getSource().sendSuccess(
                                    () -> Component.literal("Cleared " + cleared + " queued build job(s)."),
                                    true
                            );
                            return 1;
                        }))
                .then(Commands.literal("build")
                        .then(Commands.argument("template", StringArgumentType.word())
                                .executes(ctx -> {
                                    CommandSourceStack src = ctx.getSource();
                                    String rawName = StringArgumentType.getString(ctx, "template");
                                    ResourceLocation id = rawName.contains(":")
                                            ? ResourceLocation.parse(rawName)
                                            : ResourceLocation.fromNamespaceAndPath("charterwright", rawName);

                                    Optional<StructureTemplate> found = TemplateRegistry.get(id);
                                    if (found.isEmpty()) {
                                        src.sendFailure(Component.literal("Unknown template: " + id));
                                        return 0;
                                    }

                                    ServerLevel level = src.getLevel();
                                    BlockPos origin = BlockPos.containing(src.getPosition()).above();
                                    StructuralSanitizer.SanitizationResult result =
                                            StructuralSanitizer.sanitize(level, origin, found.get());

                                    if (!result.valid()) {
                                        src.sendFailure(Component.literal("Sanitizer rejected build: " + result.reason()));
                                        return 0;
                                    }

                                    var job = BuildQueueManager.enqueue(level, origin, found.get(), result);
                                    src.sendSuccess(() -> Component.literal(
                                            "Queued '" + found.get().id() + "' (" + job.totalBlocks + " blocks) at "
                                                    + origin.toShortString()
                                    ), true);
                                    return 1;
                                }))));
    }
}