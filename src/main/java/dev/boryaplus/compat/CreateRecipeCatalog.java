package dev.boryaplus.compat;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Optional, reflection-only bridge to Create 6 processing recipes.
 * No Create class is linked at load time, so Borya Plus remains launchable
 * without Create installed.
 */
public final class CreateRecipeCatalog {
    private static final String ALL_TYPES = "com.simibubi.create.AllRecipeTypes";
    private static final String PROCESSING_RECIPE =
            "com.simibubi.create.content.processing.recipe.ProcessingRecipe";

    private CreateRecipeCatalog() {
    }

    public static Snapshot inspect(ServerLevel level, int requestedLimit) {
        if (!ModCompat.isLoaded(ModCompat.CREATE)) {
            return new Snapshot(false, false, 0, 0, List.of(), "Create не установлен.");
        }

        int limit = Math.max(1, Math.min(8, requestedLimit));
        try {
            ClassLoader loader = CreateRecipeCatalog.class.getClassLoader();
            Class<?> typeEnum = Class.forName(ALL_TYPES, false, loader);
            Class<?> processingClass = Class.forName(PROCESSING_RECIPE, false, loader);
            Method getType = typeEnum.getMethod("getType");
            Method getId = typeEnum.getMethod("getId");
            Method getOutputs = processingClass.getMethod("getRollableResultsAsItemStacks");
            Method getDuration = processingClass.getMethod("getProcessingDuration");
            Method getHeat = processingClass.getMethod("getRequiredHeat");
            Method getFluids = processingClass.getMethod("getFluidIngredients");
            Method getAllRecipes = RecipeManager.class.getMethod("getAllRecipesFor", RecipeType.class);

            List<RecipeView> found = new ArrayList<>();
            int total = 0;
            int activeTypes = 0;
            Object[] typeConstants = typeEnum.getEnumConstants();
            if (typeConstants == null) {
                return new Snapshot(true, false, 0, 0, List.of(),
                        "Не удалось прочитать список типов рецептов Create.");
            }

            for (Object typeConstant : typeConstants) {
                Object rawType = getType.invoke(typeConstant);
                Object rawId = getId.invoke(typeConstant);
                if (!(rawType instanceof RecipeType<?> recipeType) || rawId == null) {
                    continue;
                }

                Object rawRecipes = getAllRecipes.invoke(level.getRecipeManager(), recipeType);
                if (!(rawRecipes instanceof List<?> recipes)) {
                    continue;
                }

                boolean typeHadRecipe = false;
                for (Object rawHolder : recipes) {
                    if (!(rawHolder instanceof RecipeHolder<?> holder)) {
                        continue;
                    }
                    Object recipe = holder.value();
                    if (!processingClass.isInstance(recipe)) {
                        continue;
                    }

                    total++;
                    typeHadRecipe = true;
                    if (found.size() >= limit) {
                        continue;
                    }

                    String recipeId = holder.id().toString();
                    String category = categoryLabel(rawId.toString());
                    String inputs = describeInputs(recipe);
                    String outputs = describeOutputs(getOutputs.invoke(recipe));
                    int duration = ((Number) getDuration.invoke(recipe)).intValue();
                    Object heat = getHeat.invoke(recipe);
                    Object fluidInputs = getFluids.invoke(recipe);
                    int fluidCount = fluidInputs instanceof List<?> list ? list.size() : 0;
                    String details = duration + " тиков; нагрев: " + String.valueOf(heat)
                            + "; жидкостных входов: " + fluidCount;

                    found.add(new RecipeView(
                            category,
                            recipeId,
                            inputs,
                            outputs,
                            details
                    ));
                }
                if (typeHadRecipe) {
                    activeTypes++;
                }
            }

            found.sort(Comparator.comparing(RecipeView::recipeId));
            return new Snapshot(true, true, total, activeTypes, found,
                    total == 0 ? "Рецепты Create не найдены в текущем наборе данных." : "");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            String reason = error.getClass().getSimpleName();
            return new Snapshot(true, false, 0, 0, List.of(),
                    "Не удалось прочитать API Create (" + reason + ").");
        }
    }

    private static String describeInputs(Object recipe) {
        if (!(recipe instanceof Recipe<?> vanillaRecipe)) {
            return "Входы недоступны";
        }

        List<String> inputs = new ArrayList<>();
        for (Ingredient ingredient : vanillaRecipe.getIngredients()) {
            if (ingredient.isEmpty()) {
                continue;
            }

            ItemStack[] alternatives = ingredient.getItems();
            if (alternatives.length == 0) {
                inputs.add("неизвестный предмет");
                continue;
            }

            List<String> names = new ArrayList<>();
            for (int i = 0; i < Math.min(2, alternatives.length); i++) {
                names.add(alternatives[i].getHoverName().getString());
            }
            String label = String.join(" или ", names);
            if (alternatives.length > 2) {
                label += " …";
            }
            inputs.add(label);
            if (inputs.size() >= 5) {
                break;
            }
        }

        if (inputs.isEmpty()) {
            return "Предметных входов нет";
        }
        String text = String.join(" + ", inputs);
        return trim(text, 100);
    }

    private static String describeOutputs(Object rawOutputs) {
        if (!(rawOutputs instanceof List<?> outputs) || outputs.isEmpty()) {
            return "Выход не указан";
        }

        List<String> descriptions = new ArrayList<>();
        for (Object output : outputs) {
            if (!(output instanceof ItemStack stack) || stack.isEmpty()) {
                continue;
            }
            descriptions.add(stack.getHoverName().getString()
                    + (stack.getCount() > 1 ? " ×" + stack.getCount() : ""));
            if (descriptions.size() >= 3) {
                break;
            }
        }
        return descriptions.isEmpty() ? "Выход не указан" : trim(String.join(", ", descriptions), 100);
    }

    private static String categoryLabel(String rawId) {
        String path = rawId.substring(rawId.lastIndexOf(':') + 1);
        return switch (path) {
            case "crushing" -> "Дробление";
            case "cutting" -> "Распил";
            case "milling" -> "Измельчение";
            case "basin" -> "Бассейн";
            case "mixing" -> "Смешивание";
            case "compacting" -> "Компактирование";
            case "pressing" -> "Прессование";
            case "sandpaper_polishing" -> "Полировка";
            case "splashing" -> "Промывка";
            case "haunting" -> "Искажение";
            case "deploying" -> "Деплойер";
            case "filling" -> "Заполнение жидкостью";
            case "emptying" -> "Слив жидкости";
            case "item_application" -> "Нанесение предмета";
            default -> path;
        };
    }

    private static String trim(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength - 1) + "…";
    }

    public record RecipeView(
            String category,
            String recipeId,
            String inputs,
            String outputs,
            String details
    ) {
        public RecipeView {
            category = category == null ? "" : category;
            recipeId = recipeId == null ? "" : recipeId;
            inputs = inputs == null ? "" : inputs;
            outputs = outputs == null ? "" : outputs;
            details = details == null ? "" : details;
        }
    }

    public record Snapshot(
            boolean installed,
            boolean available,
            int totalRecipes,
            int activeTypes,
            List<RecipeView> recipes,
            String message
    ) {
        public Snapshot {
            totalRecipes = Math.max(0, totalRecipes);
            activeTypes = Math.max(0, activeTypes);
            recipes = recipes == null ? List.of() : List.copyOf(recipes);
            message = message == null ? "" : message;
        }
    }
}
