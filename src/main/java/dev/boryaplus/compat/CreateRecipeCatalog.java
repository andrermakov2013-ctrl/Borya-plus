package dev.boryaplus.compat;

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
            Map.entry("deployer", new StationDefinition("Деплойер", "Станция")),
            Map.entry("encased_fan", new StationDefinition("Вентилятор", "Обработка")),
            Map.entry("basin", new StationDefinition("Бассейн", "Компонент")),
            Map.entry("depot", new StationDefinition("Депо", "Компонент")),
            Map.entry("item_drain", new StationDefinition("Слив предметов", "Компонент")),
            Map.entry("spout", new StationDefinition("Носик", "Компонент"))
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
                    if (!processingClass.isInstance(recipe)) continue;
                    Object rawOutputs = getOutputs.invoke(recipe);
                    if (!(rawOutputs instanceof List<?> outputs)) continue;
                    boolean matchesOutput = outputs.stream()
                            .filter(ItemStack.class::isInstance)
                            .map(ItemStack.class::cast)
                            .anyMatch(stack -> !stack.isEmpty()
                                    && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(outputId));
                    if (!matchesOutput) continue;
                    Object rawId = getId.invoke(constant);
                    int duration = ((Number) getDuration.invoke(recipe)).intValue();
                    Object heat = getHeat.invoke(recipe);
                    Object fluids = getFluids.invoke(recipe);
                    int fluidCount = fluids instanceof List<?> list ? list.size() : 0;
                    matches.add(new RecipeView(
                            categoryLabel(String.valueOf(rawId)),
                            holder.id().toString(),
                            describeInputs(recipe),
                            describeOutputs(rawOutputs),
                            duration + " тиков; нагрев: " + String.valueOf(heat)
                                    + "; жидкостных входов: " + fluidCount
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
     * Reads nearby Create item vaults through NeoForge's generic item-handler
     * capability. It never mutates inventories. Connected vault parts are
     * de-duplicated by their controller position, and rare materials are
     * reported separately as protected stock.
     */
    public static StorageSnapshot inspectNearbyVaults(ServerLevel level, BlockPos center) {
        if (!ModCompat.isLoaded(ModCompat.CREATE)) {
            return new StorageSnapshot(false, List.of(), 0, "Create не установлен.");
        }
        if (center == null) {
            return new StorageSnapshot(true, List.of(), 0, "Нет точки для поиска.");
        }
        long gameTime = level.getGameTime();
        String cacheKey = System.identityHashCode(level.getServer()) + "|" + level.dimension().location() + "|" + center.getX() + "|"
                + center.getY() + "|" + center.getZ();
        synchronized (VAULT_CACHE) {
            CachedStorage cached = VAULT_CACHE.get(cacheKey);
            if (cached != null && gameTime >= cached.gameTime()
                    && gameTime - cached.gameTime() < VAULT_CACHE_TTL_TICKS) {
                return cached.snapshot();
            }
        }
        StorageSnapshot snapshot = scanNearbyVaults(level, center);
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

    private static StorageSnapshot scanNearbyVaults(ServerLevel level, BlockPos center) {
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
                    var blockEntity = level.getBlockEntity(pos);
                    if (blockEntity == null) continue;
                    BlockPos controller = pos;
                    try {
                        Object rawController = blockEntity.getClass().getMethod("getController").invoke(blockEntity);
                        if (rawController instanceof BlockPos controllerPos) controller = controllerPos;
                    } catch (ReflectiveOperationException | LinkageError ignored) {
                        // Older Create builds may expose only the local vault inventory.
                    }
                    if (!level.isLoaded(controller)) continue;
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
                        hit.z()
                ))
                .toList();
        return new StationScan(hits.size(), rows);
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

    public record StationView(String name, String role, int x, int y, int z) {
        public StationView {
            name = name == null ? "" : name;
            role = role == null ? "" : role;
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
