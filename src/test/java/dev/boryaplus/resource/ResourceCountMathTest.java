package dev.boryaplus.resource;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
        assertTrue(ResourceCountMath.isOrdinaryMetalPath("iron_ore"));
        assertTrue(ResourceCountMath.isOrdinaryMetalPath("copper_ingot"));
        assertTrue(ResourceCountMath.isOrdinaryMetalPath("raw_gold"));
    }

    @Test
    void handlesMissingResourcePathsSafely() {
        assertFalse(ResourceCountMath.isRarePath(null));
        assertFalse(ResourceCountMath.isOrdinaryMetalPath(null));
    }

    @Test
    void keepsRareOresOutOfOrdinaryMetals() {
        assertTrue(ResourceCountMath.isRarePath("diamond_ore"));
        assertTrue(ResourceCountMath.isRarePath("emerald_ore"));
        assertFalse(ResourceCountMath.isOrdinaryMetalPath("diamond_ore"));
        assertFalse(ResourceCountMath.isOrdinaryMetalPath("emerald_ore"));
    }

    @Test
    void doesNotClassifyCoalRedstoneLapisOrQuartzOresAsMetals() {
        assertFalse(ResourceCountMath.isOrdinaryMetalPath("coal_ore"));
        assertFalse(ResourceCountMath.isOrdinaryMetalPath("deepslate_coal_ore"));
        assertFalse(ResourceCountMath.isOrdinaryMetalPath("redstone_ore"));
        assertFalse(ResourceCountMath.isOrdinaryMetalPath("deepslate_redstone_ore"));
        assertFalse(ResourceCountMath.isOrdinaryMetalPath("lapis_ore"));
        assertFalse(ResourceCountMath.isOrdinaryMetalPath("deepslate_lapis_ore"));
        assertFalse(ResourceCountMath.isOrdinaryMetalPath("nether_quartz_ore"));
        assertFalse(ResourceCountMath.isOrdinaryMetalPath(null));
    }

    @Test
    void classifiesCommonMetalBlocksAndCreateAlloyAsMetals() {
        assertTrue(ResourceCountMath.isOrdinaryMetalPath("iron_block"));
        assertTrue(ResourceCountMath.isOrdinaryMetalPath("gold_block"));
        assertTrue(ResourceCountMath.isOrdinaryMetalPath("copper_block"));
        assertTrue(ResourceCountMath.isOrdinaryMetalPath("brass_block"));
        assertTrue(ResourceCountMath.isOrdinaryMetalPath("zinc_block"));
        assertTrue(ResourceCountMath.isOrdinaryMetalPath("andesite_alloy"));
    }

    @Test
    void keepsNetheriteBlockRareInsteadOfOrdinaryMetal() {
        assertTrue(ResourceCountMath.isRarePath("netherite_block"));
        assertFalse(ResourceCountMath.isOrdinaryMetalPath("netherite_block"));
    }

    @Test
    void protectsAllRareItemsUsedByCreateVaultPolicy() {
        assertTrue(ResourceCountMath.isRarePath("amethyst_shard"));
        assertTrue(ResourceCountMath.isRarePath("budding_amethyst"));
        assertTrue(ResourceCountMath.isRarePath("dragon_egg"));
        assertTrue(ResourceCountMath.isRarePath("nether_star"));
        assertTrue(ResourceCountMath.isRarePath("elytra"));
        assertTrue(ResourceCountMath.isRarePath("netherite_scrap"));
    }
}
