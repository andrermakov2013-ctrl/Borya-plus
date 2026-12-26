package dev.boryaplus.data;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CreateMultiOutputRulesTest {
    @Test
    void acceptsPartialCollectionOfSeveralExpectedOutputs() {
        assertTrue(CreateMultiOutputRules.isWithinExpected(
                Map.of("minecraft:oak_planks", 8, "minecraft:bark", 4),
                Map.of("minecraft:oak_planks", 3, "minecraft:bark", 1)));
    }

    @Test
    void requiresExactCountsForCompletion() {
        Map<String, Integer> expected = Map.of(
                "minecraft:oak_planks", 8,
                "minecraft:bark", 4);
        assertTrue(CreateMultiOutputRules.isComplete(expected, expected));
        assertFalse(CreateMultiOutputRules.isComplete(expected,
                Map.of("minecraft:oak_planks", 8)));
        assertFalse(CreateMultiOutputRules.isComplete(expected,
                Map.of("minecraft:oak_planks", 9, "minecraft:bark", 4)));
    }

    @Test
    void rejectsUnexpectedAndExcessOutputs() {
        Map<String, Integer> expected = Map.of("minecraft:oak_planks", 8);
        assertFalse(CreateMultiOutputRules.isWithinExpected(expected,
                Map.of("minecraft:oak_planks", 2, "minecraft:stick", 1)));
        assertFalse(CreateMultiOutputRules.isWithinExpected(expected,
                Map.of("minecraft:oak_planks", 9)));
    }

    @Test
    void rejectsInvalidExpectedAndObservedMaps() {
        assertFalse(CreateMultiOutputRules.isWithinExpected(null, Map.of()));
        assertFalse(CreateMultiOutputRules.isWithinExpected(Map.of(), Map.of()));
        assertFalse(CreateMultiOutputRules.isWithinExpected(
                Map.of("minecraft:oak_planks", 0), Map.of()));
        assertFalse(CreateMultiOutputRules.isWithinExpected(
                Map.of("minecraft:oak_planks", 2), Map.of("minecraft:oak_planks", -1)));
        assertFalse(CreateMultiOutputRules.isComplete(
                Map.of("minecraft:oak_planks", 2), null));
    }
}
