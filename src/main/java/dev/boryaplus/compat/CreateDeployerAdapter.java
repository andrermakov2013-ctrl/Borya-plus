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
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Optional bridge to Create's native Deployer + Depot processing pair.
 *
 * Only ordinary deterministic item-application recipes are automated. Recipe
 * outputs are reserved before the input is moved; the native Deployer still
 * performs every application and consumes/damages its installed tool normally.
 */
public final class CreateDeployerAdapter {
    private static final ResourceLocation DEPLOYER_ID =
            ResourceLocation.fromNamespaceAndPath("create", "deployer");
    private static final ResourceLocation DEPOT_ID =
            ResourceLocation.fromNamespaceAndPath("create", "depot");
    private static final int SEARCH_RADIUS = 12;
    private static final int VERTICAL_RANGE = 6;
    private static final int DEPOT_SLOTS = 9;
    private static final int OUTPUT_SLOTS = 9;
    private static final long START_GRACE_TICKS = 600L;
    private static final long MAX_JOB_TICKS = 24_000L;

    private CreateDeployerAdapter() {
    }

    public static FeedResult feedNearestDeployer(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya,
            int bagSlot, int requestedAmount
    ) {
        return feedNearestDeployer(level, requester, borya, bagSlot, requestedAmount, null, null);
    }

    public static FeedResult feedNearestDeployer(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya,
            int bagSlot, int requestedAmount, String requiredOutputId, String requiredRecipeId
    ) {
        if (!ModCompat.isLoaded(ModCompat.CREATE)) {
            return new FeedResult(false, 0, BlockPos.ZERO, "Create не установлен.");
        }
        if (level == null || requester == null || borya == null || level.getServer() == null
                || requester.serverLevel() != level || borya.level() != level
                || !BoryaWorldData.get(level.getServer()).canSubmitOrders(requester.getUUID())
                || bagSlot < 0 || requestedAmount < 1
                || !borya.isAlive() || borya.isSleeping() || borya.вОбмороке()) {
            return new FeedResult(false, 0, BlockPos.ZERO,
                    "Некорректный запрос или Боря сейчас не может работать.");
        }

        Station station = findNearestStation(level, borya.blockPosition(), requester);
        if (station == null) {
            return new FeedResult(false, 0, BlockPos.ZERO,
                    "Рядом нет доступной пары «механический деплойер + Depot» Create.");
        }
        BlockPos deployerPos = station.deployerPos();
        BlockPos depotPos = station.depotPos();
        if (borya.distanceToSqr(depotPos.getX() + 0.5, depotPos.getY() + 0.5, depotPos.getZ() + 0.5) > 64.0
                || requester.distanceToSqr(depotPos.getX() + 0.5, depotPos.getY() + 0.5,
                depotPos.getZ() + 0.5) > 64.0) {
            return new FeedResult(false, 0, depotPos,
                    "Боря и заказчик должны находиться не дальше 8 блоков от Depot.");
        }
        if (!requester.mayInteract(level, deployerPos) || !requester.mayInteract(level, depotPos)) {
            return new FeedResult(false, 0, depotPos, "Нет разрешения работать с Depot или деплойером.");
        }

        Object deployer = level.getBlockEntity(deployerPos);
        IItemHandler depot = level.getCapability(Capabilities.ItemHandler.BLOCK, depotPos, null);
        IItemHandler deployerItems = level.getCapability(Capabilities.ItemHandler.BLOCK, deployerPos, null);
        DeployerState state = readDeployerState(deployer);
        if (depot == null || depot.getSlots() < DEPOT_SLOTS
                || deployerItems == null || deployerItems.getSlots() < 1 || !state.valid()) {
            return new FeedResult(false, 0, depotPos,
                    "Не удалось безопасно проверить инвентари Depot и деплойера.");
        }
        if (!"USE".equals(state.mode()) || !"WAITING".equals(state.state())
                || state.redstoneLocked() || Math.abs(state.speed()) < 0.001f) {
            return new FeedResult(false, 0, depotPos,
                    "Деплойер должен быть в режиме Use, не заблокирован редстоуном и вращаться.");
        }
        if (!level.getBlockState(depotPos.above()).getCollisionShape(level, depotPos.above()).isEmpty()) {
            return new FeedResult(false, 0, depotPos,
                    "Над Depot должно быть свободное место: автоматический вывод мог бы забрать результат раньше Бори.");
        }
        if (!isInventoryEmpty(depot)) {
            return new FeedResult(false, 0, depotPos,
                    "Depot должен быть пустым, чтобы Боря не забрал чужие входы или результаты.");
        }

        Container bag = borya.bag();
        if (bagSlot >= bag.getContainerSize()) {
            return new FeedResult(false, 0, depotPos, "Такого слота в мешке Бори нет.");
        }
        ItemStack stored = bag.getItem(bagSlot);
        if (stored.isEmpty()) {
            return new FeedResult(false, 0, depotPos, "Выбранный слот мешка пуст.");
        }
        int amount = Math.min(64, Math.min(requestedAmount, stored.getCount()));
        ItemStack oneInput = stored.copyWithCount(1);
        String inputItemId = BuiltInRegistries.ITEM.getKey(oneInput.getItem()).toString();

        IItemHandler toolHandler = deployerItems;
        ItemStack tool = toolHandler.getStackInSlot(toolHandler.getSlots() - 1);
        if (tool.isEmpty()) {
            return new FeedResult(false, 0, depotPos,
                    "В деплойере не установлен инструмент для применения рецепта.");
        }

        DeployerRecipe recipe;
        try {
            recipe = resolveRecipe(deployer, oneInput, tool);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return new FeedResult(false, 0, depotPos,
                    "Не удалось безопасно проверить рецепт деплойера (" + error.getClass().getSimpleName() + ").");
        }
        if (recipe == null || (requiredRecipeId != null && !requiredRecipeId.equals(recipe.recipeId()))) {
            return new FeedResult(false, 0, depotPos,
                    "Деплойер не распознал один однозначный рецепт применения для установленного инструмента.");
        }
        if (requiredOutputId != null && !recipe.outputsPerInput().containsKey(requiredOutputId)) {
            return new FeedResult(false, 0, depotPos,
                    "Рецепт деплойера не выдаёт предмет, указанный в производственном плане.");
        }
        if (!hasToolCapacity(tool, recipe.keepHeldItem(), amount)) {
            return new FeedResult(false, 0, depotPos,
                    "Установленного инструмента не хватит на всю партию. Боря не передал материалы.");
        }
        if (!hasOutputCapacity(depot, recipe, amount)) {
            return new FeedResult(false, 0, depotPos,
                    "В Depot недостаточно свободных выходных слотов для всей партии.");
        }

        BoryaWorldData data = BoryaWorldData.get(level.getServer());
        String dimensionId = level.dimension().location().toString();
        boolean activeAtDepot = data.getCreateDeployerJobs().stream().anyMatch(job -> job.isOpen()
                && job.dimensionId().equals(dimensionId)
                && job.x() == depotPos.getX() && job.y() == depotPos.getY() && job.z() == depotPos.getZ());
        if (activeAtDepot) {
            return new FeedResult(false, 0, depotPos,
                    "У этого Depot уже отслеживается другое задание.");
        }
        if (!data.canAddCreateDeployerJobs(1)) {
            return new FeedResult(false, 0, depotPos,
                    "В очереди недостаточно места для отслеживания результата.");
        }

        ItemStack offered = stored.copyWithCount(amount);
        ItemStack simulatedRemainder = depot.insertItem(0, offered.copy(), true);
        if (!simulatedRemainder.isEmpty()) {
            return new FeedResult(false, 0, depotPos,
                    "Depot не принимает весь входной стек. Мешок Бори не изменён.");
        }
        ItemStack current = bag.getItem(bagSlot);
        if (current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stored)
                || current.getCount() < amount) {
            return new FeedResult(false, 0, depotPos,
                    "Содержимое мешка изменилось во время проверки. Предметы не переданы.");
        }

        BoryaWorldData.CreateDeployerJob job = data.addCreateDeployerJob(
                requester.getUUID(), dimensionId, depotPos.getX(), depotPos.getY(), depotPos.getZ(),
                inputItemId, amount, recipe.recipeId(), recipe.outputsPerInput(), level.getGameTime());
        if (job == null) {
            return new FeedResult(false, 0, depotPos,
                    "Не удалось зарегистрировать задание. Мешок Бори не изменён.");
        }

        ItemStack remainder = depot.insertItem(0, offered.copy(), false);
        int inserted = amount - remainder.getCount();
        if (inserted != amount) {
            ItemStack rolledBack = inserted > 0 ? depot.extractItem(0, inserted, false) : ItemStack.EMPTY;
            if (rolledBack.getCount() == inserted) {
                data.cancelCreateDeployerJob(job.id());
                return new FeedResult(false, 0, depotPos,
                        "Depot изменил доступную ёмкость во время передачи. Вход возвращён, мешок не изменён.");
            }
            int restored = rolledBack.getCount();
            int retainedInDepot = Math.max(0, inserted - restored);
            ItemStack bagRemainder = stored.copyWithCount(Math.max(0, stored.getCount() - retainedInDepot));
            bag.setItem(bagSlot, bagRemainder.isEmpty() ? ItemStack.EMPTY : bagRemainder);
            bag.setChanged();
            data.flagCreateDeployerJobNeedsAttention(job.id(),
                    "Depot принял только часть партии, а полный возврат не удался. Проверь вход вручную.");
            return new FeedResult(false, retainedInDepot, depotPos,
                    "Depot принял только часть партии. Задание остановлено для ручной проверки.", job.id());
        }

        ItemStack remainingBag = current.copy();
        remainingBag.shrink(amount);
        bag.setItem(bagSlot, remainingBag.isEmpty() ? ItemStack.EMPTY : remainingBag);
        bag.setChanged();

        IntegrationManager.recordUse(level.getServer(), IntegrationManager.CREATE);
        IntegrationManager.awardSkillExperience(level.getServer(), IntegrationManager.CREATE, "mechanisms", 1);
        return new FeedResult(true, amount, depotPos,
                "Боря подал " + amount + " предмет(ов) в Depot. Деплойер применит установленный инструмент, а результаты будут отслеживаться.",
                job.id());
    }

    /** Tracks native applications and collects only the reserved output items. */
    public static void tickJobs(MinecraftServer server, BoryaWorldData data) {
        BoryaEntity borya = dev.boryaplus.resource.ResourceMonitor.findBorya(server);
        for (BoryaWorldData.CreateDeployerJob job : data.getCreateDeployerJobs()) {
            if (!job.isOpen()) continue;
            ResourceLocation dimension = ResourceLocation.tryParse(job.dimensionId());
            if (dimension == null) continue;
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
            if (level == null) continue;

            BlockPos depotPos = new BlockPos(job.x(), job.y(), job.z());
            BlockPos deployerPos = depotPos.above(2);
            if (!level.isLoaded(depotPos) || !level.isLoaded(deployerPos)) continue;
            if (!DEPOT_ID.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(depotPos).getBlock()))
                    || !DEPLOYER_ID.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(deployerPos).getBlock()))
                    || !facesDown(level.getBlockState(deployerPos))) {
                flagJob(server, data, job, borya,
                        "Depot или деплойер был перемещён/заменён. Автосбор остановлен.");
                continue;
            }

            IItemHandler depot = level.getCapability(Capabilities.ItemHandler.BLOCK, depotPos, null);
            Object deployer = level.getBlockEntity(deployerPos);
            DeployerState state = readDeployerState(deployer);
            if (depot == null || depot.getSlots() < DEPOT_SLOTS || !state.valid()) {
                flagJob(server, data, job, borya,
                        "Не удалось проверить инвентарь Depot или состояние деплойера.");
                continue;
            }

            ItemStack input = depot.getStackInSlot(0);
            boolean inputStillPresent = !input.isEmpty()
                    && job.inputItemId().equals(BuiltInRegistries.ITEM.getKey(input.getItem()).toString());
            if (!input.isEmpty() && !inputStillPresent) {
                flagJob(server, data, job, borya,
                        "В слоте Depot вместо входа находится посторонний предмет. Автосбор остановлен.");
                continue;
            }
            if (inputStillPresent && input.getCount() > job.amount()) {
                flagJob(server, data, job, borya,
                        "В Depot добавили лишние входные предметы. Автосбор остановлен, чтобы не смешать партии.");
                continue;
            }

            if (inputStillPresent) {
                try {
                    DeployerRecipe currentRecipe = resolveRecipe(deployer, input.copyWithCount(1),
                            getDeployerTool(level, deployerPos));
                    if (currentRecipe == null || !job.recipeId().equals(currentRecipe.recipeId())) {
                        flagJob(server, data, job, borya,
                                "Установленный инструмент или рецепт деплойера изменился. Автосбор остановлен.");
                        continue;
                    }
                } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                    flagJob(server, data, job, borya,
                            "Не удалось подтвердить рецепт деплойера. Проверь инструмент вручную.");
                    continue;
                }
            }

            Map<String, Integer> visibleOutputs = readVisibleOutputs(depot, inputStillPresent);
            if (visibleOutputs == null
                    || !validateVisibleOutputs(job, visibleOutputs)) {
                flagJob(server, data, job, borya,
                        "В Depot обнаружен посторонний или лишний результат. Автосбор остановлен.");
                continue;
            }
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
                        "Суммарный результат Depot не совпадает с зарезервированным рецептом.");
                continue;
            }

            if (input.getCount() < job.amount() || !visibleOutputs.isEmpty()) {
                data.markCreateDeployerJobRunning(job.id());
            }

            ServerPlayer requester = server.getPlayerList().getPlayer(job.requesterId());
            boolean requesterCanAccess = requester != null && requester.serverLevel() == level
                    && data.canSubmitOrders(job.requesterId())
                    && requester.mayInteract(level, depotPos) && requester.mayInteract(level, deployerPos);
            boolean boryaNearby = requesterCanAccess && borya != null && borya.level() == level
                    && borya.distanceToSqr(depotPos.getX() + 0.5, depotPos.getY() + 0.5,
                    depotPos.getZ() + 0.5) <= 64.0;

            if (boryaNearby && !visibleOutputs.isEmpty()) {
                for (int slot = 0; slot < DEPOT_SLOTS; slot++) {
                    ItemStack stack = depot.getStackInSlot(slot);
                    if (stack.isEmpty()) continue;
                    String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                    if (slot == 0 && inputStillPresent && job.inputItemId().equals(itemId)) continue;
                    int alreadyCollected = job.collectedOutputs().getOrDefault(itemId, 0);
                    int remainingExpected = Math.max(0,
                            job.expectedOutputs().getOrDefault(itemId, 0) - alreadyCollected);
                    if (remainingExpected <= 0) continue;
                    int desired = Math.min(stack.getCount(), remainingExpected);
                    int fit = CreateRecipeCatalog.insertIntoBoryaBag(borya, stack, desired, true);
                    if (fit <= 0) {
                        if (data.updateCreateDeployerJobNotice(job.id(),
                                "Результат готов, но мешок Бори заполнен.")
                                && boryaNearby) {
                            borya.bubble().сказать("Мешок заполнен. Освободи место, чтобы я забрал результат деплойера.");
                        }
                        break;
                    }
                    ItemStack extracted = depot.extractItem(slot, fit, false);
                    if (extracted.isEmpty()) continue;
                    int inserted = CreateRecipeCatalog.insertIntoBoryaBag(
                            borya, extracted, extracted.getCount(), false);
                    if (inserted > 0) data.recordCreateDeployerOutputCollected(job.id(), itemId, inserted);
                    if (inserted < extracted.getCount()) {
                        ItemStack remainder = extracted.copy();
                        remainder.shrink(inserted);
                        ItemStack restoreRemainder = depot.insertItem(slot, remainder, false);
                        if (!restoreRemainder.isEmpty()) {
                            level.addFreshEntity(new ItemEntity(level, depotPos.getX() + 0.5,
                                    depotPos.getY() + 1.0, depotPos.getZ() + 0.5, restoreRemainder));
                        }
                        flagJob(server, data, job, borya,
                                "Не весь результат удалось поместить в мешок. Остаток возвращён в Depot или оставлен рядом.");
                        break;
                    }
                }
            }

            if (input.isEmpty() && job.outputsComplete() && data.completeCreateDeployerJob(job.id())) {
                long completedPlanId = data.completeCreateProductionPlanForDeployerJob(job.id());
                IntegrationManager.awardSkillExperience(server, IntegrationManager.CREATE, "mechanisms", 1);
                IntegrationManager.awardSkillExperience(server, IntegrationManager.CREATE, "processing", 3);
                if (completedPlanId > 0 && data.getCreateProductionPlans().stream()
                        .anyMatch(plan -> plan.id() == completedPlanId && "COMPLETED".equals(plan.status()))) {
                    IntegrationManager.awardSkillExperience(server, IntegrationManager.CREATE, "automation", 5);
                }
                if (requester != null) requester.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                        completedPlanId > 0
                                ? "План Create #" + completedPlanId + " выполнен через деплойер."
                                : "Задание деплойера #" + job.id() + " выполнено."));
                if (boryaNearby) borya.bubble().сказать("Все результаты деплойера забраны.");
            } else if (input.isEmpty() && !job.outputsComplete()
                    && level.getGameTime() - job.createdAt() >= START_GRACE_TICKS
                    && "WAITING".equals(state.state())) {
                flagJob(server, data, job, borya,
                        "Вход закончился, но не все результаты появились в Depot. Проверь механизм вручную.");
            } else if (inputStillPresent && level.getGameTime() - job.createdAt() >= MAX_JOB_TICKS) {
                flagJob(server, data, job, borya,
                        "Деплойер выполняет задание слишком долго. Проверь вращение, инструмент и Depot.");
            }
        }
    }

    private static boolean validateVisibleOutputs(
            BoryaWorldData.CreateDeployerJob job, Map<String, Integer> visible
    ) {
        for (Map.Entry<String, Integer> entry : visible.entrySet()) {
            if (!job.expectedOutputs().containsKey(entry.getKey()) || entry.getValue() < 1) return false;
        }
        return true;
    }

    private static Map<String, Integer> readVisibleOutputs(IItemHandler depot, boolean inputStillPresent) {
        Map<String, Integer> tally = new LinkedHashMap<>();
        for (int slot = 0; slot < DEPOT_SLOTS; slot++) {
            ItemStack stack = depot.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            if (slot == 0 && inputStillPresent) continue;
            Map<String, Integer> updated = dev.boryaplus.data.CreateMultiOutputRules.addObserved(
                    tally, itemId, stack.getCount());
            if (updated == null) return null;
            tally = updated;
        }
        return Map.copyOf(tally);
    }

    private static boolean hasOutputCapacity(IItemHandler depot, DeployerRecipe recipe, int batches) {
        long requiredSlots = 0L;
        int minimumSlotLimit = Integer.MAX_VALUE;
        for (int slot = 0; slot < DEPOT_SLOTS; slot++) {
            minimumSlotLimit = Math.min(minimumSlotLimit, depot.getSlotLimit(slot));
        }
        for (Map.Entry<String, Integer> entry : recipe.outputsPerInput().entrySet()) {
            int stackLimit = Math.min(minimumSlotLimit,
                    recipe.maxStackSizes().getOrDefault(entry.getKey(), 0));
            if (stackLimit < 1) return false;
            long total = (long) batches * entry.getValue();
            requiredSlots += (total + stackLimit - 1L) / stackLimit;
        }
        return requiredSlots <= OUTPUT_SLOTS;
    }

    private static boolean hasToolCapacity(ItemStack tool, boolean keepHeldItem, int batches) {
        if (keepHeldItem) return true;
        if (tool.getMaxDamage() > 0) {
            int remainingDurability = tool.getMaxDamage() - tool.getDamageValue();
            return remainingDurability >= batches;
        }
        return tool.getCount() >= batches && tool.getCraftingRemainingItem().isEmpty();
    }

    private static DeployerRecipe resolveRecipe(Object deployer, ItemStack input, ItemStack tool)
            throws ReflectiveOperationException {
        if (deployer == null || input == null || input.isEmpty() || tool == null || tool.isEmpty()) return null;
        Object rawHolder = deployer.getClass().getMethod("getRecipe", ItemStack.class).invoke(deployer, input.copy());
        if (!(rawHolder instanceof RecipeHolder<?> holder)) return null;
        Object recipe = holder.value();
        Class<?> applicationClass = Class.forName(
                "com.simibubi.create.content.kinetics.deployer.ItemApplicationRecipe",
                false, CreateDeployerAdapter.class.getClassLoader());
        if (!applicationClass.isInstance(recipe)) return null;
        Ingredient requiredTool = (Ingredient) recipe.getClass().getMethod("getRequiredHeldItem").invoke(recipe);
        if (requiredTool == null || !requiredTool.test(tool)) return null;

        Object rawFluidInputs = recipe.getClass().getMethod("getFluidIngredients").invoke(recipe);
        Object rawFluidOutputs = recipe.getClass().getMethod("getFluidResults").invoke(recipe);
        if (rawFluidInputs instanceof List<?> fluidInputs && !fluidInputs.isEmpty()
                || rawFluidOutputs instanceof List<?> fluidOutputs && !fluidOutputs.isEmpty()) return null;

        Object rawOutputs = recipe.getClass().getMethod("getRollableResults").invoke(recipe);
        if (!(rawOutputs instanceof List<?> outputs) || outputs.isEmpty() || outputs.size() > 9) return null;
        Map<String, Integer> outputCounts = new LinkedHashMap<>();
        Map<String, Integer> maxStackSizes = new LinkedHashMap<>();
        ResourceLocation inputId = BuiltInRegistries.ITEM.getKey(input.getItem());
        if (inputId == null) return null;
        for (Object processingOutput : outputs) {
            float chance = ((Number) processingOutput.getClass().getMethod("getChance")
                    .invoke(processingOutput)).floatValue();
            ItemStack output = (ItemStack) processingOutput.getClass().getMethod("getStack")
                    .invoke(processingOutput);
            ResourceLocation outputId = output.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(output.getItem());
            if (!Float.isFinite(chance) || chance < 1.0f || outputId == null || outputId.equals(inputId)
                    || output.getCount() < 1 || output.getCount() > 64) return null;
            try {
                outputCounts.merge(outputId.toString(), output.getCount(), Math::addExact);
            } catch (ArithmeticException overflow) {
                return null;
            }
            maxStackSizes.put(outputId.toString(), output.getMaxStackSize());
        }

        ItemStack inputRemainder = input.getCraftingRemainingItem();
        if (!inputRemainder.isEmpty()) {
            ResourceLocation remainderId = BuiltInRegistries.ITEM.getKey(inputRemainder.getItem());
            if (remainderId == null || remainderId.equals(inputId)) return null;
            try {
                outputCounts.merge(remainderId.toString(), inputRemainder.getCount(), Math::addExact);
            } catch (ArithmeticException overflow) {
                return null;
            }
            maxStackSizes.put(remainderId.toString(), inputRemainder.getMaxStackSize());
        }
        if (outputCounts.isEmpty() || outputCounts.size() > 9
                || outputCounts.values().stream().anyMatch(count -> count < 1 || count > 64)) return null;

        boolean keepHeldItem = Boolean.TRUE.equals(
                recipe.getClass().getMethod("shouldKeepHeldItem").invoke(recipe));
        return new DeployerRecipe(holder.id().toString(), Map.copyOf(outputCounts),
                Map.copyOf(maxStackSizes), keepHeldItem);
    }

    private static ItemStack getDeployerTool(ServerLevel level, BlockPos deployerPos) {
        IItemHandler tools = level.getCapability(Capabilities.ItemHandler.BLOCK, deployerPos, null);
        if (tools == null || tools.getSlots() < 1) return ItemStack.EMPTY;
        return tools.getStackInSlot(tools.getSlots() - 1);
    }

    private static DeployerState readDeployerState(Object deployer) {
        if (deployer == null) return DeployerState.UNKNOWN;
        try {
            float speed = Math.abs(((Number) deployer.getClass().getMethod("getSpeed").invoke(deployer)).floatValue());
            String mode = String.valueOf(readField(deployer, "mode"));
            String state = String.valueOf(readField(deployer, "state"));
            boolean redstoneLocked = Boolean.TRUE.equals(readField(deployer, "redstoneLocked"));
            return new DeployerState(true, speed, mode, state, redstoneLocked);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return DeployerState.UNKNOWN;
        }
    }

    private static Object readField(Object instance, String name) throws ReflectiveOperationException {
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

    private static Station findNearestStation(ServerLevel level, BlockPos center, ServerPlayer requester) {
        Station nearest = null;
        long nearestDistance = Long.MAX_VALUE;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = center.getX() - SEARCH_RADIUS; x <= center.getX() + SEARCH_RADIUS; x++) {
            for (int y = Math.max(level.getMinBuildHeight(), center.getY() - VERTICAL_RANGE);
                 y <= Math.min(level.getMaxBuildHeight() - 1, center.getY() + VERTICAL_RANGE); y++) {
                for (int z = center.getZ() - SEARCH_RADIUS; z <= center.getZ() + SEARCH_RADIUS; z++) {
                    cursor.set(x, y, z);
                    if (!level.isLoaded(cursor) || !requester.mayInteract(level, cursor)
                            || !DEPLOYER_ID.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(cursor).getBlock()))
                            || !facesDown(level.getBlockState(cursor))) continue;
                    BlockPos depotPos = cursor.below(2);
                    if (!level.isLoaded(depotPos) || !requester.mayInteract(level, depotPos)
                            || !DEPOT_ID.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(depotPos).getBlock()))
                            || !level.getBlockState(depotPos.above()).getCollisionShape(level, depotPos.above()).isEmpty()
                            || level.getBlockEntity(cursor) == null
                            || level.getCapability(Capabilities.ItemHandler.BLOCK, depotPos, null) == null) continue;
                    long dx = (long) cursor.getX() - center.getX();
                    long dy = (long) cursor.getY() - center.getY();
                    long dz = (long) cursor.getZ() - center.getZ();
                    long distance = dx * dx + dy * dy + dz * dz;
                    if (distance < nearestDistance) {
                        nearest = new Station(cursor.immutable(), depotPos.immutable());
                        nearestDistance = distance;
                    }
                }
            }
        }
        return nearest;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static boolean facesDown(BlockState state) {
        for (Property<?> property : state.getProperties()) {
            if (!"facing".equals(property.getName())) continue;
            try {
                return Direction.DOWN.equals(state.getValue((Property) property));
            } catch (IllegalArgumentException ignored) {
                return false;
            }
        }
        return false;
    }

    private static boolean isInventoryEmpty(IItemHandler handler) {
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            if (!handler.getStackInSlot(slot).isEmpty()) return false;
        }
        return true;
    }

    private static void flagJob(
            MinecraftServer server, BoryaWorldData data, BoryaWorldData.CreateDeployerJob job,
            BoryaEntity borya, String notice
    ) {
        if (data.flagCreateDeployerJobNeedsAttention(job.id(), notice)) {
            data.flagCreateProductionPlanForDeployerJob(job.id(), notice);
            ServerPlayer requester = server.getPlayerList().getPlayer(job.requesterId());
            if (requester != null) requester.sendSystemMessage(
                    net.minecraft.network.chat.Component.literal("Задание деплойера #" + job.id()
                            + " требует проверки: " + notice));
            if (borya != null && borya.isAlive()) {
                borya.bubble().сказать("Задание на механическом деплойере требует внимания.");
            }
        }
    }

    private record Station(BlockPos deployerPos, BlockPos depotPos) { }

    private record DeployerState(boolean valid, float speed, String mode, String state, boolean redstoneLocked) {
        private static final DeployerState UNKNOWN = new DeployerState(false, 0.0f, "", "", true);
    }

    private record DeployerRecipe(String recipeId, Map<String, Integer> outputsPerInput,
                                  Map<String, Integer> maxStackSizes, boolean keepHeldItem) {
        private DeployerRecipe {
            outputsPerInput = Map.copyOf(outputsPerInput);
            maxStackSizes = Map.copyOf(maxStackSizes);
        }
    }

    public record FeedResult(boolean success, int inserted, BlockPos depotPos, String message, long jobId) {
        public FeedResult(boolean success, int inserted, BlockPos depotPos, String message) {
            this(success, inserted, depotPos, message, 0L);
        }

        public FeedResult {
            inserted = Math.max(0, inserted);
            depotPos = depotPos == null ? BlockPos.ZERO : depotPos;
            message = message == null ? "" : message;
            jobId = Math.max(0L, jobId);
        }
    }
}
