package dev.boryaplus.compat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;


import static org.junit.jupiter.api.Assertions.*;

class CreateCrafterRecipeMatchRulesTest {
    @Test
    void findsAnOffsetRecipeInsideALargerPhysicalChain() {
        var placements = CreateCrafterRecipeMatchRules.findPlacements(
                2, 2, false,
                List.of(new CreateCrafterRecipeMatchRules.Cell(0, 0),
                        new CreateCrafterRecipeMatchRules.Cell(1, 0),
                        new CreateCrafterRecipeMatchRules.Cell(0, 1)),
                Map.of(
                        "a", new CreateCrafterGridRules.Cell(1, 0),
                        "b", new CreateCrafterGridRules.Cell(2, 0),
                        "c", new CreateCrafterGridRules.Cell(1, 1),
                        "d", new CreateCrafterGridRules.Cell(2, 1),
                        "outer", new CreateCrafterGridRules.Cell(0, 0)),
                Set.of());

        assertEquals(1, placements.size());
        var placement = placements.getFirst();
        assertEquals(1, placement.offsetX());
        assertEquals(0, placement.offsetY());
        assertFalse(placement.mirrored());
        assertEquals(Map.of(
                new CreateCrafterRecipeMatchRules.Cell(0, 0), "c",
                new CreateCrafterRecipeMatchRules.Cell(1, 0), "d",
                new CreateCrafterRecipeMatchRules.Cell(0, 1), "a"),
                placement.ingredientCrafters());
    }

    @Test
    void acceptsMirroredPlacementOnlyWhenRecipeAllowsIt() {
        var physical = Map.of(
                "topLeft", new CreateCrafterGridRules.Cell(0, 1),
                "topRight", new CreateCrafterGridRules.Cell(1, 1),
                "bottomRight", new CreateCrafterGridRules.Cell(1, 0));
        var ingredients = List.of(
                new CreateCrafterRecipeMatchRules.Cell(0, 0),
                new CreateCrafterRecipeMatchRules.Cell(1, 0),
                new CreateCrafterRecipeMatchRules.Cell(0, 1));
        var occupied = Set.of("topLeft", "topRight", "bottomRight");

        var allowed = CreateCrafterRecipeMatchRules.findPlacements(
                2, 2, true, ingredients, physical, occupied);
        var disallowed = CreateCrafterRecipeMatchRules.findPlacements(
                2, 2, false, ingredients, physical, occupied);

        assertEquals(1, allowed.size());
        assertTrue(allowed.getFirst().mirrored());
        assertTrue(disallowed.isEmpty());
    }

    @Test
    void doesNotTreatEquivalentMirroredMappingsAsAmbiguous() {
        var singleCell = CreateCrafterRecipeMatchRules.findPlacements(
                1, 1, true,
                List.of(new CreateCrafterRecipeMatchRules.Cell(0, 0)),
                Map.of("only", new CreateCrafterGridRules.Cell(0, 0)),
                Set.of());
        assertEquals(1, singleCell.size());
        assertFalse(singleCell.getFirst().mirrored());

        var symmetric = CreateCrafterRecipeMatchRules.findPlacements(
                2, 2, true,
                List.of(new CreateCrafterRecipeMatchRules.Cell(0, 0),
                        new CreateCrafterRecipeMatchRules.Cell(1, 0),
                        new CreateCrafterRecipeMatchRules.Cell(0, 1),
                        new CreateCrafterRecipeMatchRules.Cell(1, 1)),
                Map.of(
                        "a", new CreateCrafterGridRules.Cell(0, 1),
                        "b", new CreateCrafterGridRules.Cell(1, 1),
                        "c", new CreateCrafterGridRules.Cell(0, 0),
                        "d", new CreateCrafterGridRules.Cell(1, 0)),
                Set.of());
        // The physical set is identical, but cell-to-crafter mappings differ.
        // Keep both candidates so the matcher can reject ambiguity rather than
        // silently choose a potentially wrong ingredient orientation.
        assertEquals(2, symmetric.size());
    }

    @Test
    void keepsMirroredMappingsDistinctWhenExistingItemsCanDisambiguateThem() {
        var placements = CreateCrafterRecipeMatchRules.findPlacements(
                2, 2, true,
                List.of(new CreateCrafterRecipeMatchRules.Cell(0, 0),
                        new CreateCrafterRecipeMatchRules.Cell(1, 0),
                        new CreateCrafterRecipeMatchRules.Cell(0, 1),
                        new CreateCrafterRecipeMatchRules.Cell(1, 1)),
                Map.of(
                        "a", new CreateCrafterGridRules.Cell(0, 1),
                        "b", new CreateCrafterGridRules.Cell(1, 1),
                        "c", new CreateCrafterGridRules.Cell(0, 0),
                        "d", new CreateCrafterGridRules.Cell(1, 0)),
                Set.of("a"));
        assertEquals(2, placements.size());
        assertNotEquals(placements.get(0).ingredientCrafters(),
                placements.get(1).ingredientCrafters());
    }

    @Test
    void validatesExistingStacksAgainstTheMappedIngredientAlternatives() {
        var placements = CreateCrafterRecipeMatchRules.findPlacements(
                2, 1, false,
                List.of(new CreateCrafterRecipeMatchRules.Cell(0, 0),
                        new CreateCrafterRecipeMatchRules.Cell(1, 0)),
                Map.of(
                        "left", new CreateCrafterGridRules.Cell(0, 0),
                        "right", new CreateCrafterGridRules.Cell(1, 0)),
                Set.of("left"));

        assertEquals(1, placements.size());
        var placement = placements.getFirst();
        var ingredientMatches = List.of(true, true);
        assertTrue(CreateCrafterRecipeMatchRules.matchesOccupiedItems(
                placement, 2, ingredientMatches, Map.of("left", true)));
        assertFalse(CreateCrafterRecipeMatchRules.matchesOccupiedItems(
                placement, 2, ingredientMatches, Map.of("left", false)));
        assertFalse(CreateCrafterRecipeMatchRules.matchesOccupiedItems(
                placement, 2, ingredientMatches, Map.of("left", true, "right", false)));
    }

    @Test
    void rejectsIngredientCellsWithoutPhysicalCrafters() {
        var placements = CreateCrafterRecipeMatchRules.findPlacements(
                2, 1, false,
                List.of(new CreateCrafterRecipeMatchRules.Cell(0, 0),
                        new CreateCrafterRecipeMatchRules.Cell(1, 0)),
                Map.of("only", new CreateCrafterGridRules.Cell(0, 0)),
                Set.of());

        assertTrue(placements.isEmpty());
    }

    @Test
    void rejectsOccupiedCraftersOutsideIngredientCells() {
        var placements = CreateCrafterRecipeMatchRules.findPlacements(
                1, 1, false,
                List.of(new CreateCrafterRecipeMatchRules.Cell(0, 0)),
                Map.of(
                        "ingredient", new CreateCrafterGridRules.Cell(0, 0),
                        "unexpected", new CreateCrafterGridRules.Cell(1, 0)),
                Set.of("ingredient", "unexpected"));

        assertTrue(placements.isEmpty());
    }

    @Test
    void rejectsInvalidAndDuplicateRecipeCells() {
        var physical = Map.of("a", new CreateCrafterGridRules.Cell(0, 0));
        assertTrue(CreateCrafterRecipeMatchRules.findPlacements(
                1, 1, false, List.of(new CreateCrafterRecipeMatchRules.Cell(1, 0)),
                physical, Set.of()).isEmpty());
        assertTrue(CreateCrafterRecipeMatchRules.findPlacements(
                1, 1, false, List.of(new CreateCrafterRecipeMatchRules.Cell(0, 0),
                        new CreateCrafterRecipeMatchRules.Cell(0, 0)),
                physical, Set.of()).isEmpty());
    }

    @Test
    void rejectsPhysicalGridLargerThanSupportedBounds() {
        var placements = CreateCrafterRecipeMatchRules.findPlacements(
                1, 1, false,
                List.of(new CreateCrafterRecipeMatchRules.Cell(0, 0)),
                Map.of(
                        "a", new CreateCrafterGridRules.Cell(0, 0),
                        "b", new CreateCrafterGridRules.Cell(9, 0)),
                Set.of());

        assertTrue(placements.isEmpty());
    }
}
