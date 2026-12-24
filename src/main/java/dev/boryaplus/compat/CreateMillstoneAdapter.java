package dev.boryaplus.compat;

import net.donila.friend.entity.BoryaEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Transaction boundary for feeding Borya's own bag into a Create Millstone.
 *
 * The adapter deliberately uses only NeoForge's generic item-handler capability.
 * It does not link Create classes, mutate Create internals, or advance processing
 * timers. The Millstone accepts an item only when its native handler accepts it,
 * which includes Create's own recipe validation.
 */
public final class CreateMillstoneAdapter {
    private CreateMillstoneAdapter() {
    }

    public static TransferResult feedFromBag(
            ServerLevel level,
            BlockPos millstonePos,
            ServerPlayer requester,
            BoryaEntity borya,
            int bagSlot,
            int requestedAmount
    ) {
        if (!ModCompat.isLoaded(ModCompat.CREATE)) {
            return new TransferResult(false, 0, "Create не установлен.");
        }
        if (level == null || millstonePos == null || requester == null || borya == null
                || requester.serverLevel() != level || borya.level() != level
                || requestedAmount < 1 || bagSlot < 0
                || !borya.isAlive() || borya.isSleeping() || borya.вОбмороке()) {
            return new TransferResult(false, 0, "Некорректный запрос или Боря сейчас не может работать.");
        }
        if (!level.isLoaded(millstonePos) || !requester.mayInteract(level, millstonePos)) {
            return new TransferResult(false, 0, "Мельница не загружена или у тебя нет доступа к ней.");
        }
        if (borya.distanceToSqr(millstonePos.getX() + 0.5, millstonePos.getY() + 0.5,
                millstonePos.getZ() + 0.5) > 64.0
                || requester.distanceToSqr(millstonePos.getX() + 0.5, millstonePos.getY() + 0.5,
                millstonePos.getZ() + 0.5) > 64.0) {
            return new TransferResult(false, 0, "Боря и заказчик должны находиться не дальше 8 блоков от мельницы.");
        }

        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(millstonePos).getBlock());
        if (!new ResourceLocation("create", "millstone").equals(blockId)) {
            return new TransferResult(false, 0, "В указанной точке нет мельницы Create.");
        }

        IItemHandler millstone = level.getCapability(Capabilities.ItemHandler.BLOCK, millstonePos, null);
        if (millstone == null) {
            return new TransferResult(false, 0, "Мельница не предоставляет доступный инвентарь.");
        }

        Container bag = borya.bag();
        if (bagSlot >= bag.getContainerSize()) {
            return new TransferResult(false, 0, "Такого слота в мешке Бори нет.");
        }
        ItemStack stored = bag.getItem(bagSlot);
        if (stored.isEmpty()) {
            return new TransferResult(false, 0, "Выбранный слот мешка пуст.");
        }

        int amount = Math.min(requestedAmount, stored.getCount());
        ItemStack offered = stored.copy();
        offered.setCount(amount);
        ItemStack simulatedRemainder = insertAcrossSlots(millstone, offered.copy(), true);
        int accepted = amount - simulatedRemainder.getCount();
        if (accepted <= 0) {
            return new TransferResult(false, 0,
                    "Мельница не принимает этот предмет. Проверь рецепт и свободное место.");
        }

        // Re-read the source immediately before mutation. The command/task runs on
        // the server thread, but this guards against stale slot assumptions.
        ItemStack current = bag.getItem(bagSlot);
        if (current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stored)
                || current.getCount() < accepted) {
            return new TransferResult(false, 0, "Содержимое мешка изменилось. Повтори действие.");
        }

        ItemStack extracted = current.copy();
        extracted.setCount(accepted);
        ItemStack remainingInBag = current.copy();
        remainingInBag.shrink(accepted);
        bag.setItem(bagSlot, remainingInBag.isEmpty() ? ItemStack.EMPTY : remainingInBag);

        ItemStack actualRemainder = insertAcrossSlots(millstone, extracted.copy(), false);
        int inserted = accepted - actualRemainder.getCount();
        if (!actualRemainder.isEmpty()) {
            // If the machine changed between simulation and insertion, return every
            // unaccepted item to the original slot when possible; otherwise drop it
            // beside Borya. Never delete or duplicate the remainder.
            ItemStack slotNow = bag.getItem(bagSlot);
            if (slotNow.isEmpty()) {
                bag.setItem(bagSlot, actualRemainder.copy());
            } else if (ItemStack.isSameItemSameComponents(slotNow, actualRemainder)
                    && slotNow.getCount() + actualRemainder.getCount() <= slotNow.getMaxStackSize()) {
                ItemStack restored = slotNow.copy();
                restored.grow(actualRemainder.getCount());
                bag.setItem(bagSlot, restored);
            } else {
                borya.spawnAtLocation(actualRemainder.copy());
            }
        }
        bag.setChanged();

        if (inserted > 0) {
            IntegrationManager.recordUse(level.getServer(), IntegrationManager.CREATE);
            IntegrationManager.awardSkillExperience(
                    level.getServer(), IntegrationManager.CREATE, "mechanisms", 2);
        }
        return new TransferResult(inserted > 0, inserted,
                inserted == 0 ? "Мельница не приняла предметы при фактической передаче." : "");
    }

    private static ItemStack insertAcrossSlots(IItemHandler handler, ItemStack stack, boolean simulate) {
        ItemStack remainder = stack;
        for (int slot = 0; slot < handler.getSlots() && !remainder.isEmpty(); slot++) {
            remainder = handler.insertItem(slot, remainder, simulate);
        }
        return remainder;
    }

    public record TransferResult(boolean success, int inserted, String message) {
        public TransferResult {
            inserted = Math.max(0, inserted);
            message = message == null ? "" : message;
        }
    }
}
