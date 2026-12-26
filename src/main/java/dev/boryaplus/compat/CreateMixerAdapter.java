package dev.boryaplus.compat;

import dev.boryaplus.data.BoryaWorldData;
import dev.boryaplus.resource.ResourceMonitor;
import net.donila.friend.entity.BoryaEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Safe solid-ingredient bridge to Create's native Basin/Mechanical Mixer processing. */
public final class CreateMixerAdapter {
    private static final ResourceLocation BASIN_ID =
            ResourceLocation.fromNamespaceAndPath("create", "basin");
    private static final ResourceLocation MIXER_ID =
            ResourceLocation.fromNamespaceAndPath("create", "mechanical_mixer");
    private static final ResourceLocation PRESS_ID =
            ResourceLocation.fromNamespaceAndPath("create", "mechanical_press");
    private static final int SEARCH_RADIUS = 12;
    private static final int VERTICAL_RANGE = 6;
    private static final int INPUT_SLOTS = 9;
    private static final int OUTPUT_START = 9;

    private CreateMixerAdapter() {
    }

    public static FeedResult feedNearestMixer(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya,
            int bagSlot, int requestedAmount
    ) {
        return feedNearestMixer(level, requester, borya, bagSlot, requestedAmount, null);
    }

    public static FeedResult feedNearestMixer(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya,
            int bagSlot, int requestedAmount, String requiredOutputId
    ) {
        if (!ModCompat.isLoaded(ModCompat.CREATE)) {
            return new FeedResult(false, 0, BlockPos.ZERO, "Create не установлен.");
        }
        if (level == null || requester == null || borya == null
                || requester.serverLevel() != level || borya.level() != level
                || !BoryaWorldData.get(level.getServer()).canSubmitOrders(requester.getUUID())
                || bagSlot < 0 || requestedAmount < 1
                || !borya.isAlive() || borya.isSleeping() || borya.вОбмороке()) {
            return new FeedResult(false, 0, BlockPos.ZERO,
                    "Некорректный запрос или Боря сейчас не может работать.");
        }

        BlockPos basinPos = findNearestMixerBasin(level, borya.blockPosition(), requester);
        if (basinPos == null) {
            return new FeedResult(false, 0, BlockPos.ZERO, "Рядом нет доступного Basin с механическим миксером.");
        }
        if (borya.distanceToSqr(basinPos.getX() + 0.5, basinPos.getY() + 0.5, basinPos.getZ() + 0.5) > 64.0
                || requester.distanceToSqr(basinPos.getX() + 0.5, basinPos.getY() + 0.5, basinPos.getZ() + 0.5) > 64.0) {
            return new FeedResult(false, 0, basinPos, "Боря и заказчик должны находиться не дальше 8 блоков от Basin.");
        }
        BlockPos mixerPos = basinPos.above(2);
        if (!requester.mayInteract(level, basinPos) || !requester.mayInteract(level, mixerPos)) {
            return new FeedResult(false, 0, basinPos, "Нет разрешения работать с Basin или механическим миксером.");
        }

        Object basin = level.getBlockEntity(basinPos);
        Object mixer = level.getBlockEntity(mixerPos);
        if (basin == null || mixer == null || !isMixerRunning(mixer)
                || !hasEmptyBasinOutputBuffer(basin) || !hasDownwardOutput(level, basinPos)) {
            return new FeedResult(false, 0, basinPos,
                    "Миксер должен вращаться, а Basin должен выводить результат вниз.");
        }

        IItemHandler items = level.getCapability(Capabilities.ItemHandler.BLOCK, basinPos, null);
        IFluidHandler fluids = level.getCapability(Capabilities.FluidHandler.BLOCK, basinPos, null);
        if (items == null || items.getSlots() < 18 || fluids == null) {
            return new FeedResult(false, 0, basinPos, "Не удалось получить штатные хранилища Basin.");
        }
        for (int slot = 0; slot < items.getSlots(); slot++) {
            if (!items.getStackInSlot(slot).isEmpty()) {
                return new FeedResult(false, 0, basinPos,
                        "Basin должен быть пустым, чтобы Боря не забрал чужие ингредиенты или результат.");
            }
        }
        for (int tank = 0; tank < fluids.getTanks(); tank++) {
            if (!fluids.getFluidInTank(tank).isEmpty()) {
                return new FeedResult(false, 0, basinPos,
                        "Для безопасного задания все резервуары Basin должны быть пустыми.");
            }
        }

        BoryaWorldData data = BoryaWorldData.get(level.getServer());
        String dimensionId = level.dimension().location().toString();
        boolean activeAtBasin = data.getCreateMixerJobs().stream().anyMatch(job -> job.isOpen()
                && job.dimensionId().equals(dimensionId)
                && job.x() == basinPos.getX() && job.y() == basinPos.getY() && job.z() == basinPos.getZ());
        if (activeAtBasin) return new FeedResult(false, 0, basinPos, "У этого миксера уже отслеживается другое задание.");
        if (!data.canAddCreateMixerJobs(1)) {
            return new FeedResult(false, 0, basinPos, "В очереди недостаточно места для отслеживания результата.");
        }

        Container bag = borya.bag();
        if (bagSlot >= bag.getContainerSize()) return new FeedResult(false, 0, basinPos, "Такого слота в мешке Бори нет.");
        ItemStack stored = bag.getItem(bagSlot);
        if (stored.isEmpty()) return new FeedResult(false, 0, basinPos, "Выбранный слот мешка пуст.");

        int amount = Math.min(requestedAmount, Math.min(64, stored.getCount()));
        ItemStack offered = stored.copyWithCount(amount);
        MillingOutput recipeOutput;
        try {
            recipeOutput = resolveDeterministicMixingOutput(level, offered, requiredOutputId, null);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return new FeedResult(false, 0, basinPos,
                    "Не удалось безопасно проверить рецепт миксера (" + error.getClass().getSimpleName() + ").");
        }
        if (recipeOutput == null || !hasOutputCapacity(items, recipeOutput, amount)) {
            return new FeedResult(false, 0, basinPos,
                    "Рецепт содержит неоднозначные или негарантированные выходы либо результат не помещается в Basin.");
        }
        String primaryOutputId = requiredOutputId == null
                ? recipeOutput.countsPerBatch().keySet().iterator().next() : requiredOutputId;

        ItemStack simulated = items.insertItem(0, offered.copy(), true);
        if (!simulated.isEmpty()) {
            return new FeedResult(false, 0, basinPos, "Basin не принимает весь стек. Мешок Бори не изменён.");
        }
        ItemStack current = bag.getItem(bagSlot);
        if (current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stored) || current.getCount() < amount) {
            return new FeedResult(false, 0, basinPos, "Содержимое мешка изменилось во время проверки.");
        }

        ItemStack remainder = items.insertItem(0, offered.copy(), false);
        int inserted = amount - remainder.getCount();
        if (inserted <= 0) {
            return new FeedResult(false, 0, basinPos, "Basin не принял предметы. Мешок Бори не изменён.");
        }

        boolean recipeMatches;
        try {
            recipeMatches = nativeBasinRecipeMatches(basin, level, offered, primaryOutputId);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            recipeMatches = false;
        }
        if (!recipeMatches) {
            ItemStack returned = items.extractItem(0, inserted, false);
            if (returned.getCount() == inserted) {
                return new FeedResult(false, 0, basinPos,
                        "Штатная проверка Basin отклонила рецепт. Все предметы возвращены в мешок.");
            }
            int leftInBasin = inserted - returned.getCount();
            if (leftInBasin > 0) {
                BoryaWorldData.CreateMixerJob attentionJob = data.addCreateMixerJob(
                        requester.getUUID(), dimensionId, basinPos.getX(), basinPos.getY(), basinPos.getZ(),
                        List.of(new BoryaWorldData.CreateMixerIngredient(
                                BuiltInRegistries.ITEM.getKey(offered.getItem()).toString(), leftInBasin)),
                        primaryOutputId, leftInBasin, recipeOutput.countsPerBatch(), level.getGameTime());
                if (attentionJob != null) data.flagCreateMixerJobNeedsAttention(attentionJob.id(),
                        "Проверка Basin отклонила рецепт, но не все входы удалось вернуть. Проверь Basin вручную.");
                ItemStack toBag = current.copy();
                toBag.shrink(leftInBasin);
                bag.setItem(bagSlot, toBag.isEmpty() ? ItemStack.EMPTY : toBag);
                bag.setChanged();
            }
            return new FeedResult(false, leftInBasin, basinPos,
                    "Штатная проверка Basin отклонила рецепт. Проверь оставшийся вход вручную.");
        }

        BoryaWorldData.CreateMixerJob job = data.addCreateMixerJob(
                requester.getUUID(), dimensionId, basinPos.getX(), basinPos.getY(), basinPos.getZ(),
                List.of(new BoryaWorldData.CreateMixerIngredient(
                        BuiltInRegistries.ITEM.getKey(offered.getItem()).toString(), inserted)),
                primaryOutputId, inserted, recipeOutput.countsPerBatch(), level.getGameTime());
        if (job == null) {
            ItemStack returned = items.extractItem(0, inserted, false);
            if (returned.getCount() == inserted) {
                return new FeedResult(false, 0, basinPos, "Не удалось зарегистрировать задание; вход возвращён в мешок.");
            }
            int leftInBasin = inserted - returned.getCount();
            ItemStack toBag = current.copy();
            toBag.shrink(leftInBasin);
            bag.setItem(bagSlot, toBag.isEmpty() ? ItemStack.EMPTY : toBag);
            bag.setChanged();
            return new FeedResult(false, leftInBasin, basinPos,
                    "Не удалось зарегистрировать задание. Оставшийся вход Basin требует ручной проверки.");
        }

        ItemStack remainingBag = current.copy();
        remainingBag.shrink(inserted);
        bag.setItem(bagSlot, remainingBag.isEmpty() ? ItemStack.EMPTY : remainingBag);
        bag.setChanged();
        IntegrationManager.recordUse(level.getServer(), IntegrationManager.CREATE);
        IntegrationManager.awardSkillExperience(level.getServer(), IntegrationManager.CREATE, "mechanisms", 1);
        return new FeedResult(true, inserted, basinPos,
                "Боря подал " + inserted + " предмет(ов) в Basin. Результат будет отслеживаться и собран в его мешок.",
                job.id());
    }

    private static MillingOutput resolveDeterministicMixingOutput(
            ServerLevel level, ItemStack input, String requiredOutputId, String requiredRecipeId
    ) throws ReflectiveOperationException {
        ClassLoader loader = CreateMixerAdapter.class.getClassLoader();
        Class<?> allTypesClass = Class.forName("com.simibubi.create.AllRecipeTypes", false, loader);
        Object mixingType = allTypesClass.getField("MIXING").get(null);
        Object rawType = allTypesClass.getMethod("getType").invoke(mixingType);
        if (!(rawType instanceof RecipeType<?> recipeType)) return null;
        Method getAllRecipes = RecipeManager.class.getMethod("getAllRecipesFor", RecipeType.class);
        Object rawRecipes = getAllRecipes.invoke(level.getRecipeManager(), recipeType);
        if (!(rawRecipes instanceof List<?> recipes)) return null;

        MillingOutput match = null;
        int matches = 0;
        for (Object rawHolder : recipes) {
            if (!(rawHolder instanceof RecipeHolder<?> holder)
                    || (requiredRecipeId != null && !requiredRecipeId.equals(holder.id().toString()))) continue;
            Object recipe = holder.value();
            if (!(recipe instanceof Recipe<?> typedRecipe) || typedRecipe.getIngredients().size() != 1
                    || !typedRecipe.getIngredients().getFirst().test(input)) continue;
            MillingOutput candidate = readGuaranteedOutputs(recipe, List.of(input));
            if (candidate == null || (requiredOutputId != null
                    && !candidate.countsPerBatch().containsKey(requiredOutputId))) continue;
            match = candidate;
            matches++;
        }
        return matches == 1 ? match : null;
    }

    private static boolean nativeBasinRecipeMatches(
            Object basin, ServerLevel level, ItemStack input, String requiredOutputId
    ) throws ReflectiveOperationException {
        ClassLoader loader = CreateMixerAdapter.class.getClassLoader();
        Class<?> basinClass = Class.forName(
                "com.simibubi.create.content.processing.basin.BasinBlockEntity", false, loader);
        Class<?> basinRecipeClass = Class.forName(
                "com.simibubi.create.content.processing.basin.BasinRecipe", false, loader);
        Method match = basinRecipeClass.getMethod("match", basinClass, Recipe.class);
        MillingOutput expected = resolveDeterministicMixingOutput(level, input, requiredOutputId, null);
        if (expected == null) return false;

        Class<?> allTypesClass = Class.forName("com.simibubi.create.AllRecipeTypes", false, loader);
        Object mixingType = allTypesClass.getField("MIXING").get(null);
        Object rawType = allTypesClass.getMethod("getType").invoke(mixingType);
        Object rawRecipes = RecipeManager.class.getMethod("getAllRecipesFor", RecipeType.class)
                .invoke(level.getRecipeManager(), rawType);
        if (!(rawRecipes instanceof List<?> recipes)) return false;
        for (Object rawHolder : recipes) {
            if (!(rawHolder instanceof RecipeHolder<?> holder)) continue;
            Object recipe = holder.value();
            if (!(recipe instanceof Recipe<?> typedRecipe) || typedRecipe.getIngredients().size() != 1
                    || !typedRecipe.getIngredients().getFirst().test(input)) continue;
            MillingOutput candidate = readGuaranteedOutputs(recipe, List.of(input));
            if (candidate != null && candidate.countsPerBatch().equals(expected.countsPerBatch())) {
                return Boolean.TRUE.equals(match.invoke(null, basin, recipe));
            }
        }
        return false;
    }

    private static boolean nativeBasinRecipeMatches(
            Object basin, ServerLevel level, List<ItemStack> inputs,
            String requiredOutputId, String requiredRecipeId
    ) throws ReflectiveOperationException {
        ClassLoader loader = CreateMixerAdapter.class.getClassLoader();
        Class<?> basinClass = Class.forName(
                "com.simibubi.create.content.processing.basin.BasinBlockEntity", false, loader);
        Class<?> basinRecipeClass = Class.forName(
                "com.simibubi.create.content.processing.basin.BasinRecipe", false, loader);
        Method match = basinRecipeClass.getMethod("match", basinClass, Recipe.class);
        MillingOutput expected = resolveDeterministicMixingOutput(level, inputs, requiredOutputId, requiredRecipeId);
        if (expected == null) return false;

        Class<?> allTypesClass = Class.forName("com.simibubi.create.AllRecipeTypes", false, loader);
        Object mixingType = allTypesClass.getField("MIXING").get(null);
        Object rawType = allTypesClass.getMethod("getType").invoke(mixingType);
        Object rawRecipes = RecipeManager.class.getMethod("getAllRecipesFor", RecipeType.class)
                .invoke(level.getRecipeManager(), rawType);
        if (!(rawRecipes instanceof List<?> recipes)) return false;
        for (Object rawHolder : recipes) {
            if (!(rawHolder instanceof RecipeHolder<?> holder)
                    || (requiredRecipeId != null && !requiredRecipeId.equals(holder.id().toString()))) continue;
            Object recipe = holder.value();
            if (!(recipe instanceof Recipe<?> typedRecipe)
                    || !matchesMixerIngredientMultiset(typedRecipe.getIngredients(), inputs)) continue;
            MillingOutput candidate = readGuaranteedOutputs(recipe, inputs);
            if (candidate != null && candidate.countsPerBatch().equals(expected.countsPerBatch())) {
                return Boolean.TRUE.equals(match.invoke(null, basin, recipe));
            }
        }
        return false;
    }

    private static Object getBasinRecipeType(String processorType)
            throws ReflectiveOperationException {
        ClassLoader loader = CreateMixerAdapter.class.getClassLoader();
        Class<?> allTypesClass = Class.forName("com.simibubi.create.AllRecipeTypes", false, loader);
        String fieldName = "COMPACTING".equals(processorType) ? "COMPACTING" : "MIXING";
        Object recipeType = allTypesClass.getField(fieldName).get(null);
        return allTypesClass.getMethod("getType").invoke(recipeType);
    }

    private static MillingOutput resolveDeterministicBasinOutput(
            ServerLevel level, List<ItemStack> inputs, String requiredOutputId,
            String requiredRecipeId, String processorType
    ) throws ReflectiveOperationException {
        if (inputs == null || inputs.isEmpty() || inputs.size() > INPUT_SLOTS) return null;
        Object rawType = getBasinRecipeType(processorType);
        if (!(rawType instanceof RecipeType<?> recipeType)) return null;
        Object rawRecipes = RecipeManager.class.getMethod("getAllRecipesFor", RecipeType.class)
                .invoke(level.getRecipeManager(), recipeType);
        if (!(rawRecipes instanceof List<?> recipes)) return null;
        MillingOutput match = null;
        int matches = 0;
        for (Object rawHolder : recipes) {
            if (!(rawHolder instanceof RecipeHolder<?> holder)
                    || (requiredRecipeId != null && !requiredRecipeId.equals(holder.id().toString()))) continue;
            Object recipe = holder.value();
            if (!(recipe instanceof Recipe<?> typedRecipe)
                    || !matchesMixerIngredientMultiset(typedRecipe.getIngredients(), inputs)) continue;
            MillingOutput candidate = readGuaranteedOutputs(recipe, inputs);
            if (candidate == null || (requiredOutputId != null
                    && !candidate.countsPerBatch().containsKey(requiredOutputId))) continue;
            match = candidate;
            matches++;
        }
        return matches == 1 ? match : null;
    }

    private static boolean nativeBasinRecipeMatches(
            Object basin, ServerLevel level, List<ItemStack> inputs,
            String requiredOutputId, String requiredRecipeId, String processorType
    ) throws ReflectiveOperationException {
        ClassLoader loader = CreateMixerAdapter.class.getClassLoader();
        Class<?> basinClass = Class.forName(
                "com.simibubi.create.content.processing.basin.BasinBlockEntity", false, loader);
        Class<?> basinRecipeClass = Class.forName(
                "com.simibubi.create.content.processing.basin.BasinRecipe", false, loader);
        Method match = basinRecipeClass.getMethod("match", basinClass, Recipe.class);
        MillingOutput expected = resolveDeterministicBasinOutput(
                level, inputs, requiredOutputId, requiredRecipeId, processorType);
        if (expected == null) return false;

        Object rawType = getBasinRecipeType(processorType);
        if (!(rawType instanceof RecipeType<?> recipeType)) return false;
        Object rawRecipes = RecipeManager.class.getMethod("getAllRecipesFor", RecipeType.class)
                .invoke(level.getRecipeManager(), recipeType);
        if (!(rawRecipes instanceof List<?> recipes)) return false;
        for (Object rawHolder : recipes) {
            if (!(rawHolder instanceof RecipeHolder<?> holder)
                    || (requiredRecipeId != null && !requiredRecipeId.equals(holder.id().toString()))) continue;
            Object recipe = holder.value();
            if (!(recipe instanceof Recipe<?> typedRecipe)
                    || !matchesMixerIngredientMultiset(typedRecipe.getIngredients(), inputs)) continue;
            MillingOutput candidate = readGuaranteedOutputs(recipe, inputs);
            if (candidate != null && candidate.countsPerBatch().equals(expected.countsPerBatch())) {
                return Boolean.TRUE.equals(match.invoke(null, basin, recipe));
            }
        }
        return false;
    }

    private static MillingOutput readGuaranteedOutputs(Object recipe, List<ItemStack> inputs)
            throws ReflectiveOperationException {
        Object rawFluids = recipe.getClass().getMethod("getFluidIngredients").invoke(recipe);
        if (rawFluids instanceof List<?> fluidList && !fluidList.isEmpty()) return null;
        Object rawFluidOutputs = recipe.getClass().getMethod("getFluidResults").invoke(recipe);
        if (rawFluidOutputs instanceof List<?> fluidResults && !fluidResults.isEmpty()) return null;
        if (inputs == null || inputs.isEmpty()
                || inputs.stream().anyMatch(input -> input == null || input.isEmpty()
                || !input.getCraftingRemainingItem().isEmpty())) return null;

        Object rawOutputs = recipe.getClass().getMethod("getRollableResults").invoke(recipe);
        if (!(rawOutputs instanceof List<?> outputs) || outputs.isEmpty() || outputs.size() > 9) return null;
        java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        java.util.Map<String, Integer> maxStackSizes = new java.util.LinkedHashMap<>();
        for (Object processingOutput : outputs) {
            float chance = ((Number) processingOutput.getClass().getMethod("getChance")
                    .invoke(processingOutput)).floatValue();
            ItemStack output = (ItemStack) processingOutput.getClass().getMethod("getStack")
                    .invoke(processingOutput);
            ResourceLocation outputId = output.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(output.getItem());
            if (!Float.isFinite(chance) || chance < 1.0f || outputId == null
                    || inputs.stream().anyMatch(input ->
                    outputId.equals(BuiltInRegistries.ITEM.getKey(input.getItem())))
                    || output.getCount() < 1 || output.getCount() > 64) return null;
            try {
                counts.merge(outputId.toString(), output.getCount(), Math::addExact);
            } catch (ArithmeticException overflow) {
                return null;
            }
            maxStackSizes.put(outputId.toString(), output.getMaxStackSize());
        }
        if (counts.isEmpty() || counts.size() > 9
                || counts.values().stream().anyMatch(count -> count < 1 || count > 64)) return null;
        return new MillingOutput(Map.copyOf(counts), Map.copyOf(maxStackSizes));
    }

    private static boolean hasOutputCapacity(IItemHandler items, MillingOutput output, int batches) {
        if (items == null || output == null || batches < 1) return false;
        long requiredSlots = 0L;
        for (var entry : output.countsPerBatch().entrySet()) {
            int stackLimit = Math.min(output.maxStackSizes().getOrDefault(entry.getKey(), 0),
                    minimumOutputSlotLimit(items));
            if (stackLimit < 1) return false;
            long total = (long) batches * entry.getValue();
            requiredSlots += (total + stackLimit - 1L) / stackLimit;
        }
        return requiredSlots <= items.getSlots() - OUTPUT_START;
    }

    private static int minimumOutputSlotLimit(IItemHandler items) {
        int limit = Integer.MAX_VALUE;
        for (int slot = OUTPUT_START; slot < items.getSlots(); slot++) {
            limit = Math.min(limit, items.getSlotLimit(slot));
        }
        return limit == Integer.MAX_VALUE ? 0 : limit;
    }

    private static boolean hasEmptyBasinOutputBuffer(Object basin) {
        if (basin == null) return false;
        try {
            return Boolean.TRUE.equals(basin.getClass().getMethod("canContinueProcessing").invoke(basin));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return false;
        }
    }

    private static boolean hasDownwardOutput(ServerLevel level, BlockPos basinPos) {
        try {
            BlockState state = level.getBlockState(basinPos);
            Class<?> basinBlock = Class.forName(
                    "com.simibubi.create.content.processing.basin.BasinBlock", false,
                    CreateMixerAdapter.class.getClassLoader());
            Object property = basinBlock.getField("FACING").get(null);
            Object direction = BlockState.class.getMethod("getValue", Property.class).invoke(state, property);
            if (direction != net.minecraft.core.Direction.DOWN) return false;

            // With FACING=DOWN Create keeps item outputs in the Basin output inventory.
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return false;
        }
    }

    private static boolean isMixerRunning(Object mixer) {
        if (mixer == null) return false;
        try {
            float speed = Math.abs(((Number) mixer.getClass().getMethod("getSpeed").invoke(mixer)).floatValue());
            boolean speedRequirement = Boolean.TRUE.equals(
                    mixer.getClass().getMethod("isSpeedRequirementFulfilled").invoke(mixer));
            return speed > 0.001f && speedRequirement;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return false;
        }
    }

    private static BlockPos findNearestMixerBasin(ServerLevel level, BlockPos center, ServerPlayer requester) {
        return findNearestBasinProcessorBasin(level, center, requester, "MIXER");
    }

    private static BlockPos findNearestBasinProcessorBasin(
            ServerLevel level, BlockPos center, ServerPlayer requester, String processorType
    ) {
        ResourceLocation requiredBlock = "COMPACTING".equals(processorType) ? PRESS_ID : MIXER_ID;
        BlockPos nearest = null;
        long nearestDistance = Long.MAX_VALUE;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = center.getX() - SEARCH_RADIUS; x <= center.getX() + SEARCH_RADIUS; x++) {
            for (int y = Math.max(level.getMinBuildHeight(), center.getY() - VERTICAL_RANGE);
                 y <= Math.min(level.getMaxBuildHeight() - 1, center.getY() + VERTICAL_RANGE); y++) {
                for (int z = center.getZ() - SEARCH_RADIUS; z <= center.getZ() + SEARCH_RADIUS; z++) {
                    cursor.set(x, y, z);
                    if (!level.isLoaded(cursor) || !requester.mayInteract(level, cursor)
                            || !BASIN_ID.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(cursor).getBlock()))) continue;
                    BlockPos processorPos = cursor.above(2);
                    if (!level.isLoaded(processorPos) || !requester.mayInteract(level, processorPos)
                            || !requiredBlock.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(processorPos).getBlock()))
                            || level.getBlockEntity(cursor) == null || level.getBlockEntity(processorPos) == null
                            || !hasDownwardOutput(level, cursor)) continue;
                    long dx = (long) cursor.getX() - center.getX();
                    long dy = (long) cursor.getY() - center.getY();
                    long dz = (long) cursor.getZ() - center.getZ();
                    long distance = dx * dx + dy * dy + dz * dz;
                    if (distance < nearestDistance) { nearest = cursor.immutable(); nearestDistance = distance; }
                }
            }
        }
        return nearest;
    }

    public static void tickJobs(MinecraftServer server, BoryaWorldData data) {
        BoryaEntity borya = ResourceMonitor.findBorya(server);
        for (BoryaWorldData.CreateMixerJob job : data.getCreateMixerJobs()) {
            if (!job.isOpen()) continue;
            ResourceLocation dimension = ResourceLocation.tryParse(job.dimensionId());
            if (dimension == null) continue;
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
            if (level == null) continue;
            BlockPos pos = new BlockPos(job.x(), job.y(), job.z());
            if (!level.isLoaded(pos) || !level.isLoaded(pos.above(2))) continue;
            ResourceLocation expectedProcessorId = "COMPACTING".equals(job.processorType()) ? PRESS_ID : MIXER_ID;
            if (!BASIN_ID.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()))
                    || !expectedProcessorId.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos.above(2)).getBlock()))
                    || !hasDownwardOutput(level, pos)) {
                flagJob(server, data, job, borya,
                        "Basin или связанный механизм Create был перемещён/изменён. Автосбор остановлен.");
                continue;
            }
            Object basinEntity = level.getBlockEntity(pos);
            if (!hasEmptyBasinOutputBuffer(basinEntity)) {
                flagJob(server, data, job, borya, "Внутренний буфер Basin содержит неучтённый выход.");
                continue;
            }
            IItemHandler items = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
            IFluidHandler fluids = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null);
            if (items == null || items.getSlots() < 18 || fluids == null) {
                flagJob(server, data, job, borya, "Не удалось получить штатные хранилища Basin.");
                continue;
            }
            boolean unexpectedFluid = false;
            for (int tank = 0; tank < fluids.getTanks(); tank++) {
                if (!fluids.getFluidInTank(tank).isEmpty()) { unexpectedFluid = true; break; }
            }
            if (unexpectedFluid) {
                flagJob(server, data, job, borya,
                        "В резервуарах Basin появился неучтённый флюид. Автосбор остановлен.");
                continue;
            }
            boolean badInput = false;
            boolean inputEmpty = true;
            List<BoryaWorldData.CreateMixerIngredient> expectedIngredients = job.ingredients();
            for (int slot = 0; slot < INPUT_SLOTS; slot++) {
                ItemStack stack = items.getStackInSlot(slot);
                if (stack.isEmpty()) continue;
                inputEmpty = false;
                if (slot >= expectedIngredients.size()) { badInput = true; break; }
                BoryaWorldData.CreateMixerIngredient expectedIngredient = expectedIngredients.get(slot);
                String actualId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                if (!expectedIngredient.itemId().equals(actualId)
                        || stack.getCount() > expectedIngredient.amount()) { badInput = true; break; }
            }
            if (badInput) {
                flagJob(server, data, job, borya, "Входные слоты Basin изменились посторонними предметами.");
                continue;
            }

            int outputCount = 0;
            boolean badOutput = false;
            Map<String, Integer> observedOutputs = new java.util.LinkedHashMap<>();
            for (int slot = OUTPUT_START; slot < items.getSlots(); slot++) {
                ItemStack stack = items.getStackInSlot(slot);
                if (stack.isEmpty()) continue;
                String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                Map<String, Integer> updated = dev.boryaplus.data.CreateMultiOutputRules.addObserved(
                        observedOutputs, itemId, stack.getCount());
                if (updated == null) { badOutput = true; break; }
                observedOutputs = updated;
                outputCount += stack.getCount();
            }
            Map<String, Integer> allObservedOutputs = new java.util.LinkedHashMap<>(job.collectedOutputs());
            for (var entry : observedOutputs.entrySet()) {
                Map<String, Integer> updated = dev.boryaplus.data.CreateMultiOutputRules.addObserved(
                        allObservedOutputs, entry.getKey(), entry.getValue());
                if (updated == null) { badOutput = true; break; }
                allObservedOutputs = updated;
            }
            if (badOutput || !dev.boryaplus.data.CreateMultiOutputRules.isWithinExpected(
                    job.expectedOutputs(), allObservedOutputs)) {
                flagJob(server, data, job, borya, "В выходных слотах Basin найден посторонний или лишний результат.");
                continue;
            }

            Object processor = level.getBlockEntity(pos.above(2));
            boolean processorStateValid;
            boolean processorRunning;
            int processorRunningTicks;
            boolean processorSpeedRequirement;
            if ("COMPACTING".equals(job.processorType())) {
                BasinProcessorState state = readBasinPressState(processor);
                processorStateValid = state.valid();
                processorRunning = state.running();
                processorRunningTicks = state.runningTicks();
                processorSpeedRequirement = state.speedRequirement() && state.speed() > 0.001f;
            } else {
                MixerState state = readMixerState(processor);
                processorStateValid = state.valid();
                processorRunning = state.running();
                processorRunningTicks = state.runningTicks();
                processorSpeedRequirement = state.speedRequirement();
            }
            if (!processorStateValid) {
                if (level.getGameTime() - job.createdAt() >= 600L)
                    flagJob(server, data, job, borya, "Не удалось проверить состояние механизма Basin Create.");
                continue;
            }
            if (inputEmpty || outputCount > 0) data.markCreateMixerJobRunning(job.id());

            ServerPlayer requester = server.getPlayerList().getPlayer(job.requesterId());
            boolean requesterCanAccess = requester != null && requester.serverLevel() == level
                    && data.canSubmitOrders(job.requesterId())
                    && requester.mayInteract(level, pos) && requester.mayInteract(level, pos.above(2));
            boolean boryaNearby = requesterCanAccess && borya != null && borya.level() == level
                    && borya.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
            if (boryaNearby && outputCount > 0 && !processorRunning) {
                Map<String, Integer> collectedOutputs = new java.util.LinkedHashMap<>(job.collectedOutputs());
                for (int slot = OUTPUT_START; slot < items.getSlots(); slot++) {
                    ItemStack stack = items.getStackInSlot(slot);
                    if (stack.isEmpty()) continue;
                    String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                    int remainingExpected = Math.max(0,
                            job.expectedOutputs().getOrDefault(itemId, 0)
                                    - collectedOutputs.getOrDefault(itemId, 0));
                    if (remainingExpected <= 0) continue;
                    int desired = Math.min(stack.getCount(), remainingExpected);
                    int fit = CreateRecipeCatalog.insertIntoBoryaBag(borya, stack, desired, true);
                    if (fit <= 0) {
                        if (data.updateCreateMixerJobNotice(job.id(), "Результат миксера готов, но мешок Бори заполнен.")
                                && boryaNearby) borya.bubble().сказать("Мешок заполнен. Освободи место для результата миксера.");
                        break;
                    }
                    ItemStack extracted = items.extractItem(slot, fit, false);
                    if (extracted.isEmpty()) continue;
                    int inserted = CreateRecipeCatalog.insertIntoBoryaBag(borya, extracted, extracted.getCount(), false);
                    if (inserted > 0) {
                        data.recordCreateMixerOutputCollected(job.id(), itemId, inserted);
                        Map<String, Integer> updated = dev.boryaplus.data.CreateMultiOutputRules.addObserved(
                                collectedOutputs, itemId, inserted);
                        if (updated != null) collectedOutputs = updated;
                    }
                    if (inserted < extracted.getCount()) {
                        ItemStack remainder = extracted.copy(); remainder.shrink(inserted);
                        level.addFreshEntity(new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 1.0,
                                pos.getZ() + 0.5, remainder));
                        flagJob(server, data, job, borya, "Часть результата не поместилась в мешок и оставлена рядом с Basin.");
                        break;
                    }
                    outputCount -= inserted;
                }
            }

            if (inputEmpty && !processorRunning && processorRunningTicks == 0
                    && job.outputsComplete()) {
                if (data.completeCreateMixerJob(job.id())) {
                    IntegrationManager.awardSkillExperience(server, IntegrationManager.CREATE, "mechanisms", 1);
                    long completedPlanId = data.completeCreateProductionPlanForMixerJob(job.id());
                    IntegrationManager.awardSkillExperience(
                            server, IntegrationManager.CREATE, "processing", 3);
                    if (completedPlanId > 0 && data.getCreateProductionPlans().stream()
                            .anyMatch(plan -> plan.id() == completedPlanId
                                    && "COMPLETED".equals(plan.status()))) {
                        IntegrationManager.awardSkillExperience(
                                server, IntegrationManager.CREATE, "automation", 5);
                    }
                    if (requester != null) requester.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                            completedPlanId > 0
                                    ? "План Create #" + completedPlanId + " выполнен: результат миксера собран в мешок Бори."
                                    : "Задание миксера #" + job.id() + " выполнено: результат собран в мешок Бори."));
                    if (boryaNearby) borya.bubble().сказать("Забрал готовый результат из миксера.");
                }
            } else if (inputEmpty && !processorRunning
                    && outputCount + job.collectedOutputCount() < job.expectedOutputTotalCount()
                    && level.getGameTime() - job.createdAt() >= 600L) {
                flagJob(server, data, job, borya, "Вход Basin исчез, но ожидаемый результат не найден полностью.");
            } else if (!inputEmpty && !processorSpeedRequirement
                    && level.getGameTime() - job.createdAt() >= 600L) {
                flagJob(server, data, job, borya, "Механизм Basin потерял требуемую скорость. Проверь привод.");
            } else if (!inputEmpty && !processorRunning && "PENDING".equals(job.status())
                    && level.getGameTime() - job.createdAt() >= 600L) {
                flagJob(server, data, job, borya, "Механизм Basin не начал штатную обработку. Проверь привод и рецепт.");
            } else if (!inputEmpty && processorRunning && level.getGameTime() - job.createdAt() >= 24000L) {
                flagJob(server, data, job, borya, "Цикл обработки Basin выполняется слишком долго. Проверь механизм.");
            }
        }
    }

    public static FeedResult feedNearestMixer(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya,
            List<BagIngredient> offeredIngredients, int batches,
            String requiredOutputId, String requiredRecipeId
    ) {
        return feedNearestBasinProcessor(level, requester, borya, offeredIngredients, batches,
                requiredOutputId, requiredRecipeId, "MIXER");
    }

    public static FeedResult feedNearestCompactingPress(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya,
            List<BagIngredient> offeredIngredients, int batches,
            String requiredOutputId, String requiredRecipeId
    ) {
        return feedNearestBasinProcessor(level, requester, borya, offeredIngredients, batches,
                requiredOutputId, requiredRecipeId, "COMPACTING");
    }

    private static FeedResult feedNearestBasinProcessor(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya,
            List<BagIngredient> offeredIngredients, int batches,
            String requiredOutputId, String requiredRecipeId, String processorType
    ) {
        if (!ModCompat.isLoaded(ModCompat.CREATE))
            return new FeedResult(false, 0, BlockPos.ZERO, "Create не установлен.");
        if (level == null || requester == null || borya == null || offeredIngredients == null
                || offeredIngredients.isEmpty() || offeredIngredients.size() > INPUT_SLOTS
                || batches < 1 || batches > 64 || requester.serverLevel() != level || borya.level() != level
                || !borya.isAlive() || borya.isSleeping() || borya.вОбмороке()
                || !BoryaWorldData.get(level.getServer()).canSubmitOrders(requester.getUUID()))
            return new FeedResult(false, 0, BlockPos.ZERO, "Некорректный запрос или Боря сейчас не может работать.");

        BlockPos basinPos = findNearestBasinProcessorBasin(level, borya.blockPosition(), requester, processorType);
        if (basinPos == null) return new FeedResult(false, 0, BlockPos.ZERO,
                "Рядом нет доступного Basin с подходящим механизмом Create.");
        if (borya.distanceToSqr(basinPos.getX() + .5, basinPos.getY() + .5, basinPos.getZ() + .5) > 64.0
                || requester.distanceToSqr(basinPos.getX() + .5, basinPos.getY() + .5, basinPos.getZ() + .5) > 64.0)
            return new FeedResult(false, 0, basinPos, "Боря и заказчик должны находиться не дальше 8 блоков от Basin.");
        BlockPos processorPos = basinPos.above(2);
        if (!requester.mayInteract(level, basinPos) || !requester.mayInteract(level, processorPos))
            return new FeedResult(false, 0, basinPos, "Нет разрешения работать с Basin или механизмом Create.");

        Object basin = level.getBlockEntity(basinPos);
        Object processor = level.getBlockEntity(processorPos);
        if (basin == null || processor == null || !isBasinProcessorReady(processor, processorType)
                || !hasEmptyBasinOutputBuffer(basin) || !hasDownwardOutput(level, basinPos))
            return new FeedResult(false, 0, basinPos, "Механизм Create должен вращаться, а Basin выводить результат вниз.");
        IItemHandler items = level.getCapability(Capabilities.ItemHandler.BLOCK, basinPos, null);
        IFluidHandler fluids = level.getCapability(Capabilities.FluidHandler.BLOCK, basinPos, null);
        if (items == null || items.getSlots() < 18 || fluids == null)
            return new FeedResult(false, 0, basinPos, "Не удалось получить штатные хранилища Basin.");
        for (int slot = 0; slot < items.getSlots(); slot++)
            if (!items.getStackInSlot(slot).isEmpty())
                return new FeedResult(false, 0, basinPos, "Basin должен быть пустым перед новым заданием.");
        for (int tank = 0; tank < fluids.getTanks(); tank++)
            if (!fluids.getFluidInTank(tank).isEmpty())
                return new FeedResult(false, 0, basinPos, "Для безопасного задания резервуары Basin должны быть пустыми.");

        BoryaWorldData data = BoryaWorldData.get(level.getServer());
        String dimensionId = level.dimension().location().toString();
        boolean activeAtBasin = data.getCreateMixerJobs().stream().anyMatch(job -> job.isOpen()
                && job.dimensionId().equals(dimensionId) && job.x() == basinPos.getX()
                && job.y() == basinPos.getY() && job.z() == basinPos.getZ());
        if (activeAtBasin) return new FeedResult(false, 0, basinPos, "У этого миксера уже отслеживается другое задание.");
        if (!data.canAddCreateMixerJobs(1))
            return new FeedResult(false, 0, basinPos, "В очереди недостаточно места для отслеживания результата.");

        Container bag = borya.bag();
        List<ItemStack> stacks = new ArrayList<>();
        List<Integer> sourceBagSlots = new ArrayList<>();
        List<BoryaWorldData.CreateMixerIngredient> savedIngredients = new ArrayList<>();
        int totalInserted = 0;
        for (BagIngredient ingredient : offeredIngredients) {
            if (ingredient == null || ingredient.slot() < 0 || ingredient.slot() >= bag.getContainerSize()
                    || ingredient.amount() < 1 || ingredient.amount() > 64)
                return new FeedResult(false, 0, basinPos, "Некорректный слот или количество ингредиента.");
            ItemStack stored = bag.getItem(ingredient.slot());
            if (stored.isEmpty() || stored.getCount() < ingredient.amount()
                    || !ingredient.itemId().equals(BuiltInRegistries.ITEM.getKey(stored.getItem()).toString()))
                return new FeedResult(false, 0, basinPos, "В мешке Бори изменился один из ингредиентов.");
            ItemStack offered = stored.copyWithCount(ingredient.amount());
            for (ItemStack previous : stacks)
                if (ItemStack.isSameItemSameComponents(previous, offered))
                    return new FeedResult(false, 0, basinPos, "Один и тот же ингредиент должен быть объединён в один слот.");
            if (!items.insertItem(stacks.size(), offered.copy(), true).isEmpty())
                return new FeedResult(false, 0, basinPos, "Basin не принимает один из ингредиентов целиком.");
            stacks.add(offered);
            sourceBagSlots.add(ingredient.slot());
            savedIngredients.add(new BoryaWorldData.CreateMixerIngredient(ingredient.itemId(), ingredient.amount()));
            totalInserted += ingredient.amount();
        }

        MillingOutput recipeOutput;
        try {
            recipeOutput = resolveDeterministicBasinOutput(
                    level, stacks, requiredOutputId, requiredRecipeId, processorType);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return new FeedResult(false, 0, basinPos,
                    "Не удалось безопасно проверить рецепт миксера (" + error.getClass().getSimpleName() + ").");
        }
        if (recipeOutput == null || !hasOutputCapacity(items, recipeOutput, batches))
            return new FeedResult(false, 0, basinPos,
                    "Рецепт миксера неоднозначен, содержит негарантированные выходы или не помещается в Basin.");
        String primaryOutputId = requiredOutputId == null
                ? recipeOutput.countsPerBatch().keySet().iterator().next() : requiredOutputId;

        List<Integer> insertedBySlot = new ArrayList<>();
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack remainder = items.insertItem(i, stacks.get(i).copy(), false);
            int inserted = stacks.get(i).getCount() - remainder.getCount();
            insertedBySlot.add(inserted);
            if (inserted != stacks.get(i).getCount()) {
                boolean restored = rollbackMixerInputs(level, borya, bag, items, stacks, sourceBagSlots, insertedBySlot);
                return new FeedResult(false, 0, basinPos, restored
                        ? "Basin не принял весь набор ингредиентов; предметы возвращены в мешок."
                        : "Basin принял только часть набора. Возвращённые предметы учтены, остаток во входе вычтен из мешка. Проверь Basin вручную.");
            }
        }

        boolean recipeMatches;
        try {
            recipeMatches = nativeBasinRecipeMatches(
                    basin, level, stacks, requiredOutputId, requiredRecipeId, processorType);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            recipeMatches = false;
        }
        if (!recipeMatches) {
            List<Integer> insertedCounts = stacks.stream().map(ItemStack::getCount).toList();
            boolean restored = rollbackMixerInputs(level, borya, bag, items, stacks, sourceBagSlots, insertedCounts);
            return new FeedResult(false, 0, basinPos, restored
                    ? "Штатная проверка Basin отклонила рецепт; все ингредиенты возвращены в мешок."
                    : "Basin отклонил рецепт. Возвращённые предметы учтены, остаток во входе вычтен из мешка. Проверь Basin вручную.");
        }

        BoryaWorldData.CreateMixerJob job = data.addCreateMixerJob(
                requester.getUUID(), dimensionId, basinPos.getX(), basinPos.getY(), basinPos.getZ(),
                savedIngredients, primaryOutputId, batches, recipeOutput.countsPerBatch(),
                processorType, level.getGameTime());
        if (job == null) {
            List<Integer> insertedCounts = stacks.stream().map(ItemStack::getCount).toList();
            boolean restored = rollbackMixerInputs(level, borya, bag, items, stacks, sourceBagSlots, insertedCounts);
            return new FeedResult(false, 0, basinPos, restored
                    ? "Не удалось зарегистрировать задание; ингредиенты возвращены в мешок."
                    : "Не удалось зарегистрировать задание. Возвращённые предметы учтены, остаток во входе вычтен из мешка. Проверь Basin вручную.");
        }

        for (BagIngredient ingredient : offeredIngredients) {
            ItemStack current = bag.getItem(ingredient.slot()).copy();
            current.shrink(ingredient.amount());
            bag.setItem(ingredient.slot(), current.isEmpty() ? ItemStack.EMPTY : current);
        }
        bag.setChanged();
        IntegrationManager.recordUse(level.getServer(), IntegrationManager.CREATE);
        IntegrationManager.awardSkillExperience(level.getServer(), IntegrationManager.CREATE, "mechanisms", 1);
        return new FeedResult(true, totalInserted, basinPos,
                "Боря подал " + savedIngredients.size() + " видов ингредиентов в Basin для "
                        + ("COMPACTING".equals(processorType) ? "компактирования прессом" : "смешивания миксером")
                        + ". Результат будет отслеживаться.",
                job.id());
    }

    /**
     * Reconciles a failed multi-input insertion without duplicating or deleting items.
     * Extracted stacks go back into Borya's bag (or are dropped beside him if it is full).
     * Any input that remains inside the Basin is deducted from the original bag slot.
     */
    private static boolean rollbackMixerInputs(
            ServerLevel level, BoryaEntity borya, Container bag, IItemHandler basin,
            List<ItemStack> offeredStacks, List<Integer> sourceBagSlots, List<Integer> insertedCounts
    ) {
        boolean fullyRestored = true;
        for (int slot = 0; slot < offeredStacks.size(); slot++) {
            ItemStack offered = offeredStacks.get(slot);
            int inserted = slot < insertedCounts.size() ? insertedCounts.get(slot) : 0;
            if (inserted > 0) {
                // Remove the full inserted amount from the source bag before restoring
                // what extraction actually returned. Any unextracted remainder stays
                // accounted for as material inside the Basin.
                int bagSlot = slot < sourceBagSlots.size() ? sourceBagSlots.get(slot) : -1;
                if (bagSlot < 0) {
                    fullyRestored = false;
                } else {
                    ItemStack original = bag.getItem(bagSlot).copy();
                    int accounted = Math.min(inserted, original.getCount());
                    original.shrink(accounted);
                    bag.setItem(bagSlot, original.isEmpty() ? ItemStack.EMPTY : original);
                    if (accounted != inserted) fullyRestored = false;
                }

                ItemStack extracted = basin.extractItem(slot, inserted, false);
                if (!extracted.isEmpty()) {
                    int returnedToBag = CreateRecipeCatalog.insertIntoBoryaBag(
                            borya, extracted, extracted.getCount(), false);
                    extracted.shrink(returnedToBag);
                    if (!extracted.isEmpty()) {
                        ItemEntity drop = new ItemEntity(level,
                                borya.getX(), borya.getY() + 0.5, borya.getZ(), extracted);
                        drop.setPickUpDelay(10);
                        level.addFreshEntity(drop);
                        fullyRestored = false;
                    }
                }
            }

            ItemStack remaining = basin.getStackInSlot(slot);
            if (!remaining.isEmpty() && ItemStack.isSameItemSameComponents(remaining, offered)) {
                fullyRestored = false;
            }
        }
        bag.setChanged();
        return fullyRestored;
    }

    public record BagIngredient(int slot, String itemId, int amount) {
        public BagIngredient {
            itemId = itemId == null ? "" : itemId;
        }
    }

    private static MillingOutput resolveDeterministicMixingOutput(
            ServerLevel level, List<ItemStack> inputs, String requiredOutputId, String requiredRecipeId
    ) throws ReflectiveOperationException {
        ClassLoader loader = CreateMixerAdapter.class.getClassLoader();
        Class<?> allTypesClass = Class.forName("com.simibubi.create.AllRecipeTypes", false, loader);
        Object mixingType = allTypesClass.getField("MIXING").get(null);
        Object rawType = allTypesClass.getMethod("getType").invoke(mixingType);
        if (!(rawType instanceof RecipeType<?> recipeType)) return null;
        Object rawRecipes = RecipeManager.class.getMethod("getAllRecipesFor", RecipeType.class)
                .invoke(level.getRecipeManager(), recipeType);
        if (!(rawRecipes instanceof List<?> recipes)) return null;
        MillingOutput match = null;
        int matches = 0;
        for (Object rawHolder : recipes) {
            if (!(rawHolder instanceof RecipeHolder<?> holder)
                    || (requiredRecipeId != null && !requiredRecipeId.equals(holder.id().toString()))) continue;
            Object recipe = holder.value();
            if (!(recipe instanceof Recipe<?> typedRecipe)
                    || !matchesMixerIngredientMultiset(typedRecipe.getIngredients(), inputs)) continue;
            MillingOutput candidate = readGuaranteedOutputs(recipe, inputs);
            if (candidate == null || (requiredOutputId != null
                    && !candidate.countsPerBatch().containsKey(requiredOutputId))) continue;
            match = candidate;
            matches++;
        }
        return matches == 1 ? match : null;
    }

    /**
     * Verifies the complete multiset of Basin inputs, including repeated
     * ingredients and batch counts. A simple "every ingredient matches some
     * stack" check incorrectly accepted recipes such as A+A+B when only A+B
     * had been supplied.
     */
    private static boolean matchesMixerIngredientMultiset(
            List<net.minecraft.world.item.crafting.Ingredient> ingredients, List<ItemStack> inputs
    ) {
        if (ingredients == null || inputs == null || ingredients.isEmpty() || inputs.isEmpty()
                || ingredients.size() > 9 || inputs.size() > INPUT_SLOTS) return false;
        long totalInputCount = 0L;
        for (ItemStack input : inputs) {
            if (input == null || input.isEmpty()) return false;
            totalInputCount += input.getCount();
        }
        if (totalInputCount < ingredients.size() || totalInputCount % ingredients.size() != 0) return false;
        long batchCount = totalInputCount / ingredients.size();
        if (batchCount < 1L || batchCount > 64L) return false;
        int batches = (int) batchCount;

        int[] capacities = new int[inputs.size()];
        long capacityTotal = 0L;
        for (int i = 0; i < inputs.size(); i++) {
            if (inputs.get(i).getCount() % batches != 0) return false;
            capacities[i] = inputs.get(i).getCount() / batches;
            capacityTotal += capacities[i];
        }
        if (capacityTotal != ingredients.size()) return false;

        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < ingredients.size(); i++) order.add(i);
        order.sort(Comparator.comparingInt(index -> ingredients.get(index).getItems().length));
        return assignMixerIngredients(ingredients, inputs, order, capacities, 0);
    }

    private static boolean assignMixerIngredients(
            List<net.minecraft.world.item.crafting.Ingredient> ingredients,
            List<ItemStack> inputs, List<Integer> order, int[] capacities, int depth
    ) {
        if (depth == order.size()) {
            for (int capacity : capacities) if (capacity != 0) return false;
            return true;
        }
        var ingredient = ingredients.get(order.get(depth));
        for (int slot = 0; slot < inputs.size(); slot++) {
            if (capacities[slot] <= 0 || !ingredient.test(inputs.get(slot))) continue;
            capacities[slot]--;
            if (assignMixerIngredients(ingredients, inputs, order, capacities, depth + 1)) return true;
            capacities[slot]++;
        }
        return false;
    }

    private static boolean isBasinProcessorReady(Object processor, String processorType) {
        if ("COMPACTING".equals(processorType)) {
            BasinProcessorState state = readBasinPressState(processor);
            return state.valid() && state.speedRequirement() && !state.running();
        }
        MixerState state = readMixerState(processor);
        return state.valid() && state.speedRequirement() && !state.running();
    }

    private static BasinProcessorState readBasinPressState(Object press) {
        if (press == null) return BasinProcessorState.UNKNOWN;
        try {
            float speed = Math.abs(((Number) press.getClass().getMethod("getSpeed").invoke(press)).floatValue());
            boolean speedRequirement = Boolean.TRUE.equals(
                    press.getClass().getMethod("isSpeedRequirementFulfilled").invoke(press));
            Object behaviour = press.getClass().getMethod("getPressingBehaviour").invoke(press);
            if (behaviour == null) return BasinProcessorState.UNKNOWN;
            boolean running = behaviour.getClass().getField("running").getBoolean(behaviour);
            int runningTicks = behaviour.getClass().getField("runningTicks").getInt(behaviour);
            return new BasinProcessorState(true, running, runningTicks, speed, speedRequirement);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return BasinProcessorState.UNKNOWN;
        }
    }

    private static MixerState readMixerState(Object mixer) {
        if (mixer == null) return new MixerState(false, false, 0, false);
        try {
            boolean running = mixer.getClass().getField("running").getBoolean(mixer);
            int runningTicks = mixer.getClass().getField("runningTicks").getInt(mixer);
            boolean speedRequirement = Boolean.TRUE.equals(
                    mixer.getClass().getMethod("isSpeedRequirementFulfilled").invoke(mixer));
            return new MixerState(true, running, runningTicks, speedRequirement);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return new MixerState(false, false, 0, false);
        }
    }

    private static void flagJob(MinecraftServer server, BoryaWorldData data,
                                BoryaWorldData.CreateMixerJob job, BoryaEntity borya, String notice) {
        if (!data.flagCreateMixerJobNeedsAttention(job.id(), notice)) return;
        data.flagCreateProductionPlanForMixerJob(job.id(), notice);
        ServerPlayer requester = server.getPlayerList().getPlayer(job.requesterId());
        if (requester != null) requester.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                "Задание миксера #" + job.id() + ": " + notice));
        if (borya != null && borya.level() instanceof ServerLevel level
                && level.dimension().location().toString().equals(job.dimensionId()))
            borya.bubble().сказать(notice);
    }

    private record MillingOutput(Map<String, Integer> countsPerBatch,
                                 Map<String, Integer> maxStackSizes) {
        private MillingOutput {
            countsPerBatch = Map.copyOf(countsPerBatch);
            maxStackSizes = Map.copyOf(maxStackSizes);
        }
    }
    private record MixerState(boolean valid, boolean running, int runningTicks, boolean speedRequirement) { }
    private record BasinProcessorState(boolean valid, boolean running, int runningTicks,
                                       float speed, boolean speedRequirement) {
        private static final BasinProcessorState UNKNOWN =
                new BasinProcessorState(false, false, 0, 0.0f, false);
    }

    public record FeedResult(boolean success, int inserted, BlockPos basinPos, String message, long jobId) {
        public FeedResult(boolean success, int inserted, BlockPos basinPos, String message) {
            this(success, inserted, basinPos, message, 0L);
        }
        public FeedResult {
            inserted = Math.max(0, inserted); basinPos = basinPos == null ? BlockPos.ZERO : basinPos;
            message = message == null ? "" : message; jobId = Math.max(0L, jobId);
        }
    }
}
