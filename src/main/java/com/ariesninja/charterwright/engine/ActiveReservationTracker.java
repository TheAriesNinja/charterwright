package com.ariesninja.charterwright.engine;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Thread-safe per-dimension registry of active build bounding boxes preventing overlapping placements.
 */
public final class ActiveReservationTracker {

    private static final Object LOCK = new Object();
    private static final Map<ResourceKey<Level>, Map<UUID, BoundingBox>> RESERVATIONS = new HashMap<>();

    private ActiveReservationTracker() {}

    /**
     * Returns {@code true} if {@code box} intersects any active reservation in {@code dim}.
     */
    public static boolean isOverlapping(ResourceKey<Level> dim, BoundingBox box) {
        Objects.requireNonNull(dim, "dim");
        Objects.requireNonNull(box, "box");

        synchronized (LOCK) {
            Map<UUID, BoundingBox> dimReservations = RESERVATIONS.get(dim);
            if (dimReservations == null || dimReservations.isEmpty()) {
                return false;
            }
            for (BoundingBox existing : dimReservations.values()) {
                if (existing.intersects(box)) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Atomically reserves {@code box} for {@code jobId} in {@code dim} if it does not overlap
     * any existing reservation and {@code jobId} is not already registered in {@code dim}.
     */
    public static boolean reserve(ResourceKey<Level> dim, UUID jobId, BoundingBox box) {
        Objects.requireNonNull(dim, "dim");
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(box, "box");

        synchronized (LOCK) {
            Map<UUID, BoundingBox> dimReservations = RESERVATIONS.computeIfAbsent(dim, ignored -> new HashMap<>());
            if (dimReservations.containsKey(jobId)) {
                return false;
            }
            for (BoundingBox existing : dimReservations.values()) {
                if (existing.intersects(box)) {
                    return false;
                }
            }
            dimReservations.put(jobId, copyBox(box));
            return true;
        }
    }

    /**
     * Releases the reservation held by {@code jobId} in {@code dim}, if present.
     */
    public static void release(ResourceKey<Level> dim, UUID jobId) {
        if (dim == null || jobId == null) {
            return;
        }
        synchronized (LOCK) {
            Map<UUID, BoundingBox> dimReservations = RESERVATIONS.get(dim);
            if (dimReservations == null) {
                return;
            }
            dimReservations.remove(jobId);
            if (dimReservations.isEmpty()) {
                RESERVATIONS.remove(dim);
            }
        }
    }

    /**
     * Clears all active reservations across all dimensions.
     */
    public static void clearAll() {
        synchronized (LOCK) {
            RESERVATIONS.clear();
        }
    }

    /**
     * Returns the total number of active reservations across all dimensions.
     */
    public static int count() {
        synchronized (LOCK) {
            int total = 0;
            for (Map<UUID, BoundingBox> dimReservations : RESERVATIONS.values()) {
                total += dimReservations.size();
            }
            return total;
        }
    }

    public static int countInDimension(@Nullable ResourceKey<Level> dim) {
        if (dim == null) {
            return 0;
        }
        synchronized (LOCK) {
            Map<UUID, BoundingBox> dimReservations = RESERVATIONS.get(dim);
            return dimReservations == null ? 0 : dimReservations.size();
        }
    }

    private static BoundingBox copyBox(BoundingBox box) {
        return new BoundingBox(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
    }
}
