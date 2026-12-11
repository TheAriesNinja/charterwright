package com.ariesninja.charterwright.zone;

import com.ariesninja.charterwright.block.CharterStoneBlock;
import com.ariesninja.charterwright.block.CityPlannerBlock;
import com.ariesninja.charterwright.block.ConstructionControllerBlock;
import com.ariesninja.charterwright.block.GarrisonCommandPostBlock;
import com.ariesninja.charterwright.block.GarrisonCommandPostBlockEntity;
import com.ariesninja.charterwright.block.InformationPodiumBlockEntity;
import com.ariesninja.charterwright.entity.GuardNpcEntity;
import com.ariesninja.charterwright.entity.GuardPosture;
import com.ariesninja.charterwright.entity.SettlementCitizenEntity;
import com.ariesninja.charterwright.entity.SettlementLeaderEntity;
import com.ariesninja.charterwright.registry.CWBlocks;
import com.ariesninja.charterwright.registry.CWEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Live census aggregation, category filtering, remote refocus/recall dispatch, and automatic
 * Civic Core placement helpers for {@code charterwright:information_podium}.
 */
public final class InformationPodiumService {

    public enum PodiumFilterTab {
        ALL("All"),
        WORKERS("Workers"),
        GUARDS("Guards"),
        RESIDENTS("Residents"),
        LOW_MORALE("Low Morale");

        private final String displayName;

        PodiumFilterTab(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }

        public static PodiumFilterTab fromString(@Nullable String raw) {
            if (raw == null || raw.isBlank()) {
                return ALL;
            }
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (PodiumFilterTab tab : values()) {
                if (tab.name().equals(norm)) {
                    return tab;
                }
            }
            return ALL;
        }
    }

    public enum CensusCategory {
        LEADER("Leader"),
        GUARD("Guard"),
        WORKER("Worker"),
        RESIDENT("Resident");

        private final String displayName;

        CensusCategory(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }

        public static CensusCategory fromString(@Nullable String raw) {
            if (raw == null || raw.isBlank()) {
                return WORKER;
            }
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (CensusCategory c : values()) {
                if (c.name().equals(norm)) {
                    return c;
                }
            }
            return WORKER;
        }
    }

    public record CensusEntry(
            UUID entityUuid,
            String name,
            String roleLabel,
            CensusCategory category,
            int morale,
            boolean housed,
            @Nullable BlockPos homePos,
            @Nullable BlockPos taskPos,
            BlockPos currentPos,
            String activity,
            float health,
            float maxHealth
    ) {
        public CensusEntry {
            Objects.requireNonNull(entityUuid, "entityUuid");
            name = (name == null || name.isBlank()) ? "Settler" : name;
            roleLabel = (roleLabel == null || roleLabel.isBlank()) ? "Citizen" : roleLabel;
            category = category == null ? CensusCategory.WORKER : category;
            morale = Math.max(0, Math.min(100, morale));
            currentPos = currentPos != null ? currentPos.immutable() : BlockPos.ZERO;
            homePos = homePos != null ? homePos.immutable() : null;
            taskPos = taskPos != null ? taskPos.immutable() : null;
            activity = (activity == null || activity.isBlank()) ? "Idle" : activity;
            maxHealth = Math.max(1.0F, maxHealth);
            health = Math.max(0.0F, Math.min(maxHealth, health));
        }

        public static void encode(FriendlyByteBuf buf, CensusEntry e) {
            buf.writeUUID(e.entityUuid());
            buf.writeUtf(e.name());
            buf.writeUtf(e.roleLabel());
            buf.writeUtf(e.category().name());
            buf.writeVarInt(e.morale());
            buf.writeBoolean(e.housed());
            buf.writeBoolean(e.homePos() != null);
            if (e.homePos() != null) {
                buf.writeBlockPos(e.homePos());
            }
            buf.writeBoolean(e.taskPos() != null);
            if (e.taskPos() != null) {
                buf.writeBlockPos(e.taskPos());
            }
            buf.writeBlockPos(e.currentPos());
            buf.writeUtf(e.activity());
            buf.writeFloat(e.health());
            buf.writeFloat(e.maxHealth());
        }

        public static CensusEntry decode(FriendlyByteBuf buf) {
            UUID uuid = buf.readUUID();
            String name = buf.readUtf();
            String role = buf.readUtf();
            CensusCategory cat = CensusCategory.fromString(buf.readUtf());
            int morale = buf.readVarInt();
            boolean housed = buf.readBoolean();
            BlockPos home = buf.readBoolean() ? buf.readBlockPos() : null;
            BlockPos task = buf.readBoolean() ? buf.readBlockPos() : null;
            BlockPos cur = buf.readBlockPos();
            String activity = buf.readUtf();
            float hp = buf.readFloat();
            float maxHp = buf.readFloat();
            return new CensusEntry(uuid, name, role, cat, morale, housed, home, task, cur, activity, hp, maxHp);
        }
    }

    private InformationPodiumService() {
    }

    public static List<CensusEntry> filterEntries(List<CensusEntry> entries, PodiumFilterTab tab) {
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        PodiumFilterTab effective = tab == null ? PodiumFilterTab.ALL : tab;
        return entries.stream()
                .filter(entry -> switch (effective) {
                    case ALL -> true;
                    case WORKERS -> entry.category() == CensusCategory.WORKER;
                    case GUARDS -> entry.category() == CensusCategory.GUARD || entry.category() == CensusCategory.LEADER;
                    case RESIDENTS -> entry.category() == CensusCategory.RESIDENT;
                    case LOW_MORALE -> entry.morale() < 50;
                })
                .toList();
    }

    public static List<CensusEntry> collectZoneCensus(ServerLevel level, @Nullable UUID zoneId) {
        if (level == null || zoneId == null) {
            return List.of();
        }
        List<CensusEntry> entries = new ArrayList<>();

        for (SettlementLeaderEntity leader : level.getEntities(
                CWEntities.SETTLEMENT_LEADER.get(),
                e -> e.isAlive() && zoneId.equals(e.getSettlementId()))) {
            String role = leader.getLeaderRank().titleFor(leader.getLeaderGender());
            String name = leader.getLeaderData() != null ? leader.getLeaderData().getBaseName() : role;
            String activity = leader.getTarget() != null ? "Defending Settlement" : "Inspecting Court";
            entries.add(new CensusEntry(
                    leader.getUUID(),
                    name,
                    role,
                    CensusCategory.LEADER,
                    100,
                    true,
                    leader.getHomePost(),
                    leader.getCharterStonePos(),
                    leader.blockPosition(),
                    activity,
                    leader.getHealth(),
                    leader.getMaxHealth()
            ));
        }

        for (GuardNpcEntity guard : level.getEntities(
                CWEntities.GUARD_NPC.get(),
                e -> e.isAlive() && zoneId.equals(e.getSettlementId()))) {
            String name = guard.getGuardData() != null && !guard.getGuardData().getGuardName().isBlank()
                    ? guard.getGuardData().getGuardName()
                    : guard.getGuardTier().displayName() + " Guard";
            String role = guard.getGuardTier().displayName() + " " + guard.getCombatStyle().displayName() + " Guard";
            String activity;
            if (guard.getTarget() != null) {
                activity = "Engaging Threat";
            } else if (guard.getPosture() == GuardPosture.HOLD_POSITION) {
                activity = "Holding Position";
            } else {
                activity = "Patrolling Post";
            }
            entries.add(new CensusEntry(
                    guard.getUUID(),
                    name,
                    role,
                    CensusCategory.GUARD,
                    100,
                    true,
                    guard.effectiveTacticalAnchor(),
                    guard.getHomePost(),
                    guard.blockPosition(),
                    activity,
                    guard.getHealth(),
                    guard.getMaxHealth()
            ));
        }

        for (SettlementCitizenEntity citizen : level.getEntities(
                CWEntities.SETTLEMENT_CITIZEN.get(),
                e -> e.isAlive() && zoneId.equals(e.getSettlementId()))) {
            SettlementCitizenEntity.CitizenNpcData data = citizen.getCitizenData();
            String name = data != null ? data.getCitizenName() : "Citizen";
            String role = citizen.getProfession().displayName();
            boolean isResident = "RESIDENT".equals(citizen.getProfession().name());
            CensusCategory cat = isResident ? CensusCategory.RESIDENT : CensusCategory.WORKER;
            BlockPos homePos = (data != null && data.getBedPos() != null) ? data.getBedPos() : citizen.getHomePost();
            BlockPos taskPos = isResident ? homePos : (citizen.getWorkstationPos() != null ? citizen.getWorkstationPos() : citizen.getHomePost());
            String activity;
            if (isResident) {
                activity = level.isNight() ? "Returning to Bed" : "Socializing in Town";
            } else {
                activity = citizen.isHoused() ? "Working Assigned Plot" : "Working (Needs Bed)";
            }
            entries.add(new CensusEntry(
                    citizen.getUUID(),
                    name,
                    role,
                    cat,
                    citizen.getMorale(),
                    citizen.isHoused(),
                    homePos,
                    taskPos,
                    citizen.blockPosition(),
                    activity,
                    citizen.getHealth(),
                    citizen.getMaxHealth()
            ));
        }

        entries.sort(Comparator.comparingInt((CensusEntry e) -> e.category().ordinal())
                .thenComparing(CensusEntry::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(entries);
    }

    public static String refocusResidentOnTask(ServerLevel level, @Nullable UUID zoneId, @Nullable UUID entityUuid) {
        if (level == null || zoneId == null || entityUuid == null) {
            return "No target settlement resident selected.";
        }
        Entity entity = level.getEntity(entityUuid);
        if (!(entity instanceof Mob mob) || !mob.isAlive()) {
            return "Selected resident is no longer present in the world.";
        }
        BlockPos dest = null;
        String displayName = mob.getName().getString();
        if (mob instanceof SettlementCitizenEntity citizen && zoneId.equals(citizen.getSettlementId())) {
            dest = citizen.getWorkstationPos() != null ? citizen.getWorkstationPos()
                    : (citizen.getHomePost() != null ? citizen.getHomePost() : citizen.getCharterStonePos());
            displayName = citizen.getCitizenData() != null ? citizen.getCitizenData().formattedDisplayName() : displayName;
        } else if (mob instanceof GuardNpcEntity guard && zoneId.equals(guard.getSettlementId())) {
            dest = guard.effectiveTacticalAnchor() != null ? guard.effectiveTacticalAnchor() : guard.getHomePost();
            if (guard.getGuardData() != null && !guard.getGuardData().getGuardName().isBlank()) {
                displayName = guard.getGuardData().getGuardName();
            }
        } else if (mob instanceof SettlementLeaderEntity leader && zoneId.equals(leader.getSettlementId())) {
            dest = leader.getHomePost() != null ? leader.getHomePost() : leader.getCharterStonePos();
            if (leader.getLeaderData() != null) {
                displayName = leader.getLeaderData().formattedDisplayName();
            }
        } else {
            return "Selected NPC does not belong to this settlement.";
        }

        if (dest == null) {
            Optional<CivicZoneRecord> zoneOpt = level.getServer() != null
                    ? CharterZoneSavedData.get(level.getServer()).getById(zoneId)
                    : Optional.empty();
            dest = zoneOpt.map(CivicZoneRecord::charterStonePos).orElse(mob.blockPosition());
        }

        routeOrRelocateMob(mob, dest, 48.0D);
        return "Refocused " + displayName + " toward assigned plot/post ("
                + dest.getX() + ", " + dest.getY() + ", " + dest.getZ() + ").";
    }

    public static String recallResidentToHome(ServerLevel level, @Nullable UUID zoneId, @Nullable UUID entityUuid) {
        if (level == null || zoneId == null || entityUuid == null) {
            return "No target settlement resident selected.";
        }
        Entity entity = level.getEntity(entityUuid);
        if (!(entity instanceof Mob mob) || !mob.isAlive()) {
            return "Selected resident is no longer present in the world.";
        }
        BlockPos home = null;
        String displayName = mob.getName().getString();
        if (mob instanceof SettlementCitizenEntity citizen && zoneId.equals(citizen.getSettlementId())) {
            SettlementCitizenEntity.CitizenNpcData data = citizen.getCitizenData();
            home = (data != null && data.getBedPos() != null) ? data.getBedPos()
                    : (citizen.getHomePost() != null ? citizen.getHomePost() : citizen.getCharterStonePos());
            displayName = data != null ? data.formattedDisplayName() : displayName;
        } else if (mob instanceof GuardNpcEntity guard && zoneId.equals(guard.getSettlementId())) {
            home = guard.getHomePost() != null ? guard.getHomePost() : guard.effectiveTacticalAnchor();
            if (guard.getGuardData() != null && !guard.getGuardData().getGuardName().isBlank()) {
                displayName = guard.getGuardData().getGuardName();
            }
        } else if (mob instanceof SettlementLeaderEntity leader && zoneId.equals(leader.getSettlementId())) {
            home = leader.getHomePost() != null ? leader.getHomePost() : leader.getCharterStonePos();
            if (leader.getLeaderData() != null) {
                displayName = leader.getLeaderData().formattedDisplayName();
            }
        } else {
            return "Selected NPC does not belong to this settlement.";
        }

        if (home == null) {
            Optional<CivicZoneRecord> zoneOpt = level.getServer() != null
                    ? CharterZoneSavedData.get(level.getServer()).getById(zoneId)
                    : Optional.empty();
            home = zoneOpt.map(CivicZoneRecord::charterStonePos).orElse(mob.blockPosition());
        }

        routeOrRelocateMob(mob, home, 32.0D);
        return "Recalled " + displayName + " to home/bed ("
                + home.getX() + ", " + home.getY() + ", " + home.getZ() + ").";
    }

    private static void routeOrRelocateMob(Mob mob, BlockPos targetPos, double teleportThreshold) {
        mob.setTarget(null);
        mob.getNavigation().stop();
        double distSq = mob.blockPosition().distSqr(targetPos);
        if (distSq > teleportThreshold * teleportThreshold || !mob.getNavigation().moveTo(
                targetPos.getX() + 0.5D, targetPos.getY(), targetPos.getZ() + 0.5D, 1.15D)) {
            BlockPos safe = findNearbyStandPos(mob, targetPos);
            mob.teleportTo(safe.getX() + 0.5D, safe.getY(), safe.getZ() + 0.5D);
            mob.getNavigation().stop();
        }
    }

    private static BlockPos findNearbyStandPos(Mob mob, BlockPos center) {
        for (int r = 0; r <= 2; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        BlockPos pos = center.offset(dx, dy, dz);
                        BlockState below = mob.level().getBlockState(pos.below());
                        BlockState body = mob.level().getBlockState(pos);
                        BlockState head = mob.level().getBlockState(pos.above());
                        if (!below.getCollisionShape(mob.level(), pos.below()).isEmpty()
                                && body.getCollisionShape(mob.level(), pos).isEmpty()
                                && head.getCollisionShape(mob.level(), pos.above()).isEmpty()) {
                            return pos.immutable();
                        }
                    }
                }
            }
        }
        return center.immutable();
    }

    /**
     * Auto-places an {@code InformationPodiumBlock} beside the Civic Core anchor if none is already present
     * nearby and an open passable spot exists on the same level.
     */
    @Nullable
    public static BlockPos placePodiumBesideCivicCore(
            ServerLevel level,
            BlockPos coreAnchor,
            @Nullable UUID zoneId
    ) {
        if (level == null || coreAnchor == null || !level.isLoaded(coreAnchor)) {
            return null;
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos scan = coreAnchor.offset(dx, dy, dz);
                    if (level.isLoaded(scan)
                            && level.getBlockState(scan).is(CWBlocks.INFORMATION_PODIUM.get())) {
                        return scan.immutable();
                    }
                }
            }
        }

        Direction[] dirs = {Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.NORTH};
        BlockPos chosen = null;
        for (Direction dir : dirs) {
            BlockPos cand = coreAnchor.relative(dir);
            if (isSuitablePodiumSpot(level, cand)) {
                chosen = cand.immutable();
                break;
            }
        }
        if (chosen == null) {
            for (int dx = -1; dx <= 1 && chosen == null; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    BlockPos cand = coreAnchor.offset(dx, 0, dz);
                    if (isSuitablePodiumSpot(level, cand)) {
                        chosen = cand.immutable();
                        break;
                    }
                }
            }
        }
        if (chosen == null) {
            return null;
        }

        level.setBlock(chosen, CWBlocks.INFORMATION_PODIUM.get().defaultBlockState(), Block.UPDATE_ALL);
        if (level.getBlockEntity(chosen) instanceof InformationPodiumBlockEntity podiumBe) {
            if (zoneId != null) {
                podiumBe.setBoundZoneId(zoneId);
            } else {
                podiumBe.bindToBestZone(level);
            }
        }
        if (zoneId != null && level.getServer() != null) {
            CharterZoneSavedData.get(level.getServer())
                    .appendCityInfrastructureBlocks(zoneId, List.of(chosen));
        }
        return chosen;
    }

    private static boolean isSuitablePodiumSpot(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos) || !level.isInWorldBounds(pos)) {
            return false;
        }
        BlockState at = level.getBlockState(pos);
        if (!at.canBeReplaced()
                || at.getBlock() instanceof CharterStoneBlock
                || at.getBlock() instanceof ConstructionControllerBlock
                || at.getBlock() instanceof CityPlannerBlock
                || at.getBlock() instanceof GarrisonCommandPostBlock) {
            return false;
        }
        BlockState above = level.getBlockState(pos.above());
        if (!above.isAir() && !above.canBeReplaced()) {
            return false;
        }
        BlockState below = level.getBlockState(pos.below());
        return !below.isAir() && !below.getCollisionShape(level, pos.below()).isEmpty();
    }
}
