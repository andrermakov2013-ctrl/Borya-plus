package dev.boryaplus.compat;

import dev.boryaplus.data.BoryaWorldData;
import net.donila.friend.entity.BoryaEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Optional Create mechanical-saw bridge.
 *
 * Cutting recipes can roll random results, so the adapter does not predict
 * outputs. It reserves one unambiguous native recipe, waits until Create has
 * applied it, persists the exact output stacks, and then collects those stacks.
 */
public final class CreateSawAdapter {
    private static final ResourceLocation SAW_ID =
            ResourceLocation.fromNamespaceAndPath("create", "mechanical_saw");
    private static final int SEARCH_RADIUS = 12;
    private static final int VERTICAL_RANGE = 6;
    private static final int OUTPUT_SLOTS = 31;
    private static final long START_GRACE_TICKS = 600L;
    private static final float HOLD_TIME = 20.0f;

    private CreateSawAdapter() {
    }

    public static FeedResult feedNearestSaw(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya,
            int bagSlot, int requestedAmount
    ) {
        return feedNearestSaw(level, requester, borya, bagSlot, requestedAmount, null);
    }

    public static FeedResult feedNearestSaw(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya,
            int bagSlot, int requestedAmount, String requiredRecipeId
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

        BlockPos sawPos = findNearestSaw(level, borya.blockPosition(), requester);
        if (sawPos == null) {
            return new FeedResult(false, 0, BlockPos.ZERO,
                    "Рядом нет доступной механической пилы Create, направленной вверх.");
        }
        if (borya.distanceToSqr(sawPos.getX() + 0.5, sawPos.getY() + 0.5, sawPos.getZ() + 0.5) > 64.0
                || requester.distanceToSqr(sawPos.getX() + 0.5, sawPos.getY() + 0.5, sawPos.getZ() + 0.5) > 64.0) {
            return new FeedResult(false, 0, sawPos,
                    "Боря и заказчик должны находиться не дальше 8 блоков от пилы.");
        }

        Object saw = level.getBlockEntity(sawPos);
        IItemHandlerModifiable inventory = getInventory(saw);
        SawState state = readState(saw, inventory);
        if (inventory == null || inventory.getSlots() < OUTPUT_SLOTS + 1 || !state.valid()) {
            return new FeedResult(false, 0, sawPos,
                    "Не удалось безопасно проверить инвентарь механической пилы.");
        }
        if (state.remainingTime() > 0.0f || state.appliedRecipe() || !isInventoryEmpty(inventory)) {
            return new FeedResult(false, 0, sawPos,
                    "Пила занята или содержит предметы. Сначала дождись завершения её текущей обработки.");
        }
        if (Math.abs(state.speed()) < 0.001f) {
            return new FeedResult(false, 0, sawPos,
                    "Механическая пила не вращается. Предметы остались в мешке Бори.");
        }

        BoryaWorldData data = BoryaWorldData.get(level.getServer());
        String dimensionId = level.dimension().location().toString();
        boolean activeAtSaw = data.getCreateSawJobs().stream().anyMatch(job -> job.isOpen()
                && job.dimensionId().equals(dimensionId)
                && job.x() == sawPos.getX() && job.y() == sawPos.getY() && job.z() == sawPos.getZ());
        if (activeAtSaw) {
            return new FeedResult(false, 0, sawPos,
                    "У этой пилы уже отслеживается другое задание.");
        }
        if (!data.canAddCreateSawJobs(1)) {
            return new FeedResult(false, 0, sawPos,
                    "В очереди недостаточно места для отслеживания результата.");
        }

        Container bag = borya.bag();
        if (bagSlot >= bag.getContainerSize()) {
            return new FeedResult(false, 0, sawPos, "Такого слота в мешке Бори нет.");
        }
        ItemStack stored = bag.getItem(bagSlot);
        if (stored.isEmpty()) {
            return new FeedResult(false, 0, sawPos, "Выбранный слот мешка пуст.");
        }
        int slotLimit = Math.max(0, inventory.getSlotLimit(0));
        int amount = Math.min(requestedAmount, Math.min(stored.getCount(), slotLimit));
        if (amount < 1) {
            return new FeedResult(false, 0, sawPos, "Пила не принимает предметы в нужном количестве.");
        }

        ItemStack offered = stored.copyWithCount(amount);
        String inputItemId = BuiltInRegistries.ITEM.getKey(offered.getItem()).toString();
        SawRecipePreview preview;
        try {
            preview = previewUniqueRecipe(level, inventory, offered);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return new FeedResult(false, 0, sawPos,
                    "Не удалось безопасно проверить рецепт пилы (" + error.getClass().getSimpleName() + ").");
        }
        String recipeId = preview == null ? null : preview.recipeId();
        if (recipeId == null || (requiredRecipeId != null && !requiredRecipeId.equals(recipeId))) {
            return new FeedResult(false, 0, sawPos,
                    "Для предмета не найден один однозначный рецепт пилы. Материалы не переданы.");
        }

        ItemStack current = bag.getItem(bagSlot);
        if (current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stored)
                || current.getCount() < amount) {
            return new FeedResult(false, 0, sawPos,
                    "Содержимое мешка изменилось во время проверки. Предметы не переданы.");
        }

        BoryaWorldData.CreateSawJob job = data.addCreateSawJob(
                requester.getUUID(), dimensionId, sawPos.getX(), sawPos.getY(), sawPos.getZ(),
                inputItemId, amount, recipeId, level.getGameTime());
        if (job == null) {
            return new FeedResult(false, 0, sawPos,
                    "Не удалось зарегистрировать задание. Мешок не изменён.");
        }

        ItemStack remainder = inventory.insertItem(0, offered.copy(), false);
        int inserted = amount - remainder.getCount();
        if (inserted <= 0) {
            data.cancelCreateSawJob(job.id());
            return new FeedResult(false, 0, sawPos,
                    "Пила не приняла предмет. Мешок Бори не изменён.");
        }

        ItemStack remainingBag = current.copy();
        remainingBag.shrink(inserted);
        bag.setItem(bagSlot, remainingBag.isEmpty() ? ItemStack.EMPTY : remainingBag);
        bag.setChanged();

        if (inserted != amount) {
            data.flagCreateSawJobNeedsAttention(job.id(),
                    "Пила приняла только часть входного стека. Проверь её инвентарь вручную.");
            return new FeedResult(false, inserted, sawPos,
                    "Пила приняла только часть предметов. Принятый объём учтён, проверь станок вручную.", job.id());
        }

        IntegrationManager.recordUse(level.getServer(), IntegrationManager.CREATE);
        IntegrationManager.awardSkillExperience(level.getServer(), IntegrationManager.CREATE, "mechanisms", 1);
        return new FeedResult(true, inserted, sawPos,
                "Боря подал " + inserted + " предмет(ов) в механическую пилу. Случайные результаты будут отслеживаться после обработки.",
                job.id());
    }

    /** Captures the saw's actual randomized outputs before Create ejects them. */
    public static void tickJobs(MinecraftServer server, BoryaWorldData data) {
        BoryaEntity borya = dev.boryaplus.resource.ResourceMonitor.findBorya(server);
        for (BoryaWorldData.CreateSawJob job : data.getCreateSawJobs()) {
            if (!job.isOpen()) continue;
            ResourceLocation dimension = ResourceLocation.tryParse(job.dimensionId());
            if (dimension == null) continue;
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
            if (level == null) continue;
            BlockPos pos = new BlockPos(job.x(), job.y(), job.z());
            if (!level.isLoaded(pos)) continue;
            if (!SAW_ID.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()))) {
                flagJob(server, data, job, borya, "Механическая пила была перемещена или заменена. Автосбор остановлен.");
                continue;
            }

            Object saw = level.getBlockEntity(pos);
            IItemHandlerModifiable inventory = getInventory(saw);
            SawState state = readState(saw, inventory);
            if (inventory == null || inventory.getSlots() < OUTPUT_SLOTS + 1 || !state.valid()) {
                flagJob(server, data, job, borya, "Не удалось прочитать состояние механической пилы. Проверь её вручную.");
                continue;
            }

            ItemStack input = inventory.getStackInSlot(0);
            if (!input.isEmpty()) {
                String inputId = BuiltInRegistries.ITEM.getKey(input.getItem()).toString();
                if (!job.inputItemId().equals(inputId) || input.getCount() > job.amount()) {
                    flagJob(server, data, job, borya, "Входной слот пилы изменился посторонним предметом. Автосбор остановлен.");
                    continue;
                }
            }

            Map<String, Integer> visibleOutputs = readOutputTally(inventory);
            if (visibleOutputs == null) {
                flagJob(server, data, job, borya, "В выходных слотах пилы обнаружен некорректный набор предметов.");
                continue;
            }

            if (!job.outputsCaptured() && state.appliedRecipe()) {
                if (visibleOutputs.isEmpty()) {
                    flagJob(server, data, job, borya, "Пила завершила применение рецепта, но выходные слоты пусты.");
                    continue;
                }
                if (!data.setCreateSawExpectedOutputs(job.id(), visibleOutputs)) {
                    flagJob(server, data, job, borya, "Не удалось сохранить фактические результаты пилы.");
                    continue;
                }
                data.markCreateSawJobRunning(job.id());
            } else if (!job.outputsCaptured() && level.getGameTime() - job.createdAt() >= START_GRACE_TICKS
                    && !input.isEmpty() && Math.abs(state.speed()) < 0.001f) {
                flagJob(server, data, job, borya,
                        "Пила не начала обработку: проверь вращение и фильтр механизма.");
                continue;
            }

            if (!job.outputsCaptured()) continue;
            Map<String, Integer> combined = new LinkedHashMap<>(job.collectedOutputs());
            for (Map.Entry<String, Integer> entry : visibleOutputs.entrySet()) {
                Map<String, Integer> updated = dev.boryaplus.data.CreateMultiOutputRules.addObserved(
                        combined, entry.getKey(), entry.getValue());
                if (updated == null) {
                    combined = null;
                    break;
                }
                combined = updated;
            }
            if (combined == null || !dev.boryaplus.data.CreateMultiOutputRules.isWithinExpected(
                    job.expectedOutputs(), combined)) {
                flagJob(server, data, job, borya,
                        "В выходных слотах пилы найден посторонний или лишний результат. Автосбор остановлен.");
                continue;
            }

            ServerPlayer requester = server.getPlayerList().getPlayer(job.requesterId());
            boolean requesterCanAccess = requester != null && requester.serverLevel() == level
                    && data.canSubmitOrders(job.requesterId())
                    && requester.mayInteract(level, pos);
            boolean boryaNearby = requesterCanAccess && borya != null && borya.level() == level
                    && borya.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;

            if (!job.outputsComplete() && !boryaNearby) {
                holdSawOutput(state);
                continue;
            }

            if (boryaNearby && !visibleOutputs.isEmpty()) {
                for (int slot = 1; slot <= OUTPUT_SLOTS; slot++) {
                    ItemStack stack = inventory.getStackInSlot(slot);
                    if (stack.isEmpty()) continue;
                    String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                    int remainingExpected = Math.max(0,
                            job.expectedOutputs().getOrDefault(itemId, 0)
                                    - job.collectedOutputs().getOrDefault(itemId, 0));
                    if (remainingExpected <= 0) continue;
                    int desired = Math.min(stack.getCount(), remainingExpected);
                    int fit = CreateRecipeCatalog.insertIntoBoryaBag(borya, stack, desired, true);
                    if (fit <= 0) {
                        if (data.updateCreateSawJobNotice(job.id(),
                                "Результат пилы готов, но мешок Бори заполнен.")
                                && boryaNearby) {
                            borya.bubble().сказать("Мешок заполнен. Освободи место, чтобы я забрал результат пилы.");
                        }
                        holdSawOutput(state);
                        break;
                    }
                    int inserted = CreateRecipeCatalog.insertIntoBoryaBag(borya, stack, fit, false);
                    if (inserted <= 0) {
                        holdSawOutput(state);
                        break;
                    }
                    ItemStack remainder = stack.copy();
                    remainder.shrink(inserted);
                    inventory.setStackInSlot(slot, remainder.isEmpty() ? ItemStack.EMPTY : remainder);
                    if (!data.recordCreateSawOutputCollected(job.id(), itemId, inserted)) {
                        flagJob(server, data, job, borya,
                                "Не удалось подтвердить сбор одного из результатов пилы. Проверь мешок и станок вручную.");
                        break;
                    }
                }
            }

            if (job.outputsComplete() && data.completeCreateSawJob(job.id())) {
                IntegrationManager.awardSkillExperience(server, IntegrationManager.CREATE, "mechanisms", 1);
                long completedPlanId = data.completeCreateProductionPlanForSawJob(job.id());
                IntegrationManager.awardSkillExperience(server, IntegrationManager.CREATE, "processing", 3);
                if (completedPlanId > 0 && data.getCreateProductionPlans().stream()
                        .anyMatch(plan -> plan.id() == completedPlanId && "COMPLETED".equals(plan.status()))) {
                    IntegrationManager.awardSkillExperience(server, IntegrationManager.CREATE, "automation", 5);
                }
                if (requester != null) requester.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                        completedPlanId > 0
                                ? "План Create #" + completedPlanId + " выполнен: результаты пилы собраны в мешок Бори."
                                : "Задание пилы #" + job.id() + " выполнено: все результаты собраны в мешок Бори."));
                if (boryaNearby) borya.bubble().сказать("Забрал все результаты механической пилы.");
            } else if (job.outputsCaptured() && !job.outputsComplete()) {
                holdSawOutput(state);
            }
        }
    }

    private static void flagJob(
            MinecraftServer server, BoryaWorldData data, BoryaWorldData.CreateSawJob job,
            BoryaEntity borya, String notice
    ) {
        if (data.flagCreateSawJobNeedsAttention(job.id(), notice)) {
            data.flagCreateProductionPlanForSawJob(job.id(), notice);
            ServerPlayer requester = server.getPlayerList().getPlayer(job.requesterId());
            if (requester != null) requester.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "Задание пилы #" + job.id() + " требует проверки: " + notice));
            if (borya != null && borya.isAlive()) borya.bubble().сказать("Задание на механической пиле требует внимания.");
        }
    }

    private static void holdSawOutput(SawState state) {
        if (state.inventory() == null) return;
        try {
            Field time = state.inventory().getClass().getField("remainingTime");
            time.setFloat(state.inventory(), Math.max(HOLD_TIME, state.remainingTime()));
            Field applied = state.inventory().getClass().getField("appliedRecipe");
            applied.setBoolean(state.inventory(), true);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            // If Create changes this API, the adapter stops holding the machine rather than guessing.
        }
    }

    private static Map<String, Integer> readOutputTally(IItemHandlerModifiable inventory) {
        Map<String, Integer> tally = new LinkedHashMap<>();
        for (int slot = 1; slot <= OUTPUT_SLOTS; slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (itemId == null) return null;
            Map<String, Integer> updated = dev.boryaplus.data.CreateMultiOutputRules.addObserved(
                    tally, itemId.toString(), stack.getCount());
            if (updated == null || updated.size() > OUTPUT_SLOTS) return null;
            tally = updated;
        }
        return Map.copyOf(tally);
    }

    private static boolean isInventoryEmpty(IItemHandler handler) {
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            if (!handler.getStackInSlot(slot).isEmpty()) return false;
        }
        return true;
    }

    private static IItemHandlerModifiable getInventory(Object saw) {
        if (saw == null) return null;
        try {
            Field inventory = saw.getClass().getField("inventory");
            Object value = inventory.get(saw);
            return value instanceof IItemHandlerModifiable handler ? handler : null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return null;
        }
    }

    private static SawState readState(Object saw, IItemHandlerModifiable inventory) {
        if (saw == null || inventory == null) return SawState.UNKNOWN;
        try {
            float speed = Math.abs(((Number) saw.getClass().getMethod("getSpeed").invoke(saw)).floatValue());
            float remaining = inventory.getClass().getField("remainingTime").getFloat(inventory);
            boolean applied = inventory.getClass().getField("appliedRecipe").getBoolean(inventory);
            return new SawState(true, speed, remaining, applied, inventory);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return SawState.UNKNOWN;
        }
    }

    /**
     * Resolves the exact saw recipe without mutating its live processing inventory.
     * ProcessingInventory.setStackInSlot invokes the saw's start callback, so a
     * temporary insertion into the real block entity can start an unintended cycle.
     */
    private static SawRecipePreview previewUniqueRecipe(
            ServerLevel level, IItemHandlerModifiable inventory, ItemStack offered
    ) throws ReflectiveOperationException {
        ClassLoader loader = CreateSawAdapter.class.getClassLoader();
        Class<?> allTypesClass = Class.forName("com.simibubi.create.AllRecipeTypes", false, loader);
        Object cuttingInfo = allTypesClass.getField("CUTTING").get(null);
        Object cuttingType = allTypesClass.getMethod("getType").invoke(cuttingInfo);
        Method getAllRecipes = RecipeManager.class.getMethod("getAllRecipesFor", RecipeType.class);
        Object rawCutting = getAllRecipes.invoke(level.getRecipeManager(), cuttingType);
        if (!(rawCutting instanceof List<?> cuttingRecipes)) return null;

        List<RecipeHolder<?>> matches = new java.util.ArrayList<>();
        for (Object rawHolder : cuttingRecipes) {
            if (!(rawHolder instanceof RecipeHolder<?> holder)
                    || !(holder.value() instanceof Recipe<?> recipe)
                    || recipe.getIngredients().isEmpty()
                    || !recipe.getIngredients().getFirst().test(offered)) continue;
            matches.add(holder);
        }

        // If Create is configured to allow stonecutting on the saw, those recipes
        // compete with CuttingRecipe candidates. Treat any ambiguity as unsafe.
        Object rawStonecutting = getAllRecipes.invoke(level.getRecipeManager(), RecipeType.STONECUTTING);
        if (rawStonecutting instanceof List<?> stonecuttingRecipes) {
            for (Object rawHolder : stonecuttingRecipes) {
                if (!(rawHolder instanceof RecipeHolder<?> holder)
                        || !(holder.value() instanceof Recipe<?> recipe)
                        || recipe.getIngredients().isEmpty()
                        || !recipe.getIngredients().getFirst().test(offered)) continue;
                matches.add(holder);
            }
        }
        if (matches.size() != 1) return null;

        RecipeHolder<?> selected = matches.getFirst();
        Recipe<?> recipe = selected.value();
        List<ItemStack> possibleOutputs = new java.util.ArrayList<>();
        if ("com.simibubi.create.content.kinetics.saw.CuttingRecipe".equals(
                recipe.getClass().getName())) {
            Object rawOutputs = recipe.getClass().getMethod("getRollableResults").invoke(recipe);
            if (!(rawOutputs instanceof List<?> outputs) || outputs.isEmpty()) return null;
            for (Object processingOutput : outputs) {
                float chance = ((Number) processingOutput.getClass().getMethod("getChance")
                        .invoke(processingOutput)).floatValue();
                ItemStack stack = (ItemStack) processingOutput.getClass().getMethod("getStack")
                        .invoke(processingOutput);
                if (!Float.isFinite(chance) || chance < 0.0f || chance > 1.0f
                        || stack.isEmpty() || stack.getCount() < 1) return null;
                if (chance > 0.0f) possibleOutputs.add(stack.copy());
            }
        } else {
            ItemStack result = recipe.getResultItem(level.registryAccess());
            if (!result.isEmpty()) possibleOutputs.add(result.copy());
        }

        ItemStack remainder = offered.getCraftingRemainingItem();
        if (!remainder.isEmpty()) possibleOutputs.add(remainder.copy());
        if (possibleOutputs.isEmpty()) return null;

        int outputSlotLimit = inventory.getSlotLimit(1);
        if (outputSlotLimit < 1) return null;
        long requiredSlots = 0L;
        for (ItemStack output : possibleOutputs) {
            int effectiveStackLimit = Math.min(outputSlotLimit, output.getMaxStackSize());
            if (effectiveStackLimit < 1) return null;
            long total = (long) output.getCount() * offered.getCount();
            requiredSlots += (total + effectiveStackLimit - 1L) / effectiveStackLimit;
            if (requiredSlots > OUTPUT_SLOTS) return null;
        }

        return new SawRecipePreview(selected.id().toString(), (int) requiredSlots);
    }


    private static BlockPos findNearestSaw(ServerLevel level, BlockPos center, ServerPlayer requester) {
        BlockPos nearest = null;
        long nearestDistance = Long.MAX_VALUE;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = center.getX() - SEARCH_RADIUS; x <= center.getX() + SEARCH_RADIUS; x++) {
            for (int y = Math.max(level.getMinBuildHeight(), center.getY() - VERTICAL_RANGE);
                 y <= Math.min(level.getMaxBuildHeight() - 1, center.getY() + VERTICAL_RANGE); y++) {
                for (int z = center.getZ() - SEARCH_RADIUS; z <= center.getZ() + SEARCH_RADIUS; z++) {
                    cursor.set(x, y, z);
                    if (!level.isLoaded(cursor) || !requester.mayInteract(level, cursor)) continue;
                    BlockState state = level.getBlockState(cursor);
                    if (!SAW_ID.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()))
                            || !facesUp(state)) continue;
                    long dx = (long) cursor.getX() - center.getX();
                    long dy = (long) cursor.getY() - center.getY();
                    long dz = (long) cursor.getZ() - center.getZ();
                    long distance = dx * dx + dy * dy + dz * dz;
                    if (distance < nearestDistance) {
                        nearest = cursor.immutable();
                        nearestDistance = distance;
                    }
                }
            }
        }
        return nearest;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static boolean facesUp(BlockState state) {
        try {
            Class<?> sawBlockClass = Class.forName(
                    "com.simibubi.create.content.kinetics.saw.SawBlock", false, CreateSawAdapter.class.getClassLoader());
            Field facingField = sawBlockClass.getField("FACING");
            Property property = (Property) facingField.get(null);
            return Direction.UP.equals(state.getValue(property));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return false;
        }
    }

    private record SawRecipePreview(String recipeId, int maximumOutputSlots) { }

    private record SawState(boolean valid, float speed, float remainingTime,
                            boolean appliedRecipe, IItemHandlerModifiable inventory) {
        private static final SawState UNKNOWN = new SawState(false, 0.0f, 0.0f, false, null);
    }

    public record FeedResult(boolean success, int inserted, BlockPos sawPos, String message, long jobId) {
        public FeedResult(boolean success, int inserted, BlockPos sawPos, String message) {
            this(success, inserted, sawPos, message, 0L);
        }

        public FeedResult {
            inserted = Math.max(0, inserted);
            sawPos = sawPos == null ? BlockPos.ZERO : sawPos;
            message = message == null ? "" : message;
            jobId = Math.max(0L, jobId);
        }
    }
}
