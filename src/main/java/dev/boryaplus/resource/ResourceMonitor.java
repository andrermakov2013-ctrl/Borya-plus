package dev.boryaplus.resource;

import dev.boryaplus.data.BoryaWorldData;
import dev.boryaplus.compat.ModCompat;
import dev.boryaplus.compat.BackpackContentsIdentity;
import dev.boryaplus.compat.CreateRecipeCatalog;
import dev.boryaplus.compat.IntegrationManager;
import net.donila.friend.box.Box;
import net.donila.friend.task.ДеревянныеВещи;
import net.donila.friend.entity.BoryaEntity;
import net.donila.friend.entity.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative monitor for Borya's bag and his known home chests.
 * It only reads loaded storage and reports shortages. It never gathers, crafts,
 * consumes, moves, or deletes items. Sophisticated Backpacks carried by Borya
 * are inspected through their optional API; unrelated chests are not counted.
 */
public final class ResourceMonitor {
    private static final int CHECK_INTERVAL_TICKS = 100;

    public static final List<Category> CATEGORIES = List.of(
            new Category("food", "Еда"),
            new Category("wood", "Дерево"),
            new Category("stone", "Камень"),
            new Category("metals", "Металлы"),
            new Category("rare", "Редкие ресурсы"),
            new Category("plants", "Растения"),
            new Category("fuel", "Топливо")
    );

    private ResourceMonitor() {
    }

    public static String[] categoryIds() {
        return CATEGORIES.stream().map(Category::id).toArray(String[]::new);
    }

    public static String categoryLabel(String id) {
        return CATEGORIES.stream().filter(category -> category.id().equals(id))
                .map(Category::label).findFirst().orElse(id);
    }

    public static boolean isKnownCategory(String id) {
        return CATEGORIES.stream().anyMatch(category -> category.id().equals(id));
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % CHECK_INTERVAL_TICKS != 0) {
            return;
        }

        BoryaEntity borya = findBorya(server);
        if (borya == null) {
            return;
        }

        BoryaWorldData data = BoryaWorldData.get(server);
        Map<String, Integer> counts = countAvailableResources(borya);

        StringBuilder alerts = new StringBuilder();
        List<String> pendingAlertIds = new ArrayList<>();
        for (Category category : CATEGORIES) {
            String id = category.id();
            int amount = counts.getOrDefault(id, 0);
            int threshold = data.getResourceThreshold(id);

            if (amount >= threshold) {
                data.setLowResourceAlert(id, false);
                data.setRestockDeclined(id, false);
                continue;
            }

            if (data.hasLowResourceAlert(id) || data.hasDeclinedRestock(id)) {
                continue;
            }

            if (alerts.length() > 0) alerts.append(", ");
            alerts.append(category.label()).append(": ").append(amount)
                    .append(" из ").append(threshold);
            pendingAlertIds.add(id);
        }

        // Do not mark an alert as delivered while Borya cannot speak: otherwise
        // sleeping/unconscious ticks would permanently consume the one-shot warning.
        // Shortages are spoken through Borya's original bubble, never sent to chat.
        if (alerts.length() > 0 && !borya.isSleeping() && !borya.вОбмороке()) {
            borya.bubble().сказать("У меня заканчиваются запасы: " + alerts
                    + ". Нужно пополнить их.");
            pendingAlertIds.forEach(id -> data.setLowResourceAlert(id, true));
        }
    }

    /** Returns null when no Borya entity currently exists in the vanilla dimensions. */
    public static Map<String, Integer> getCurrentSupplyCounts(MinecraftServer server) {
        BoryaEntity borya = findBorya(server);
        if (borya == null) return null;
        UUID ownerId = BoryaWorldData.get(server).getOwnerId();
        ServerPlayer viewer = ownerId == null ? null : server.getPlayerList().getPlayer(ownerId);
        return countAvailableResources(borya, viewer);
    }

    public static Map<String, Integer> getCurrentSupplyCounts(MinecraftServer server, ServerPlayer viewer) {
        BoryaEntity borya = findBorya(server);
        return borya == null ? null : countAvailableResources(borya, viewer);
    }

    /**
     * Counts Borya's bag plus chests that the original McFriend home system
     * recognises as belonging to his home. Chest discovery only inspects loaded
     * chunks. A double chest is counted once even though both block entities
     * can be returned by the home's chest scan.
     */
    public static Map<String, Integer> countAvailableResources(BoryaEntity borya) {
        ServerPlayer viewer = null;
        if (borya.level() instanceof ServerLevel level) {
            UUID ownerId = BoryaWorldData.get(level.getServer()).getOwnerId();
            viewer = ownerId == null ? null : level.getServer().getPlayerList().getPlayer(ownerId);
        }
        return countAvailableResources(borya, viewer);
    }

    public static Map<String, Integer> countAvailableResources(BoryaEntity borya, ServerPlayer viewer) {
        Container boryaBag = borya.bag();
        Map<String, Integer> totals = countBag(boryaBag);
        if (!(borya.level() instanceof ServerLevel level)) {
            return totals;
        }
        recordCarriedIntegrationItems(boryaBag, level.getServer());
        Set<UUID> visitedBackpacks = new HashSet<>();
        countSophisticatedBackpackContents(boryaBag, totals, level.getServer(), visitedBackpacks);

        Set<BlockPos> countedContainers = new HashSet<>();
        for (BlockPos chestPos : ДеревянныеВещи.сундукиДома(borya, level)) {
            if (!level.isLoaded(chestPos)) {
                continue;
            }

            BlockState state = level.getBlockState(chestPos);
            if (!(state.getBlock() instanceof ChestBlock)) {
                continue;
            }

            BlockPos canonical = chestPos;
            if (state.getValue(BlockStateProperties.CHEST_TYPE) != ChestType.SINGLE) {
                BlockPos otherHalf = chestPos.relative(ChestBlock.getConnectedDirection(state));
                if (comesBefore(otherHalf, chestPos)) {
                    canonical = otherHalf;
                }
            }

            if (!countedContainers.add(canonical)) {
                continue;
            }

            Container chest = Box.at(level, chestPos);
            if (chest != null) {
                mergeCounts(totals, countBag(chest));
                countSophisticatedBackpackContents(chest, totals, level.getServer(), visitedBackpacks);
            }
        }

        // Common materials in nearby Create Vaults are part of Borya's
        // available stock. Protected rare resources remain excluded until
        // the player explicitly permits their use.
        // Vault contents are permission-filtered for the world owner. If the
        // owner is offline or in another dimension, do not inspect or count
        // Create storage on behalf of an unrelated player.
        CreateRecipeCatalog.StorageSnapshot createStorage = viewer != null && viewer.serverLevel() == level
                ? CreateRecipeCatalog.inspectNearbyVaults(level, borya.blockPosition(), viewer)
                : new CreateRecipeCatalog.StorageSnapshot(false, List.of(), 0, "Владелец мира не в сети");
        for (CreateRecipeCatalog.StorageItem stored : createStorage.items()) {
            if (stored.protectedRare() || stored.count() <= 0) {
                continue;
            }
            net.minecraft.resources.ResourceLocation itemId =
                    net.minecraft.resources.ResourceLocation.tryParse(stored.itemId());
            if (itemId == null) {
                continue;
            }
            net.minecraft.world.item.Item item = BuiltInRegistries.ITEM.get(itemId);
            if (item == net.minecraft.world.item.Items.AIR) {
                continue;
            }
            int remaining = stored.count();
            int stackLimit = Math.max(1, item.getDefaultMaxStackSize());
            while (remaining > 0) {
                int amount = Math.min(remaining, stackLimit);
                addStackCounts(totals, new ItemStack(item, amount));
                remaining -= amount;
            }
        }
        return totals;
    }

    /**
     * Records first-hand discovery when Borya carries an item from an optional
     * integration. Home storage is deliberately excluded: merely owning a
     * chest full of modded items must not make every integration appear known.
     */
    private static void recordCarriedIntegrationItems(Container bag, MinecraftServer server) {
        if (bag == null || server == null) return;
        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            ItemStack stack = bag.getItem(slot);
            if (!stack.isEmpty()) {
                IntegrationManager.recordEncounterForItem(server, stack);
            }
        }
    }

    /**
     * Includes contents of Sophisticated Backpacks carried in Borya's own bag.
     * The optional API is accessed reflectively so the base mod has no linkage
     * to Sophisticated Backpacks when that mod is absent.
     */
    private static void countSophisticatedBackpackContents(
            Container source,
            Map<String, Integer> totals,
            MinecraftServer server,
            Set<UUID> visited
    ) {
        if (!ModCompat.isLoaded(ModCompat.SOPHISTICATED_BACKPACKS)) {
            return;
        }

        try {
            Class<?> wrapperClass = Class.forName(
                    "net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper",
                    false,
                    ResourceMonitor.class.getClassLoader()
            );
            Method fromStack = wrapperClass.getMethod("fromStack", ItemStack.class);
            for (int slot = 0; slot < source.getContainerSize(); slot++) {
                ItemStack stack = source.getItem(slot);
                if (isSophisticatedBackpack(stack)) {
                    countNestedBackpackContents(stack, wrapperClass, fromStack, totals, server, visited, 0);
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            // An unsupported optional API version is ignored without affecting base inventories.
        }
    }

    /**
     * Reads nested backpacks as well as the first carried backpack. A UUID set
     * prevents counting the same linked storage twice, and a small depth limit
     * protects against malformed or cyclic nested-backpack data.
     */
    private static void countNestedBackpackContents(
            ItemStack backpack,
            Class<?> wrapperClass,
            Method fromStack,
            Map<String, Integer> totals,
            MinecraftServer server,
            Set<UUID> visited,
            int depth
    ) throws ReflectiveOperationException {
        final int maxDepth = 4;
        if (depth >= maxDepth || backpack.isEmpty()) {
            return;
        }

        Object wrapper = fromStack.invoke(null, backpack);
        if (wrapper == null) {
            return;
        }

        try {
            Object uuidValue = wrapperClass.getMethod("getContentsUuid").invoke(wrapper);
            UUID storageId = BackpackContentsIdentity.from(uuidValue);
            if (storageId != null && !visited.add(storageId)) {
                return;
            }
        } catch (NoSuchMethodException ignored) {
            // Older versions may not expose a storage UUID; the depth cap still applies.
        }

        Object handler = wrapperClass.getMethod("getInventoryHandler").invoke(wrapper);
        if (handler == null) {
            return;
        }

        IntegrationManager.recordUse(server, IntegrationManager.BACKPACKS);
        Method getSlots = handler.getClass().getMethod("getSlots");
        Method getStackInSlot = handler.getClass().getMethod("getStackInSlot", int.class);
        int slots = ((Number) getSlots.invoke(handler)).intValue();
        for (int slot = 0; slot < slots; slot++) {
            Object value = getStackInSlot.invoke(handler, slot);
            if (!(value instanceof ItemStack stack) || stack.isEmpty()) {
                continue;
            }
            if (isSophisticatedBackpack(stack)) {
                countNestedBackpackContents(
                        stack, wrapperClass, fromStack, totals, server, visited, depth + 1
                );
            } else {
                addStackCounts(totals, stack);
            }
        }
    }

    private static boolean isSophisticatedBackpack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        var itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return itemId != null
                && ModCompat.SOPHISTICATED_BACKPACKS.equals(itemId.getNamespace())
                && itemId.getPath().contains("backpack");
    }

    private static void addStackCounts(Map<String, Integer> counts, ItemStack stack) {
        int amount = stack.getCount();
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();

        if (stack.get(DataComponents.FOOD) != null) add(counts, "food", amount);
        if (isWood(path)) add(counts, "wood", amount);
        if (isStone(path)) add(counts, "stone", amount);
        if (isMetal(path)) add(counts, "metals", amount);
        if (isRare(path)) add(counts, "rare", amount);
        if (isPlant(path) && stack.get(DataComponents.FOOD) == null) add(counts, "plants", amount);
        if (isFuel(path)) add(counts, "fuel", amount);
    }

    private static boolean comesBefore(BlockPos left, BlockPos right) {
        if (left.getX() != right.getX()) return left.getX() < right.getX();
        if (left.getY() != right.getY()) return left.getY() < right.getY();
        return left.getZ() < right.getZ();
    }

    private static void mergeCounts(Map<String, Integer> target, Map<String, Integer> source) {
        source.forEach((id, amount) -> ResourceCountMath.add(target, id, amount));
    }

    public static BoryaEntity findBorya(MinecraftServer server) {
        List<ServerLevel> vanillaLevels = new ArrayList<>();
        vanillaLevels.add(server.overworld());
        ServerLevel nether = server.getLevel(Level.NETHER);
        ServerLevel end = server.getLevel(Level.END);
        if (nether != null) vanillaLevels.add(nether);
        if (end != null) vanillaLevels.add(end);

        for (ServerLevel level : vanillaLevels) {
            var entities = level.getEntities(ModEntities.BORYA, BoryaEntity::isAlive);
            if (!entities.isEmpty()) {
                return entities.getFirst();
            }
        }
        return null;
    }

    public static int countFood(Container inventory) {
        if (inventory == null) return 0;
        int total = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty()
                    && stack.get(DataComponents.FOOD) != null
                    && !stack.is(Items.GOLDEN_APPLE)
                    && !stack.is(Items.ENCHANTED_GOLDEN_APPLE)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    public static Map<String, Integer> countBag(Container bag) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Category category : CATEGORIES) counts.put(category.id(), 0);

        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            ItemStack stack = bag.getItem(slot);
            if (!stack.isEmpty()) addStackCounts(counts, stack);
        }
        return counts;
    }

    private static void add(Map<String, Integer> counts, String id, int amount) {
        ResourceCountMath.add(counts, id, amount);
    }

    private static boolean isWood(String path) {
        return path.endsWith("_log") || path.endsWith("_wood") || path.endsWith("_planks")
                || path.startsWith("stripped_") || path.equals("bamboo_block") || path.equals("bamboo");
    }

    private static boolean isStone(String path) {
        if (path.contains("redstone") || path.contains("glowstone")) return false;
        return path.equals("stone") || path.contains("cobblestone") || path.contains("deepslate")
                || path.contains("granite") || path.contains("diorite") || path.contains("andesite")
                || path.contains("tuff") || path.contains("calcite") || path.contains("dripstone")
                || path.contains("basalt") || path.contains("blackstone") || path.equals("netherrack")
                || path.equals("end_stone") || path.endsWith("_stone_bricks");
    }

    private static boolean isMetal(String path) {
        return path.endsWith("_ingot") || path.endsWith("_nugget") || path.startsWith("raw_")
                || path.endsWith("_ore");
    }

    private static boolean isRare(String path) {
        return path.contains("diamond") || path.contains("emerald") || path.contains("netherite")
                || path.contains("ancient_debris") || path.contains("echo_shard") || path.contains("amethyst_shard");
    }

    private static boolean isPlant(String path) {
        return path.contains("sapling") || path.contains("seed") || path.contains("flower")
                || path.contains("crop") || path.equals("wheat") || path.equals("sugar_cane")
                || path.equals("cactus") || path.contains("bamboo") || path.contains("moss")
                || path.contains("vine") || path.contains("kelp") || path.contains("seagrass")
                || path.equals("lily_pad") || path.contains("fern");
    }

    private static boolean isFuel(String path) {
        return path.equals("coal") || path.equals("charcoal") || path.equals("coal_block")
                || path.equals("lava_bucket") || path.equals("dried_kelp_block") || path.equals("blaze_powder");
    }

    public record Category(String id, String label) {
    }
}
