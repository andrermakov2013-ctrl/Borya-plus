package dev.boryaplus.compat;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.ResourceLocation;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only bridge to Sophisticated Backpacks.
 *
 * The bridge deliberately uses reflection: Borya Plus can load without either
 * Sophisticated mod, and an API mismatch disables only the affected snapshot
 * rather than breaking the base mod. No inventory or upgrade is modified.
 */
public final class SophisticatedBackpackAdapter {
    private static final String WRAPPER_CLASS =
            "net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper";

    private SophisticatedBackpackAdapter() {
    }

    public static Snapshot inspect(ItemStack stack) {
        if (stack == null || stack.isEmpty()
                || !ModCompat.isLoaded(ModCompat.SOPHISTICATED_BACKPACKS)
                || !isBackpack(stack)) {
            return null;
        }

        try {
            Class<?> wrapperType = Class.forName(
                    WRAPPER_CLASS, false, SophisticatedBackpackAdapter.class.getClassLoader());
            Object wrapper = wrapperType.getMethod("fromStack", ItemStack.class).invoke(null, stack);
            if (wrapper == null) return null;

            Object rawId = invokeOptional(wrapper, "getContentsUuid");
            UUID contentsId = BackpackContentsIdentity.from(rawId);

            // Sophisticated's wrapper lazily creates its storage UUID when
            // getInventoryHandler() is requested for a previously untouched
            // backpack. Resource scans must remain observational: merely
            // looking inside an empty backpack must not initialize/mutate it.
            if (!BackpackContentsIdentity.hasContents(rawId)) {
                return new Snapshot(null, List.of(), List.of(), 0, 0, List.of(),
                        new EnergyAmount(0, 0));
            }

            Object inventoryHandler = invokeOptional(wrapper, "getInventoryHandler");
            Object upgradeHandler = invokeOptional(wrapper, "getUpgradeHandler");
            // A failed capability lookup must not look like an empty backpack:
            // that would make stock planning report resources as unavailable.
            if (inventoryHandler == null || upgradeHandler == null) return null;
            List<ItemStack> contents = readItemHandler(inventoryHandler);
            List<ItemStack> upgrades = readItemHandler(upgradeHandler);
            if (contents == null || upgrades == null) return null;
            int inventorySlots = readSlotCount(inventoryHandler);
            int upgradeSlots = readSlotCount(upgradeHandler);
            List<FluidAmount> fluids = readFluids(invokeOptional(wrapper, "getFluidHandler"));
            EnergyAmount energy = readEnergy(invokeOptional(wrapper, "getEnergyStorage"));

            return new Snapshot(contentsId, contents, upgrades, inventorySlots, upgradeSlots, fluids, energy);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            return null;
        }
    }

    private static boolean isBackpack(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id != null && ModCompat.SOPHISTICATED_BACKPACKS.equals(id.getNamespace())
                && id.getPath().contains("backpack");
    }

    private static int readSlotCount(Object handler) {
        if (handler == null) return 0;
        try {
            return Math.max(0, ((Number) invoke(handler, "getSlots")).intValue());
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return 0;
        }
    }

    private static List<ItemStack> readItemHandler(Object handler) {
        if (handler == null) return null;
        try {
            int slots = ((Number) invoke(handler, "getSlots")).intValue();
            List<ItemStack> result = new ArrayList<>(Math.max(0, slots));
            for (int slot = 0; slot < slots; slot++) {
                Object value = invoke(handler, "getStackInSlot", new Class<?>[]{int.class}, slot);
                if (value instanceof ItemStack item && !item.isEmpty()) result.add(item.copy());
            }
            return List.copyOf(result);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static List<FluidAmount> readFluids(Object optionalHandler) {
        Object handler = unwrapOptional(optionalHandler);
        if (handler == null) return List.of();
        try {
            int tanks = ((Number) invoke(handler, "getTanks")).intValue();
            List<FluidAmount> result = new ArrayList<>();
            for (int tank = 0; tank < tanks; tank++) {
                Object fluidStack = invoke(handler, "getFluidInTank", new Class<?>[]{int.class}, tank);
                if (fluidStack == null) continue;
                int amount = ((Number) invoke(fluidStack, "getAmount")).intValue();
                Object fluid = invoke(fluidStack, "getFluid");
                if (amount <= 0 || fluid == null) continue;
                ResourceLocation id = BuiltInRegistries.FLUID.getKey(
                        (net.minecraft.world.level.material.Fluid) fluid);
                if (id != null) result.add(new FluidAmount(id.toString(), amount));
            }
            return List.copyOf(result);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return List.of();
        }
    }

    private static EnergyAmount readEnergy(Object optionalStorage) {
        Object storage = unwrapOptional(optionalStorage);
        if (storage == null) return new EnergyAmount(0, 0);
        try {
            int stored = ((Number) invoke(storage, "getEnergyStored")).intValue();
            int capacity = ((Number) invoke(storage, "getMaxEnergyStored")).intValue();
            return new EnergyAmount(Math.max(0, stored), Math.max(0, capacity));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return new EnergyAmount(0, 0);
        }
    }

    private static Object invokeOptional(Object target, String method) {
        try {
            return invoke(target, method);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static Object invoke(Object target, String method) throws ReflectiveOperationException {
        return invoke(target, method, new Class<?>[0]);
    }

    private static Object invoke(
            Object target, String methodName, Class<?>[] parameterTypes, Object... arguments
    ) throws ReflectiveOperationException {
        if (target == null) throw new NoSuchMethodException(methodName);
        Method method = findPublicApiMethod(target.getClass(), methodName, parameterTypes);
        if (method == null) throw new NoSuchMethodException(
                target.getClass().getName() + "#" + methodName);
        return method.invoke(target, arguments);
    }

    /**
     * Capability implementations can be package-private classes even though
     * their API interfaces are public. Resolve methods from the public API
     * declaration to avoid IllegalAccessException on implementation classes.
     */
    static Method findPublicApiMethod(
            Class<?> type, String name, Class<?>[] parameterTypes
    ) {
        for (Class<?> api : type.getInterfaces()) {
            try {
                return api.getMethod(name, parameterTypes);
            } catch (NoSuchMethodException ignored) {
                Method inherited = findPublicApiMethod(api, name, parameterTypes);
                if (inherited != null) return inherited;
            }
        }
        Class<?> parent = type.getSuperclass();
        if (parent != null) {
            try {
                return parent.getMethod(name, parameterTypes);
            } catch (NoSuchMethodException ignored) {
                return findPublicApiMethod(parent, name, parameterTypes);
            }
        }
        try {
            return type.getMethod(name, parameterTypes);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static Object unwrapOptional(Object value) {
        return value instanceof Optional<?> optional ? optional.orElse(null) : value;
    }

    public record Snapshot(
            UUID contentsId,
            List<ItemStack> contents,
            List<ItemStack> upgrades,
            int inventorySlots,
            int upgradeSlots,
            List<FluidAmount> fluids,
            EnergyAmount energy
    ) {
        public Snapshot {
            contents = copyStacks(contents == null ? List.of() : contents);
            upgrades = copyStacks(upgrades == null ? List.of() : upgrades);
            fluids = fluids == null ? List.of() : List.copyOf(fluids);
        }

        /**
         * ItemStack is mutable even when stored in an immutable List. Return
         * defensive copies so callers cannot mutate the snapshot's captured
         * view or accidentally treat this read-only bridge as an inventory API.
         */
        @Override
        public List<ItemStack> contents() {
            return copyStacks(contents);
        }

        @Override
        public List<ItemStack> upgrades() {
            return copyStacks(upgrades);
        }

        private static List<ItemStack> copyStacks(List<ItemStack> stacks) {
            return stacks.stream().map(ItemStack::copy).toList();
        }
    }

    public record FluidAmount(String fluidId, int amount) { }
    public record EnergyAmount(int stored, int capacity) { }
}
