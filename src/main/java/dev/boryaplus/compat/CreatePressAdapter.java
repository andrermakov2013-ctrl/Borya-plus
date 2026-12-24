package dev.boryaplus.compat;

import dev.boryaplus.data.BoryaWorldData;
import net.donila.friend.entity.BoryaEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Optional Create mechanical-press bridge.
 *
 * Inputs are submitted as individual ItemEntities so Create can process them
 * with its native per-entity path. Each entity is linked to a persistent job.
 * The adapter never changes Create's processing fields or timers.
 */
public final class CreatePressAdapter {
    private static final ResourceLocation PRESS_ID =
            ResourceLocation.fromNamespaceAndPath("create", "mechanical_press");
    private static final int SEARCH_RADIUS = 12;
    private static final int VERTICAL_RANGE = 6;
    private static final int PICKUP_DELAY_TICKS = 32767;

    private CreatePressAdapter() {
    }

    public static FeedResult feedNearestPress(
            ServerLevel level, ServerPlayer requester, BoryaEntity borya,
            int bagSlot, int requestedAmount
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

        BlockPos pressPos = findNearestPress(level, borya.blockPosition(), requester);
        if (pressPos == null) {
            return new FeedResult(false, 0, BlockPos.ZERO,
                    "Рядом нет доступного механического пресса Create.");
        }
        if (borya.distanceToSqr(pressPos.getX() + 0.5, pressPos.getY() + 0.5,
                pressPos.getZ() + 0.5) > 64.0
                || requester.distanceToSqr(pressPos.getX() + 0.5, pressPos.getY() + 0.5,
                pressPos.getZ() + 0.5) > 64.0) {
            return new FeedResult(false, 0, pressPos,
                    "Боря и заказчик должны находиться не дальше 8 блоков от пресса.");
        }

        BlockPos itemSpace = pressPos.below();
        BlockPos supportPos = pressPos.below(2);
        ResourceLocation supportId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(supportPos).getBlock());
        boolean reservedProcessingSurface = supportId != null && "create".equals(supportId.getNamespace())
                && (supportId.getPath().equals("basin") || supportId.getPath().startsWith("belt"));
        if (!level.isLoaded(itemSpace) || !level.isLoaded(supportPos)
                || !level.getBlockState(itemSpace).getCollisionShape(level, itemSpace).isEmpty()
                || level.getBlockState(supportPos).getCollisionShape(level, supportPos).isEmpty()
                || reservedProcessingSurface
                || !requester.mayInteract(level, itemSpace)
                || !requester.mayInteract(level, supportPos)) {
            return new FeedResult(false, 0, pressPos,
                    "Под прессом нет свободного места с опорным блоком для предмета.");
        }

        var pressEntity = level.getBlockEntity(pressPos);
        if (pressEntity == null) {
            return new FeedResult(false, 0, pressPos, "У пресса нет доступного блока-объекта.");
        }
        PressState pressState = readPressState(pressEntity);
        if (pressState == PressState.UNKNOWN) {
            return new FeedResult(false, 0, pressPos,
                    "Не удалось проверить состояние пресса. Предметы не переданы.");
        }
        if (pressState == PressState.RUNNING) {
            return new FeedResult(false, 0, pressPos,
                    "Пресс уже выполняет другой цикл. Дождись его завершения.");
        }
        AABB processingArea = new AABB(pressPos.below()).deflate(0.125);
        if (!level.getEntitiesOfClass(ItemEntity.class, processingArea).isEmpty()) {
            return new FeedResult(false, 0, pressPos,
                    "Под прессом уже лежат предметы. Сначала освободи зону обработки.");
        }

        Container bag = borya.bag();
        if (bagSlot >= bag.getContainerSize()) {
            return new FeedResult(false, 0, pressPos, "Такого слота в мешке Бори нет.");
        }
        ItemStack stored = bag.getItem(bagSlot);
        if (stored.isEmpty()) {
            return new FeedResult(false, 0, pressPos, "Выбранный слот мешка пуст.");
        }

        int amount = Math.min(requestedAmount, stored.getCount());
        ItemStack oneInput = stored.copyWithCount(1);
        String inputItemId = BuiltInRegistries.ITEM.getKey(oneInput.getItem()).toString();
        String expectedOutputId;
        try {
            Method simulate = pressEntity.getClass().getMethod(
                    "tryProcessInWorld", ItemEntity.class, boolean.class);
            ItemEntity probe = new ItemEntity(level,
                    itemSpace.getX() + 0.5, itemSpace.getY() + 0.05, itemSpace.getZ() + 0.5,
                    oneInput.copy());
            Object accepted = simulate.invoke(pressEntity, probe, true);
            if (!Boolean.TRUE.equals(accepted)) {
                return new FeedResult(false, 0, pressPos,
                        "Пресс не знает рецепт для этого предмета. Материалы остались в мешке Бори.");
            }
            expectedOutputId = resolveSingleOutputId(pressEntity, oneInput);
            if (expectedOutputId == null) {
                return new FeedResult(false, 0, pressPos,
                        "У рецепта нет одного однозначного результата для безопасного отслеживания. Предметы не переданы.");
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return new FeedResult(false, 0, pressPos,
                    "Не удалось безопасно проверить рецепт пресса ("
                            + error.getClass().getSimpleName() + ").");
        }

        BoryaWorldData data = BoryaWorldData.get(level.getServer());
        if (!data.canAddCreatePressJobs(amount)) {
            return new FeedResult(false, 0, pressPos,
                    "В очереди недостаточно места для отслеживания всех предметов. Мешок не изменён.");
        }

        ItemStack current = bag.getItem(bagSlot);
        if (current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stored)
                || current.getCount() < amount) {
            return new FeedResult(false, 0, pressPos,
                    "Содержимое мешка изменилось во время проверки. Предметы не переданы.");
        }

        double x = itemSpace.getX() + 0.5;
        double y = itemSpace.getY() + 0.05;
        double z = itemSpace.getZ() + 0.5;
        List<ItemEntity> spawned = new ArrayList<>();
        List<Long> jobIds = new ArrayList<>();
        for (int i = 0; i < amount; i++) {
            ItemEntity input = new ItemEntity(level, x, y, z, oneInput.copy());
            input.setPickUpDelay(PICKUP_DELAY_TICKS);
            if (!level.addFreshEntity(input)) {
                rollback(level, data, spawned, jobIds);
                return new FeedResult(false, 0, pressPos,
                        "Не удалось разместить все предметы под прессом. Мешок не изменён.");
            }
            spawned.add(input);
            BoryaWorldData.CreatePressJob job = data.addCreatePressJob(
                    requester.getUUID(), level.dimension().location().toString(),
                    pressPos.getX(), pressPos.getY(), pressPos.getZ(),
                    input.getUUID(), inputItemId, expectedOutputId, level.getGameTime());
            if (job == null) {
                rollback(level, data, spawned, jobIds);
                return new FeedResult(false, 0, pressPos,
                        "Не удалось зарегистрировать все циклы пресса. Предметы возвращены в мешок.");
            }
            jobIds.add(job.id());
        }

        ItemStack remaining = current.copy();
        remaining.shrink(amount);
        bag.setItem(bagSlot, remaining.isEmpty() ? ItemStack.EMPTY : remaining);
        bag.setChanged();

        IntegrationManager.recordUse(level.getServer(), IntegrationManager.CREATE);
        IntegrationManager.awardSkillExperience(
                level.getServer(), IntegrationManager.CREATE, "mechanisms", 1);

        return new FeedResult(true, amount, pressPos,
                "Боря передал " + amount + " предмет(ов) прессу. Готовый результат будет проверен и собран отдельно.");
    }

    private static void rollback(ServerLevel level, BoryaWorldData data,
                                 List<ItemEntity> spawned, List<Long> jobIds) {
        for (ItemEntity entity : spawned) {
            entity.discard();
        }
        for (long jobId : jobIds) {
            data.cancelCreatePressJob(jobId);
        }
    }

    private static String resolveSingleOutputId(Object pressEntity, ItemStack input)
            throws ReflectiveOperationException {
        Method getRecipe = pressEntity.getClass().getMethod("getRecipe", ItemStack.class);
        Object rawOptional = getRecipe.invoke(pressEntity, input);
        if (!(rawOptional instanceof Optional<?> optional) || optional.isEmpty()) return null;
        Object holder = optional.get();
        Method value = holder.getClass().getMethod("value");
        Object recipe = value.invoke(holder);
        Method getOutputs = recipe.getClass().getMethod("getRollableResultsAsItemStacks");
        Object rawOutputs = getOutputs.invoke(recipe);
        if (!(rawOutputs instanceof List<?> outputs) || outputs.size() != 1
                || !(outputs.getFirst() instanceof ItemStack output) || output.isEmpty()) {
            return null;
        }
        ResourceLocation inputId = BuiltInRegistries.ITEM.getKey(input.getItem());
        ResourceLocation outputId = BuiltInRegistries.ITEM.getKey(output.getItem());
        if (inputId == null || outputId == null || inputId.equals(outputId)) return null;
        return outputId.toString();
    }

    public static PressState readPressState(ServerLevel level, BlockPos pressPos) {
        if (level == null || pressPos == null || !level.isLoaded(pressPos)) return PressState.UNKNOWN;
        Object pressEntity = level.getBlockEntity(pressPos);
        if (pressEntity == null) return PressState.UNKNOWN;
        return readPressState(pressEntity);
    }

    private static PressState readPressState(Object pressEntity) {
        try {
            Method getBehaviour = pressEntity.getClass().getMethod("getPressingBehaviour");
            Object behaviour = getBehaviour.invoke(pressEntity);
            if (behaviour == null) return PressState.UNKNOWN;
            Field running = behaviour.getClass().getField("running");
            return running.getBoolean(behaviour) ? PressState.RUNNING : PressState.IDLE;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return PressState.UNKNOWN;
        }
    }

    private static BlockPos findNearestPress(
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
                    BlockState state = level.getBlockState(cursor);
                    if (!PRESS_ID.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()))) continue;
                    BlockPos candidate = cursor.immutable();
                    long dx = (long) candidate.getX() - center.getX();
                    long dy = (long) candidate.getY() - center.getY();
                    long dz = (long) candidate.getZ() - center.getZ();
                    long distance = dx * dx + dy * dy + dz * dz;
                    if (distance < nearestDistance) {
                        nearest = candidate;
                        nearestDistance = distance;
                    }
                }
            }
        }
        return nearest;
    }

    public enum PressState {
        RUNNING,
        IDLE,
        UNKNOWN
    }

    public record FeedResult(boolean success, int inserted, BlockPos pressPos, String message) {
        public FeedResult {
            inserted = Math.max(0, inserted);
            pressPos = pressPos == null ? BlockPos.ZERO : pressPos;
            message = message == null ? "" : message;
        }
    }
}
