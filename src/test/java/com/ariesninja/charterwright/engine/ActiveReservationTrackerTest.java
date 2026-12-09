package com.ariesninja.charterwright.engine;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActiveReservationTrackerTest {

    @BeforeEach
    @AfterEach
    void resetTracker() {
        ActiveReservationTracker.clearAll();
    }

    @Test
    void reservesBlocksOverlapsAndReleasesCleanly() {
        UUID jobA = UUID.randomUUID();
        UUID jobB = UUID.randomUUID();
        UUID jobC = UUID.randomUUID();

        BoundingBox boxA = new BoundingBox(0, 64, 0, 4, 68, 4);
        BoundingBox overlapping = new BoundingBox(4, 66, 4, 8, 70, 8);
        BoundingBox adjacentNonOverlapping = new BoundingBox(5, 64, 0, 9, 68, 4);

        assertTrue(ActiveReservationTracker.reserve(Level.OVERWORLD, jobA, boxA));
        assertEquals(1, ActiveReservationTracker.count());

        // Overlapping / edge-touching box must be rejected
        assertTrue(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, overlapping));
        assertFalse(ActiveReservationTracker.reserve(Level.OVERWORLD, jobB, overlapping));
        assertEquals(1, ActiveReservationTracker.count());

        // Duplicate jobId in same dimension must fail
        assertFalse(ActiveReservationTracker.reserve(Level.OVERWORLD, jobA, adjacentNonOverlapping));

        // Adjacent non-overlapping box succeeds
        assertFalse(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, adjacentNonOverlapping));
        assertTrue(ActiveReservationTracker.reserve(Level.OVERWORLD, jobB, adjacentNonOverlapping));
        assertEquals(2, ActiveReservationTracker.count());

        // Different dimension is isolated
        assertFalse(ActiveReservationTracker.isOverlapping(Level.NETHER, overlapping));
        assertTrue(ActiveReservationTracker.reserve(Level.NETHER, jobC, overlapping));
        assertEquals(3, ActiveReservationTracker.count());

        // Releasing jobA allows overlapping box to be reserved
        ActiveReservationTracker.release(Level.OVERWORLD, jobA);
        assertEquals(2, ActiveReservationTracker.count());
        assertFalse(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, new BoundingBox(0, 64, 0, 4, 68, 4)));
        assertTrue(ActiveReservationTracker.reserve(Level.OVERWORLD, UUID.randomUUID(), new BoundingBox(0, 64, 0, 4, 68, 4)));

        ActiveReservationTracker.clearAll();
        assertEquals(0, ActiveReservationTracker.count());
    }

    @Test
    void copiesBoundingBoxDefensivelyAgainstExternalMutation() {
        UUID jobId = UUID.randomUUID();
        BoundingBox mutableBox = new BoundingBox(10, 64, 10, 12, 66, 12);

        assertTrue(ActiveReservationTracker.reserve(Level.OVERWORLD, jobId, mutableBox));

        // Mutate caller's BoundingBox far away
        mutableBox.encapsulate(new BoundingBox(500, 64, 500, 505, 70, 505));

        assertTrue(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, new BoundingBox(11, 65, 11, 11, 65, 11)));
        assertFalse(ActiveReservationTracker.isOverlapping(Level.OVERWORLD, new BoundingBox(500, 64, 500, 505, 70, 505)));
    }

    @Test
    void concurrentReservePermitsExactlyOneWinner() throws Exception {
        int threads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        BoundingBox contested = new BoundingBox(0, 64, 0, 5, 70, 5);

        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            tasks.add(() -> {
                startGate.await();
                return ActiveReservationTracker.reserve(Level.OVERWORLD, UUID.randomUUID(), contested);
            });
        }

        List<Future<Boolean>> futures = new ArrayList<>();
        for (Callable<Boolean> task : tasks) {
            futures.add(pool.submit(task));
        }
        startGate.countDown();

        int winners = 0;
        for (Future<Boolean> future : futures) {
            if (future.get()) {
                winners++;
            }
        }
        pool.shutdownNow();

        assertEquals(1, winners);
        assertEquals(1, ActiveReservationTracker.count());
    }
}
