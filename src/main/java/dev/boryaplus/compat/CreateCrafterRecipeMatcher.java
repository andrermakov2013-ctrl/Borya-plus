package dev.boryaplus.compat;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Connects vanilla shaped-recipe ingredients to a read-only Create crafter
 * graph. No Create classes are linked and no block or inventory is mutated.
 */
final class CreateCrafterRecipeMatcher {
    private CreateCrafterRecipeMatcher() {
    }

    static MatchResult match(Recipe<?> recipe, CreateCrafterGraphDiscovery.Discovery discovery) {
        if (recipe == null || discovery == null || !discovery.valid()
                || discovery.layout() == null) {
            return MatchResult.failed("Нет достоверной структуры Mechanical Crafter.");
        }
        if (!(recipe instanceof ShapedRecipe shaped)) {
            return MatchResult.failed("Рецепт Mechanical Crafter не является shaped-рецептом.");
        }

        int width = shaped.getWidth();
        int height = shaped.getHeight();
        List<Ingredient> ingredients = shaped.getIngredients();
        if (width < 1 || height < 1 || width > 9 || height > 9
                || ingredients == null || ingredients.size() != width * height) {
            return MatchResult.failed("Размер или список ингредиентов рецепта некорректен.");
        }

        boolean acceptsMirrored;
        try {
            Method method = recipe.getClass().getMethod("acceptsMirrored");
            Object value = method.invoke(recipe);
            if (!(value instanceof Boolean mirrored)) {
                return MatchResult.failed("Create не сообщила правило зеркального размещения.");
            }
            acceptsMirrored = mirrored;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return MatchResult.failed("Не удалось прочитать правило зеркального размещения Create.");
        }

        List<CreateCrafterRecipeMatchRules.Cell> ingredientCells = new ArrayList<>();
        List<Boolean> ingredientMatches = new ArrayList<>(ingredients.size());
        for (int index = 0; index < ingredients.size(); index++) {
            Ingredient ingredient = ingredients.get(index);
            if (ingredient == null) return MatchResult.failed("В рецепте обнаружен пустой объект ингредиента.");
            boolean required = !ingredient.isEmpty();
            ingredientMatches.add(required);
            if (required) {
                ingredientCells.add(new CreateCrafterRecipeMatchRules.Cell(index % width, index / width));
            }
        }
        if (ingredientCells.isEmpty()) {
            return MatchResult.failed("Рецепт не содержит предметных ингредиентов.");
        }

        Set<String> occupiedIds = discovery.occupiedStacks().keySet();
        List<CreateCrafterRecipeMatchRules.Placement> candidates =
                CreateCrafterRecipeMatchRules.findPlacements(
                        width, height, acceptsMirrored, ingredientCells,
                        discovery.layout().physicalCoordinates(), occupiedIds);
        List<CreateCrafterRecipeMatchRules.Placement> valid = new ArrayList<>();
        for (CreateCrafterRecipeMatchRules.Placement placement : candidates) {
            Map<String, Boolean> occupiedMatches = new HashMap<>();
            boolean completeMapping = true;
            for (Map.Entry<String, ItemStack> occupied : discovery.occupiedStacks().entrySet()) {
                CreateCrafterRecipeMatchRules.Cell recipeCell = null;
                for (Map.Entry<CreateCrafterRecipeMatchRules.Cell, String> mapped
                        : placement.ingredientCrafters().entrySet()) {
                    if (occupied.getKey().equals(mapped.getValue())) {
                        recipeCell = mapped.getKey();
                        break;
                    }
                }
                if (recipeCell == null) {
                    completeMapping = false;
                    break;
                }
                Ingredient ingredient = ingredients.get(recipeCell.y() * width + recipeCell.x());
                occupiedMatches.put(occupied.getKey(),
                        !ingredient.isEmpty() && ingredient.test(occupied.getValue()));
            }
            if (completeMapping && CreateCrafterRecipeMatchRules.matchesOccupiedItems(
                    placement, width, ingredientMatches, occupiedMatches)) {
                valid.add(placement);
            }
        }

        if (valid.isEmpty()) {
            return MatchResult.failed("Текущие предметы и геометрия сборщиков не соответствуют рецепту.");
        }
        if (valid.size() != 1) {
            return MatchResult.failed("Найдено несколько допустимых раскладок. Автоматический выбор запрещён.");
        }

        CreateCrafterRecipeMatchRules.Placement placement = valid.getFirst();
        Set<String> ingredientCrafterIds = new HashSet<>(placement.ingredientCrafters().values());
        Set<String> requiredCovers = new HashSet<>(discovery.layout().physicalCoordinates().keySet());
        requiredCovers.removeAll(ingredientCrafterIds);
        Set<String> requiredUncovers = new HashSet<>(ingredientCrafterIds);
        requiredUncovers.retainAll(discovery.coveredCrafterIds());
        Set<String> missingIngredients = new HashSet<>(ingredientCrafterIds);
        missingIngredients.removeAll(discovery.occupiedStacks().keySet());
        return new MatchResult(true, "", placement, requiredCovers, requiredUncovers, missingIngredients);
    }

    record MatchResult(boolean valid, String reason,
                       CreateCrafterRecipeMatchRules.Placement placement,
                       Set<String> requiredCoverCrafterIds,
                       Set<String> requiredUncoverCrafterIds,
                       Set<String> missingIngredientCrafterIds) {
        MatchResult {
            reason = reason == null ? "" : reason;
            requiredCoverCrafterIds = requiredCoverCrafterIds == null
                    ? Set.of() : Set.copyOf(requiredCoverCrafterIds);
            requiredUncoverCrafterIds = requiredUncoverCrafterIds == null
                    ? Set.of() : Set.copyOf(requiredUncoverCrafterIds);
            missingIngredientCrafterIds = missingIngredientCrafterIds == null
                    ? Set.of() : Set.copyOf(missingIngredientCrafterIds);
        }

        static MatchResult failed(String reason) {
            return new MatchResult(false, reason, null, Set.of(), Set.of(), Set.of());
        }
    }
}
