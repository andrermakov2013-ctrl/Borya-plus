package dev.boryaplus.resource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Overflow-safe accumulation and initialization for resource totals. */
public final class ResourceCountMath {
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

    static Map<String, Integer> emptyCounts(List<String> categories) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String category : categories) {
            counts.put(category, 0);
        }
        return counts;
    }

    public static boolean isRarePath(String path) {
        if (path == null) return false;
        return path.contains("diamond") || path.contains("emerald") || path.contains("netherite")
                || path.contains("ancient_debris") || path.contains("echo_shard") || path.contains("amethyst")
                || path.contains("dragon_egg") || path.contains("nether_star") || path.contains("elytra");
    }

    static boolean isOrdinaryMetalPath(String path) {
        if (path == null || isRarePath(path)) return false;
        boolean nonMetalOre = path.contains("coal") || path.contains("redstone")
                || path.contains("lapis") || path.contains("quartz");
        boolean metalOre = path.endsWith("_ore") && !nonMetalOre;
        return path.endsWith("_ingot") || path.endsWith("_nugget")
                || path.startsWith("raw_") || metalOre
                || path.equals("iron_block") || path.equals("gold_block")
                || path.equals("copper_block") || path.equals("brass_block")
                || path.equals("zinc_block") || path.equals("andesite_alloy");
    }
}
