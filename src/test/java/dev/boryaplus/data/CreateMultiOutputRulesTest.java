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
    void scalesEveryRecipeOutputByBatchCount() {
        assertEquals(Map.of("minecraft:oak_planks", 16, "minecraft:bark", 8),
                CreateMultiOutputRules.scaleExpected(
                        Map.of("minecraft:oak_planks", 8, "minecraft:bark", 4), 2));
        assertNull(CreateMultiOutputRules.scaleExpected(Map.of(), 1));
        assertNull(CreateMultiOutputRules.scaleExpected(
                Map.of("minecraft:oak_planks", Integer.MAX_VALUE), 2));
        assertNull(CreateMultiOutputRules.scaleExpected(
                Map.of("minecraft:oak_planks", 1), 65));
        assertNull(CreateMultiOutputRules.scaleExpected(null, 1));
    }

    @Test
    void calculatesRemainingAmountsForEveryOutput() {
        Map<String, Integer> expected = Map.of(
                "minecraft:oak_planks", 8,
                "minecraft:bark", 4);
        assertEquals(Map.of("minecraft:oak_planks", 5, "minecraft:bark", 3),
                CreateMultiOutputRules.remaining(expected,
                        Map.of("minecraft:oak_planks", 3, "minecraft:bark", 1)));
        assertEquals(Map.of("minecraft:bark", 4),
                CreateMultiOutputRules.remaining(expected, Map.of("minecraft:oak_planks", 8)));
        assertEquals(Map.of(), CreateMultiOutputRules.remaining(expected, expected));
    }

    @Test
    void rejectsInvalidTalliesWhenCalculatingRemainingAmounts() {
        Map<String, Integer> expected = Map.of("minecraft:oak_planks", 8);
        assertNull(CreateMultiOutputRules.remaining(null, Map.of()));
        assertNull(CreateMultiOutputRules.remaining(expected, null));
        assertNull(CreateMultiOutputRules.remaining(expected,
                Map.of("minecraft:stick", 1)));
        assertNull(CreateMultiOutputRules.remaining(expected,
                Map.of("minecraft:oak_planks", 9)));
    }

    @Test
    void aggregatesRepeatedOutputsWithoutLosingCounts() {
        Map<String, Integer> first = CreateMultiOutputRules.addObserved(
                Map.of(), "minecraft:oak_planks", 3);
        assertNotNull(first);
        Map<String, Integer> second = CreateMultiOutputRules.addObserved(
                first, "minecraft:oak_planks", 5);
        assertEquals(Map.of("minecraft:oak_planks", 8), second);
        assertTrue(CreateMultiOutputRules.isComplete(second, second));
    }

    @Test
    void rejectsInvalidOrOverflowingOutputAggregation() {
        assertNull(CreateMultiOutputRules.addObserved(Map.of(), "", 1));
        assertNull(CreateMultiOutputRules.addObserved(Map.of(), "minecraft:oak_planks", 0));
        assertNull(CreateMultiOutputRules.addObserved(
                Map.of("minecraft:oak_planks", Integer.MAX_VALUE),
                "minecraft:oak_planks", 1));
        assertNull(CreateMultiOutputRules.addObserved(null, "minecraft:oak_planks", 1));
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

    @Test
    void returnsImmutableTalliesAndRemainingMaps() {
        Map<String, Integer> observed = CreateMultiOutputRules.addObserved(
                Map.of(), "minecraft:oak_planks", 2);
        assertNotNull(observed);
        assertThrows(UnsupportedOperationException.class,
                () -> observed.put("minecraft:stick", 1));

        Map<String, Integer> scaled = CreateMultiOutputRules.scaleExpected(
                Map.of("minecraft:oak_planks", 2), 3);
        assertNotNull(scaled);
        assertThrows(UnsupportedOperationException.class,
                () -> scaled.put("minecraft:stick", 1));

        Map<String, Integer> remaining = CreateMultiOutputRules.remaining(
                Map.of("minecraft:oak_planks", 5),
                Map.of("minecraft:oak_planks", 2));
        assertNotNull(remaining);
        assertThrows(UnsupportedOperationException.class,
                () -> remaining.put("minecraft:stick", 1));
    }

    @Test
    void treatsZeroObservedCountsAsAbsentButRejectsBlankIds() {
        assertTrue(CreateMultiOutputRules.isWithinExpected(
                Map.of("minecraft:oak_planks", 4),
                Map.of("minecraft:oak_planks", 0)));
        assertNull(CreateMultiOutputRules.remaining(
                Map.of(" ", 4), Map.of()));
        assertNull(CreateMultiOutputRules.addObserved(
                Map.of(), " ", 1));
    }
}