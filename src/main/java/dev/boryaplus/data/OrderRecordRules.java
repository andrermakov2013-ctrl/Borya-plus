package dev.boryaplus.data;

import java.util.Set;

/** Validation and bounds shared by persistent helper-order records. */
final class OrderRecordRules {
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

    static String normalizeExecutionAction(String action) {
        return switch (action == null ? "" : action) {
            case "", "WOOD", "FOOD" -> action == null ? "" : action;
            default -> "";
        };
    }

    static String normalizeRestoredStatus(String status, String action, boolean hasAssignee) {
        String normalized = normalizeStatus(status);
        if (!"IN_PROGRESS".equals(normalized)) return normalized;
        boolean knownAction = action == null || action.isEmpty()
                || "WOOD".equals(action) || "FOOD".equals(action);
        boolean missingExecutor = !hasAssignee;
        return !knownAction || missingExecutor ? "NEEDS_ATTENTION" : normalized;
    }

    static String normalizeCreateMaterialStatus(String status) {
        return switch (status == null ? "" : status) {
            case "PENDING", "COMPLETED", "CANCELLED", "NEEDS_ATTENTION" -> status;
            default -> "NEEDS_ATTENTION";
        };
    }

    static String normalizeCreatePressStatus(String status) {
        return switch (status == null ? "" : status) {
            case "PENDING", "STARTED", "COMPLETED", "CANCELLED", "NEEDS_ATTENTION" -> status;
            default -> "NEEDS_ATTENTION";
        };
    }

    static String normalizeCreateProcessingStatus(String status) {
        return switch (status == null ? "" : status) {
            case "PENDING", "RUNNING", "COMPLETED", "CANCELLED", "NEEDS_ATTENTION" -> status;
            default -> "NEEDS_ATTENTION";
        };
    }

    static String normalizeCreatePlanStatus(String status) {
        return switch (status == null ? "" : status) {
            case "PENDING", "PRESSING", "MILLING", "MIXING", "SAWING", "DEPLOYING",
                    "COMPLETED", "CANCELLED", "NEEDS_ATTENTION" -> status;
            default -> "NEEDS_ATTENTION";
        };
    }

    static boolean isAllocatableId(long id) {
        return id > 0L && id < Long.MAX_VALUE;
    }

    static boolean acceptRestoredId(long id, Set<Long> loadedIds, int storedCount, int maxStored) {
        if (!isAllocatableId(id) || loadedIds == null || storedCount >= maxStored
                || loadedIds.contains(id)) return false;
        return loadedIds.add(id);
    }

    static boolean acceptRestoredOrder(long id, boolean open, Set<Long> loadedIds,
                                        int storedCount, int openCount,
                                        int maxStored, int maxOpen) {
        if (!isAllocatableId(id) || loadedIds == null || storedCount >= maxStored
                || loadedIds.contains(id) || open && openCount >= maxOpen) {
            return false;
        }
        return loadedIds.add(id);
    }
}
