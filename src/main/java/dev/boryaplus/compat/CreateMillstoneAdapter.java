package dev.boryaplus.compat;

import dev.boryaplus.data.BoryaWorldData;
import net.donila.friend.entity.BoryaEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Reflection-only bridge to Create's native millstone item-handler capability. */
public final class CreateMillstoneAdapter {
    private static final ResourceLocation MILLSTONE_ID =
            ResourceLocation.fromNamespaceAndPath("create", "millstone");
    private static final int SEARCH_RADIUS = 12;
    private static final int VERTICAL_RANGE = 6;

    private CreateMillstoneAdapter() {
    }

    public static FeedResult feedNearestMillstone(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya,
            int bagSlot, int requestedAmount
    ) {
        return feedNearestMillstone(level, requester, borya, bagSlot, requestedAmount, null);
    }

    public static FeedResult feedNearestMillstone(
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

        BlockPos millstonePos = findNearestMillstone(level, borya.blockPosition(), requester);
        if (millstonePos == null) {
            return new FeedResult(false, 0, BlockPos.ZERO, "Рядом нет доступной мельницы Create.");
        }
        if (borya.distanceToSqr(millstonePos.getX() + 0.5, millstonePos.getY() + 0.5,
                millstonePos.getZ() + 0.5) > 64.0
                || requester.distanceToSqr(millstonePos.getX() + 0.5, millstonePos.getY() + 0.5,
                millstonePos.getZ() + 0.5) > 64.0) {
            return new FeedResult(false, 0, millstonePos,
                    "Боря и заказчик должны находиться не дальше 8 блоков от мельницы.");
        }

        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, millstonePos, null);
        if (handler == null || handler.getSlots() < 10) {
            return new FeedResult(false, 0, millstonePos,
                    "Не удалось получить штатный инвентарь мельницы.");
        }
        if (!requester.mayInteract(level, millstonePos)) {
            return new FeedResult(false, 0, millstonePos, "Нет разрешения работать с этой мельницей.");
        }

        BoryaWorldData data = BoryaWorldData.get(level.getServer());
        String dimensionId = level.dimension().location().toString();
        boolean activeAtStation = data.getCreateMillstoneJobs().stream().anyMatch(job -> job.isOpen()
                && job.dimensionId().equals(dimensionId)
                && job.x() == millstonePos.getX() && job.y() == millstonePos.getY()
                && job.z() == millstonePos.getZ());
        if (activeAtStation) {
            return new FeedResult(false, 0, millstonePos,
                    "У этой мельницы уже отслеживается другое задание.");
        }
        if (!data.canAddCreateMillstoneJobs(1)) {
            return new FeedResult(false, 0, millstonePos,
                    "В очереди недостаточно места для отслеживания результата.");
        }

        if (!handler.getStackInSlot(0).isEmpty()) {
            return new FeedResult(false, 0, millstonePos,
                    "Входной слот мельницы занят. Сначала освободи его.");
        }
        for (int slot = 1; slot < handler.getSlots(); slot++) {
            if (!handler.getStackInSlot(slot).isEmpty()) {
                return new FeedResult(false, 0, millstonePos,
                        "Выходные слоты мельницы должны быть пустыми, чтобы Боря не забрал чужие предметы.");
            }
        }

        Object blockEntity = level.getBlockEntity(millstonePos);
        if (blockEntity == null || !isMillstoneRunning(blockEntity)) {
            return new FeedResult(false, 0, millstonePos,
                    "Мельница не вращается. Предметы остались в мешке Бори.");
        }

        Container bag = borya.bag();
        if (bagSlot >= bag.getContainerSize()) {
            return new FeedResult(false, 0, millstonePos, "Такого слота в мешке Бори нет.");
        }
        ItemStack stored = bag.getItem(bagSlot);
        if (stored.isEmpty()) {
            return new FeedResult(false, 0, millstonePos, "Выбранный слот мешка пуст.");
        }

        int amount = Math.min(requestedAmount, Math.min(64, stored.getCount()));
        ItemStack offered = stored.copyWithCount(amount);
        MillingOutput output;
        try {
            output = resolveDeterministicOutput(level, offered);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return new FeedResult(false, 0, millstonePos,
                    "Не удалось безопасно проверить рецепт мельницы (" + error.getClass().getSimpleName() + ").");
        }
        if (output == null || output.countsPerInput().isEmpty()) {
            return new FeedResult(false, 0, millstonePos,
                    "Автоподача принимает только гарантированные предметные выходы без побочных жидкостей.");
        }
        String primaryOutputId = requiredOutputId == null
                ? output.countsPerInput().keySet().iterator().next() : requiredOutputId;
        if (!output.countsPerInput().containsKey(primaryOutputId)) {
            return new FeedResult(false, 0, millstonePos,
                    "Мельница не выдаёт предмет, указанный в плане. Материалы не переданы.");
        }
        int minimumSlotLimit = Integer.MAX_VALUE;
        for (int slot = 1; slot < handler.getSlots(); slot++) {
            minimumSlotLimit = Math.min(minimumSlotLimit, handler.getSlotLimit(slot));
        }
        long requiredOutputSlots = 0L;
        for (var entry : output.countsPerInput().entrySet()) {
            int stackLimit = Math.min(output.maxStackSizes().getOrDefault(entry.getKey(), 0), minimumSlotLimit);
            long total = (long) amount * entry.getValue();
            if (stackLimit < 1) {
                requiredOutputSlots = Long.MAX_VALUE;
                break;
            }
            requiredOutputSlots += (total + stackLimit - 1L) / stackLimit;
        }
        if (requiredOutputSlots > handler.getSlots() - 1L) {
            return new FeedResult(false, 0, millstonePos,
                    "Для всех гарантированных выходов недостаточно свободных слотов мельницы.");
        }

        ItemStack simulatedRemainder = handler.insertItem(0, offered.copy(), true);
        if (!simulatedRemainder.isEmpty()) {
            return new FeedResult(false, 0, millstonePos,
                    "Мельница не принимает весь предметный стек. Мешок Бори не изменён.");
        }
        ItemStack current = bag.getItem(bagSlot);
        if (current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stored)
                || current.getCount() < amount) {
            return new FeedResult(false, 0, millstonePos,
                    "Содержимое мешка изменилось во время проверки. Предметы не переданы.");
        }

        BoryaWorldData.CreateMillstoneJob job = data.addCreateMillstoneJob(
                requester.getUUID(), dimensionId, millstonePos.getX(), millstonePos.getY(),
                millstonePos.getZ(), BuiltInRegistries.ITEM.getKey(offered.getItem()).toString(),
                primaryOutputId, amount, output.countsPerInput(), level.getGameTime());
        if (job == null) {
            return new FeedResult(false, 0, millstonePos,
                    "Не удалось зарегистрировать задание. Предметы не переданы.");
        }

        ItemStack remainder = handler.insertItem(0, offered.copy(), false);
        int inserted = amount - remainder.getCount();
        if (inserted <= 0) {
            data.cancelCreateMillstoneJob(job.id());
            return new FeedResult(false, 0, millstonePos,
                    "Мельница не приняла предметы. Мешок Бори не изменён.");
        }
        if (inserted < amount) data.updateCreateMillstoneJobAmount(job.id(), inserted);

        ItemStack remainingBag = current.copy();
        remainingBag.shrink(inserted);
        bag.setItem(bagSlot, remainingBag.isEmpty() ? ItemStack.EMPTY : remainingBag);
        bag.setChanged();

        IntegrationManager.recordUse(level.getServer(), IntegrationManager.CREATE);
        IntegrationManager.awardSkillExperience(
                level.getServer(), IntegrationManager.CREATE, "mechanisms", 1);
        return new FeedResult(true, inserted, millstonePos,
                "Боря подал " + inserted + " предмет(ов) в мельницу. Результат будет отслеживаться и собран в его мешок.",
                job.id());
    }

    /** Tracks native millstone processing and collects only the reserved deterministic output. */
    public static void tickJobs(MinecraftServer server, BoryaWorldData data) {
        BoryaEntity borya = dev.boryaplus.resource.ResourceMonitor.findBorya(server);
        for (BoryaWorldData.CreateMillstoneJob job : data.getCreateMillstoneJobs()) {
            if (!job.isOpen()) continue;
            ResourceLocation dimension = ResourceLocation.tryParse(job.dimensionId());
            if (dimension == null) continue;
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
            if (level == null) continue;
            BlockPos pos = new BlockPos(job.x(), job.y(), job.z());
            if (!level.isLoaded(pos)) continue;
            if (!MILLSTONE_ID.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()))) {
                flagJob(server, data, job, borya, "Мельница была перемещена или заменена. Автосбор остановлен.");
                continue;
            }
            IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
            if (handler == null || handler.getSlots() < 10) {
                flagJob(server, data, job, borya, "Не удалось получить инвентарь мельницы. Проверь механизм вручную.");
                continue;
            }

            ItemStack input = handler.getStackInSlot(0);
            String inputId = input.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(input.getItem()).toString();
            if (!input.isEmpty() && (!job.inputItemId().equals(inputId) || input.getCount() > job.amount())) {
                flagJob(server, data, job, borya,
                        "Входной слот мельницы изменился посторонним предметом. Автосбор остановлен.");
                continue;
            }

            Map<String, Integer> observedOutputs = new java.util.LinkedHashMap<>();
            int outputCount = 0;
            boolean unexpectedOutput = false;
            for (int slot = 1; slot < handler.getSlots(); slot++) {
                ItemStack stack = handler.getStackInSlot(slot);
                if (stack.isEmpty()) continue;
                String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                Map<String, Integer> updated = dev.boryaplus.data.CreateMultiOutputRules.addObserved(
                        observedOutputs, itemId, stack.getCount());
                if (updated == null) {
                    unexpectedOutput = true;
                    break;
                }
                observedOutputs = updated;
                outputCount += stack.getCount();
            }
            Map<String, Integer> allObservedOutputs = new java.util.LinkedHashMap<>(job.collectedOutputs());
            for (var entry : observedOutputs.entrySet()) {
                Map<String, Integer> updated = dev.boryaplus.data.CreateMultiOutputRules.addObserved(
                        allObservedOutputs, entry.getKey(), entry.getValue());
                if (updated == null) {
                    unexpectedOutput = true;
                    break;
                }
                allObservedOutputs = updated;
            }
            if (unexpectedOutput || !dev.boryaplus.data.CreateMultiOutputRules.isWithinExpected(
                    job.expectedOutputs(), allObservedOutputs)) {
                flagJob(server, data, job, borya,
                        "В выходных слотах мельницы найден посторонний или лишний результат. Автосбор остановлен.");
                continue;
            }

            MachineState state = readMachineState(level.getBlockEntity(pos));
            if (!state.valid()) {
                if (level.getGameTime() - job.createdAt() >= 600L) {
                    flagJob(server, data, job, borya, "Не удалось проверить таймер мельницы. Проверь механизм вручную.");
                }
                continue;
            }
            if (input.isEmpty() || outputCount > 0) data.markCreateMillstoneJobRunning(job.id());

            ServerPlayer requester = server.getPlayerList().getPlayer(job.requesterId());
            boolean requesterCanAccess = requester != null && requester.serverLevel() == level
                    && requester.mayInteract(level, pos);
            boolean boryaNearby = requesterCanAccess && borya != null && borya.level() == level
                    && borya.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
            if (boryaNearby && outputCount > 0) {
                for (int slot = 1; slot < handler.getSlots(); slot++) {
                    ItemStack stack = handler.getStackInSlot(slot);
                    if (stack.isEmpty()) continue;
                    String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                    int expectedForItem = job.expectedOutputs().getOrDefault(itemId, 0);
                    int alreadyCollected = job.collectedOutputs().getOrDefault(itemId, 0);
                    int remainingExpected = Math.max(0, expectedForItem - alreadyCollected);
                    if (remainingExpected <= 0) continue;
                    int desired = Math.min(stack.getCount(), remainingExpected);
                    int fit = CreateRecipeCatalog.insertIntoBoryaBag(borya, stack, desired, true);
                    if (fit <= 0) {
                        if (data.updateCreateMillstoneJobNotice(job.id(),
                                "Результат мельницы готов, но мешок Бори заполнен.")) {
                            borya.bubble().сказать("Мешок заполнен. Освободи место, чтобы я забрал результат мельницы.");
                        }
                        break;
                    }
                    ItemStack extracted = handler.extractItem(slot, fit, false);
                    if (extracted.isEmpty()) continue;
                    int inserted = CreateRecipeCatalog.insertIntoBoryaBag(borya, extracted, extracted.getCount(), false);
                    if (inserted > 0) data.recordCreateMillstoneOutputCollected(job.id(), itemId, inserted);
                    if (inserted < extracted.getCount()) {
                        ItemStack remainder = extracted.copy();
                        remainder.shrink(inserted);
                        level.addFreshEntity(new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 1.0,
                                pos.getZ() + 0.5, remainder));
                        flagJob(server, data, job, borya,
                                "Не весь результат удалось поместить в мешок. Остаток оставлен рядом с мельницей.");
                        break;
                    }
                    outputCount -= inserted;
                }
            }

            if (input.isEmpty() && state.timer() <= 0
                    && job.outputsComplete()) {
                if (data.completeCreateMillstoneJob(job.id())) {
                    IntegrationManager.awardSkillExperience(server, IntegrationManager.CREATE, "mechanisms", 1);
                    long completedPlanId = data.completeCreateProductionPlanForMillstoneJob(job.id());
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
                                    ? "План Create #" + completedPlanId + " выполнен: результат мельницы собран в мешок Бори."
                                    : "Задание мельницы #" + job.id() + " выполнено: результат собран в мешок Бори."));
                    if (boryaNearby) borya.bubble().сказать("Забрал готовый результат из мельницы.");
                }
            } else if (input.isEmpty() && state.timer() <= 0
                    && outputCount + job.collectedOutputCount() < job.expectedOutputTotalCount()
                    && level.getGameTime() - job.createdAt() >= 600L) {
                flagJob(server, data, job, borya,
                        "Вход мельницы исчез, но ожидаемый результат не найден полностью. Проверь выходные слоты.");
            } else if ((!input.isEmpty() || state.timer() > 0) && state.speed() <= 0.001f
                    && level.getGameTime() - job.createdAt() >= 600L) {
                flagJob(server, data, job, borya, "Задание мельницы слишком долго ждёт вращения. Проверь механизм.");
            }
        }
    }

    private static MachineState readMachineState(Object blockEntity) {
        if (blockEntity == null) return new MachineState(false, 0, 0.0f);
        try {
            Field timer = blockEntity.getClass().getField("timer");
            Method speed = blockEntity.getClass().getMethod("getSpeed");
            float speedValue = Math.abs(((Number) speed.invoke(blockEntity)).floatValue());
            boolean speedRequirement = Boolean.TRUE.equals(
                    blockEntity.getClass().getMethod("isSpeedRequirementFulfilled").invoke(blockEntity));
            return new MachineState(true, Math.max(0, timer.getInt(blockEntity)),
                    speedRequirement ? speedValue : 0.0f);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return new MachineState(false, 0, 0.0f);
        }
    }

    private static void flagJob(MinecraftServer server, BoryaWorldData data,
                                BoryaWorldData.CreateMillstoneJob job, BoryaEntity borya, String notice) {
        if (!data.flagCreateMillstoneJobNeedsAttention(job.id(), notice)) return;
        data.flagCreateProductionPlanForMillstoneJob(job.id(), notice);
        ServerPlayer requester = server.getPlayerList().getPlayer(job.requesterId());
        if (requester != null) requester.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                "Задание мельницы #" + job.id() + ": " + notice));
        if (borya != null && borya.level() instanceof ServerLevel level
                && level.dimension().location().toString().equals(job.dimensionId())) {
            borya.bubble().сказать(notice);
        }
    }

    private record MachineState(boolean valid, int timer, float speed) {
    }

    private static MillingOutput resolveDeterministicOutput(ServerLevel level, ItemStack input)
            throws ReflectiveOperationException {
        ClassLoader loader = CreateMillstoneAdapter.class.getClassLoader();
        Class<?> handlerClass = Class.forName("net.neoforged.neoforge.items.ItemStackHandler", false, loader);
        Object inputHandler = handlerClass.getConstructor(int.class).newInstance(1);
        handlerClass.getMethod("setStackInSlot", int.class, ItemStack.class).invoke(inputHandler, 0, input.copy());
        Class<?> itemHandlerClass = Class.forName("net.neoforged.neoforge.items.IItemHandler", false, loader);
        Class<?> wrapperClass = Class.forName("net.neoforged.neoforge.items.wrapper.RecipeWrapper", false, loader);
        Object wrapper = wrapperClass.getConstructor(itemHandlerClass).newInstance(inputHandler);

        Class<?> recipeInputClass = RecipeInput.class;
        Class<?> levelClass = Level.class;
        Class<?> allTypesClass = Class.forName("com.simibubi.create.AllRecipeTypes", false, loader);
        Object millingType = allTypesClass.getField("MILLING").get(null);
        Method find = allTypesClass.getMethod("find", recipeInputClass, levelClass);
        Object rawOptional = find.invoke(millingType, wrapper, level);
        if (!(rawOptional instanceof Optional<?> optional) || optional.isEmpty()) return null;

        Object holder = optional.get();
        Object recipe = holder.getClass().getMethod("value").invoke(holder);
        Object rawFluids = recipe.getClass().getMethod("getFluidIngredients").invoke(recipe);
        if (rawFluids instanceof Collection<?> fluids && !fluids.isEmpty()) return null;
        Object rawResults = recipe.getClass().getMethod("getRollableResults").invoke(recipe);
        if (!(rawResults instanceof List<?> results) || results.isEmpty() || results.size() > 9) return null;
        if (!input.getCraftingRemainingItem().isEmpty()) return null;
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        Map<String, Integer> maxStackSizes = new java.util.LinkedHashMap<>();
        for (Object processingOutput : results) {
            float chance = ((Number) processingOutput.getClass().getMethod("getChance")
                    .invoke(processingOutput)).floatValue();
            if (!Float.isFinite(chance) || chance < 1.0f) return null;
            ItemStack output = (ItemStack) processingOutput.getClass().getMethod("getStack").invoke(processingOutput);
            ResourceLocation outputId = output.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(output.getItem());
            if (outputId == null || outputId.equals(BuiltInRegistries.ITEM.getKey(input.getItem()))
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

    private static boolean isMillstoneRunning(Object blockEntity) {
        try {
            Method getSpeed = blockEntity.getClass().getMethod("getSpeed");
            float speed = Math.abs(((Number) getSpeed.invoke(blockEntity)).floatValue());
            boolean speedRequirement = Boolean.TRUE.equals(
                    blockEntity.getClass().getMethod("isSpeedRequirementFulfilled").invoke(blockEntity));
            return speed > 0.001f && speedRequirement;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return false;
        }
    }

    private static BlockPos findNearestMillstone(
            ServerLevel level, BlockPos center, ServerPlayer requester
    ) {
        BlockPos nearest = null;
        long nearestDistance = Long.MAX_VALUE;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = center.getX() - SEARCH_RADIUS; x <= center.getX() + SEARCH_RADIUS; x++) {
            for (int y = Math.max(level.getMinBuildHeight(), center.getY() - VERTICAL_RANGE);
                 y <= Math.min(level.getMaxBuildHeight() - 1, center.getY() + VERTICAL_RANGE); y++) {
                for (int z = center.getZ() - SEARCH_RADIUS; z <= center.getZ() + SEARCH_RADIUS; z++) {
                    cursor.set(x, y, z);
                    if (!level.isLoaded(cursor) || !requester.mayInteract(level, cursor)) continue;
                    if (!MILLSTONE_ID.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(cursor).getBlock()))) continue;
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

    private record MillingOutput(Map<String, Integer> countsPerInput,
                                 Map<String, Integer> maxStackSizes) {
        private MillingOutput {
            countsPerInput = Map.copyOf(countsPerInput);
            maxStackSizes = Map.copyOf(maxStackSizes);
        }
    }

    public record FeedResult(boolean success, int inserted, BlockPos millstonePos, String message, long jobId) {
        public FeedResult(boolean success, int inserted, BlockPos millstonePos, String message) {
            this(success, inserted, millstonePos, message, 0L);
        }

        public FeedResult {
            inserted = Math.max(0, inserted);
            millstonePos = millstonePos == null ? BlockPos.ZERO : millstonePos;
            message = message == null ? "" : message;
            jobId = Math.max(0L, jobId);
        }
    }
}
