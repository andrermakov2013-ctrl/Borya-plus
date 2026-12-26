package dev.boryaplus.compat;

import dev.boryaplus.data.BoryaWorldData;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Optional, reflection-only bridge to Create 6 processing recipes.
 * No Create class is linked at load time, so Borya Plus remains launchable
 * without Create installed.
 */
public final class CreateRecipeCatalog {
    private static final String ALL_TYPES = "com.simibubi.create.AllRecipeTypes";
    private static final String PROCESSING_RECIPE =
            "com.simibubi.create.content.processing.recipe.ProcessingRecipe";
    private static final int STATION_RADIUS = 12;
    private static final int STATION_VERTICAL_RANGE = 6;
    private static final long VAULT_CACHE_TTL_TICKS = 20L;
    private static final long CATALOG_CACHE_TTL_TICKS = 100L;
    private static final int MAX_VAULT_CACHE_ENTRIES = 64;
    private static final int MAX_CATALOG_CACHE_ENTRIES = 64;
    private static final Map<String, CachedStorage> VAULT_CACHE = new java.util.LinkedHashMap<>();
    private static final Map<String, CachedSnapshot> CATALOG_CACHE = new java.util.LinkedHashMap<>();
    private static final Map<String, StationDefinition> STATIONS = Map.ofEntries(
            Map.entry("millstone", new StationDefinition("Мельница", "Станция")),
            Map.entry("crushing_wheel_controller", new StationDefinition("Дробильные колёса", "Станция")),
            Map.entry("mechanical_press", new StationDefinition("Механический пресс", "Станция")),
            Map.entry("mechanical_mixer", new StationDefinition("Механический миксер", "Станция")),
            Map.entry("mechanical_saw", new StationDefinition("Механическая пила", "Станция")),
            Map.entry("mechanical_crafter", new StationDefinition("Механический сборщик", "Станция")),
            Map.entry("deployer", new StationDefinition("Деплойер", "Станция")),
            Map.entry("mechanical_arm", new StationDefinition("Механическая рука", "Логистика")),
            Map.entry("encased_fan", new StationDefinition("Вентилятор", "Обработка")),
            Map.entry("basin", new StationDefinition("Бассейн", "Компонент")),
            Map.entry("depot", new StationDefinition("Депо", "Компонент")),
            Map.entry("belt", new StationDefinition("Конвейер", "Логистика")),
            Map.entry("chute", new StationDefinition("Жёлоб", "Логистика")),
            Map.entry("andesite_funnel", new StationDefinition("Андезитовая воронка", "Логистика")),
            Map.entry("brass_funnel", new StationDefinition("Латунная воронка", "Логистика")),
            Map.entry("smart_chute", new StationDefinition("Умный жёлоб", "Логистика")),
            Map.entry("item_vault", new StationDefinition("Хранилище предметов", "Хранилище")),
            Map.entry("item_drain", new StationDefinition("Слив предметов", "Компонент")),
            Map.entry("spout", new StationDefinition("Носик", "Компонент")),
            Map.entry("fluid_tank", new StationDefinition("Резервуар", "Хранилище")),
            Map.entry("mechanical_pump", new StationDefinition("Механический насос", "Жидкостная логистика")),
            Map.entry("hose_pulley", new StationDefinition("Шланговый блок", "Жидкостная логистика")),
            Map.entry("portable_storage_interface", new StationDefinition("Портативный интерфейс хранения", "Логистика")),
            Map.entry("portable_fluid_interface", new StationDefinition("Портативный интерфейс жидкостей", "Жидкостная логистика"))
    );

    private CreateRecipeCatalog() {
    }

    public static Snapshot inspect(ServerLevel level, int requestedLimit) {
        return inspect(level, level.getSharedSpawnPos(), requestedLimit);
    }

    public static Snapshot inspect(ServerLevel level, BlockPos center, int requestedLimit) {
        int limit = Math.max(1, Math.min(8, requestedLimit));
        BlockPos actualCenter = center == null ? level.getSharedSpawnPos() : center;
        long gameTime = level.getGameTime();
        String cacheKey = System.identityHashCode(level.getServer()) + "|" + level.dimension().location() + "|" + actualCenter.getX() + "|"
                + actualCenter.getY() + "|" + actualCenter.getZ() + "|" + limit;
        synchronized (CATALOG_CACHE) {
            CachedSnapshot cached = CATALOG_CACHE.get(cacheKey);
            if (cached != null && gameTime >= cached.gameTime()
                    && gameTime - cached.gameTime() < CATALOG_CACHE_TTL_TICKS) {
                return cached.snapshot();
            }
        }
        Snapshot snapshot = inspectUncached(level, actualCenter, limit);
        synchronized (CATALOG_CACHE) {
            CATALOG_CACHE.put(cacheKey, new CachedSnapshot(gameTime, snapshot));
            if (CATALOG_CACHE.size() > MAX_CATALOG_CACHE_ENTRIES) {
                var iterator = CATALOG_CACHE.entrySet().iterator();
                while (CATALOG_CACHE.size() > MAX_CATALOG_CACHE_ENTRIES && iterator.hasNext()) {
                    iterator.next();
                    iterator.remove();
                }
            }
        }
        return snapshot;
    }

    private static Snapshot inspectUncached(ServerLevel level, BlockPos center, int requestedLimit) {
        int limit = Math.max(1, Math.min(8, requestedLimit));
        StationScan stationScan = scanStations(level, center);
        if (!ModCompat.isLoaded(ModCompat.CREATE)) {
            return new Snapshot(false, false, 0, 0, List.of(), "Create не установлен.",
                    stationScan.total(), stationScan.stations());
        }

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
                        "Не удалось прочитать список типов рецептов Create.",
                        stationScan.total(), stationScan.stations());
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
                    String typePath = rawId.toString().substring(rawId.toString().lastIndexOf(':') + 1);
                    boolean processing = processingClass.isInstance(recipe);
                    boolean mechanicalCrafting = "mechanical_crafting".equals(typePath);
                    boolean sequencedAssembly = "sequenced_assembly".equals(typePath);
                    boolean dynamicCreateCrafting = ("toolbox_dyeing".equals(typePath)
                            || "item_copying".equals(typePath)) && isCreateRecipeSerializer(recipe, typePath);
                    if (!processing && !mechanicalCrafting && !sequencedAssembly && !dynamicCreateCrafting) {
                        continue;
                    }

                    total++;
                    typeHadRecipe = true;
                    if (found.size() >= limit) {
                        continue;
                    }

                    String recipeId = holder.id().toString();
                    String category = categoryLabel(rawId.toString());
                    String inputs = dynamicCreateCrafting
                            ? "Динамические входы: определяются содержимым сетки"
                            : describeCreateInputs(recipe, sequencedAssembly);
                    String outputs = dynamicCreateCrafting
                            ? "Динамический результат зависит от компонентов"
                            : describeCreateOutputs(recipe, processing, sequencedAssembly);
                    String details;
                    if (processing) {
                        int duration = ((Number) getDuration.invoke(recipe)).intValue();
                        Object heat = getHeat.invoke(recipe);
                        Object fluidInputs = getFluids.invoke(recipe);
                        int fluidCount = fluidInputs instanceof List<?> list ? list.size() : 0;
                        String fluidDetails = describeFluidInputs(fluidInputs);
                        String fluidOutputs = describeFluidOutputs(recipe);
                        details = duration + " тиков; нагрев: " + String.valueOf(heat)
                                + "; жидкостных входов: " + fluidCount
                                + (fluidDetails.isEmpty() ? "" : "; " + fluidDetails)
                                + (fluidOutputs.isEmpty() ? "" : "; выход: " + fluidOutputs);
                    } else if (sequencedAssembly) {
                        int loops = ((Number) recipe.getClass().getMethod("getLoops").invoke(recipe)).intValue();
                        Object sequence = recipe.getClass().getMethod("getSequence").invoke(recipe);
                        int steps = sequence instanceof List<?> list ? list.size() : 0;
                        details = "Последовательная сборка: " + steps + " этап(ов) × " + loops
                                + " циклов; требуется штатная последовательность Create";
                    } else if (mechanicalCrafting) {
                        details = "Механический крафт на Mechanical Crafter; требуется матрица рецепта";
                    } else {
                        details = "Специальный рецепт Create; результат вычисляется из фактических входных предметов";
                    }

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
                    total == 0 ? "Рецепты Create не найдены в текущем наборе данных." : "",
                    stationScan.total(), stationScan.stations());
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            String reason = error.getClass().getSimpleName();
            return new Snapshot(true, false, 0, 0, List.of(),
                    "Не удалось прочитать API Create (" + reason + ").",
                    stationScan.total(), stationScan.stations());
        }
    }


    /**
     * Looks up Create processing recipes by their actual registered output item.
     * This is a read-only query: it never inserts items into machines or changes
     * the world. The returned rows can be used to plan a later production order.
     */
    public static RecipeLookup findRecipesProducing(ServerLevel level, ResourceLocation outputId, int requestedLimit) {
        if (!ModCompat.isLoaded(ModCompat.CREATE)) {
            return new RecipeLookup(false, List.of(), "Create не установлен.");
        }
        int limit = Math.max(1, Math.min(12, requestedLimit));
        try {
            ClassLoader loader = CreateRecipeCatalog.class.getClassLoader();
            Class<?> typeEnum = Class.forName(ALL_TYPES, false, loader);
            Class<?> processingClass = Class.forName(PROCESSING_RECIPE, false, loader);
            Method getType = typeEnum.getMethod("getType");
            Method getId = typeEnum.getMethod("getId");
            Method getAllRecipes = RecipeManager.class.getMethod("getAllRecipesFor", RecipeType.class);
            Method getOutputs = processingClass.getMethod("getRollableResultsAsItemStacks");
            Method getDuration = processingClass.getMethod("getProcessingDuration");
            Method getHeat = processingClass.getMethod("getRequiredHeat");
            Method getFluids = processingClass.getMethod("getFluidIngredients");
            List<RecipeView> matches = new ArrayList<>();
            Object[] constants = typeEnum.getEnumConstants();
            if (constants == null) {
                return new RecipeLookup(false, List.of(), "Не удалось прочитать типы рецептов Create.");
            }
            for (Object constant : constants) {
                Object rawType = getType.invoke(constant);
                if (!(rawType instanceof RecipeType<?> recipeType)) continue;
                Object rawRecipes = getAllRecipes.invoke(level.getRecipeManager(), recipeType);
                if (!(rawRecipes instanceof List<?> recipes)) continue;
                for (Object rawHolder : recipes) {
                    if (!(rawHolder instanceof RecipeHolder<?> holder)) continue;
                    Object recipe = holder.value();
                    Object rawId = getId.invoke(constant);
                    String typePath = String.valueOf(rawId);
                    typePath = typePath.substring(typePath.lastIndexOf(':') + 1);
                    boolean processing = processingClass.isInstance(recipe);
                    boolean mechanicalCrafting = "mechanical_crafting".equals(typePath);
                    boolean sequencedAssembly = "sequenced_assembly".equals(typePath);
                    boolean dynamicCreateCrafting = ("toolbox_dyeing".equals(typePath)
                            || "item_copying".equals(typePath)) && isCreateRecipeSerializer(recipe, typePath);
                    if (!processing && !mechanicalCrafting && !sequencedAssembly && !dynamicCreateCrafting) continue;
                    List<ItemStack> outputStacks = catalogOutputStacks(recipe, processing, sequencedAssembly);
                    boolean matchesOutput = outputStacks.stream().anyMatch(stack -> !stack.isEmpty()
                            && outputId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())));
                    if (!matchesOutput) continue;
                    String details;
                    if (processing) {
                        int duration = ((Number) getDuration.invoke(recipe)).intValue();
                        Object heat = getHeat.invoke(recipe);
                        Object fluids = getFluids.invoke(recipe);
                        int fluidCount = fluids instanceof List<?> list ? list.size() : 0;
                        String fluidDetails = describeFluidInputs(fluids);
                        String fluidOutputs = describeFluidOutputs(recipe);
                        details = duration + " тиков; нагрев: " + String.valueOf(heat)
                                + "; жидкостных входов: " + fluidCount
                                + (fluidDetails.isEmpty() ? "" : "; " + fluidDetails)
                                + (fluidOutputs.isEmpty() ? "" : "; выход: " + fluidOutputs);
                    } else if (sequencedAssembly) {
                        int loops = ((Number) recipe.getClass().getMethod("getLoops").invoke(recipe)).intValue();
                        Object sequence = recipe.getClass().getMethod("getSequence").invoke(recipe);
                        int steps = sequence instanceof List<?> list ? list.size() : 0;
                        details = "Последовательная сборка: " + steps + " этап(ов) × " + loops + " циклов";
                    } else if (mechanicalCrafting) {
                        details = "Механический крафт на Mechanical Crafter";
                    } else {
                        details = "Специальный рецепт Create; результат зависит от фактических компонентов";
                    }
                    matches.add(new RecipeView(
                            categoryLabel(String.valueOf(rawId)),
                            holder.id().toString(),
                            dynamicCreateCrafting ? "Динамические входы: определяются содержимым сетки"
                                    : describeCreateInputs(recipe, sequencedAssembly),
                            dynamicCreateCrafting ? "Динамический результат зависит от компонентов"
                                    : describeOutputs(outputStacks),
                            details
                    ));
                    if (matches.size() >= limit) {
                        matches.sort(Comparator.comparing(RecipeView::recipeId));
                        return new RecipeLookup(true, matches, "");
                    }
                }
            }
            matches.sort(Comparator.comparing(RecipeView::recipeId));
            return new RecipeLookup(true, matches,
                    matches.isEmpty() ? "Рецептов Create с таким выходом не найдено." : "");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return new RecipeLookup(false, List.of(),
                    "Не удалось прочитать рецепты Create (" + error.getClass().getSimpleName() + ").");
        }
    }

    public record RecipeLookup(boolean available, List<RecipeView> recipes, String message) {
        public RecipeLookup {
            recipes = recipes == null ? List.of() : List.copyOf(recipes);
            message = message == null ? "" : message;
        }
    }

    /**
     * Builds a conservative solid-material plan for one unambiguous Create recipe.
     * Ingredient alternatives are selected by the stock already carried by Borya
     * plus accessible nearby Create Vaults. Fluid recipes are rejected rather than
     * silently creating an incomplete shopping list.
     */
    public static MaterialPlan planMaterialsForOutput(
            ServerLevel level, BlockPos center, ServerPlayer requester,
            net.donila.friend.entity.BoryaEntity borya, ResourceLocation outputId, int batches
    ) {
        return planMaterialsForOutput(level, center, requester, borya, outputId, batches, Map.of());
    }

    private static MaterialPlan planMaterialsForOutput(
            ServerLevel level, BlockPos center, ServerPlayer requester,
            net.donila.friend.entity.BoryaEntity borya, ResourceLocation outputId, int batches,
            Map<String, Long> reservedStock
    ) {
        if (!ModCompat.isLoaded(ModCompat.CREATE)) {
            return new MaterialPlan(false, "", List.of(), "Create не установлен.");
        }
        if (level == null || center == null || requester == null || borya == null
                || requester.serverLevel() != level || borya.level() != level
                || outputId == null || batches < 1 || batches > 64) {
            return new MaterialPlan(false, "", List.of(), "Некорректные параметры плана.");
        }
        try {
            ClassLoader loader = CreateRecipeCatalog.class.getClassLoader();
            Class<?> typeEnum = Class.forName(ALL_TYPES, false, loader);
            Class<?> processingClass = Class.forName(PROCESSING_RECIPE, false, loader);
            Method getType = typeEnum.getMethod("getType");
            Method getId = typeEnum.getMethod("getId");
            Method getAllRecipes = RecipeManager.class.getMethod("getAllRecipesFor", RecipeType.class);
            Method getOutputs = processingClass.getMethod("getRollableResultsAsItemStacks");
            Method getFluids = processingClass.getMethod("getFluidIngredients");
            List<RecipeHolder<?>> matches = new ArrayList<>();
            boolean mechanicalCraftingMatch = false;
            Object[] constants = typeEnum.getEnumConstants();
            if (constants == null) {
                return new MaterialPlan(false, "", List.of(), "Не удалось прочитать типы рецептов Create.");
            }
            for (Object constant : constants) {
                Object rawType = getType.invoke(constant);
                Object rawId = getId.invoke(constant);
                if (!(rawType instanceof RecipeType<?> recipeType) || rawId == null) continue;
                String typePath = rawId.toString();
                typePath = typePath.substring(typePath.lastIndexOf(':') + 1);
                boolean mechanicalCraftingType = "mechanical_crafting".equals(typePath);
                Object rawRecipes = getAllRecipes.invoke(level.getRecipeManager(), recipeType);
                if (!(rawRecipes instanceof List<?> recipes)) continue;
                for (Object rawHolder : recipes) {
                    if (!(rawHolder instanceof RecipeHolder<?> holder)) continue;
                    Object rawRecipe = holder.value();
                    boolean processing = processingClass.isInstance(rawRecipe);
                    boolean mechanicalCrafting = mechanicalCraftingType && rawRecipe instanceof Recipe<?>;
                    boolean deployerApplication = isDeployerApplicationRecipe(rawRecipe);
                    if (!processing && !mechanicalCrafting && !deployerApplication) continue;
                    List<ItemStack> outputs = new ArrayList<>();
                    if (processing) {
                        Object rawOutputs = getOutputs.invoke(rawRecipe);
                        if (rawOutputs instanceof List<?> list) {
                            for (Object entry : list) {
                                if (entry instanceof ItemStack stack && !stack.isEmpty()) outputs.add(stack);
                            }
                        }
                    } else if (rawRecipe instanceof Recipe<?> shapedRecipe) {
                        ItemStack result = shapedRecipe.getResultItem(level.registryAccess());
                        if (!result.isEmpty()) outputs.add(result);
                    }
                    boolean matchesOutput = outputs.stream()
                            .anyMatch(stack -> outputId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())));
                    if (matchesOutput) {
                        matches.add(holder);
                        mechanicalCraftingMatch = mechanicalCrafting;
                    }
                }
            }
            if (matches.isEmpty()) {
                return new MaterialPlan(false, "", List.of(), "Рецепт Create для этого результата не найден.");
            }
            if (matches.size() != 1) {
                return new MaterialPlan(false, "", List.of(),
                        "Для результата найдено несколько рецептов Create. Сначала уточни рецепт через /borya create recipe.");
            }

            RecipeHolder<?> holder = matches.getFirst();
            if (!(holder.value() instanceof Recipe<?> recipe)) {
                return new MaterialPlan(false, holder.id().toString(), List.of(),
                        "У этого рецепта нельзя прочитать предметные ингредиенты.");
            }
            boolean processingRecipe = processingClass.isInstance(holder.value());
            boolean deployerApplication = isDeployerApplicationRecipe(holder.value());
            int outputCountPerBatch = 0;
            if (processingRecipe) {
                Object rawOutputs = getOutputs.invoke(holder.value());
                if (rawOutputs instanceof List<?> outputStacks) {
                    for (Object entry : outputStacks) {
                        if (entry instanceof ItemStack stack && !stack.isEmpty()
                                && outputId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
                            outputCountPerBatch = Math.addExact(outputCountPerBatch, stack.getCount());
                        }
                    }
                }
            } else {
                ItemStack result = recipe.getResultItem(level.registryAccess());
                if (!result.isEmpty() && outputId.equals(BuiltInRegistries.ITEM.getKey(result.getItem()))) {
                    outputCountPerBatch = result.getCount();
                }
            }
            if (outputCountPerBatch < 1) {
                return new MaterialPlan(false, holder.id().toString(), List.of(),
                        "Не удалось безопасно определить количество результата рецепта.");
            }
            if (processingRecipe) {
                Object fluids = getFluids.invoke(holder.value());
                if (fluids instanceof List<?> fluidList && !fluidList.isEmpty()) {
                    return new MaterialPlan(false, holder.id().toString(), List.of(),
                            "Рецепт требует жидкости. Автоматический план пока поддерживает только твёрдые ингредиенты.");
                }
            }

            List<VaultInventory> vaults = findNearbyVaults(level, center, requester);
            List<DeliveryDestination> bag = createBagDestinations(borya);
            Map<String, MaterialNeed> needs = new java.util.LinkedHashMap<>();
            if (reservedStock == null || reservedStock.values().stream().anyMatch(amount -> amount == null || amount < 0L)) {
                return new MaterialPlan(false, "", List.of(), "Некорректный резерв материалов для цепочки Create.");
            }
            List<Ingredient> materialIngredients = recipe.getIngredients();
            if (deployerApplication) {
                if (materialIngredients.size() != 2) {
                    return new MaterialPlan(false, holder.id().toString(), List.of(),
                            "Автоматизация деплойера поддерживает только рецепт с одним предметом обработки и одним установленным инструментом.");
                }
                // Ingredient 0 is the target item. Ingredient 1 is the tool already installed in Create's Deployer.
                materialIngredients = List.of(materialIngredients.getFirst());
            }

            List<Ingredient> selectedIngredients = new ArrayList<>();
            List<List<CreateIngredientChoiceRules.Candidate>> candidateGroups = new ArrayList<>();
            for (Ingredient ingredient : materialIngredients) {
                if (ingredient.isEmpty()) continue;
                ItemStack[] alternatives = ingredient.getItems();
                List<CreateIngredientChoiceRules.Candidate> candidates = new ArrayList<>();
                for (int index = 0; index < alternatives.length; index++) {
                    ItemStack alternative = alternatives[index];
                    if (alternative.isEmpty()) continue;
                    ResourceLocation id = BuiltInRegistries.ITEM.getKey(alternative.getItem());
                    if (id == null || isProtectedRare(id.getPath())) continue;
                    long stock = Math.addExact(
                            countItems(bag, alternative.getItem()),
                            countInVaults(vaults, alternative.getItem()));
                    int required = Math.multiplyExact(Math.max(1, alternative.getCount()), batches);
                    candidates.add(new CreateIngredientChoiceRules.Candidate(
                            index, id.toString(), stock, required));
                }
                if (candidates.isEmpty()) {
                    return new MaterialPlan(false, holder.id().toString(), List.of(),
                            "В рецепте есть пустой или защищённый ингредиент. Автоматический заказ отменён.");
                }
                selectedIngredients.add(ingredient);
                candidateGroups.add(candidates);
            }

            List<CreateIngredientChoiceRules.Candidate> choices =
                    CreateIngredientChoiceRules.chooseAll(candidateGroups, reservedStock);
            if (choices == null || choices.size() != selectedIngredients.size()) {
                return new MaterialPlan(false, holder.id().toString(), List.of(),
                        "Не удалось безопасно распределить варианты ингредиентов между ячейками рецепта.");
            }
            for (int slot = 0; slot < choices.size(); slot++) {
                CreateIngredientChoiceRules.Candidate choice = choices.get(slot);
                ItemStack selected = selectedIngredients.get(slot).getItems()[choice.index()];
                int required = choice.requiredAmount();
                needs.merge(choice.itemId(), new MaterialNeed(
                        choice.itemId(), required,
                        selected.getHoverName().getString(), choice.totalStock()),
                        (left, right) -> new MaterialNeed(left.itemId(), Math.addExact(left.amount(), right.amount()),
                                left.displayName(), Math.max(left.availableStock(), right.availableStock())));
            }
            if (needs.isEmpty()) {
                return new MaterialPlan(false, holder.id().toString(), List.of(),
                        "У рецепта не найдено предметных ингредиентов.");
            }
            boolean pressingRecipe = false;
            boolean deterministicMillingRecipe = false;
            boolean deterministicMixerRecipe = false;
            boolean deterministicCompactingRecipe = false;
            boolean deterministicSawRecipe = false;
            boolean deterministicDeployerRecipe = false;
            try {
                Class<?> pressingRecipeClass = Class.forName(
                        "com.simibubi.create.content.kinetics.press.PressingRecipe", false, loader);
                if (pressingRecipeClass.isInstance(holder.value())
                        && recipe.getIngredients().size() == 1 && needs.size() == 1) {
                    MaterialNeed onlyNeed = needs.values().iterator().next();
                    ResourceLocation inputId = ResourceLocation.tryParse(onlyNeed.itemId());
                    Item inputItem = inputId == null ? null
                            : BuiltInRegistries.ITEM.getOptional(inputId).orElse(null);
                    Object rawResults = holder.value().getClass().getMethod("getRollableResults")
                            .invoke(holder.value());
                    Object rawFluidResults = holder.value().getClass().getMethod("getFluidResults")
                            .invoke(holder.value());
                    boolean noFluidOutputs = !(rawFluidResults instanceof List<?> fluidResults)
                            || fluidResults.isEmpty();
                    if (inputItem != null && inputItem.getDefaultInstance().getCraftingRemainingItem().isEmpty()
                            && rawResults instanceof List<?> outputs && !outputs.isEmpty()
                            && outputs.size() <= 9 && noFluidOutputs) {
                        Map<String, Integer> guaranteedOutputs = new java.util.LinkedHashMap<>();
                        boolean allGuaranteed = true;
                        for (Object processingOutput : outputs) {
                            float chance = ((Number) processingOutput.getClass().getMethod("getChance")
                                    .invoke(processingOutput)).floatValue();
                            ItemStack resultStack = (ItemStack) processingOutput.getClass()
                                    .getMethod("getStack").invoke(processingOutput);
                            ResourceLocation resultId = resultStack.isEmpty() ? null
                                    : BuiltInRegistries.ITEM.getKey(resultStack.getItem());
                            if (!Float.isFinite(chance) || chance < 1.0f || resultId == null
                                    || resultId.equals(inputId) || resultStack.getCount() < 1
                                    || resultStack.getCount() > 64) {
                                allGuaranteed = false;
                                break;
                            }
                            guaranteedOutputs.merge(resultId.toString(), resultStack.getCount(), Math::addExact);
                        }
                        pressingRecipe = allGuaranteed
                                && guaranteedOutputs.containsKey(outputId.toString())
                                && guaranteedOutputs.size() <= 9
                                && guaranteedOutputs.values().stream().allMatch(count -> count <= 64);
                    }
                }
                Class<?> cuttingRecipeClass = Class.forName(
                        "com.simibubi.create.content.kinetics.saw.CuttingRecipe", false, loader);
                if (cuttingRecipeClass.isInstance(holder.value()) && recipe.getIngredients().size() == 1
                        && needs.size() == 1) {
                    MaterialNeed onlyNeed = needs.values().iterator().next();
                    ResourceLocation inputId = ResourceLocation.tryParse(onlyNeed.itemId());
                    Item inputItem = inputId == null ? null : BuiltInRegistries.ITEM.getOptional(inputId).orElse(null);
                    if (inputItem != null && inputItem.getDefaultInstance().getCraftingRemainingItem().isEmpty()) {
                        Object rawResults = holder.value().getClass().getMethod("getRollableResults").invoke(holder.value());
                        Object rawFluidResults = holder.value().getClass().getMethod("getFluidResults").invoke(holder.value());
                        boolean noFluidOutputs = !(rawFluidResults instanceof List<?> fluidResults) || fluidResults.isEmpty();
                        if (rawResults instanceof List<?> outputs && !outputs.isEmpty()
                                && outputs.size() <= 31 && noFluidOutputs) {
                            Map<String, Integer> guaranteedOutputs = new java.util.LinkedHashMap<>();
                            boolean allGuaranteed = true;
                            for (Object processingOutput : outputs) {
                                float chance = ((Number) processingOutput.getClass().getMethod("getChance")
                                        .invoke(processingOutput)).floatValue();
                                ItemStack resultStack = (ItemStack) processingOutput.getClass()
                                        .getMethod("getStack").invoke(processingOutput);
                                ResourceLocation resultId = resultStack.isEmpty() ? null
                                        : BuiltInRegistries.ITEM.getKey(resultStack.getItem());
                                if (!Float.isFinite(chance) || chance < 1.0f || resultId == null
                                        || resultId.equals(inputId) || resultStack.getCount() < 1
                                        || resultStack.getCount() > 64) {
                                    allGuaranteed = false;
                                    break;
                                }
                                guaranteedOutputs.merge(resultId.toString(), resultStack.getCount(), Math::addExact);
                            }
                            deterministicSawRecipe = allGuaranteed
                                    && guaranteedOutputs.containsKey(outputId.toString())
                                    && guaranteedOutputs.size() <= 31
                                    && guaranteedOutputs.values().stream().allMatch(count -> count <= 4096);
                        }
                    }
                }
                Class<?> millingRecipeClass = Class.forName(
                        "com.simibubi.create.content.kinetics.millstone.MillingRecipe", false, loader);
                Class<?> mixingRecipeClass = Class.forName(
                        "com.simibubi.create.content.kinetics.mixer.MixingRecipe", false, loader);
                if (millingRecipeClass.isInstance(holder.value()) && recipe.getIngredients().size() == 1
                        && needs.size() == 1) {
                    MaterialNeed onlyNeed = needs.values().iterator().next();
                    ResourceLocation inputId = ResourceLocation.tryParse(onlyNeed.itemId());
                    Item inputItem = inputId == null ? null : BuiltInRegistries.ITEM.getOptional(inputId).orElse(null);
                    if (inputItem != null && inputItem.getDefaultInstance().getCraftingRemainingItem().isEmpty()) {
                        Object rawResults = holder.value().getClass().getMethod("getRollableResults").invoke(holder.value());
                        Object rawFluidResults = holder.value().getClass().getMethod("getFluidResults").invoke(holder.value());
                        boolean noFluidOutputs = !(rawFluidResults instanceof List<?> fluidResults) || fluidResults.isEmpty();
                        if (rawResults instanceof List<?> outputs && !outputs.isEmpty()
                                && outputs.size() <= 9 && noFluidOutputs) {
                            Map<String, Integer> guaranteedOutputs = new java.util.LinkedHashMap<>();
                            boolean allGuaranteed = true;
                            for (Object processingOutput : outputs) {
                                float chance = ((Number) processingOutput.getClass().getMethod("getChance")
                                        .invoke(processingOutput)).floatValue();
                                ItemStack resultStack = (ItemStack) processingOutput.getClass()
                                        .getMethod("getStack").invoke(processingOutput);
                                ResourceLocation resultId = resultStack.isEmpty() ? null
                                        : BuiltInRegistries.ITEM.getKey(resultStack.getItem());
                                if (!Float.isFinite(chance) || chance < 1.0f || resultId == null
                                        || resultId.equals(inputId) || resultStack.getCount() < 1
                                        || resultStack.getCount() > 64) {
                                    allGuaranteed = false;
                                    break;
                                }
                                guaranteedOutputs.merge(resultId.toString(), resultStack.getCount(), Math::addExact);
                            }
                            deterministicMillingRecipe = allGuaranteed
                                    && guaranteedOutputs.containsKey(outputId.toString())
                                    && guaranteedOutputs.size() <= 9
                                    && guaranteedOutputs.values().stream().allMatch(count -> count <= 64);
                        }
                    }
                }
                if (mixingRecipeClass.isInstance(holder.value()) && !recipe.getIngredients().isEmpty()
                        && !needs.isEmpty()) {
                    boolean allIngredientsRepresented = recipe.getIngredients().stream().allMatch(ingredient ->
                            needs.values().stream().anyMatch(need -> {
                                ResourceLocation id = ResourceLocation.tryParse(need.itemId());
                                Item item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
                                return item != null && ingredient.test(item.getDefaultInstance());
                            }));
                    boolean allNeedsUsed = needs.values().stream().allMatch(need -> {
                        ResourceLocation id = ResourceLocation.tryParse(need.itemId());
                        Item item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
                        return item != null && item.getDefaultInstance().getCraftingRemainingItem().isEmpty()
                                && recipe.getIngredients().stream()
                                .anyMatch(ingredient -> ingredient.test(item.getDefaultInstance()));
                    });
                    Object rawResults = holder.value().getClass().getMethod("getRollableResults").invoke(holder.value());
                    Object rawFluidResults = holder.value().getClass().getMethod("getFluidResults").invoke(holder.value());
                    boolean noFluidOutputs = !(rawFluidResults instanceof List<?> fluidResults) || fluidResults.isEmpty();
                    if (allIngredientsRepresented && allNeedsUsed
                            && rawResults instanceof List<?> outputs && !outputs.isEmpty()
                            && outputs.size() <= 9 && noFluidOutputs) {
                        Map<String, Integer> guaranteedOutputs = new java.util.LinkedHashMap<>();
                        boolean allGuaranteed = true;
                        for (Object processingOutput : outputs) {
                            float chance = ((Number) processingOutput.getClass().getMethod("getChance")
                                    .invoke(processingOutput)).floatValue();
                            ItemStack resultStack = (ItemStack) processingOutput.getClass()
                                    .getMethod("getStack").invoke(processingOutput);
                            ResourceLocation resultId = resultStack.isEmpty() ? null
                                    : BuiltInRegistries.ITEM.getKey(resultStack.getItem());
                            boolean duplicatesInput = resultId != null && needs.values().stream().anyMatch(need ->
                                    resultId.toString().equals(need.itemId()));
                            if (!Float.isFinite(chance) || chance < 1.0f || resultId == null
                                    || duplicatesInput || resultStack.getCount() < 1
                                    || resultStack.getCount() > 64) {
                                allGuaranteed = false;
                                break;
                            }
                            guaranteedOutputs.merge(resultId.toString(), resultStack.getCount(), Math::addExact);
                        }
                        deterministicMixerRecipe = allGuaranteed
                                && guaranteedOutputs.containsKey(outputId.toString())
                                && guaranteedOutputs.size() <= 9
                                && guaranteedOutputs.values().stream().allMatch(count -> count <= 64);
                    }
                }
                Class<?> compactingRecipeClass = Class.forName(
                        "com.simibubi.create.content.kinetics.mixer.CompactingRecipe", false, loader);
                if (compactingRecipeClass.isInstance(holder.value()) && !recipe.getIngredients().isEmpty()
                        && !needs.isEmpty()) {
                    boolean allIngredientsRepresented = recipe.getIngredients().stream().allMatch(ingredient ->
                            needs.values().stream().anyMatch(need -> {
                                ResourceLocation id = ResourceLocation.tryParse(need.itemId());
                                Item item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
                                return item != null && ingredient.test(item.getDefaultInstance());
                            }));
                    boolean allNeedsUsed = needs.values().stream().allMatch(need -> {
                        ResourceLocation id = ResourceLocation.tryParse(need.itemId());
                        Item item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
                        return item != null && item.getDefaultInstance().getCraftingRemainingItem().isEmpty()
                                && recipe.getIngredients().stream()
                                .anyMatch(ingredient -> ingredient.test(item.getDefaultInstance()));
                    });
                    Object rawFluidInputs = holder.value().getClass().getMethod("getFluidIngredients").invoke(holder.value());
                    Object rawResults = holder.value().getClass().getMethod("getRollableResults").invoke(holder.value());
                    Object rawFluidResults = holder.value().getClass().getMethod("getFluidResults").invoke(holder.value());
                    boolean noFluids = (!(rawFluidInputs instanceof List<?> fluidInputs) || fluidInputs.isEmpty())
                            && (!(rawFluidResults instanceof List<?> fluidOutputs) || fluidOutputs.isEmpty());
                    if (allIngredientsRepresented && allNeedsUsed && noFluids
                            && rawResults instanceof List<?> outputs && !outputs.isEmpty()
                            && outputs.size() <= 9) {
                        Map<String, Integer> guaranteedOutputs = new java.util.LinkedHashMap<>();
                        boolean allGuaranteed = true;
                        for (Object processingOutput : outputs) {
                            float chance = ((Number) processingOutput.getClass().getMethod("getChance")
                                    .invoke(processingOutput)).floatValue();
                            ItemStack resultStack = (ItemStack) processingOutput.getClass()
                                    .getMethod("getStack").invoke(processingOutput);
                            ResourceLocation resultId = resultStack.isEmpty() ? null
                                    : BuiltInRegistries.ITEM.getKey(resultStack.getItem());
                            boolean duplicatesInput = resultId != null && needs.values().stream().anyMatch(need ->
                                    resultId.toString().equals(need.itemId()));
                            if (!Float.isFinite(chance) || chance < 1.0f || resultId == null
                                    || duplicatesInput || resultStack.getCount() < 1
                                    || resultStack.getCount() > 64) {
                                allGuaranteed = false;
                                break;
                            }
                            guaranteedOutputs.merge(resultId.toString(), resultStack.getCount(), Math::addExact);
                        }
                        deterministicCompactingRecipe = allGuaranteed
                                && guaranteedOutputs.containsKey(outputId.toString())
                                && guaranteedOutputs.size() <= 9
                                && guaranteedOutputs.values().stream().allMatch(count -> count <= 64);
                    }
                }
                                if (deployerApplication) {
                                    Object rawFluidInputs = holder.value().getClass().getMethod("getFluidIngredients").invoke(holder.value());
                                    Object rawFluidOutputs = holder.value().getClass().getMethod("getFluidResults").invoke(holder.value());
                                    Object rawResults = holder.value().getClass().getMethod("getRollableResults").invoke(holder.value());
                                    boolean noFluids = (!(rawFluidInputs instanceof List<?> fluidInputs) || fluidInputs.isEmpty())
                                            && (!(rawFluidOutputs instanceof List<?> fluidOutputs) || fluidOutputs.isEmpty());
                                    if (noFluids && rawResults instanceof List<?> outputs
                                            && !outputs.isEmpty() && outputs.size() <= 9 && needs.size() == 1) {
                                        String inputItemId = needs.values().iterator().next().itemId();
                                        Map<String, Integer> guaranteedOutputs = new java.util.LinkedHashMap<>();
                                        boolean allGuaranteed = true;
                                        for (Object processingOutput : outputs) {
                                            float chance = ((Number) processingOutput.getClass().getMethod("getChance")
                                                    .invoke(processingOutput)).floatValue();
                                            ItemStack resultStack = (ItemStack) processingOutput.getClass()
                                                    .getMethod("getStack").invoke(processingOutput);
                                            ResourceLocation resultId = resultStack.isEmpty() ? null
                                                    : BuiltInRegistries.ITEM.getKey(resultStack.getItem());
                                            if (!Float.isFinite(chance) || chance < 1.0f || resultId == null
                                                    || resultId.toString().equals(inputItemId)
                                                    || resultStack.getCount() < 1 || resultStack.getCount() > 64) {
                                                allGuaranteed = false;
                                                break;
                                            }
                                            guaranteedOutputs.merge(resultId.toString(), resultStack.getCount(), Math::addExact);
                                        }
                                        ItemStack inputItem = BuiltInRegistries.ITEM.getOptional(
                                                ResourceLocation.parse(inputItemId)).orElseThrow().getDefaultInstance();
                                        ItemStack remainder = inputItem.getCraftingRemainingItem();
                                        if (!remainder.isEmpty()) {
                                            ResourceLocation remainderId = BuiltInRegistries.ITEM.getKey(remainder.getItem());
                                            if (remainderId == null || remainderId.toString().equals(inputItemId)) {
                                                allGuaranteed = false;
                                            } else {
                                                guaranteedOutputs.merge(remainderId.toString(), remainder.getCount(), Math::addExact);
                                            }
                                        }
                                        deterministicDeployerRecipe = allGuaranteed
                                                && guaranteedOutputs.containsKey(outputId.toString())
                                                && guaranteedOutputs.size() <= 9
                                                && guaranteedOutputs.values().stream().allMatch(count -> count <= 64);
                                    }
                                }
            } catch (ClassNotFoundException | LinkageError ignored) {
                // Older or incompatible Create versions do not expose these recipe classes.
            }
            return new MaterialPlan(true, holder.id().toString(), List.copyOf(needs.values()),
                    "", pressingRecipe, deterministicMillingRecipe, deterministicMixerRecipe,
                    deterministicCompactingRecipe, deterministicSawRecipe, deterministicDeployerRecipe,
                    mechanicalCraftingMatch, outputCountPerBatch);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return new MaterialPlan(false, "", List.of(),
                    "Не удалось составить план Create (" + error.getClass().getSimpleName() + ").");
        }
    }

    /**
     * Builds a bounded, dependency-first chain for recipes that Borya can execute
     * with the currently supported press, millstone, mixer, compacting press, mechanical saw and deployer adapters.
     * Unsupported or ambiguous sub-recipes remain ordinary material requirements.
     */
    public static ProductionChainPlan planProductionChain(
            ServerLevel level, BlockPos center, ServerPlayer requester,
            net.donila.friend.entity.BoryaEntity borya, ResourceLocation outputId, int batches
    ) {
        if (level == null || center == null || requester == null || borya == null
                || outputId == null || batches < 1 || batches > 64
                || requester.serverLevel() != level || borya.level() != level) {
            return new ProductionChainPlan(false, List.of(), List.of(),
                    "Некорректные параметры построения цепочки Create.");
        }
        List<BoryaWorldData.CreateProductionStage> stages = new ArrayList<>();
        Map<String, MaterialNeed> terminalNeeds = new java.util.LinkedHashMap<>();
        Set<String> visiting = new java.util.HashSet<>();
        Map<String, Long> reservedStock = new java.util.HashMap<>();
        if (!appendProductionStages(level, center, requester, borya, outputId, batches,
                0, visiting, reservedStock, stages, terminalNeeds)) {
            return new ProductionChainPlan(false, List.of(), List.of(),
                    "Для конечного рецепта не удалось построить безопасный план поддерживаемых станков.");
        }
        if (stages.isEmpty()) {
            return new ProductionChainPlan(false, List.of(), List.of(),
                    "Для этого результата нет автоматизируемой цепочки Create.");
        }
        return new ProductionChainPlan(true, List.copyOf(stages),
                List.copyOf(terminalNeeds.values()), "");
    }

    private static boolean appendProductionStages(
            ServerLevel level, BlockPos center, ServerPlayer requester,
            net.donila.friend.entity.BoryaEntity borya, ResourceLocation outputId, int batches,
            int depth, Set<String> visiting, Map<String, Long> reservedStock,
            List<BoryaWorldData.CreateProductionStage> stages,
            Map<String, MaterialNeed> terminalNeeds
    ) {
        if (depth > 8 || stages.size() >= 32 || batches < 1 || batches > 64
                || !visiting.add(outputId.toString())) return false;
        try {
            MaterialPlan plan = planMaterialsForOutput(
                    level, center, requester, borya, outputId, batches, reservedStock);
            String station = automaticStation(plan);
            if (!plan.available() || station.isEmpty() || plan.materials().isEmpty()) return false;

            List<BoryaWorldData.CreateMixerIngredient> stageIngredients = new ArrayList<>();
            for (MaterialNeed need : plan.materials()) {
                ResourceLocation itemId = ResourceLocation.tryParse(need.itemId());
                Item item = itemId == null ? null : BuiltInRegistries.ITEM.getOptional(itemId).orElse(null);
                if (item == null || need.amount() < batches || need.amount() > 64
                        || item.getDefaultInstance().getMaxStackSize() < need.amount()) return false;
                stageIngredients.add(new BoryaWorldData.CreateMixerIngredient(need.itemId(), need.amount()));
            }
            if (stageIngredients.isEmpty() || stageIngredients.size() > 9
                    || (!"MIXER".equals(station) && !"COMPACTING".equals(station)
                    && stageIngredients.size() != 1)) return false;

            List<BoryaWorldData.CreateProductionStage> childStages = new ArrayList<>();
            Map<String, MaterialNeed> childNeeds = new java.util.LinkedHashMap<>();
            for (MaterialNeed need : plan.materials()) {
                long unreservedStock = Math.max(0L,
                        need.availableStock() - reservedStock.getOrDefault(need.itemId(), 0L));
                int availablePortion = (int) Math.min(need.amount(), unreservedStock);
                if (availablePortion > 0) {
                    reservedStock.merge(need.itemId(), (long) availablePortion, Long::sum);
                }
                int missing = need.amount() - availablePortion;
                if (missing == 0) {
                    mergeTerminalNeed(terminalNeeds, new MaterialNeed(
                            need.itemId(), availablePortion, need.displayName(), need.availableStock()));
                    continue;
                }

                ResourceLocation ingredientId = ResourceLocation.tryParse(need.itemId());
                if (ingredientId == null || depth >= 8) {
                    mergeTerminalNeed(terminalNeeds, need);
                    continue;
                }

                MaterialPlan childOneBatch = planMaterialsForOutput(
                        level, center, requester, borya, ingredientId, 1, reservedStock);
                String childStation = automaticStation(childOneBatch);
                if (!childOneBatch.available() || childStation.isEmpty()
                        || childOneBatch.outputCountPerBatch() < 1) {
                    mergeTerminalNeed(terminalNeeds, need);
                    continue;
                }
                int childBatches = (missing + childOneBatch.outputCountPerBatch() - 1)
                        / childOneBatch.outputCountPerBatch();
                if (childBatches < 1 || childBatches > 64) {
                    mergeTerminalNeed(terminalNeeds, need);
                    continue;
                }
                List<BoryaWorldData.CreateProductionStage> nestedStages = new ArrayList<>();
                Map<String, MaterialNeed> nestedNeeds = new java.util.LinkedHashMap<>();
                Map<String, Long> nestedReservations = new java.util.HashMap<>(reservedStock);
                boolean nested = appendProductionStages(level, center, requester, borya, ingredientId,
                        childBatches, depth + 1, visiting, nestedReservations, nestedStages, nestedNeeds);
                if (nested) {
                    reservedStock.clear();
                    reservedStock.putAll(nestedReservations);
                    childStages.addAll(nestedStages);
                    nestedNeeds.values().forEach(n -> mergeTerminalNeed(childNeeds, n));
                    if (availablePortion > 0) {
                        mergeTerminalNeed(childNeeds, new MaterialNeed(
                                need.itemId(), availablePortion, need.displayName(), need.availableStock()));
                    }
                } else {
                    mergeTerminalNeed(terminalNeeds, need);
                }
            }

            if (stages.size() + childStages.size() + 1 > 32) return false;
            stages.addAll(childStages);
            childNeeds.values().forEach(n -> mergeTerminalNeed(terminalNeeds, n));
            stages.add(new BoryaWorldData.CreateProductionStage(
                    plan.recipeId(), station, stageIngredients, outputId.toString(), batches));
            return true;
        } catch (IllegalArgumentException | ArithmeticException invalidPlan) {
            return false;
        } finally {
            visiting.remove(outputId.toString());
        }
    }

    private static boolean isDeployerApplicationRecipe(Object recipe) {
        if (recipe == null) return false;
        try {
            Class<?> type = Class.forName(
                    "com.simibubi.create.content.kinetics.deployer.ItemApplicationRecipe",
                    false, CreateRecipeCatalog.class.getClassLoader());
            return type.isInstance(recipe);
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }

    private static String automaticStation(MaterialPlan plan) {
        if (plan == null || !plan.available()) return "";
        if (plan.compactingRecipe() && plan.materials().size() <= 9) return "COMPACTING";
        if (plan.deployingRecipe() && plan.materials().size() == 1) return "DEPLOYER";
        if (plan.mixerRecipe() && plan.materials().size() <= 9) return "MIXER";
        if (plan.millingRecipe() && plan.materials().size() == 1) return "MILLSTONE";
        if (plan.pressingRecipe() && plan.materials().size() == 1) return "PRESS";
        if (plan.sawingRecipe() && plan.materials().size() == 1) return "SAW";
        return "";
    }

    private static void mergeTerminalNeed(Map<String, MaterialNeed> needs, MaterialNeed incoming) {
        needs.merge(incoming.itemId(), incoming, (left, right) -> new MaterialNeed(
                left.itemId(), Math.addExact(left.amount(), right.amount()),
                left.displayName(), Math.max(left.availableStock(), right.availableStock())));
    }

    public record ProductionChainPlan(boolean available,
                                      List<BoryaWorldData.CreateProductionStage> stages,
                                      List<MaterialNeed> materials, String message) {
        public ProductionChainPlan {
            stages = stages == null ? List.of() : List.copyOf(stages);
            materials = materials == null ? List.of() : List.copyOf(materials);
            message = message == null ? "" : message;
        }
    }

    /**
     * Moves a requested common ingredient from Borya's nested Sophisticated
     * Backpacks into his primary bag so a machine adapter can consume it from
     * the original finite inventory. No item is extracted unless the primary
     * bag can accept the requested amount in a simulation pass first.
     */
    public static boolean consolidateMaterialIntoMainBag(
            net.donila.friend.entity.BoryaEntity borya, String rawItemId, int amount
    ) {
        if (borya == null || amount < 1 || amount > 64
                || !(borya.level() instanceof ServerLevel level)) return false;
        ResourceLocation itemId = ResourceLocation.tryParse(rawItemId);
        if (itemId == null || !BuiltInRegistries.ITEM.containsKey(itemId)) return false;
        Item item = BuiltInRegistries.ITEM.get(itemId);
        List<DeliveryDestination> destinations = createBagDestinations(borya);
        if (destinations.isEmpty()) return false;
        IItemHandler mainBag = destinations.getFirst().handler();
        if (countInHandler(mainBag, item) >= amount) return true;
        if (destinations.size() < 2) return false;

        int needed = amount - countInHandler(mainBag, item);
        List<Extraction> plan = new ArrayList<>();
        int remaining = needed;
        for (int i = 1; i < destinations.size() && remaining > 0; i++) {
            IItemHandler source = destinations.get(i).handler();
            for (int slot = 0; slot < source.getSlots() && remaining > 0; slot++) {
                ItemStack present = source.getStackInSlot(slot);
                if (present.isEmpty() || !present.is(item)) continue;
                ItemStack simulated = source.extractItem(slot, remaining, true);
                if (simulated.isEmpty()) continue;
                int take = Math.min(remaining, simulated.getCount());
                plan.add(new Extraction(source, slot, take));
                remaining -= take;
            }
        }
        if (remaining > 0) return false;

        ItemStack destinationProbe = new ItemStack(item, needed);
        for (int slot = 0; slot < mainBag.getSlots() && !destinationProbe.isEmpty(); slot++) {
            destinationProbe = mainBag.insertItem(slot, destinationProbe, true);
        }
        if (!destinationProbe.isEmpty()) return false;

        int movedTotal = 0;
        boolean usedBackpack = false;
        for (Extraction extraction : plan) {
            ItemStack extracted = extraction.handler().extractItem(
                    extraction.slot(), extraction.amount(), false);
            if (extracted.isEmpty()) continue;
            ItemStack remainder = extracted.copy();
            for (int slot = 0; slot < mainBag.getSlots() && !remainder.isEmpty(); slot++) {
                remainder = mainBag.insertItem(slot, remainder, false);
            }
            movedTotal += extracted.getCount() - remainder.getCount();
            if (extracted.getCount() > remainder.getCount()) usedBackpack = true;
            if (!remainder.isEmpty()) {
                ItemStack returned = extraction.handler().insertItem(extraction.slot(), remainder, false);
                if (!returned.isEmpty()) {
                    level.addFreshEntity(new ItemEntity(level, borya.getX(), borya.getY() + 0.5,
                            borya.getZ(), returned));
                }
            }
        }
        if (usedBackpack) {
            IntegrationManager.recordUse(level.getServer(), IntegrationManager.BACKPACKS);
            IntegrationManager.awardSkillExperience(
                    level.getServer(), IntegrationManager.BACKPACKS, "logistics", 2);
        }
        return movedTotal > 0 && countInHandler(mainBag, item) >= amount;
    }

    private static int countInHandler(IItemHandler handler, Item item) {
        long total = 0L;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (!stack.isEmpty() && stack.is(item)) total += stack.getCount();
        }
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    private static long countInVaults(List<VaultInventory> vaults, Item item) {
        long total = 0L;
        for (VaultInventory vault : vaults) {
            IItemHandler handler = vault.handler();
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                ItemStack stack = handler.getStackInSlot(slot);
                if (!stack.isEmpty() && stack.is(item)) total += stack.getCount();
            }
        }
        return total;
    }

    public record MaterialNeed(String itemId, int amount, String displayName, long availableStock) {
        public MaterialNeed {
            itemId = itemId == null ? "" : itemId;
            amount = Math.max(0, amount);
            displayName = displayName == null ? itemId : displayName;
            availableStock = Math.max(0L, availableStock);
        }
    }

    public record MaterialPlan(boolean available, String recipeId, List<MaterialNeed> materials,
                               String message, boolean pressingRecipe, boolean millingRecipe,
                               boolean mixerRecipe, boolean compactingRecipe,
                               boolean sawingRecipe, boolean deployingRecipe,
                               boolean mechanicalCraftingRecipe, int outputCountPerBatch) {
        public MaterialPlan(boolean available, String recipeId, List<MaterialNeed> materials,
                            String message, boolean pressingRecipe, boolean millingRecipe,
                            boolean mixerRecipe, boolean sawingRecipe,
                            boolean mechanicalCraftingRecipe, int outputCountPerBatch) {
            this(available, recipeId, materials, message, pressingRecipe, millingRecipe,
                    mixerRecipe, false, sawingRecipe, false, mechanicalCraftingRecipe, outputCountPerBatch);
        }
        public MaterialPlan(boolean available, String recipeId, List<MaterialNeed> materials,
                            String message, boolean pressingRecipe, boolean millingRecipe,
                            boolean mixerRecipe, boolean mechanicalCraftingRecipe,
                            int outputCountPerBatch) {
            this(available, recipeId, materials, message, pressingRecipe, millingRecipe,
                    mixerRecipe, false, false, false, mechanicalCraftingRecipe, outputCountPerBatch);
        }
        public MaterialPlan(boolean available, String recipeId, List<MaterialNeed> materials,
                            String message, boolean pressingRecipe, boolean millingRecipe,
                            boolean mixerRecipe, boolean mechanicalCraftingRecipe) {
            this(available, recipeId, materials, message, pressingRecipe, millingRecipe,
                    mixerRecipe, false, false, false, mechanicalCraftingRecipe, 1);
        }
        public MaterialPlan(boolean available, String recipeId, List<MaterialNeed> materials, String message) {
            this(available, recipeId, materials, message, false, false, false,
                    false, false, false, false, 1);
        }
        public MaterialPlan(boolean available, String recipeId, List<MaterialNeed> materials,
                            String message, boolean pressingRecipe) {
            this(available, recipeId, materials, message, pressingRecipe, false, false,
                    false, false, false, false, 1);
        }
        public MaterialPlan(boolean available, String recipeId, List<MaterialNeed> materials,
                            String message, boolean pressingRecipe, boolean millingRecipe) {
            this(available, recipeId, materials, message, pressingRecipe, millingRecipe,
                    false, false, false, false, false, 1);
        }
        public MaterialPlan(boolean available, String recipeId, List<MaterialNeed> materials,
                            String message, boolean pressingRecipe, boolean millingRecipe, boolean mixerRecipe) {
            this(available, recipeId, materials, message, pressingRecipe, millingRecipe,
                    mixerRecipe, false, false, false, false, 1);
        }
        public MaterialPlan {
            recipeId = recipeId == null ? "" : recipeId;
            materials = materials == null ? List.of() : List.copyOf(materials);
            message = message == null ? "" : message;
            outputCountPerBatch = Math.max(1, Math.min(4096, outputCountPerBatch));
        }
    }

    /**
     * Reads nearby Create item vaults through NeoForge's generic item-handler
     * capability. It never mutates inventories. Connected vault parts are
     * de-duplicated by their controller position, and rare materials are
     * reported separately as protected stock.
     */
    public static StorageSnapshot inspectNearbyVaults(ServerLevel level, BlockPos center, ServerPlayer viewer) {
        if (!ModCompat.isLoaded(ModCompat.CREATE)) {
            return new StorageSnapshot(false, List.of(), 0, "Create не установлен.");
        }
        if (center == null || viewer == null || viewer.serverLevel() != level) {
            return new StorageSnapshot(true, List.of(), 0, "Нет доступного игрока для проверки прав на хранилища.");
        }
        long gameTime = level.getGameTime();
        String cacheKey = System.identityHashCode(level.getServer()) + "|" + viewer.getUUID() + "|" + level.dimension().location() + "|" + center.getX() + "|"
                + center.getY() + "|" + center.getZ();
        synchronized (VAULT_CACHE) {
            CachedStorage cached = VAULT_CACHE.get(cacheKey);
            if (cached != null && gameTime >= cached.gameTime()
                    && gameTime - cached.gameTime() < VAULT_CACHE_TTL_TICKS) {
                return cached.snapshot();
            }
        }
        StorageSnapshot snapshot = scanNearbyVaults(level, center, viewer);
        synchronized (VAULT_CACHE) {
            VAULT_CACHE.put(cacheKey, new CachedStorage(gameTime, snapshot));
            if (VAULT_CACHE.size() > MAX_VAULT_CACHE_ENTRIES) {
                var iterator = VAULT_CACHE.entrySet().iterator();
                while (VAULT_CACHE.size() > MAX_VAULT_CACHE_ENTRIES && iterator.hasNext()) {
                    iterator.next();
                    iterator.remove();
                }
            }
        }
        return snapshot;
    }

    /**
     * Transfers a requested common material from nearby Create Vaults directly
     * into the requester's inventory. Both the source extraction and destination
     * insertion are simulated first, so an incomplete order never consumes stock.
     * Only loaded vaults are inspected and connected vault parts are de-duplicated.
     */
    public static TransferResult deliverFromNearbyVaults(ServerLevel level, BlockPos center,
                                                           ServerPlayer requester, net.donila.friend.entity.BoryaEntity borya,
                                                           String rawItemId, int amount) {
        if (!ModCompat.isLoaded(ModCompat.CREATE)) {
            return new TransferResult(false, 0, "Create не установлен.");
        }
        if (level == null || center == null || requester == null || borya == null || amount < 1
                || requester.serverLevel() != level || borya.level() != level) {
            return new TransferResult(false, 0, "Некорректный запрос на доставку.");
        }
        ResourceLocation itemId = ResourceLocation.tryParse(rawItemId);
        if (itemId == null || !BuiltInRegistries.ITEM.containsKey(itemId)
                || isProtectedRare(itemId.getPath())) {
            return new TransferResult(false, 0, "Этот предмет нельзя заказывать через автоматическую доставку Create.");
        }
        Item requestedItem = BuiltInRegistries.ITEM.get(itemId);
        List<DeliveryDestination> destinations = createBagDestinations(borya);
        int alreadyAvailable = countItems(destinations, requestedItem);
        if (alreadyAvailable >= amount) {
            return new TransferResult(true, 0, amount, "");
        }

        int amountToFetch = amount - alreadyAvailable;
        List<VaultInventory> vaults = findNearbyVaults(level, center, requester);
        if (vaults.isEmpty()) {
            String prefix = alreadyAvailable > 0
                    ? "У меня уже есть " + alreadyAvailable + ", но " : "";
            return new TransferResult(false, 0, alreadyAvailable,
                    prefix + "рядом нет доступных хранилищ Create.");
        }

        List<Extraction> plan = new ArrayList<>();
        int remaining = amountToFetch;
        for (VaultInventory vault : vaults) {
            IItemHandler source = vault.handler();
            for (int slot = 0; slot < source.getSlots() && remaining > 0; slot++) {
                ItemStack present = source.getStackInSlot(slot);
                if (present.isEmpty() || !present.is(requestedItem)) continue;
                ItemStack simulated = source.extractItem(slot, remaining, true);
                if (simulated.isEmpty()) continue;
                int take = Math.min(remaining, simulated.getCount());
                plan.add(new Extraction(source, slot, take));
                remaining -= take;
            }
            if (remaining == 0) break;
        }
        if (remaining > 0) {
            String prefix = alreadyAvailable > 0
                    ? "У меня уже есть " + alreadyAvailable + ", но " : "";
            return new TransferResult(false, 0, alreadyAvailable,
                    prefix + "в хранилищах Create недостаточно "
                            + BuiltInRegistries.ITEM.get(itemId).getDescription().getString() + ".");

        }

        // Create materials belong to Borya first: his original finite bag is
        // the primary destination, followed by any Sophisticated Backpacks he carries.
        for (Extraction extraction : plan) {
            ItemStack simulated = extraction.handler().extractItem(extraction.slot(), extraction.amount(), true);
            if (simulated.isEmpty() || simulated.getCount() != extraction.amount()) {
                return new TransferResult(false, 0, "Содержимое хранилища изменилось. Повтори заказ.");
            }
        }
        // Simulate the complete requested quantity as one stack across every
        // destination. This accounts for capacity shared across source fragments.
        ItemStack destinationProbe = new ItemStack(requestedItem, amountToFetch);
        for (DeliveryDestination destination : destinations) {
            IItemHandler handler = destination.handler();
            for (int slot = 0; slot < handler.getSlots() && !destinationProbe.isEmpty(); slot++) {
                destinationProbe = handler.insertItem(slot, destinationProbe, true);
            }
            if (destinationProbe.isEmpty()) break;
        }
        if (!destinationProbe.isEmpty()) {
            return new TransferResult(false, 0, alreadyAvailable,
                    "Мой мешок и рюкзаки заполнены. Освободи место или улучши вместимость.");
        }

        List<ExtractedItem> extractedItems = new ArrayList<>();
        for (Extraction extraction : plan) {
            ItemStack extracted = extraction.handler().extractItem(
                    extraction.slot(), extraction.amount(), false);
            if (extracted.isEmpty() || extracted.getCount() != extraction.amount()) {
                rollbackExtracted(level, center, extractedItems);
                if (!extracted.isEmpty()) {
                    ItemStack remainderStack = extraction.handler().insertItem(extraction.slot(), extracted, false);
                    if (!remainderStack.isEmpty()) {
                        level.addFreshEntity(new ItemEntity(level, center.getX() + 0.5,
                                center.getY() + 0.5, center.getZ() + 0.5, remainderStack));
                    }
                }
                return new TransferResult(false, 0, "Хранилище изменилось во время передачи. Заказ не завершён.");
            }
            extractedItems.add(new ExtractedItem(extraction.handler(), extraction.slot(), extracted));
        }

        int delivered = 0;
        boolean usedSophisticatedBackpack = false;
        for (ExtractedItem entry : extractedItems) {
            ItemStack remainderStack = entry.stack().copy();
            for (DeliveryDestination destination : destinations) {
                IItemHandler handler = destination.handler();
                for (int slot = 0; slot < handler.getSlots() && !remainderStack.isEmpty(); slot++) {
                    int before = remainderStack.getCount();
                    remainderStack = handler.insertItem(slot, remainderStack, false);
                    if (destination.backpack() && remainderStack.getCount() < before) {
                        usedSophisticatedBackpack = true;
                    }
                }
                if (remainderStack.isEmpty()) break;
            }
            if (!remainderStack.isEmpty()) {
                level.addFreshEntity(new ItemEntity(level, borya.getX(), borya.getY() + 0.5,
                        borya.getZ(), remainderStack));
            }
            delivered += entry.stack().getCount() - remainderStack.getCount();
        }
        if (usedSophisticatedBackpack) {
            IntegrationManager.recordUse(level.getServer(), IntegrationManager.BACKPACKS);
            IntegrationManager.awardSkillExperience(
                    level.getServer(), IntegrationManager.BACKPACKS, "capacity", 2);
            IntegrationManager.awardSkillExperience(
                    level.getServer(), IntegrationManager.BACKPACKS, "logistics", 5);
        }

        synchronized (VAULT_CACHE) {
            VAULT_CACHE.clear();
        }
        if (delivered > 0) {
            IntegrationManager.recordUse(level.getServer(), IntegrationManager.CREATE);
            IntegrationManager.awardSkillExperience(
                    level.getServer(), IntegrationManager.CREATE, "logistics", 2);
        }
        boolean completeDelivery = delivered == amountToFetch;
        String deliveryMessage = completeDelivery ? ""
                : "Удалось поместить в инвентарь только " + delivered + " из " + amountToFetch
                + " новых предметов. Остаток оставлен рядом с Борей; заказ пока не завершён.";
        return new TransferResult(completeDelivery, delivered, alreadyAvailable, deliveryMessage);
    }

    private static List<VaultInventory> findNearbyVaults(
            ServerLevel level, BlockPos center, ServerPlayer recipient) {
        List<VaultInventory> result = new ArrayList<>();
        Set<BlockPos> controllers = new java.util.HashSet<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = center.getX() - STATION_RADIUS; x <= center.getX() + STATION_RADIUS; x++) {
            for (int y = Math.max(level.getMinBuildHeight(), center.getY() - STATION_VERTICAL_RANGE);
                 y <= Math.min(level.getMaxBuildHeight() - 1, center.getY() + STATION_VERTICAL_RANGE); y++) {
                for (int z = center.getZ() - STATION_RADIUS; z <= center.getZ() + STATION_RADIUS; z++) {
                    cursor.set(x, y, z);
                    if (!level.isLoaded(cursor)) continue;
                    ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(cursor).getBlock());
                    if (blockId == null || !"create".equals(blockId.getNamespace())
                            || !"item_vault".equals(blockId.getPath())) continue;
                    BlockPos pos = cursor.immutable();
                    // Respect the requester's normal block-interaction permissions.
                    // This lets claim/protection integrations veto access before
                    // the item-handler capability is queried or mutated.
                    if (!recipient.mayInteract(level, pos)) continue;
                    var blockEntity = level.getBlockEntity(pos);
                    if (blockEntity == null) continue;
                    BlockPos controller = pos;
                    try {
                        Object rawController = blockEntity.getClass().getMethod("getController").invoke(blockEntity);
                        if (rawController instanceof BlockPos controllerPos) controller = controllerPos;
                    } catch (ReflectiveOperationException | LinkageError ignored) {
                        // Fall back to the local vault part on Create versions without a controller accessor.
                    }
                    if (!level.isLoaded(controller) || controllers.contains(controller)
                            || !recipient.mayInteract(level, controller)) continue;
                    IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, controller, null);
                    if (handler == null && !controller.equals(pos)) {
                        handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
                    }
                    if (handler != null) {
                        controllers.add(controller);
                        result.add(new VaultInventory(controller, handler));
                    }
                }
            }
        }
        return result;
    }

    private static void rollbackExtracted(ServerLevel level, BlockPos fallback, List<ExtractedItem> extracted) {
        for (ExtractedItem entry : extracted) {
            ItemStack remainderStack = entry.handler().insertItem(entry.slot(), entry.stack().copy(), false);
            if (!remainderStack.isEmpty()) {
                level.addFreshEntity(new ItemEntity(level, fallback.getX() + 0.5,
                        fallback.getY() + 0.5, fallback.getZ() + 0.5, remainderStack));
            }
        }
    }

    public static boolean isProtectedRareItem(String rawItemId) {
        ResourceLocation id = ResourceLocation.tryParse(rawItemId);
        return id == null || isProtectedRare(id.getPath());
    }

    public record TransferResult(boolean success, int delivered, int alreadyAvailable, String message) {
        public TransferResult(boolean success, int delivered, String message) {
            this(success, delivered, 0, message);
        }

        public TransferResult {
            delivered = Math.max(0, delivered);
            alreadyAvailable = Math.max(0, alreadyAvailable);
            message = message == null ? "" : message;
        }
    }

    private record VaultInventory(BlockPos controller, IItemHandler handler) {
    }

    private record DeliveryDestination(IItemHandler handler, boolean backpack) {
    }

    private static List<DeliveryDestination> createBagDestinations(
            net.donila.friend.entity.BoryaEntity borya) {
        List<DeliveryDestination> destinations = new ArrayList<>();
        destinations.add(new DeliveryDestination(new ContainerItemHandler(borya.bag()), false));
        if (!ModCompat.isLoaded(ModCompat.SOPHISTICATED_BACKPACKS)) return destinations;

        try {
            Class<?> wrapperClass = Class.forName(
                    "net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper",
                    false, CreateRecipeCatalog.class.getClassLoader());
            Method fromStack = wrapperClass.getMethod("fromStack", ItemStack.class);
            Set<java.util.UUID> visited = new java.util.HashSet<>();
            Container bag = borya.bag();
            for (int slot = 0; slot < bag.getContainerSize(); slot++) {
                ItemStack stack = bag.getItem(slot);
                if (isSophisticatedBackpack(stack)) {
                    addBackpackDestinations(stack, wrapperClass, fromStack, destinations, visited, 0);
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            // Unsupported optional API versions leave the original Borya bag fully usable.
        }
        return destinations;
    }

    /**
     * Inserts into Borya's main bag and any supported nested Sophisticated Backpacks.
     * Simulation is side-effect free; callers may safely preflight before extracting machine output.
     */
    public static int insertIntoBoryaBag(
            net.donila.friend.entity.BoryaEntity borya, ItemStack stack, int requested, boolean simulate
    ) {
        if (borya == null || stack == null || stack.isEmpty() || requested < 1) return 0;
        int amount = Math.min(requested, stack.getCount());
        ItemStack remainder = stack.copyWithCount(amount);
        List<DeliveryDestination> destinations = createBagDestinations(borya);
        boolean usedSophisticatedBackpack = false;
        for (DeliveryDestination destination : destinations) {
            IItemHandler handler = destination.handler();
            for (int slot = 0; slot < handler.getSlots() && !remainder.isEmpty(); slot++) {
                int before = remainder.getCount();
                remainder = handler.insertItem(slot, remainder, simulate);
                if (destination.backpack() && remainder.getCount() < before) {
                    usedSophisticatedBackpack = true;
                }
            }
            if (remainder.isEmpty()) break;
        }
        int inserted = amount - remainder.getCount();
        if (!simulate && usedSophisticatedBackpack && inserted > 0
                && borya.level() instanceof ServerLevel serverLevel) {
            IntegrationManager.recordUse(serverLevel.getServer(), IntegrationManager.BACKPACKS);
            IntegrationManager.awardSkillExperience(
                    serverLevel.getServer(), IntegrationManager.BACKPACKS, "capacity", 1);
            IntegrationManager.awardSkillExperience(
                    serverLevel.getServer(), IntegrationManager.BACKPACKS, "logistics", 2);
        }
        return inserted;
    }

    private static int countItems(List<DeliveryDestination> destinations, Item requestedItem) {
        long total = 0L;
        for (DeliveryDestination destination : destinations) {
            IItemHandler handler = destination.handler();
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                ItemStack stack = handler.getStackInSlot(slot);
                if (!stack.isEmpty() && stack.is(requestedItem)) {
                    total += stack.getCount();
                    if (total >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
                }
            }
        }
        return (int) total;
    }

    private static void addBackpackDestinations(
            ItemStack backpack,
            Class<?> wrapperClass,
            Method fromStack,
            List<DeliveryDestination> destinations,
            Set<java.util.UUID> visited,
            int depth
    ) throws ReflectiveOperationException {
        if (backpack.isEmpty() || depth >= 4) return;
        Object wrapper = fromStack.invoke(null, backpack);
        if (wrapper == null) return;

        try {
            Object uuidValue = wrapperClass.getMethod("getContentsUuid").invoke(wrapper);
            java.util.UUID contentsId = BackpackContentsIdentity.from(uuidValue);
            if (contentsId != null && !visited.add(contentsId)) return;
        } catch (NoSuchMethodException ignored) {
            // Older versions may not expose storage UUIDs; the depth cap remains.
        }

        Object rawHandler = wrapperClass.getMethod("getInventoryHandler").invoke(wrapper);
        if (!(rawHandler instanceof IItemHandler handler)) return;
        destinations.add(new DeliveryDestination(handler, true));

        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack nested = handler.getStackInSlot(slot);
            if (isSophisticatedBackpack(nested)) {
                addBackpackDestinations(nested, wrapperClass, fromStack, destinations, visited, depth + 1);
            }
        }
    }

    private static boolean isSophisticatedBackpack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return itemId != null
                && ModCompat.SOPHISTICATED_BACKPACKS.equals(itemId.getNamespace())
                && itemId.getPath().contains("backpack");
    }

    private record Extraction(IItemHandler handler, int slot, int amount) {
    }

    private record ExtractedItem(IItemHandler handler, int slot, ItemStack stack) {
    }

    /**
     * Adapts the original McFriend Container bag to NeoForge's item-handler
     * contract. Simulation is side-effect free; extraction is disabled because
     * this adapter is used only as a destination for Create deliveries.
     */
    private static final class ContainerItemHandler implements IItemHandler {
        private final Container container;

        private ContainerItemHandler(Container container) {
            this.container = container;
        }

        @Override
        public int getSlots() {
            return container.getContainerSize();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slot >= 0 && slot < getSlots() ? container.getItem(slot) : ItemStack.EMPTY;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (stack.isEmpty() || slot < 0 || slot >= getSlots() || !container.canPlaceItem(slot, stack)) {
                return stack;
            }

            ItemStack existing = container.getItem(slot);
            if (!existing.isEmpty() && !ItemStack.isSameItemSameComponents(existing, stack)) {
                return stack;
            }

            int limit = Math.min(container.getMaxStackSize(), stack.getMaxStackSize());
            int current = existing.isEmpty() ? 0 : existing.getCount();
            int accepted = Math.min(stack.getCount(), Math.max(0, limit - current));
            if (accepted <= 0) return stack;

            if (!simulate) {
                ItemStack updated = existing.isEmpty() ? stack.copy() : existing.copy();
                if (existing.isEmpty()) updated.setCount(accepted);
                else updated.grow(accepted);
                container.setItem(slot, updated);
                container.setChanged();
            }

            if (accepted == stack.getCount()) return ItemStack.EMPTY;
            ItemStack remainder = stack.copy();
            remainder.shrink(accepted);
            return remainder;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return ItemStack.EMPTY;
        }

        @Override
        public int getSlotLimit(int slot) {
            return container.getMaxStackSize();
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot >= 0 && slot < getSlots() && container.canPlaceItem(slot, stack);
        }
    }

    private static StorageSnapshot scanNearbyVaults(ServerLevel level, BlockPos center, ServerPlayer viewer) {
        Map<String, Integer> common = new java.util.TreeMap<>();
        Map<String, Integer> protectedRare = new java.util.TreeMap<>();
        Set<BlockPos> controllers = new java.util.HashSet<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int inspected = 0;
        for (int x = center.getX() - STATION_RADIUS; x <= center.getX() + STATION_RADIUS; x++) {
            for (int y = Math.max(level.getMinBuildHeight(), center.getY() - STATION_VERTICAL_RANGE);
                 y <= Math.min(level.getMaxBuildHeight() - 1, center.getY() + STATION_VERTICAL_RANGE); y++) {
                for (int z = center.getZ() - STATION_RADIUS; z <= center.getZ() + STATION_RADIUS; z++) {
                    cursor.set(x, y, z);
                    if (!level.isLoaded(cursor)) continue;
                    ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(cursor).getBlock());
                    if (blockId == null || !"create".equals(blockId.getNamespace())
                            || !"item_vault".equals(blockId.getPath())) continue;
                    BlockPos pos = cursor.immutable();
                    // Do not reveal storage contents through the tablet or commands
                    // unless the requesting player may interact with this vault.
                    if (!viewer.mayInteract(level, pos)) continue;
                    var blockEntity = level.getBlockEntity(pos);
                    if (blockEntity == null) continue;
                    BlockPos controller = pos;
                    try {
                        Object rawController = blockEntity.getClass().getMethod("getController").invoke(blockEntity);
                        if (rawController instanceof BlockPos controllerPos) controller = controllerPos;
                    } catch (ReflectiveOperationException | LinkageError ignored) {
                        // Older Create builds may expose only the local vault inventory.
                    }
                    if (!level.isLoaded(controller) || !viewer.mayInteract(level, controller)) continue;
                    IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, controller, null);
                    // Some Create builds expose the combined handler on the controller,
                    // while others expose it from the scanned vault part. Try the local
                    // part before giving up, then de-duplicate only after a handler exists.
                    if (handler == null && !controller.equals(pos)) {
                        handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
                    }
                    if (handler == null || !controllers.add(controller)) continue;
                    inspected++;
                    for (int slot = 0; slot < handler.getSlots(); slot++) {
                        ItemStack stack = handler.getStackInSlot(slot);
                        if (stack.isEmpty()) continue;
                        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
                        if (itemId == null) continue;
                        String key = itemId.toString();
                        Map<String, Integer> target = isProtectedRare(itemId.getPath()) ? protectedRare : common;
                        target.merge(key, stack.getCount(), Integer::sum);
                    }
                }
            }
        }
        List<StorageItem> rows = common.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry::getKey))
                .limit(12).map(e -> new StorageItem(e.getKey(), e.getValue(), false)).toList();
        List<StorageItem> rareRows = protectedRare.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry::getKey))
                .limit(12).map(e -> new StorageItem(e.getKey(), e.getValue(), true)).toList();
        List<StorageItem> all = new ArrayList<>(rows);
        all.addAll(rareRows);
        // Reading a real Create vault is the first successful interaction with
        // this integration. Do not mark it as used merely because Create is installed.
        if (inspected > 0 && level.getServer() != null) {
            IntegrationManager.recordUse(level.getServer(), IntegrationManager.CREATE);
        }
        return new StorageSnapshot(true, all, inspected,
                inspected == 0 ? "Рядом не найдено доступных хранилищ Create." : "");
    }

    private static boolean isProtectedRare(String path) {
        return path.contains("diamond") || path.contains("emerald") || path.contains("netherite")
                || path.contains("ancient_debris") || path.contains("echo_shard")
                || path.contains("amethyst_shard") || path.contains("dragon_egg")
                || path.contains("nether_star") || path.contains("elytra");
    }

    private record CachedStorage(long gameTime, StorageSnapshot snapshot) {
    }

    private record CachedSnapshot(long gameTime, Snapshot snapshot) {
    }

    public record StorageItem(String itemId, int count, boolean protectedRare) {
        public StorageItem {
            itemId = itemId == null ? "" : itemId;
            count = Math.max(0, count);
        }
    }

    public record StorageSnapshot(boolean available, List<StorageItem> items, int vaults, String message) {
        public StorageSnapshot {
            items = items == null ? List.of() : List.copyOf(items);
            vaults = Math.max(0, vaults);
            message = message == null ? "" : message;
        }
    }

    private static boolean isCreateRecipeSerializer(Object recipe, String expectedPath) {
        if (!(recipe instanceof Recipe<?> vanillaRecipe)) return false;
        ResourceLocation serializerId = BuiltInRegistries.RECIPE_SERIALIZER.getKey(vanillaRecipe.getSerializer());
        return serializerId != null && "create".equals(serializerId.getNamespace())
                && expectedPath.equals(serializerId.getPath());
    }

    private static List<ItemStack> catalogOutputStacks(
            Object recipe, boolean processing, boolean sequencedAssembly
    ) throws ReflectiveOperationException {
        if (processing) {
            Object raw = recipe.getClass().getMethod("getRollableResultsAsItemStacks").invoke(recipe);
            if (raw instanceof List<?> list) {
                return list.stream().filter(ItemStack.class::isInstance).map(ItemStack.class::cast).toList();
            }
            return List.of();
        }
        if (sequencedAssembly) {
            Object raw = recipe.getClass().getField("resultPool").get(recipe);
            if (!(raw instanceof List<?> pool)) return List.of();
            List<ItemStack> stacks = new ArrayList<>();
            for (Object entry : pool) {
                Object stack = entry.getClass().getMethod("getStack").invoke(entry);
                if (stack instanceof ItemStack item && !item.isEmpty()) stacks.add(item);
            }
            return List.copyOf(stacks);
        }
        if (recipe instanceof Recipe<?> vanillaRecipe) {
            ItemStack result = vanillaRecipe.getResultItem(null);
            return result.isEmpty() ? List.of() : List.of(result);
        }
        return List.of();
    }

    private static String describeCreateInputs(Object recipe, boolean sequencedAssembly)
            throws ReflectiveOperationException {
        if (!sequencedAssembly) return describeInputs(recipe);
        Object rawIngredient = recipe.getClass().getMethod("getIngredient").invoke(recipe);
        if (!(rawIngredient instanceof Ingredient ingredient)) return "Входы недоступны";
        ItemStack[] alternatives = ingredient.getItems();
        if (alternatives.length == 0) return "Неизвестный вход";
        List<String> names = new ArrayList<>();
        for (int i = 0; i < Math.min(3, alternatives.length); i++) {
            names.add(alternatives[i].getHoverName().getString());
        }
        String text = String.join(" или ", names);
        if (alternatives.length > 3) text += " …";
        return trim(text, 100);
    }

    private static String describeCreateOutputs(Object recipe, boolean processing, boolean sequencedAssembly)
            throws ReflectiveOperationException {
        if (processing) {
            Object outputs = recipe.getClass().getMethod("getRollableResultsAsItemStacks").invoke(recipe);
            return describeOutputs(outputs);
        }
        if (sequencedAssembly) {
            Object rawPool = recipe.getClass().getField("resultPool").get(recipe);
            if (!(rawPool instanceof List<?> pool)) return "Выход не указан";
            List<ItemStack> stacks = new ArrayList<>();
            for (Object entry : pool) {
                Object stack = entry.getClass().getMethod("getStack").invoke(entry);
                if (stack instanceof ItemStack item && !item.isEmpty()) stacks.add(item);
            }
            return describeOutputs(stacks);
        }
        if (recipe instanceof Recipe<?> vanillaRecipe) {
            ItemStack result = vanillaRecipe.getResultItem(null);
            return describeOutputs(List.of(result));
        }
        return "Выход не указан";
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

    /**
     * Reads optional fluid outputs from Create processing recipes. Reflection keeps
     * the base mod independent from Create and tolerates minor API name changes.
     */
    private static String describeFluidOutputs(Object recipe) {
        if (recipe == null) return "";
        Object rawResults = null;
        for (String methodName : List.of("getFluidResults", "getFluidOutputs")) {
            try {
                rawResults = recipe.getClass().getMethod(methodName).invoke(recipe);
                if (rawResults instanceof List<?>) break;
            } catch (ReflectiveOperationException ignored) {
                // Try the next known API shape.
            }
        }
        if (!(rawResults instanceof List<?> results) || results.isEmpty()) return "";
        List<String> descriptions = new ArrayList<>();
        for (Object rawResult : results) {
            if (!(rawResult instanceof net.neoforged.neoforge.fluids.FluidStack stack)
                    || stack.isEmpty()) continue;
            ResourceLocation id = BuiltInRegistries.FLUID.getKey(stack.getFluid());
            if (id != null) descriptions.add(id + " " + stack.getAmount() + " мБ");
        }
        return String.join(", ", descriptions);
    }

    /**
     * Describes Create fluid ingredients without linking Create classes at load time.
     * Unknown API shapes are reported as unavailable rather than guessed.
     */
    private static String describeFluidInputs(Object rawInputs) {
        if (!(rawInputs instanceof List<?> inputs) || inputs.isEmpty()) return "";
        List<String> descriptions = new ArrayList<>();
        for (Object ingredient : inputs) {
            if (ingredient == null) continue;
            try {
                Object rawAmount = null;
                for (String methodName : List.of("getRequiredAmount", "getAmount")) {
                    try {
                        rawAmount = ingredient.getClass().getMethod(methodName).invoke(ingredient);
                        if (rawAmount instanceof Number) break;
                    } catch (ReflectiveOperationException ignored) {
                        // Try the next known API shape.
                    }
                }
                Object rawStacks = null;
                for (String methodName : List.of("getMatchingFluidStacks", "getMatchingFluids")) {
                    try {
                        rawStacks = ingredient.getClass().getMethod(methodName).invoke(ingredient);
                        if (rawStacks instanceof List<?>) break;
                    } catch (ReflectiveOperationException ignored) {
                        // Try the next known API shape.
                    }
                }
                if (!(rawAmount instanceof Number amount) || !(rawStacks instanceof List<?> stacks)
                        || stacks.isEmpty()) {
                    descriptions.add("жидкость (состав API недоступен)");
                    continue;
                }
                List<String> alternatives = new ArrayList<>();
                for (Object rawStack : stacks) {
                    if (!(rawStack instanceof net.neoforged.neoforge.fluids.FluidStack stack)
                            || stack.isEmpty()) continue;
                    ResourceLocation id = BuiltInRegistries.FLUID.getKey(stack.getFluid());
                    if (id != null) alternatives.add(id.toString());
                    if (alternatives.size() >= 3) break;
                }
                String fluidNames = alternatives.isEmpty()
                        ? "неизвестная жидкость" : String.join(" или ", alternatives);
                descriptions.add(fluidNames + " " + amount.intValue() + " мБ");
            } catch (LinkageError | RuntimeException error) {
                descriptions.add("жидкость (не удалось прочитать)");
            }
        }
        return descriptions.isEmpty() ? "" : "жидкости: " + String.join(", ", descriptions);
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
            case "mechanical_crafting" -> "Механический крафт";
            case "sequenced_assembly" -> "Последовательная сборка";
            case "conversion" -> "Преобразование";
            case "toolbox_dyeing" -> "Окрашивание инструментального ящика";
            case "item_copying" -> "Копирование предмета";
            default -> path;
        };
    }

    /**
     * Finds known Create machines and process components in a small radius.
     * Only already-loaded positions are inspected; this method never forces
     * chunk loads or changes the world.
     */
    private static StationScan scanStations(ServerLevel level, BlockPos center) {
        if (center == null) {
            return new StationScan(0, List.of());
        }

        List<StationHit> hits = new ArrayList<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minY = Math.max(level.getMinBuildHeight(), center.getY() - STATION_VERTICAL_RANGE);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, center.getY() + STATION_VERTICAL_RANGE);

        for (int x = center.getX() - STATION_RADIUS; x <= center.getX() + STATION_RADIUS; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = center.getZ() - STATION_RADIUS; z <= center.getZ() + STATION_RADIUS; z++) {
                    cursor.set(x, y, z);
                    if (!level.isLoaded(cursor)) {
                        continue;
                    }

                    BlockState state = level.getBlockState(cursor);
                    if (state.isAir()) {
                        continue;
                    }
                    ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());
                    if (!"create".equals(blockId.getNamespace())) {
                        continue;
                    }

                    StationDefinition definition = STATIONS.get(blockId.getPath());
                    if (definition == null) {
                        continue;
                    }
                    // A nearby, loaded Create workstation is a real encounter:
                    // unlock the Create branch in this world without granting
                    // experience merely for opening the production screen.
                    if (level.getServer() != null) {
                        IntegrationManager.recordEncounterForBlock(level.getServer(), state);
                    }
                    BlockPos foundPos = cursor.immutable();
                    long dx = (long) foundPos.getX() - center.getX();
                    long dy = (long) foundPos.getY() - center.getY();
                    long dz = (long) foundPos.getZ() - center.getZ();
                    hits.add(new StationHit(
                            definition.name(),
                            definition.role(),
                            foundPos.getX(),
                            foundPos.getY(),
                            foundPos.getZ(),
                            dx * dx + dy * dy + dz * dz
                    ));
                }
            }
        }

        hits.sort(Comparator.comparingLong(StationHit::distanceSquared));
        List<StationView> rows = hits.stream()
                .limit(6)
                .map(hit -> new StationView(
                        hit.name(),
                        hit.role(),
                        hit.x(),
                        hit.y(),
                        hit.z(),
                        stationStatus(level, new BlockPos(hit.x(), hit.y(), hit.z()))
                ))
                .toList();
        return new StationScan(hits.size(), rows);
    }

    /**
     * Reports real processing state for Create's press, mixer and millstone.
     * Other kinetic stations report rotation only. Reflection keeps Create
     * optional for users who install the base mod without it.
     */
    private static String stationStatus(ServerLevel level, BlockPos pos) {
        var blockEntity = level.getBlockEntity(pos);
        if (blockEntity == null) return "Нет блока-объекта";
        try {
            ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
            String path = blockId == null ? "" : blockId.getPath();
            boolean createBlock = blockId != null && "create".equals(blockId.getNamespace());
            if (createBlock && "crushing_wheel_controller".equals(path)) {
                Object occupied = blockEntity.getClass().getMethod("hasEntity").invoke(blockEntity);
                if (Boolean.TRUE.equals(occupied)) return "Дробилка обрабатывает предмет";
            }

            Method getSpeed = blockEntity.getClass().getMethod("getSpeed");
            Object rawSpeed = getSpeed.invoke(blockEntity);
            if (!(rawSpeed instanceof Number speed)) return "Состояние не определяется";
            boolean rotating = Math.abs(speed.doubleValue()) > 0.001;

            if (createBlock && "mechanical_crafter".equals(path)) {
                String phase = String.valueOf(readDeclaredField(blockEntity, "phase"));
                Object inventory = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
                boolean occupied = countItemsInHandler(inventory) > 0;
                return CreateStationStatusRules.mechanicalCrafter(phase, occupied);
            } else if (createBlock && "encased_fan".equals(path)) {
                Object airCurrent = blockEntity.getClass().getField("airCurrent").get(blockEntity);
                float maxDistance = ((Number) airCurrent.getClass().getField("maxDistance")
                        .get(airCurrent)).floatValue();
                Object processingType = null;
                if (rotating && maxDistance > 0.0f) {
                    Method getTypeAt = airCurrent.getClass().getMethod("getTypeAt", float.class);
                    for (float offset = 0.5f; offset <= maxDistance; offset += 0.5f) {
                        processingType = getTypeAt.invoke(airCurrent, offset);
                        if (processingType != null) break;
                    }
                }
                return CreateStationStatusRules.fan(
                        processingType == null ? "" : processingType.getClass().getSimpleName(),
                        maxDistance, rotating);
            } else if (createBlock && "mechanical_saw".equals(path)) {
                Object inventory = blockEntity.getClass().getField("inventory").get(blockEntity);
                float remainingTime = ((Number) inventory.getClass().getField("remainingTime")
                        .get(inventory)).floatValue();
                boolean appliedRecipe = inventory.getClass().getField("appliedRecipe").getBoolean(inventory);
                int inputCount = countItemsInHandlerRange(inventory, 0, 1);
                int outputCount = countItemsInHandlerRange(inventory, 1, Integer.MAX_VALUE);
                return CreateStationStatusRules.saw(
                        remainingTime, appliedRecipe, inputCount, outputCount, rotating);
            } else if (createBlock && "deployer".equals(path)) {
                String state = String.valueOf(readDeclaredField(blockEntity, "state"));
                String mode = String.valueOf(readDeclaredField(blockEntity, "mode"));
                boolean redstoneLocked = Boolean.TRUE.equals(readDeclaredField(blockEntity, "redstoneLocked"));
                Object inventory = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
                int pendingItems = inventory == null ? 0
                        : countItemsInHandlerRange(inventory, 0,
                        Math.max(0, ((Number) inventory.getClass().getMethod("getSlots").invoke(inventory)).intValue() - 1));
                return CreateStationStatusRules.deployer(
                        state, mode, redstoneLocked, rotating, pendingItems);
            } else if (createBlock && "mechanical_press".equals(path)) {
                Object behaviour = blockEntity.getClass().getField("pressingBehaviour").get(blockEntity);
                boolean running = behaviour != null
                        && behaviour.getClass().getField("running").getBoolean(behaviour);
                if (running) return rotating
                        ? "Пресс выполняет операцию" : "Пресс остановлен во время операции";
            } else if (createBlock && "mechanical_mixer".equals(path)) {
                boolean running = blockEntity.getClass().getField("running").getBoolean(blockEntity);
                if (running) return rotating
                        ? "Миксер выполняет операцию" : "Миксер остановлен во время операции";
            } else if (createBlock && "millstone".equals(path)) {
                int timer = blockEntity.getClass().getField("timer").getInt(blockEntity);
                Object input = blockEntity.getClass().getField("inputInv").get(blockEntity);
                Object output = blockEntity.getClass().getField("outputInv").get(blockEntity);
                int inputCount = countItemsInHandler(input);
                int outputCount = countItemsInHandler(output);
                if (timer > 0) return rotating
                        ? "Мельница обрабатывает предметы (вход: " + inputCount + ", выход: " + outputCount + ")"
                        : "Мельница ожидает вращения (вход: " + inputCount + ")";
                if (outputCount > 0) return "Готовый результат ожидает выгрузки: " + outputCount + " предметов";
                if (inputCount > 0) return rotating
                        ? "Мельница готовит обработку: " + inputCount + " предметов"
                        : "Предметы ожидают запуска мельницы: " + inputCount;
            }
            return rotating ? "Есть вращение" : "Нет вращения";
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            // Non-kinetic components and incompatible Create versions fall back safely.
        }
        return "Состояние не определяется";
    }

    private static int countItemsInHandler(Object handler) throws ReflectiveOperationException {
        return countItemsInHandlerRange(handler, 0, Integer.MAX_VALUE);
    }

    private static int countItemsInHandlerRange(
            Object handler, int firstSlot, int endSlotExclusive
    ) throws ReflectiveOperationException {
        if (handler == null) return 0;
        Method getSlots = handler.getClass().getMethod("getSlots");
        Method getStackInSlot = handler.getClass().getMethod("getStackInSlot", int.class);
        Object rawSlots = getSlots.invoke(handler);
        if (!(rawSlots instanceof Number slots)) return 0;
        int total = 0;
        int limit = Math.min(slots.intValue(), Math.max(firstSlot, endSlotExclusive));
        for (int slot = Math.max(0, firstSlot); slot < limit; slot++) {
            Object stack = getStackInSlot.invoke(handler, slot);
            if (stack instanceof ItemStack item && !item.isEmpty()) total += item.getCount();
        }
        return total;
    }

    private static Object readDeclaredField(Object instance, String name) throws ReflectiveOperationException {
        if (instance == null) throw new NoSuchFieldException(name);
        for (Class<?> type = instance.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(instance);
            } catch (NoSuchFieldException ignored) {
                // Check the next class in the hierarchy.
            }
        }
        throw new NoSuchFieldException(name);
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

    public record StationView(String name, String role, int x, int y, int z, String status) {
        public StationView {
            name = name == null ? "" : name;
            role = role == null ? "" : role;
            status = status == null ? "Состояние неизвестно" : status;
        }

        public String coordinates() {
            return x + " " + y + " " + z;
        }
    }

    private record StationDefinition(String name, String role) {
    }

    private record StationHit(String name, String role, int x, int y, int z, long distanceSquared) {
    }

    private record StationScan(int total, List<StationView> stations) {
        private StationScan {
            total = Math.max(0, total);
            stations = stations == null ? List.of() : List.copyOf(stations);
        }
    }

    public record Snapshot(
            boolean installed,
            boolean available,
            int totalRecipes,
            int activeTypes,
            List<RecipeView> recipes,
            String message,
            int stationCount,
            List<StationView> stations
    ) {
        public Snapshot {
            totalRecipes = Math.max(0, totalRecipes);
            activeTypes = Math.max(0, activeTypes);
            recipes = recipes == null ? List.of() : List.copyOf(recipes);
            message = message == null ? "" : message;
            stationCount = Math.max(0, stationCount);
            stations = stations == null ? List.of() : List.copyOf(stations);
        }
    }
}
