package com.ariesninja.charterwright.registry;

import com.ariesninja.charterwright.Charterwright;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.Collection;
import java.util.List;

/**
 * Unlocks and synchronizes all {@code charterwright:*} crafting recipes in every player's
 * vanilla Recipe Book across login, respawn, game-mode switches, dimension changes, and
 * crafting table opens so Survival/Adventure players always see Charterwright recipes.
 */
public final class RecipeUnlockHandler {

    public RecipeUnlockHandler() {
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            scheduleRecipeUnlockSync(serverPlayer);
        }
    }

    @SubscribeEvent
    public void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            scheduleRecipeUnlockSync(serverPlayer);
        }
    }

    @SubscribeEvent
    public void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            scheduleRecipeUnlockSync(serverPlayer);
        }
    }

    @SubscribeEvent
    public void onPlayerChangedGameMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer
                && shouldForceRecipeSyncOnGameModeChange(event.getNewGameMode())) {
            scheduleRecipeUnlockSync(serverPlayer);
        }
    }

    @SubscribeEvent
    public void onContainerOpen(PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer
                && (event.getContainer() instanceof CraftingMenu
                || event.getContainer() instanceof InventoryMenu)) {
            unlockAllCharterwrightRecipes(serverPlayer, true);
        }
    }

    private static void scheduleRecipeUnlockSync(ServerPlayer serverPlayer) {
        unlockAllCharterwrightRecipes(serverPlayer, true);
        MinecraftServer server = serverPlayer.getServer();
        if (server != null) {
            server.execute(() -> {
                if (!serverPlayer.isRemoved()) {
                    unlockAllCharterwrightRecipes(serverPlayer, true);
                }
            });
        }
    }

    public static boolean shouldForceRecipeSyncOnGameModeChange(GameType newMode) {
        return newMode == GameType.SURVIVAL || newMode == GameType.ADVENTURE;
    }

    public static int unlockAllCharterwrightRecipes(ServerPlayer player) {
        return unlockAllCharterwrightRecipes(player, false);
    }

    public static int unlockAllCharterwrightRecipes(ServerPlayer player, boolean forceInitialSync) {
        if (player == null) {
            return 0;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return 0;
        }
        List<RecipeHolder<?>> charterRecipes = collectCharterwrightRecipes(server.getRecipeManager().getRecipes());
        if (charterRecipes.isEmpty()) {
            return 0;
        }
        int awarded = player.awardRecipes(charterRecipes);
        if (forceInitialSync) {
            player.getRecipeBook().sendInitialRecipeBook(player);
        }
        return awarded;
    }

    public static List<RecipeHolder<?>> collectCharterwrightRecipes(Collection<RecipeHolder<?>> allRecipes) {
        if (allRecipes == null || allRecipes.isEmpty()) {
            return List.of();
        }
        return allRecipes.stream()
                .filter(holder -> holder != null && Charterwright.MODID.equals(holder.id().getNamespace()))
                .toList();
    }
}
