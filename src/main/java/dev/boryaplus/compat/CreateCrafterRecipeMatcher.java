package dev.boryaplus.compat;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.resources.ResourceLocation;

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
public final class CreateCrafterRecipeMatcher {
    private CreateCrafterRecipeMatcher() {
    }

    public static MatchResult inspect(ServerLevel level, ServerPlayer requester,
                                      BlockPos selectedPos, ResourceLocation recipeId) {
        if (level == null || requester == null || selectedPos == null || recipeId == null
                || requester.serverLevel() != level || !ModCompat.isLoaded(ModCompat.CREATE)) {
            return MatchResult.failed("Create не установлен или параметры проверки некорректны.");
        }
        CreateCrafterGraphDiscovery.Discovery discovery =
                CreateCrafterGraphDiscovery.inspect(level, requester, selectedPos);
        if (!discovery.valid()) return MatchResult.failed(discovery.reason());
        try {
            Class<?> typesClass = Class.forName(
                    "com.simibubi.create.AllRecipeTypes", false,
                    CreateCrafterRecipeMatcher.class.getClassLoader());
            Method getType = typesClass.getMethod("getType");
            Method getId = typesClass.getMethod("getId");
            Method getAllRecipes = RecipeManager.class.getMethod(
                    "getAllRecipesFor", RecipeType.class);
            Object[] constants = typesClass.getEnumConstants();
            if (constants == null) return MatchResult.failed("Не удалось прочитать типы рецептов Create.");
            for (Object constant : constants) {
                Object rawId = getId.invoke(constant);
                if (rawId == null || !"mechanical_crafting".equals(
                        rawId.toString().substring(rawId.toString().lastIndexOf(':') + 1))) continue;
                Object rawType = getType.invoke(constant);
                if (!(rawType instanceof RecipeType<?> type)) {
                    return MatchResult.failed("Тип Mechanical Crafting имеет неизвестный формат.");
                }
                Object rawRecipes = getAllRecipes.invoke(level.getRecipeManager(), type);
                if (!(rawRecipes instanceof List<?> recipes)) {
                    return MatchResult.failed("Список Mechanical Crafting недоступен.");
                }
                for (Object rawHolder : recipes) {
                    if (rawHolder instanceof RecipeHolder<?> holder && recipeId.equals(holder.id())) {
                        if (!(holder.value() instanceof Recipe<?> recipe)) {
                            return MatchResult.failed("Рецепт Create имеет неподдерживаемый формат.");
                        }
                        return match(recipe, discovery);
                    }
                }
                return MatchResult.failed("Рецепт Mechanical Crafting с таким ID не найден.");
            }
            return MatchResult.failed("В этой версии Create отсутствует тип Mechanical Crafting.");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return MatchResult.failed("Не удалось безопасно прочитать рецепт Create: "
                    + error.getClass().getSimpleName() + ".");
        }
    }

    private static MatchResult match(Recipe<?> recipe, CreateCrafterGraphDiscovery.Discovery discovery) {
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
        requiredCovers.removeAll(discovery.coveredCrafterIds());
        Set<String> requiredUncovers = new HashSet<>(ingredientCrafterIds);
        requiredUncovers.retainAll(discovery.coveredCrafterIds());
        Set<String> missingIngredients = new HashSet<>(ingredientCrafterIds);
        missingIngredients.removeAll(discovery.occupiedStacks().keySet());
        return new MatchResult(true, "", placement.ingredientCrafters().size(), placement.mirrored(), requiredCovers, requiredUncovers, missingIngredients);
    }

    public record MatchResult(boolean valid, String reason,
                       int ingredientCellCount, boolean mirrored,
                       Set<String> requiredCoverCrafterIds,
                       Set<String> requiredUncoverCrafterIds,
                       Set<String> missingIngredientCrafterIds) {
        public MatchResult {
            reason = reason == null ? "" : reason;
            ingredientCellCount = Math.max(0, ingredientCellCount);
            requiredCoverCrafterIds = requiredCoverCrafterIds == null
                    ? Set.of() : Set.copyOf(requiredCoverCrafterIds);
            requiredUncoverCrafterIds = requiredUncoverCrafterIds == null
                    ? Set.of() : Set.copyOf(requiredUncoverCrafterIds);
            missingIngredientCrafterIds = missingIngredientCrafterIds == null
                    ? Set.of() : Set.copyOf(missingIngredientCrafterIds);
        }

        static MatchResult failed(String reason) {
            return new MatchResult(false, reason, 0, false, Set.of(), Set.of(), Set.of());
        }
    }
}
