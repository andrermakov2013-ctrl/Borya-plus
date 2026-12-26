package dev.boryaplus.resource;

import java.util.Map;

/** Overflow-safe accumulation for resource totals exposed to commands and UI. */
final class ResourceCountMath {
    private ResourceCountMath() {
    }

    static int add(int current, int amount) {
        if (amount <= 0) return current;
        long total = (long) current + amount;
        return total >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) total;
    }

    static void add(Map<String, Integer> counts, String category, int amount) {
        counts.merge(category, amount, ResourceCountMath::add);
    }
}
