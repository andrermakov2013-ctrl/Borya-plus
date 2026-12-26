package dev.boryaplus.compat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

/**
 * Pure preflight matching for a shaped Mechanical Crafting recipe.
 *
 * The result maps every non-empty recipe cell to one physical crafter. It does
 * not select ingredient alternatives, move items, change covers, or start a job.
 */
final class CreateCrafterRecipeMatchRules {
    private static final int MAX_GRID_WIDTH = 9;
    private static final int MAX_GRID_HEIGHT = 9;
    private static final int MAX_CRAFTERS = 81;

    private CreateCrafterRecipeMatchRules() {
    }

    static List<Placement> findPlacements(
            int recipeWidth,
            int recipeHeight,
            boolean acceptsMirrored,
            List<Cell> ingredientCells,
            Map<String, CreateCrafterGridRules.Cell> physicalCoordinates,
            Set<String> occupiedCrafterIds
    ) {
        if (recipeWidth < 1 || recipeHeight < 1
                || recipeWidth > MAX_GRID_WIDTH || recipeHeight > MAX_GRID_HEIGHT
                || ingredientCells == null || ingredientCells.isEmpty()
                || physicalCoordinates == null || physicalCoordinates.isEmpty()
                || physicalCoordinates.size() > MAX_CRAFTERS
                || occupiedCrafterIds == null) {
            return List.of();
        }

        Map<CreateCrafterGridRules.Cell, String> physicalByGridCell = new HashMap<>();
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (Map.Entry<String, CreateCrafterGridRules.Cell> entry : physicalCoordinates.entrySet()) {
            String id = entry.getKey();
            CreateCrafterGridRules.Cell coordinate = entry.getValue();
            if (id == null || id.isBlank() || coordinate == null) return List.of();
            minX = Math.min(minX, coordinate.x());
            maxX = Math.max(maxX, coordinate.x());
            minY = Math.min(minY, coordinate.y());
            maxY = Math.max(maxY, coordinate.y());
        }

        int physicalWidth = maxX - minX + 1;
        int physicalHeight = maxY - minY + 1;
        if (physicalWidth < recipeWidth || physicalHeight < recipeHeight
                || physicalWidth > MAX_GRID_WIDTH || physicalHeight > MAX_GRID_HEIGHT) {
            return List.of();
        }

        for (Map.Entry<String, CreateCrafterGridRules.Cell> entry : physicalCoordinates.entrySet()) {
            CreateCrafterGridRules.Cell coordinate = entry.getValue();
            CreateCrafterGridRules.Cell normalized = new CreateCrafterGridRules.Cell(
                    coordinate.x() - minX, maxY - coordinate.y());
            if (physicalByGridCell.putIfAbsent(normalized, entry.getKey()) != null) {
                return List.of();
            }
        }
        if (!physicalCoordinates.keySet().containsAll(occupiedCrafterIds)) return List.of();

        Set<Cell> uniqueIngredients = new HashSet<>();
        for (Cell ingredient : ingredientCells) {
            if (ingredient == null || ingredient.x() < 0 || ingredient.y() < 0
                    || ingredient.x() >= recipeWidth || ingredient.y() >= recipeHeight
                    || !uniqueIngredients.add(ingredient)) {
                return List.of();
            }
        }

        List<Placement> placements = new ArrayList<>();
        Set<String> placementKeys = new HashSet<>();
        int mirrorCount = acceptsMirrored ? 2 : 1;
        for (int mirrored = 0; mirrored < mirrorCount; mirrored++) {
            for (int offsetY = 0; offsetY <= physicalHeight - recipeHeight; offsetY++) {
                for (int offsetX = 0; offsetX <= physicalWidth - recipeWidth; offsetX++) {
                    Map<Cell, String> ingredientCrafters = new LinkedHashMap<>();
                    Set<String> requiredCrafterIds = new HashSet<>();
                    boolean valid = true;

                    for (Cell ingredient : ingredientCells) {
                        int recipeX = mirrored == 1 ? recipeWidth - 1 - ingredient.x() : ingredient.x();
                        CreateCrafterGridRules.Cell physicalCell = new CreateCrafterGridRules.Cell(
                                offsetX + recipeX, offsetY + ingredient.y());
                        String crafterId = physicalByGridCell.get(physicalCell);
                        if (crafterId == null) {
                            valid = false;
                            break;
                        }
                        ingredientCrafters.put(ingredient, crafterId);
                        requiredCrafterIds.add(crafterId);
                    }

                    // A crafter already holding an item must correspond to a
                    // non-empty recipe cell; covered/empty cells remain available.
                    if (valid && !requiredCrafterIds.containsAll(occupiedCrafterIds)) {
                        valid = false;
                    }
                    if (!valid) continue;

                    String key = offsetX + ":" + offsetY + ":" + mirrored + ":" + ingredientCrafters;
                    if (placementKeys.add(key)) {
                        placements.add(new Placement(offsetX, offsetY, mirrored == 1, ingredientCrafters));
                    }
                }
            }
        }
        return List.copyOf(placements);
    }

    /**
     * Confirms that every item already present in the physical chain is valid
     * for the recipe cell assigned by a candidate placement. Empty ingredient
     * cells are intentionally absent from ingredientCrafters and must later be
     * represented by Create slot covers before the chain can start.
     */
    static boolean matchesOccupiedItems(
            Placement placement,
            int recipeWidth,
            List<Ingredient> ingredients,
            Map<String, ItemStack> currentStacks
    ) {
        if (placement == null || recipeWidth < 1 || recipeWidth > MAX_GRID_WIDTH
                || ingredients == null || currentStacks == null
                || ingredients.isEmpty() || ingredients.size() > MAX_GRID_WIDTH * MAX_GRID_HEIGHT) {
            return false;
        }

        Set<String> mappedCrafters = new HashSet<>();
        for (Map.Entry<Cell, String> entry : placement.ingredientCrafters().entrySet()) {
            Cell cell = entry.getKey();
            String crafterId = entry.getValue();
            if (cell == null || crafterId == null || crafterId.isBlank()
                    || cell.x() < 0 || cell.y() < 0
                    || cell.x() >= recipeWidth
                    || (long) cell.y() * recipeWidth + cell.x() >= ingredients.size()
                    || !mappedCrafters.add(crafterId)) {
                return false;
            }
            Ingredient ingredient = ingredients.get(cell.y() * recipeWidth + cell.x());
            if (ingredient == null || ingredient == Ingredient.EMPTY) return false;
            ItemStack existing = currentStacks.get(crafterId);
            if (existing != null && !existing.isEmpty() && !ingredient.test(existing)) return false;
        }

        for (Map.Entry<String, ItemStack> entry : currentStacks.entrySet()) {
            String crafterId = entry.getKey();
            ItemStack stack = entry.getValue();
            if (crafterId == null || crafterId.isBlank() || stack == null) return false;
            if (!stack.isEmpty() && !mappedCrafters.contains(crafterId)) return false;
        }
        return true;
    }

    record Cell(int x, int y) {
    }

    record Placement(int offsetX, int offsetY, boolean mirrored, Map<Cell, String> ingredientCrafters) {
        Placement {
            ingredientCrafters = Map.copyOf(ingredientCrafters);
        }
    }
}
