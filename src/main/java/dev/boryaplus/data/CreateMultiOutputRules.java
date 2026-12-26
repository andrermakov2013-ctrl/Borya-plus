package dev.boryaplus.data;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pure validation rules for Create machines that can emit several item types.
 * Kept independent of Minecraft so output accounting can be tested without
 * loading a game or optional Create classes.
 */
public final class CreateMultiOutputRules {
    private CreateMultiOutputRules() {
    }

    /**
     * Returns true when every observed output is part of the reserved result
     * and no item count exceeds the expected amount. Partial collection is valid.
     */
    public static boolean isWithinExpected(Map<String, Integer> expected, Map<String, Integer> observed) {
        Map<String, Integer> normalizedExpected = normalize(expected, false);
        Map<String, Integer> normalizedObserved = normalize(observed, true);
        if (normalizedExpected == null || normalizedObserved == null || normalizedExpected.isEmpty()) {
            return false;
        }
        for (Map.Entry<String, Integer> entry : normalizedObserved.entrySet()) {
            Integer limit = normalizedExpected.get(entry.getKey());
            if (limit == null || entry.getValue() > limit) {
                return false;
            }
        }
        return true;
    }

    /**
     * Adds one observed stack to an output tally. This is useful when a machine
     * emits the same item from several item entities or output slots.
     *
     * @return a new tally, or null when the input is invalid or a count overflows
     */
    public static Map<String, Integer> addObserved(
            Map<String, Integer> observed, String itemId, int amount) {
        Map<String, Integer> normalized = normalize(observed, true);
        if (normalized == null || itemId == null || itemId.isBlank() || amount <= 0) {
            return null;
        }
        try {
            normalized.merge(itemId, amount, Math::addExact);
            return Map.copyOf(normalized);
        } catch (ArithmeticException overflow) {
            return null;
        }
    }

    /**
     * Expands per-batch recipe outputs into exact totals for a bounded job.
     *
     * @return an immutable expected-output tally, or null for invalid inputs,
     *         invalid counts, or integer overflow
     */
    public static Map<String, Integer> scaleExpected(Map<String, Integer> perBatch, int batches) {
        Map<String, Integer> normalized = normalize(perBatch, false);
        if (normalized == null || normalized.isEmpty() || batches < 1 || batches > 64) {
            return null;
        }
        Map<String, Integer> scaled = new LinkedHashMap<>();
        try {
            for (Map.Entry<String, Integer> entry : normalized.entrySet()) {
                scaled.put(entry.getKey(), Math.multiplyExact(entry.getValue(), batches));
            }
            return Map.copyOf(scaled);
        } catch (ArithmeticException overflow) {
            return null;
        }
    }

    /**
     * Returns the uncollected amount of each expected output.
     *
     * @return an immutable map of positive deficits, an empty map when complete,
     *         or null when the expected/observed tally is invalid
     */
    public static Map<String, Integer> remaining(
            Map<String, Integer> expected, Map<String, Integer> observed) {
        Map<String, Integer> normalizedExpected = normalize(expected, false);
        Map<String, Integer> normalizedObserved = normalize(observed, true);
        if (normalizedExpected == null || normalizedExpected.isEmpty()
                || normalizedObserved == null
                || !isWithinExpected(normalizedExpected, normalizedObserved)) {
            return null;
        }
        Map<String, Integer> remaining = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : normalizedExpected.entrySet()) {
            int deficit = entry.getValue() - normalizedObserved.getOrDefault(entry.getKey(), 0);
            if (deficit > 0) {
                remaining.put(entry.getKey(), deficit);
            }
        }
        return Map.copyOf(remaining);
    }

    /** Returns true only when every expected output has been collected exactly. */
    public static boolean isComplete(Map<String, Integer> expected, Map<String, Integer> observed) {
        Map<String, Integer> normalizedExpected = normalize(expected, false);
        Map<String, Integer> normalizedObserved = normalize(observed, true);
        return normalizedExpected != null && !normalizedExpected.isEmpty()
                && normalizedObserved != null && normalizedExpected.equals(normalizedObserved);
    }

    private static Map<String, Integer> normalize(Map<String, Integer> source, boolean allowZero) {
        if (source == null) {
            return null;
        }
        Map<String, Integer> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : source.entrySet()) {
            String itemId = entry.getKey();
            Integer count = entry.getValue();
            if (itemId == null || itemId.isBlank() || count == null
                    || count < 0 || (!allowZero && count == 0)) {
                return null;
            }
            if (count == 0) {
                continue;
            }
            try {
                normalized.merge(itemId, count, Math::addExact);
            } catch (ArithmeticException overflow) {
                return null;
            }
        }
        return normalized;
    }
}
