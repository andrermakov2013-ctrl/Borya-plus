package dev.boryaplus.compat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CreateIngredientChoiceRulesTest {
    @Test
    void selectsClosestFullyStockedAlternative() {
        var choice = CreateIngredientChoiceRules.choose(List.of(
                new CreateIngredientChoiceRules.Candidate(0, "minecraft:iron_ingot", 20, 4),
                new CreateIngredientChoiceRules.Candidate(1, "minecraft:copper_ingot", 6, 4)),
                Map.of());

        assertNotNull(choice);
        assertEquals(1, choice.index());
        assertEquals("minecraft:copper_ingot", choice.itemId());
        assertEquals(6L, choice.totalStock());
    }

    @Test
    void reservesEarlierChoicesSoRepeatedSlotsCanUseOtherAlternatives() {
        List<CreateIngredientChoiceRules.Candidate> alternatives = List.of(
                new CreateIngredientChoiceRules.Candidate(0, "minecraft:iron_ingot", 10, 2),
                new CreateIngredientChoiceRules.Candidate(1, "minecraft:copper_ingot", 3, 2));

        var first = CreateIngredientChoiceRules.choose(alternatives, Map.of());
        assertNotNull(first);
        assertEquals("minecraft:copper_ingot", first.itemId());

        var second = CreateIngredientChoiceRules.choose(alternatives,
                Map.of(first.itemId(), (long) first.requiredAmount()));
        assertNotNull(second);
        assertEquals("minecraft:iron_ingot", second.itemId());
    }

    @Test
    void choosesBestCoverageWhenNoAlternativeCanFullySupplyTheSlot() {
        var choice = CreateIngredientChoiceRules.choose(List.of(
                new CreateIngredientChoiceRules.Candidate(0, "minecraft:iron_ingot", 2, 8),
                new CreateIngredientChoiceRules.Candidate(1, "minecraft:copper_ingot", 3, 6)),
                Map.of());

        assertNotNull(choice);
        assertEquals("minecraft:copper_ingot", choice.itemId());
    }

    @Test
    void accountsForReservationsBeforeComparingCoverage() {
        var choice = CreateIngredientChoiceRules.choose(List.of(
                new CreateIngredientChoiceRules.Candidate(0, "minecraft:iron_ingot", 10, 4),
                new CreateIngredientChoiceRules.Candidate(1, "minecraft:copper_ingot", 5, 4)),
                Map.of("minecraft:iron_ingot", 8L));

        assertNotNull(choice);
        assertEquals("minecraft:copper_ingot", choice.itemId());
    }

    @Test
    void preservesAlternativeOrderWhenCandidatesAreOtherwiseEqual() {
        var choice = CreateIngredientChoiceRules.choose(List.of(
                new CreateIngredientChoiceRules.Candidate(0, "minecraft:iron_ingot", 6, 4),
                new CreateIngredientChoiceRules.Candidate(1, "minecraft:copper_ingot", 6, 4)),
                Map.of());

        assertNotNull(choice);
        assertEquals(0, choice.index());
    }

    @Test
    void ignoresInvalidCandidatesAndRejectsInvalidReservations() {
        var choice = CreateIngredientChoiceRules.choose(java.util.Arrays.asList(
                null,
                new CreateIngredientChoiceRules.Candidate(-1, "minecraft:iron_ingot", 8, 1),
                new CreateIngredientChoiceRules.Candidate(2, " ", 8, 1),
                new CreateIngredientChoiceRules.Candidate(3, "minecraft:copper_ingot", 8, 1)),
                Map.of());

        assertNotNull(choice);
        assertEquals(3, choice.index());
        assertNull(CreateIngredientChoiceRules.choose(List.of(
                new CreateIngredientChoiceRules.Candidate(0, "minecraft:iron_ingot", 8, 1)),
                Map.of("minecraft:iron_ingot", -1L)));
        assertNull(CreateIngredientChoiceRules.choose(null, Map.of()));
    }
}
