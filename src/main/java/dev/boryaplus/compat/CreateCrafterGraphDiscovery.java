package dev.boryaplus.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;

/**
 * Read-only discovery of a live Create Mechanical Crafter chain.
 *
 * Create remains optional: every Create type is resolved reflectively and no
 * Create class is linked by the JVM when this class is loaded.
 */
final class CreateCrafterGraphDiscovery {
    private static final String CRAFTER_ID = "create:mechanical_crafter";
    private static final String GRID_HANDLER =
            "com.simibubi.create.content.kinetics.crafter.RecipeGridHandler";
    private static final int MAX_CRAFTERS = 81;

    private CreateCrafterGraphDiscovery() {
    }

    static Discovery inspect(ServerLevel level, ServerPlayer requester, BlockPos selectedPos) {
        if (level == null || requester == null || selectedPos == null
                || !level.isLoaded(selectedPos) || !requester.mayInteract(level, selectedPos)) {
            return Discovery.failed("Недоступен выбранный сборщик или нет разрешения на взаимодействие.");
        }

        ResourceLocation selectedId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(selectedPos).getBlock());
        if (!CRAFTER_ID.equals(String.valueOf(selectedId))) {
            return Discovery.failed("Выбранный блок не является Mechanical Crafter.");
        }

        Object selected = level.getBlockEntity(selectedPos);
        if (selected == null) return Discovery.failed("У выбранного блока отсутствует объект механического сборщика.");

        try {
            ClassLoader loader = CreateCrafterGraphDiscovery.class.getClassLoader();
            Class<?> handlerClass = Class.forName(GRID_HANDLER, false, loader);
            Method getTargetingCrafter = findStaticMethod(handlerClass, "getTargetingCrafter", 1);
            Method getAllCrafters = findStaticMethod(handlerClass, "getAllCraftersOfChain", 1);

            // Create's getTargetingCrafter follows the directed POINTING link.
            // Walk to the terminal crafter first; that is the root used by
            // Create's own chain traversal and GroupedItems coordinate merge.
            Object root = selected;
            Set<Long> rootPath = new HashSet<>();
            while (true) {
                BlockPos currentPos = blockPos(root);
                if (currentPos == null || !level.isLoaded(currentPos)
                        || !requester.mayInteract(level, currentPos)) {
                    return Discovery.failed("Цепочка выходит за доступные или разрешённые блоки.");
                }
                if (!rootPath.add(currentPos.asLong())) {
                    return Discovery.failed("В направленных соединениях сборщиков обнаружен цикл.");
                }
                Object target = getTargetingCrafter.invoke(null, root);
                if (target == null) break;
                root = target;
                if (rootPath.size() > MAX_CRAFTERS) {
                    return Discovery.failed("Цепочка превышает безопасный предел в 81 сборщик.");
                }
            }

            Object rawChain = getAllCrafters.invoke(null, root);
            if (!(rawChain instanceof List<?> chain) || chain.isEmpty()) {
                return Discovery.failed("Create не смогла подтвердить целостную соединённую цепочку.");
            }
            if (chain.size() > MAX_CRAFTERS) {
                return Discovery.failed("Цепочка превышает безопасный предел в 81 сборщик.");
            }

            Set<Long> chainPositions = new HashSet<>();
            List<BlockPos> chainBlockPositions = new ArrayList<>(chain.size());
            Object rootFacing = horizontalFacing(root);
            if (rootFacing == null) {
                return Discovery.failed("Не удалось определить ориентацию основной цепочки.");
            }
            for (Object member : chain) {
                BlockPos memberPos = blockPos(member);
                if (memberPos == null || !chainPositions.add(memberPos.asLong())) {
                    return Discovery.failed("Create вернула некорректную или повторяющуюся позицию сборщика.");
                }
                Object memberFacing = horizontalFacing(member);
                if (memberFacing == null || !rootFacing.equals(memberFacing)) {
                    return Discovery.failed("Сборщики цепочки имеют разную горизонтальную ориентацию.");
                }
                chainBlockPositions.add(memberPos);
            }
            if (!chainPositions.contains(selectedPos.asLong())) {
                return Discovery.failed("Выбранный блок не входит в подтверждённую цепочку Create.");
            }

            List<CreateCrafterGridRules.CrafterNode> nodes = new ArrayList<>(chain.size());
            Map<String, ItemStack> occupiedStacks = new LinkedHashMap<>();
            Set<String> coveredCrafterIds = new HashSet<>();
            Set<Long> visited = new HashSet<>();
            for (Object crafter : chain) {
                BlockPos pos = blockPos(crafter);
                if (pos == null || !level.isLoaded(pos) || !requester.mayInteract(level, pos)) {
                    return Discovery.failed("В цепочке есть незагруженный или недоступный сборщик.");
                }
                if (!visited.add(pos.asLong())) {
                    return Discovery.failed("Create вернула повторяющийся блок в цепочке.");
                }
                ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
                if (!CRAFTER_ID.equals(String.valueOf(blockId))) {
                    return Discovery.failed("Состав цепочки изменился во время проверки.");
                }

                Object phase = readField(crafter, "phase");
                if (phase == null || !"IDLE".equals(phase.toString())) {
                    return Discovery.failed("Цепочка занята: все сборщики должны находиться в состоянии IDLE.");
                }

                Object inventory = readField(crafter, "inventory");
                ItemStack stack = readSingleStack(inventory);
                if (stack == null) {
                    return Discovery.failed("Не удалось безопасно прочитать локальный слот сборщика.");
                }
                boolean covered = Boolean.TRUE.equals(readField(crafter, "covered"));

                Object target = getTargetingCrafter.invoke(null, crafter);
                String targetId = null;
                int offsetX = 0;
                int offsetY = 0;
                if (target != null) {
                    BlockPos targetPos = blockPos(target);
                    if (targetPos == null || !chainPositions.contains(targetPos.asLong())) {
                        return Discovery.failed("Направленная связь ведёт за пределы найденной цепочки.");
                    }
                    Direction direction = targetDirection(crafter);
                    if (direction == null || !pos.relative(direction).equals(targetPos)) {
                        return Discovery.failed("Направление соединения не совпадает с целью Create.");
                    }
                    targetId = id(targetPos);
                    int[] logicalOffset = pointingOffset(crafter);
                    if (logicalOffset == null) {
                        return Discovery.failed("Не удалось определить направление ячейки Mechanical Crafter.");
                    }
                    offsetX = logicalOffset[0];
                    offsetY = logicalOffset[1];
                }

                String crafterId = id(pos);
                nodes.add(new CreateCrafterGridRules.CrafterNode(
                        crafterId, targetId, offsetX, offsetY, !stack.isEmpty(), covered));
                if (!stack.isEmpty()) occupiedStacks.put(crafterId, stack.copy());
                if (covered) coveredCrafterIds.add(crafterId);
            }

            CreateCrafterGridRules.Layout layout = CreateCrafterGridRules.map(nodes);
            if (layout == null) {
                return Discovery.failed("Граф сборщиков не образует допустимую сетку рецепта.");
            }
            return new Discovery(true, "", layout, chainBlockPositions, occupiedStacks, coveredCrafterIds);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            return Discovery.failed("Не удалось прочитать структуру Mechanical Crafter: "
                    + error.getClass().getSimpleName() + ".");
        }
    }

    private static Method findStaticMethod(Class<?> owner, String name, int parameterCount)
            throws NoSuchMethodException {
        for (Method method : owner.getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == parameterCount
                    && java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
                return method;
            }
        }
        throw new NoSuchMethodException(owner.getName() + "." + name);
    }

    private static BlockPos blockPos(Object crafter) throws ReflectiveOperationException {
        if (crafter == null) return null;
        Object result = crafter.getClass().getMethod("getBlockPos").invoke(crafter);
        return result instanceof BlockPos pos ? pos : null;
    }

    private static Direction targetDirection(Object crafter) throws ReflectiveOperationException {
        Object result = crafter.getClass().getMethod("getTargetDirection").invoke(crafter);
        return result instanceof Direction direction ? direction : null;
    }

    private static Object horizontalFacing(Object crafter) throws ReflectiveOperationException {
        ClassLoader loader = CreateCrafterGraphDiscovery.class.getClassLoader();
        Class<?> blockClass = Class.forName(
                "com.simibubi.create.content.kinetics.crafter.MechanicalCrafterBlock", false, loader);
        Object property = blockClass.getField("HORIZONTAL_FACING").get(null);
        Object state = crafter.getClass().getMethod("getBlockState").invoke(crafter);
        for (Method method : state.getClass().getMethods()) {
            if ("getValue".equals(method.getName()) && method.getParameterCount() == 1) {
                return method.invoke(state, property);
            }
        }
        throw new NoSuchMethodException("BlockState.getValue(HORIZONTAL_FACING)");
    }

    private static int[] pointingOffset(Object crafter) throws ReflectiveOperationException {
        ClassLoader loader = CreateCrafterGraphDiscovery.class.getClassLoader();
        Class<?> blockClass = Class.forName(
                "com.simibubi.create.content.kinetics.crafter.MechanicalCrafterBlock", false, loader);
        Object property = blockClass.getField("POINTING").get(null);
        Object state = crafter.getClass().getMethod("getBlockState").invoke(crafter);
        Method getValue = null;
        for (Method method : state.getClass().getMethods()) {
            if ("getValue".equals(method.getName()) && method.getParameterCount() == 1) {
                getValue = method;
                break;
            }
        }
        if (getValue == null) throw new NoSuchMethodException("BlockState.getValue");
        Object pointing = getValue.invoke(state, property);
        if (pointing == null) return null;
        return switch (pointing.toString()) {
            case "LEFT" -> new int[]{1, 0};
            case "RIGHT" -> new int[]{-1, 0};
            case "DOWN" -> new int[]{0, 1};
            case "UP" -> new int[]{0, -1};
            default -> null;
        };
    }

    private static ItemStack readSingleStack(Object inventory) throws ReflectiveOperationException {
        if (inventory == null) return null;
        Object result = inventory.getClass().getMethod("getStackInSlot", int.class).invoke(inventory, 0);
        return result instanceof ItemStack stack ? stack.copy() : null;
    }

    private static Object readField(Object instance, String name) throws ReflectiveOperationException {
        for (Class<?> type = instance.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(instance);
            } catch (NoSuchFieldException ignored) {
                // Continue through the Create and Minecraft inheritance chain.
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static String id(BlockPos pos) {
        return Long.toUnsignedString(pos.asLong());
    }

    record Discovery(boolean valid, String reason, CreateCrafterGridRules.Layout layout,
                     List<BlockPos> crafters, Map<String, ItemStack> occupiedStacks,
                     Set<String> coveredCrafterIds) {
        Discovery {
            crafters = crafters == null ? List.of() : List.copyOf(crafters);
            Map<String, ItemStack> copies = new LinkedHashMap<>();
            if (occupiedStacks != null) occupiedStacks.forEach((id, stack) -> {
                if (id != null && stack != null && !stack.isEmpty()) copies.put(id, stack.copy());
            });
            occupiedStacks = Map.copyOf(copies);
            coveredCrafterIds = coveredCrafterIds == null ? Set.of() : Set.copyOf(coveredCrafterIds);
        }

        static Discovery failed(String reason) {
            return new Discovery(false, reason, null, List.of(), Map.of(), Set.of());
        }
    }
}
