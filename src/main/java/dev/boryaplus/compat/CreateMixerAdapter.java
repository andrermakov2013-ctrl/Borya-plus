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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Safe one-item-input bridge to Create's native Basin/Mechanical Mixer processing. */
public final class CreateMixerAdapter {
    private static final ResourceLocation BASIN_ID =
            ResourceLocation.fromNamespaceAndPath("create", "basin");
    private static final ResourceLocation MIXER_ID =
            ResourceLocation.fromNamespaceAndPath("create", "mechanical_mixer");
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
        if (recipeOutput == null) {
            return new FeedResult(false, 0, basinPos,
                    "Автоподача принимает только рецепт миксера с одним ингредиентом, без жидкостей и с гарантированным одиночным выходом.");
        }

        long expectedTotal = (long) amount * recipeOutput.count();
        long capacity = 0L;
        for (int slot = OUTPUT_START; slot < items.getSlots(); slot++) {
            capacity += Math.min(items.getSlotLimit(slot), recipeOutput.maxStackSize());
        }
        if (expectedTotal > capacity) {
            return new FeedResult(false, 0, basinPos, "Для всего результата недостаточно свободной ёмкости Basin.");
        }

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
            recipeMatches = nativeBasinRecipeMatches(basin, level, offered, recipeOutput.itemId());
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
                        BuiltInRegistries.ITEM.getKey(offered.getItem()).toString(), recipeOutput.itemId(),
                        leftInBasin, recipeOutput.count(), level.getGameTime());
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
                BuiltInRegistries.ITEM.getKey(offered.getItem()).toString(), recipeOutput.itemId(),
                inserted, recipeOutput.count(), level.getGameTime());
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
            if (!(rawHolder instanceof RecipeHolder<?> holder)) continue;
            if (requiredRecipeId != null && !requiredRecipeId.equals(holder.id().toString())) continue;
            Object recipe = holder.value();
            if (!(recipe instanceof Recipe<?> typedRecipe) || typedRecipe.getIngredients().size() != 1
                    || !typedRecipe.getIngredients().getFirst().test(input)) continue;
            Object rawFluids = recipe.getClass().getMethod("getFluidIngredients").invoke(recipe);
            if (rawFluids instanceof List<?> fluidList && !fluidList.isEmpty()) continue;
            Object rawFluidOutputs = recipe.getClass().getMethod("getFluidResults").invoke(recipe);
            if (rawFluidOutputs instanceof List<?> fluidResults && !fluidResults.isEmpty()) continue;
            Object rawOutputs = recipe.getClass().getMethod("getRollableResults").invoke(recipe);
            if (!(rawOutputs instanceof List<?> outputs) || outputs.size() != 1) continue;
            Object processingOutput = outputs.getFirst();
            float chance = ((Number) processingOutput.getClass().getMethod("getChance")
                    .invoke(processingOutput)).floatValue();
            if (chance < 1.0f) continue;
            ItemStack output = (ItemStack) processingOutput.getClass().getMethod("getStack").invoke(processingOutput);
            ResourceLocation outputId = output.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(output.getItem());
            if (outputId == null || outputId.equals(BuiltInRegistries.ITEM.getKey(input.getItem()))
                    || (requiredOutputId != null && !requiredOutputId.equals(outputId.toString()))
                    || !input.getCraftingRemainingItem().isEmpty()) continue;
            match = new MillingOutput(outputId.toString(), output.getCount(), output.getMaxStackSize());
            matches++;
        }
        return matches == 1 ? match : null;
    }

    private static boolean nativeBasinRecipeMatches(
            Object basin, ServerLevel level, ItemStack input, String requiredOutputId
    ) throws ReflectiveOperationException {
        ClassLoader loader = CreateMixerAdapter.class.getClassLoader();
        Class<?> basinClass = Class.forName("com.simibubi.create.content.processing.basin.BasinBlockEntity", false, loader);
        Class<?> basinRecipeClass = Class.forName("com.simibubi.create.content.processing.basin.BasinRecipe", false, loader);
        Method match = basinRecipeClass.getMethod("match", basinClass, Recipe.class);
        MillingOutput expected = resolveDeterministicMixingOutput(level, input, requiredOutputId, null);
        if (expected == null) return false;

        Class<?> allTypesClass = Class.forName("com.simibubi.create.AllRecipeTypes", false, loader);
        Object mixingType = allTypesClass.getField("MIXING").get(null);
        Object rawType = allTypesClass.getMethod("getType").invoke(mixingType);
        Method getAllRecipes = RecipeManager.class.getMethod("getAllRecipesFor", RecipeType.class);
        Object rawRecipes = getAllRecipes.invoke(level.getRecipeManager(), rawType);
        if (!(rawRecipes instanceof List<?> recipes)) return false;

        for (Object rawHolder : recipes) {
            if (!(rawHolder instanceof RecipeHolder<?> holder)) continue;
            Object recipe = holder.value();
            if (!(recipe instanceof Recipe<?> typedRecipe) || typedRecipe.getIngredients().size() != 1
                    || !typedRecipe.getIngredients().getFirst().test(input)) continue;
            Object rawFluids = recipe.getClass().getMethod("getFluidIngredients").invoke(recipe);
            if (rawFluids instanceof List<?> fluidList && !fluidList.isEmpty()) continue;
            Object rawFluidOutputs = recipe.getClass().getMethod("getFluidResults").invoke(recipe);
            if (rawFluidOutputs instanceof List<?> fluidResults && !fluidResults.isEmpty()) continue;
            Object rawOutputs = recipe.getClass().getMethod("getRollableResults").invoke(recipe);
            if (!(rawOutputs instanceof List<?> outputs) || outputs.size() != 1) continue;
            Object processingOutput = outputs.getFirst();
            float chance = ((Number) processingOutput.getClass().getMethod("getChance")
                    .invoke(processingOutput)).floatValue();
            ItemStack output = (ItemStack) processingOutput.getClass().getMethod("getStack").invoke(processingOutput);
            ResourceLocation outputId = output.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(output.getItem());
            if (chance >= 1.0f && outputId != null
                    && expected.itemId().equals(outputId.toString())
                    && output.getCount() == expected.count()) {
                return Boolean.TRUE.equals(match.invoke(null, basin, recipe));
            }
        }
        return false;
    }

    private static boolean hasEmptyBasinOutputBuffer(Object basin) {
        if (basin == null) return false;
        try {
            Field outputBuffer = basin.getClass().getDeclaredField("spoutputBuffer");
            if (!outputBuffer.trySetAccessible()) return false;
            Object raw = outputBuffer.get(basin);
            return raw instanceof List<?> outputs && outputs.isEmpty();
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

            // Basin sends outputs to an inventory/handler below it when one exists.
            // Require a plain support block so the tracked result remains in Basin output slots.
            BlockPos outputPos = basinPos.below();
            if (!level.isLoaded(outputPos) || level.getBlockEntity(outputPos) != null) return false;
            if (level.getCapability(Capabilities.ItemHandler.BLOCK, outputPos,
                    net.minecraft.core.Direction.UP) != null) return false;
            return level.getCapability(Capabilities.FluidHandler.BLOCK, outputPos,
                    net.minecraft.core.Direction.UP) == null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return false;
        }
    }

    private static boolean isMixerRunning(Object mixer) {
        if (mixer == null) return false;
        try {
            return Math.abs(((Number) mixer.getClass().getMethod("getSpeed").invoke(mixer)).floatValue()) > 0.001f;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return false;
        }
    }

    private static BlockPos findNearestMixerBasin(ServerLevel level, BlockPos center, ServerPlayer requester) {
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
                    BlockPos mixerPos = cursor.above(2);
                    if (!level.isLoaded(mixerPos) || !level.isLoaded(cursor.below())
                            || !requester.mayInteract(level, mixerPos)
                            || !MIXER_ID.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(mixerPos).getBlock()))
                            || level.getBlockEntity(cursor) == null || level.getBlockEntity(mixerPos) == null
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
            if (!BASIN_ID.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()))
                    || !MIXER_ID.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos.above(2)).getBlock()))
                    || !hasDownwardOutput(level, pos)) {
                flagJob(server, data, job, borya, "Basin или миксер был перемещён/изменён. Автосбор остановлен.");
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
            ItemStack input = ItemStack.EMPTY;
            for (int slot = 0; slot < INPUT_SLOTS; slot++) {
                ItemStack stack = items.getStackInSlot(slot);
                if (stack.isEmpty()) continue;
                if (slot != 0 || !job.inputItemId().equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())
                        || stack.getCount() > job.amount()) { badInput = true; break; }
                input = stack;
            }
            if (badInput) {
                flagJob(server, data, job, borya, "Входные слоты Basin изменились посторонними предметами.");
                continue;
            }

            int outputCount = 0;
            boolean badOutput = false;
            for (int slot = OUTPUT_START; slot < items.getSlots(); slot++) {
                ItemStack stack = items.getStackInSlot(slot);
                if (stack.isEmpty()) continue;
                if (!job.outputItemId().equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())) {
                    badOutput = true; break;
                }
                outputCount += stack.getCount();
            }
            if (badOutput || outputCount + job.collectedOutputCount() > job.expectedOutputCount()) {
                flagJob(server, data, job, borya, "В выходных слотах Basin найден посторонний или лишний результат.");
                continue;
            }

            Object mixer = level.getBlockEntity(pos.above(2));
            MixerState state = readMixerState(mixer);
            if (!state.valid()) {
                if (level.getGameTime() - job.createdAt() >= 600L)
                    flagJob(server, data, job, borya, "Не удалось проверить состояние механического миксера.");
                continue;
            }
            if (input.isEmpty() || outputCount > 0) data.markCreateMixerJobRunning(job.id());

            ServerPlayer requester = server.getPlayerList().getPlayer(job.requesterId());
            boolean requesterCanAccess = requester != null && requester.serverLevel() == level
                    && requester.mayInteract(level, pos) && requester.mayInteract(level, pos.above(2));
            boolean boryaNearby = requesterCanAccess && borya != null && borya.level() == level
                    && borya.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
            if (boryaNearby && outputCount > 0 && !state.running()) {
                for (int slot = OUTPUT_START; slot < items.getSlots(); slot++) {
                    int remainingExpected = Math.max(0, job.expectedOutputCount() - job.collectedOutputCount());
                    if (remainingExpected <= 0) break;
                    ItemStack stack = items.getStackInSlot(slot);
                    if (stack.isEmpty()) continue;
                    int desired = Math.min(stack.getCount(), remainingExpected);
                    int fit = insertIntoContainer(borya.bag(), stack, desired, false);
                    if (fit <= 0) {
                        if (data.updateCreateMixerJobNotice(job.id(), "Результат миксера готов, но мешок Бори заполнен.")
                                && boryaNearby) borya.bubble().сказать("Мешок заполнен. Освободи место для результата миксера.");
                        break;
                    }
                    ItemStack extracted = items.extractItem(slot, fit, false);
                    if (extracted.isEmpty()) continue;
                    int inserted = insertIntoContainer(borya.bag(), extracted, extracted.getCount(), true);
                    if (inserted > 0) data.recordCreateMixerOutputCollected(job.id(), inserted);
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

            boolean inputEmpty = true;
            for (int slot = 0; slot < INPUT_SLOTS; slot++) if (!items.getStackInSlot(slot).isEmpty()) inputEmpty = false;
            if (inputEmpty && !state.running() && state.runningTicks() == 0
                    && job.collectedOutputCount() >= job.expectedOutputCount()) {
                if (data.completeCreateMixerJob(job.id())) {
                    IntegrationManager.awardSkillExperience(server, IntegrationManager.CREATE, "mechanisms", 1);
                    long completedPlanId = data.completeCreateProductionPlanForMixerJob(job.id());
                    if (requester != null) requester.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                            completedPlanId > 0
                                    ? "План Create #" + completedPlanId + " выполнен: результат миксера собран в мешок Бори."
                                    : "Задание миксера #" + job.id() + " выполнено: результат собран в мешок Бори."));
                    if (boryaNearby) borya.bubble().сказать("Забрал готовый результат из миксера.");
                }
            } else if (inputEmpty && !state.running() && state.runningTicks() == 0
                    && outputCount + job.collectedOutputCount() < job.expectedOutputCount()
                    && level.getGameTime() - job.createdAt() >= 600L) {
                flagJob(server, data, job, borya, "Вход Basin исчез, но ожидаемый результат не найден полностью.");
            } else if (!inputEmpty && !state.running() && level.getGameTime() - job.createdAt() >= 600L) {
                flagJob(server, data, job, borya, "Механический миксер не начал штатную обработку. Проверь нагрев и фильтр Basin.");
            } else if (!inputEmpty && state.running() && level.getGameTime() - job.createdAt() >= 24000L) {
                flagJob(server, data, job, borya, "Цикл механического миксера выполняется слишком долго. Проверь механизм.");
            }
        }
    }

    private static MixerState readMixerState(Object mixer) {
        if (mixer == null) return new MixerState(false, false, 0);
        try {
            boolean running = mixer.getClass().getField("running").getBoolean(mixer);
            int runningTicks = mixer.getClass().getField("runningTicks").getInt(mixer);
            return new MixerState(true, running, runningTicks);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return new MixerState(false, false, 0);
        }
    }

    private static int insertIntoContainer(Container inventory, ItemStack stack, int requested, boolean commit) {
        if (stack.isEmpty() || requested < 1) return 0;
        List<ItemStack> planned = new ArrayList<>(inventory.getContainerSize());
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) planned.add(inventory.getItem(slot).copy());
        int remaining = Math.min(requested, stack.getCount());
        for (int slot = 0; slot < planned.size() && remaining > 0; slot++) {
            if (!inventory.canPlaceItem(slot, stack)) continue;
            ItemStack existing = planned.get(slot);
            if (existing.isEmpty()) {
                int moved = Math.min(remaining, Math.min(inventory.getMaxStackSize(), stack.getMaxStackSize()));
                planned.set(slot, stack.copyWithCount(moved)); remaining -= moved;
            } else if (ItemStack.isSameItemSameComponents(existing, stack)) {
                int limit = Math.min(inventory.getMaxStackSize(), existing.getMaxStackSize());
                int moved = Math.min(remaining, Math.max(0, limit - existing.getCount()));
                if (moved > 0) { existing.grow(moved); remaining -= moved; }
            }
        }
        int inserted = Math.min(requested, stack.getCount()) - remaining;
        if (commit && inserted > 0) {
            for (int slot = 0; slot < planned.size(); slot++) inventory.setItem(slot, planned.get(slot));
            inventory.setChanged();
        }
        return inserted;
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

    private record MillingOutput(String itemId, int count, int maxStackSize) { }
    private record MixerState(boolean valid, boolean running, int runningTicks) { }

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
