package dev.boryaplus.compat;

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

import java.lang.reflect.Method;

/**
 * Optional Create mechanical-press bridge.
 *
 * The adapter asks Create's own press block entity to simulate its native
 * world-item recipe check, then places a real ItemEntity beneath the press.
 * Create's PressingBehaviour remains responsible for starting and completing
 * the processing cycle. No Create internals or timers are mutated.
 */
public final class CreatePressAdapter {
    private static final ResourceLocation PRESS_ID =
            ResourceLocation.fromNamespaceAndPath("create", "mechanical_press");
    private static final int SEARCH_RADIUS = 12;
    private static final int VERTICAL_RANGE = 6;
    private static final int PICKUP_DELAY_TICKS = 300;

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

        // Create scans grounded item entities in the air block immediately
        // below the press. The block two levels below must support the item.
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

        Container bag = borya.bag();
        if (bagSlot >= bag.getContainerSize()) {
            return new FeedResult(false, 0, pressPos, "Такого слота в мешке Бори нет.");
        }
        ItemStack stored = bag.getItem(bagSlot);
        if (stored.isEmpty()) {
            return new FeedResult(false, 0, pressPos, "Выбранный слот мешка пуст.");
        }

        int amount = Math.min(requestedAmount, stored.getCount());
        ItemStack offered = stored.copy();
        offered.setCount(amount);
        double x = itemSpace.getX() + 0.5;
        double y = itemSpace.getY() + 0.05;
        double z = itemSpace.getZ() + 0.5;
        ItemEntity probe = new ItemEntity(level, x, y, z, offered.copy());

        try {
            Method simulate = pressEntity.getClass().getMethod("tryProcessInWorld", ItemEntity.class, boolean.class);
            Object accepted = simulate.invoke(pressEntity, probe, true);
            if (!Boolean.TRUE.equals(accepted)) {
                return new FeedResult(false, 0, pressPos,
                        "Пресс не знает рецепт для этого предмета. Материалы остались в мешке Бори.");
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return new FeedResult(false, 0, pressPos,
                    "Не удалось безопасно проверить рецепт пресса ("
                            + error.getClass().getSimpleName() + ").");
        }

        ItemStack current = bag.getItem(bagSlot);
        if (current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stored)
                || current.getCount() < amount) {
            return new FeedResult(false, 0, pressPos,
                    "Содержимое мешка изменилось во время проверки. Предметы не переданы.");
        }

        ItemEntity input = new ItemEntity(level, x, y, z, offered.copy());
        input.setPickUpDelay(PICKUP_DELAY_TICKS);
        if (!level.addFreshEntity(input)) {
            return new FeedResult(false, 0, pressPos,
                    "Не удалось разместить предмет под прессом. Мешок не изменён.");
        }

        ItemStack remaining = current.copy();
        remaining.shrink(amount);
        bag.setItem(bagSlot, remaining.isEmpty() ? ItemStack.EMPTY : remaining);
        bag.setChanged();

        IntegrationManager.recordUse(level.getServer(), IntegrationManager.CREATE);
        IntegrationManager.awardSkillExperience(
                level.getServer(), IntegrationManager.CREATE, "mechanisms", 1);

        return new FeedResult(true, amount, pressPos,
                "Боря передал предметы прессу. Дальше цикл обработки выполняет сам Create.");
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

    public record FeedResult(boolean success, int inserted, BlockPos pressPos, String message) {
        public FeedResult {
            inserted = Math.max(0, inserted);
            pressPos = pressPos == null ? BlockPos.ZERO : pressPos;
            message = message == null ? "" : message;
        }
    }
}
