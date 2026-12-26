package dev.boryaplus.compat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;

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
        var ingredients = List.of(Ingredient.of(Items.STONE), Ingredient.of(Items.OAK_PLANKS));
        assertTrue(CreateCrafterRecipeMatchRules.matchesOccupiedItems(
                placement, 2, ingredients,
                Map.of("left", new ItemStack(Items.STONE), "right", ItemStack.EMPTY)));
        assertFalse(CreateCrafterRecipeMatchRules.matchesOccupiedItems(
                placement, 2, ingredients,
                Map.of("left", new ItemStack(Items.DIRT), "right", ItemStack.EMPTY)));
        assertFalse(CreateCrafterRecipeMatchRules.matchesOccupiedItems(
                placement, 2, ingredients,
                Map.of("left", new ItemStack(Items.STONE),
                        "right", new ItemStack(Items.DIRT))));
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
