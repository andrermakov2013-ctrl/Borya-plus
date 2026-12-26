package dev.boryaplus.data;

import java.util.Set;

/** Validation and bounds shared by persistent helper-order records. */
public final class OrderRecordRules {
    private OrderRecordRules() {
    }

    static String normalizeStatus(String status) {
        return switch (status == null ? "" : status) {
            case "PENDING", "IN_PROGRESS", "PAUSED", "COMPLETED", "CANCELLED", "NEEDS_ATTENTION" -> status;
            default -> "PENDING";
        };
    }

    static boolean isValidDescription(String description, int maxLength) {
        return description != null && !description.isBlank() && description.length() <= maxLength;
    }

    static int clampProgress(int progress) {
        return Math.max(0, Math.min(100, progress));
    }

    static int nonNegative(int value) {
        return Math.max(0, value);
    }

    static long nonNegative(long value) {
        return Math.max(0L, value);
    }

    public static boolean hasExceededGracePeriod(long dispatchedAt, long currentTime, long graceTicks) {
        return dispatchedAt >= 0L && currentTime >= dispatchedAt
                && currentTime - dispatchedAt >= Math.max(0L, graceTicks);
    }

    static boolean acceptRestoredOrder(long id, boolean open, Set<Long> loadedIds,
                                        int storedCount, int openCount,
                                        int maxStored, int maxOpen) {
        if (id < 1L || loadedIds == null || storedCount >= maxStored
                || loadedIds.contains(id) || open && openCount >= maxOpen) {
            return false;
        }
        return loadedIds.add(id);
    }
}
