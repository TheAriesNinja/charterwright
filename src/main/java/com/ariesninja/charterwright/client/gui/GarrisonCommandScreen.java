package com.ariesninja.charterwright.client.gui;

import com.ariesninja.charterwright.api.SettlementTier;
import com.ariesninja.charterwright.client.ClientZoneStateCache;
import com.ariesninja.charterwright.entity.GuardLoadout;
import com.ariesninja.charterwright.entity.GuardPosture;
import com.ariesninja.charterwright.menu.GarrisonCommandMenu;
import com.ariesninja.charterwright.network.CivicGuiActionPayload;
import com.ariesninja.charterwright.network.SyncCivicGuiStatePayload.ZoneSummary;
import com.ariesninja.charterwright.raid.RaidStatus;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/**
 * MenuProvider client GUI for {@code charterwright:garrison_command_post}:
 * provides Raid Controls & Status (tier selector, Sound Raid Horn, periodic raid toggle),
 * Guard Defense & Gate Rallying (Rally to Gates, Recall to Post, Garrison Posture toggle),
 * and Post-Raid Damage & Repair Ledger restoration controls.
 */
public class GarrisonCommandScreen extends AbstractContainerScreen<GarrisonCommandMenu> {

    private SettlementTier selectedRaidTier = SettlementTier.OUTPOST;
    private boolean initializedTierFromZone = false;

    private Button tierCycleButton;
    private Button triggerRaidButton;
    private Button periodicToggleButton;
    private Button rallyGatesButton;
    private Button recallPostButton;
    private Button postureToggleButton;
    private Button repairButton;

    public GarrisonCommandScreen(GarrisonCommandMenu menu, Inventory inv, Component title) {
        super(menu, inv, Component.literal("Garrison Command Post"));
        this.imageWidth = 368;
        this.imageHeight = 220;
    }

    @Override
    protected void init() {
        super.init();
        int left = this.leftPos;
        int top = this.topPos;

        this.tierCycleButton = addRenderableWidget(Button.builder(
                        tierButtonLabel(),
                        btn -> {
                            SettlementTier[] tiers = SettlementTier.values();
                            selectedRaidTier = tiers[(selectedRaidTier.ordinal() + 1) % tiers.length];
                            btn.setMessage(tierButtonLabel());
                        })
                .bounds(left + 14, top + 66, 114, 18)
                .build());

        this.triggerRaidButton = addRenderableWidget(Button.builder(
                        Component.literal("Sound Raid Horn"),
                        btn -> onTriggerRaid())
                .bounds(left + 132, top + 66, 112, 18)
                .build());

        this.periodicToggleButton = addRenderableWidget(Button.builder(
                        Component.literal("Periodic: ON"),
                        btn -> onTogglePeriodicRaids())
                .bounds(left + 248, top + 66, 106, 18)
                .build());

        this.rallyGatesButton = addRenderableWidget(Button.builder(
                        Component.literal("Rally to Gates"),
                        btn -> onRallyToGates())
                .bounds(left + 14, top + 106, 108, 18)
                .build());

        this.recallPostButton = addRenderableWidget(Button.builder(
                        Component.literal("Recall to Post"),
                        btn -> onRecallToPost())
                .bounds(left + 126, top + 106, 108, 18)
                .build());

        this.postureToggleButton = addRenderableWidget(Button.builder(
                        Component.literal("Posture: Patrol"),
                        btn -> onTogglePosture())
                .bounds(left + 238, top + 106, 116, 18)
                .build());

        this.repairButton = addRenderableWidget(Button.builder(
                        Component.literal("Repair Settlement Damage"),
                        btn -> onRepairDamage())
                .bounds(left + 190, top + 148, 164, 18)
                .build());

        addRenderableWidget(Button.builder(
                        Component.literal("Refresh"),
                        btn -> PacketDistributor.sendToServer(new CivicGuiActionPayload(
                                CivicGuiActionPayload.Action.REFRESH, menu.getBlockPos(),
                                CivicGuiActionPayload.EMPTY_UUID, "", false)))
                .bounds(left + 14, top + imageHeight - 26, 68, 18)
                .build());

        addRenderableWidget(Button.builder(Component.literal("Close"), btn -> onClose())
                .bounds(left + imageWidth - 74, top + imageHeight - 26, 60, 18)
                .build());

        refreshControls();
    }

    public void onServerStateSynced() {
        refreshControls();
    }

    private Component tierButtonLabel() {
        return Component.literal("Raid Tier: " + selectedRaidTier.displayName());
    }

    @Nullable
    private ZoneSummary resolveBoundZone() {
        BlockPos pos = menu.getBlockPos();
        Optional<ZoneSummary> containing = ClientZoneStateCache.findZoneAt(pos);
        if (containing.isPresent()) {
            return containing.get();
        }
        List<ZoneSummary> zones = ClientZoneStateCache.getZones();
        ZoneSummary nearest = null;
        double bestDistSq = Double.MAX_VALUE;
        for (ZoneSummary z : zones) {
            double d = z.centerPos().distSqr(pos);
            if (d < bestDistSq) {
                bestDistSq = d;
                nearest = z;
            }
        }
        return nearest;
    }

    private void onTriggerRaid() {
        ZoneSummary z = resolveBoundZone();
        if (z == null || z.raidStatus().isOngoing()) {
            return;
        }
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.TRIGGER_RAID,
                menu.getBlockPos(),
                z.zoneId(),
                selectedRaidTier.name(),
                true
        ));
    }

    private void onTogglePeriodicRaids() {
        ZoneSummary z = resolveBoundZone();
        if (z == null) {
            return;
        }
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.TOGGLE_PERIODIC_RAIDS,
                menu.getBlockPos(),
                z.zoneId(),
                "",
                true
        ));
    }

    private void onRallyToGates() {
        ZoneSummary z = resolveBoundZone();
        if (z == null) {
            return;
        }
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.RALLY_GUARDS_GATES,
                menu.getBlockPos(),
                z.zoneId(),
                "",
                true
        ));
    }

    private void onRecallToPost() {
        ZoneSummary z = resolveBoundZone();
        if (z == null) {
            return;
        }
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.RECALL_GUARDS_POST,
                menu.getBlockPos(),
                z.zoneId(),
                "",
                true
        ));
    }

    private void onTogglePosture() {
        ZoneSummary z = resolveBoundZone();
        if (z == null) {
            return;
        }
        GuardPosture next = z.garrisonPosture().toggle();
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.SET_GARRISON_POSTURE,
                menu.getBlockPos(),
                z.zoneId(),
                next.name(),
                true
        ));
    }

    private void onRepairDamage() {
        ZoneSummary z = resolveBoundZone();
        if (z == null || z.pendingRepairBlocks() <= 0 || z.raidStatus().isOngoing()) {
            return;
        }
        PacketDistributor.sendToServer(new CivicGuiActionPayload(
                CivicGuiActionPayload.Action.REPAIR_SETTLEMENT,
                menu.getBlockPos(),
                z.zoneId(),
                "",
                true
        ));
    }

    private void refreshControls() {
        ZoneSummary z = resolveBoundZone();
        if (z != null && !initializedTierFromZone) {
            selectedRaidTier = z.tier();
            initializedTierFromZone = true;
        }
        boolean hasZone = z != null;
        if (tierCycleButton != null) {
            tierCycleButton.setMessage(tierButtonLabel());
            tierCycleButton.active = hasZone;
        }
        if (triggerRaidButton != null) {
            boolean ongoing = z != null && z.raidStatus().isOngoing();
            triggerRaidButton.active = hasZone && !ongoing;
            triggerRaidButton.setMessage(Component.literal(
                    ongoing ? ("Wave " + z.raidWave() + "/" + z.raidTotalWaves()) : "Sound Raid Horn"));
        }
        if (periodicToggleButton != null) {
            boolean periodic = z == null || z.periodicRaidsEnabled();
            periodicToggleButton.active = hasZone;
            periodicToggleButton.setMessage(Component.literal("Periodic: " + (periodic ? "ON" : "OFF")));
        }
        if (rallyGatesButton != null) {
            rallyGatesButton.active = hasZone;
        }
        if (recallPostButton != null) {
            recallPostButton.active = hasZone;
        }
        if (postureToggleButton != null) {
            GuardPosture posture = z != null ? z.garrisonPosture() : GuardPosture.PATROL_POST;
            postureToggleButton.active = hasZone;
            postureToggleButton.setMessage(Component.literal(
                    posture == GuardPosture.HOLD_POSITION ? "Posture: Hold" : "Posture: Patrol"));
        }
        if (repairButton != null) {
            int dmg = z != null ? z.pendingRepairBlocks() : 0;
            boolean ongoing = z != null && z.raidStatus().isOngoing();
            repairButton.active = hasZone && dmg > 0 && !ongoing;
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        refreshControls();
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;
        guiGraphics.fill(left, top, left + imageWidth, top + imageHeight, 0xEA12161E);
        guiGraphics.renderOutline(left, top, imageWidth, imageHeight, 0xFF8C744A);
        guiGraphics.fill(left + 10, top + 50, left + imageWidth - 10, top + 89, 0x800A0D12);
        guiGraphics.fill(left + 10, top + 91, left + imageWidth - 10, top + 129, 0x800A0D12);
        guiGraphics.fill(left + 10, top + 132, left + imageWidth - 10, top + 174, 0x800A0D12);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        int left = this.leftPos;
        int top = this.topPos;

        guiGraphics.drawString(this.font, this.title, left + 12, top + 8, 0xFFE8C872);

        ZoneSummary z = resolveBoundZone();
        if (z != null) {
            int guardCap = GuardLoadout.garrisonTotal(z.tier());
            String header = String.format("Settlement: %s [%s] | Garrison Cap: %d (%s)",
                    z.name(), z.tier().displayName(), guardCap, z.garrisonPosture().displayName());
            guiGraphics.drawString(this.font, Component.literal(header), left + 12, top + 24, 0xFFFFE082);

            String raidStatusText = z.raidStatus() == RaidStatus.IDLE
                    ? "IDLE"
                    : z.raidStatus().displayName() + (z.raidTotalWaves() > 0 ? " (Wave " + z.raidWave() + "/" + z.raidTotalWaves() + ")" : "");
            int statusColor = z.raidStatus().isOngoing() ? 0xFFFF7878 : 0xFFA0E8B8;
            guiGraphics.drawString(this.font,
                    Component.literal("Raid Status: " + raidStatusText + " | Periodic Raids: " + (z.periodicRaidsEnabled() ? "Enabled" : "Disabled")),
                    left + 12, top + 36, statusColor);

            guiGraphics.drawString(this.font, Component.literal("Raid Controls"), left + 14, top + 54, 0xFFE8C872);
            guiGraphics.drawString(this.font, Component.literal("Guard Defense & Gate Rallying"), left + 14, top + 94, 0xFFE8C872);
            guiGraphics.drawString(this.font, Component.literal("Post-Raid Damage & Repair Ledger"), left + 14, top + 135, 0xFFE8C872);

            int dmg = z.pendingRepairBlocks();
            String dmgText = dmg > 0
                    ? dmg + " damaged block(s) logged"
                    : "No structural damage logged";
            guiGraphics.drawString(this.font, Component.literal(dmgText), left + 14, top + 153,
                    dmg > 0 ? 0xFFFFB070 : 0xFF98A4B4);
        } else {
            guiGraphics.drawString(this.font,
                    Component.literal("No settlement found in this dimension. Place a Charter Stone or City Planner."),
                    left + 12, top + 28, 0xFFFFB070);
        }

        renderTooltip(guiGraphics, mouseX, mouseY);
    }
}
