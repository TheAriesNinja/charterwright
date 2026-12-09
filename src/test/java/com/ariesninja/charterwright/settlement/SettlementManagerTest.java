package com.ariesninja.charterwright.settlement;

import com.ariesninja.charterwright.api.SettlementRecord;
import com.ariesninja.charterwright.api.SettlementTier;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettlementManagerTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void verifiesTierDefaultsProgressionAndCenteredBounds() {
        assertEquals(3, SettlementTier.OUTPOST.defaultChunkWidth());
        assertEquals(48, SettlementTier.OUTPOST.defaultBlockWidth());
        assertEquals(24, SettlementTier.OUTPOST.defaultHalfExtent());

        assertEquals(5, SettlementTier.HAMLET.defaultChunkWidth());
        assertEquals(80, SettlementTier.HAMLET.defaultBlockWidth());
        assertEquals(40, SettlementTier.HAMLET.defaultHalfExtent());

        assertEquals(7, SettlementTier.VILLAGE.defaultChunkWidth());
        assertEquals(112, SettlementTier.VILLAGE.defaultBlockWidth());
        assertEquals(56, SettlementTier.VILLAGE.defaultHalfExtent());

        assertEquals(9, SettlementTier.TOWN.defaultChunkWidth());
        assertEquals(144, SettlementTier.TOWN.defaultBlockWidth());
        assertEquals(72, SettlementTier.TOWN.defaultHalfExtent());

        assertEquals(Optional.of(SettlementTier.HAMLET), SettlementTier.OUTPOST.nextTier());
        assertEquals(Optional.of(SettlementTier.VILLAGE), SettlementTier.HAMLET.nextTier());
        assertEquals(Optional.of(SettlementTier.TOWN), SettlementTier.VILLAGE.nextTier());
        assertEquals(Optional.empty(), SettlementTier.TOWN.nextTier());
        assertFalse(SettlementTier.OUTPOST.isMaxTier());
        assertTrue(SettlementTier.TOWN.isMaxTier());

        SettlementManager.TerritoryBounds bounds =
                SettlementManager.computeCenteredBounds(new BlockPos(10, 64, -20), SettlementTier.OUTPOST);
        assertEquals(new SettlementManager.TerritoryBounds(-14, -44, 34, 4), bounds);
    }

    @Test
    void enforcesNonOverlappingClaimsAcrossFoundingAndTierUpgradesWithUnlimitedSettlementsPerOwner() {
        CharterSavedData data = new CharterSavedData();
        UUID ownerA = UUID.randomUUID();
        UUID ownerB = UUID.randomUUID();

        // Found first outpost at (0, 64, 0) -> [-24..24, -24..24]
        SettlementManager.OperationResult first = SettlementManager.foundSettlement(
                data, "Alpha", ownerA, Level.OVERWORLD, new BlockPos(0, 64, 0));
        assertTrue(first.success());
        SettlementRecord alpha = first.settlement();
        assertNotNull(alpha);
        assertEquals(SettlementTier.OUTPOST, alpha.tier());
        assertEquals(-24, alpha.minX());
        assertEquals(24, alpha.maxX());

        // Overlapping outpost at (40, 64, 0) -> [16..64] intersects [-24..24] -> rejected
        SettlementManager.OperationResult overlapping = SettlementManager.foundSettlement(
                data, "TooClose", ownerB, Level.OVERWORLD, new BlockPos(40, 64, 0));
        assertFalse(overlapping.success());
        assertEquals(1, data.size());

        // Same coordinates in NETHER are completely isolated and succeed
        SettlementManager.OperationResult nether = SettlementManager.foundSettlement(
                data, "NetherGate", ownerA, Level.NETHER, new BlockPos(0, 64, 0));
        assertTrue(nether.success());

        // Non-overlapping second outpost by the same owner at (60, 64, 0) -> [36..84] (no per-player cap)
        SettlementManager.OperationResult second = SettlementManager.foundSettlement(
                data, "Beta", ownerA, Level.OVERWORLD, new BlockPos(60, 64, 0));
        assertTrue(second.success());
        assertEquals(2, SettlementManager.findByOwner(data, ownerA).stream()
                .filter(s -> s.dimension().equals(Level.OVERWORLD))
                .count());

        // Upgrading Alpha to HAMLET expands to [-40..40], intersecting Beta [36..84] -> must fail cleanly
        SettlementManager.OperationResult blockedUpgrade = SettlementManager.upgradeTier(data, alpha.settlementId());
        assertFalse(blockedUpgrade.success());
        assertEquals(SettlementTier.OUTPOST, data.getById(alpha.settlementId()).orElseThrow().tier());

        // Found far-away outpost Gamma at (500, 64, 500) and upgrade all the way to TOWN
        SettlementRecord gamma = SettlementManager.foundSettlement(
                data, "Gamma", ownerB, Level.OVERWORLD, new BlockPos(500, 64, 500)).settlement();
        assertNotNull(gamma);

        assertEquals(SettlementTier.HAMLET, SettlementManager.upgradeTier(data, gamma.settlementId()).settlement().tier());
        assertEquals(SettlementTier.VILLAGE, SettlementManager.upgradeTier(data, gamma.settlementId()).settlement().tier());
        SettlementRecord town = SettlementManager.upgradeTier(data, gamma.settlementId()).settlement();
        assertEquals(SettlementTier.TOWN, town.tier());
        assertEquals(500 - 72, town.minX());
        assertEquals(500 + 72, town.maxX());

        // Upgrading past TOWN fails cleanly
        assertFalse(SettlementManager.upgradeTier(data, gamma.settlementId()).success());
    }

    @Test
    void supportsAuthorizationRelocationAndDeliberateAbandonment() {
        CharterSavedData data = new CharterSavedData();
        UUID owner = UUID.randomUUID();
        UUID ally = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();

        SettlementRecord created = SettlementManager.foundSettlement(
                data, "Haven", owner, Level.OVERWORLD, new BlockPos(0, 64, 0)).settlement();
        assertNotNull(created);
        UUID id = created.settlementId();

        assertTrue(created.isAuthorized(owner));
        assertFalse(created.isAuthorized(ally));
        assertFalse(created.isAuthorized(stranger));
        assertTrue(created.containsBlock(new BlockPos(24, 120, -24)));
        assertFalse(created.containsBlock(new BlockPos(25, 64, 0)));

        // Add & remove member
        SettlementRecord withAlly = SettlementManager.addAuthorizedPlayer(data, id, ally).settlement();
        assertTrue(withAlly.isAuthorized(ally));
        assertThrows(UnsupportedOperationException.class, () -> withAlly.authorizedPlayers().add(stranger));

        assertFalse(SettlementManager.removeAuthorizedPlayer(data, id, owner).success());
        SettlementRecord withoutAlly = SettlementManager.removeAuthorizedPlayer(data, id, ally).settlement();
        assertFalse(withoutAlly.isAuthorized(ally));

        // Relocate Charter Stone inside existing territory bounds
        assertFalse(SettlementManager.relocateCharterStone(data, id, new BlockPos(50, 64, 50)).success());
        SettlementRecord relocated = SettlementManager.relocateCharterStone(data, id, new BlockPos(5, 70, -5)).settlement();
        assertEquals(new BlockPos(5, 70, -5), relocated.charterStonePos());
        assertEquals("Haven", relocated.name());

        // Stranger cannot abandon; owner (or admin override) can deliberately abandon and free claim
        assertFalse(SettlementManager.abandonSettlement(data, id, stranger, false).success());
        assertEquals(1, data.size());

        assertTrue(SettlementManager.abandonSettlement(data, id, owner, false).success());
        assertEquals(0, data.size());
        assertTrue(SettlementManager.findAt(data, Level.OVERWORLD, new BlockPos(0, 64, 0)).isEmpty());

        // Freed land can be claimed immediately
        assertTrue(SettlementManager.foundSettlement(
                data, "NewHaven", stranger, Level.OVERWORLD, new BlockPos(0, 64, 0)).success());
    }
}
