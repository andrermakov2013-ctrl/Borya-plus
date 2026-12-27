package dev.boryaplus.resource;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ResourceCountMathTest {
    @Test
    void addsNormalAmounts() {
        assertEquals(17, ResourceCountMath.add(10, 7));
    }

    @Test
    void saturatesInsteadOfWrappingAtIntegerLimit() {
        assertEquals(Integer.MAX_VALUE, ResourceCountMath.add(Integer.MAX_VALUE - 2, 10));
    }

    @Test
    void accumulatesMapValuesWithoutOverflow() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        ResourceCountMath.add(counts, "stone", Integer.MAX_VALUE - 4);
        ResourceCountMath.add(counts, "stone", 20);
        assertEquals(Integer.MAX_VALUE, counts.get("stone"));
    }

    @Test
    void ignoresNonPositiveAmounts() {
        assertEquals(12, ResourceCountMath.add(12, 0));
        assertEquals(12, ResourceCountMath.add(12, -5));
    }

    @Test
    void initializesEveryResourceCategoryToZero() {
        Map<String, Integer> counts = ResourceCountMath.emptyCounts(
                java.util.List.of("food", "wood", "stone", "metals", "rare", "plants", "fuel"));

        assertEquals(7, counts.size());
        assertEquals(0, counts.get("food"));
        assertEquals(0, counts.get("wood"));
        assertEquals(0, counts.get("stone"));
        assertEquals(0, counts.get("metals"));
        assertEquals(0, counts.get("rare"));
        assertEquals(0, counts.get("plants"));
        assertEquals(0, counts.get("fuel"));
    }

    @Test
    void classifiesCommonOresAsMetals() {
        assertEquals(true, ResourceCountMath.isOrdinaryMetalPath("iron_ore"));
        assertEquals(true, ResourceCountMath.isOrdinaryMetalPath("copper_ingot"));
        assertEquals(true, ResourceCountMath.isOrdinaryMetalPath("raw_gold"));
    }

    @Test
    void keepsRareOresOutOfOrdinaryMetals() {
        assertEquals(true, ResourceCountMath.isRarePath("diamond_ore"));
        assertEquals(true, ResourceCountMath.isRarePath("emerald_ore"));
        assertEquals(false, ResourceCountMath.isOrdinaryMetalPath("diamond_ore"));
        assertEquals(false, ResourceCountMath.isOrdinaryMetalPath("emerald_ore"));
    }
}
