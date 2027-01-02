package dev.boryaplus.network;

import dev.boryaplus.data.BoryaWorldData;
import dev.boryaplus.compat.IntegrationManager;
import dev.boryaplus.compat.CreateRecipeCatalog;
import dev.boryaplus.resource.ResourceMonitor;
import net.donila.friend.entity.BoryaEntity;
import net.donila.friend.entity.ModEntities;
import net.donila.friend.task.Мастерит;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * NeoForge payload bridge for per-player settings and the world-shared tablet.
 * All game-state reads and writes happen on the logical server.
 */
public final class BoryaNetwork {
    private static volatile Consumer<BoryaSettingsStatePayload> clientReceiver;
    private static volatile Consumer<BoryaTabletStatePayload> tabletReceiver;

    private BoryaNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1").optional();
        registrar.playToServer(
                BoryaSettingsPayload.TYPE,
                BoryaSettingsPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> handleSettings(payload, context))
        );
        registrar.playToClient(
                BoryaSettingsStatePayload.TYPE,
                BoryaSettingsStatePayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    Consumer<BoryaSettingsStatePayload> receiver = clientReceiver;
                    if (receiver != null) {
                        receiver.accept(payload);
                    }
                })
        );
        registrar.playToServer(
                BoryaTabletRequestPayload.TYPE,
                BoryaTabletRequestPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> sendTabletSnapshot(context))
        );
        registrar.playToClient(
                BoryaTabletStatePayload.TYPE,
                BoryaTabletStatePayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    Consumer<BoryaTabletStatePayload> receiver = tabletReceiver;
                    if (receiver != null) {
                        receiver.accept(payload);
                    }
                })
        );
    }

    public static void setClientReceiver(Consumer<BoryaSettingsStatePayload> receiver) {
        clientReceiver = receiver;
    }

    public static void setTabletReceiver(Consumer<BoryaTabletStatePayload> receiver) {
        tabletReceiver = receiver;
    }

    public static void requestSettings() {
        PacketDistributor.sendToServer(new BoryaSettingsPayload(true, "LIVELY", true, true));
    }

    public static void updateSettings(String mode, boolean jokes, boolean suggestions) {
        PacketDistributor.sendToServer(new BoryaSettingsPayload(false, mode, jokes, suggestions));
    }

    public static void requestTabletSnapshot() {
        PacketDistributor.sendToServer(new BoryaTabletRequestPayload());
    }

    private static void handleSettings(BoryaSettingsPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }

        BoryaWorldData.PlayerMemory memory = BoryaWorldData.get(player.server)
                .getPlayerMemory(player.getUUID());

        if (!payload.request()) {
            String mode = payload.communicationMode() == null
                    ? ""
                    : payload.communicationMode().toUpperCase(Locale.ROOT);
            if (mode.equals("RESERVED") || mode.equals("LIVELY") || mode.equals("TALKATIVE")) {
                memory.setCommunicationMode(mode);
            }
            memory.setJokesEnabled(payload.jokesEnabled());
            memory.setAutonomousSuggestionsEnabled(payload.autonomousSuggestionsEnabled());
        }

        PacketDistributor.sendToPlayer(player, new BoryaSettingsStatePayload(
                memory.getCommunicationMode(),
                memory.areJokesEnabled(),
                memory.areAutonomousSuggestionsEnabled()
        ));
    }

    private static void sendTabletSnapshot(IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }

        BoryaWorldData worldData = BoryaWorldData.get(player.server);
        boolean viewerIsOwner = worldData.isOwner(player.getUUID());
        List<BoryaWorldData.OrderRecord> allOrders = worldData.getOrders();
        List<BoryaTabletStatePayload.OrderView> orderRows = allOrders.stream()
                .sorted(Comparator.comparingLong(BoryaWorldData.OrderRecord::id).reversed())
                .limit(5)
                .map(order -> {
                    String description = order.description();
                    if ("FOOD".equals(order.executionAction()) && order.observedAmount() > 0) {
                        String suffix = " · найдено еды: " + order.observedAmount();
                        int maxDescription = Math.max(0, 120 - suffix.length());
                        if (description.length() > maxDescription) {
                            description = description.substring(0, maxDescription);
                        }
                        description += suffix;
                    }
                    return new BoryaTabletStatePayload.OrderView(
                            order.id(),
                            order.statusLabel(),
                            order.progress(),
                            description,
                            order.requesterName()
                    );
                })
                .toList();
        int openOrderCount = worldData.getOpenOrders().size();
        List<BoryaTabletStatePayload.CreatePlanView> createPlanRows = worldData.getCreateProductionPlans().stream()
                .sorted(Comparator.comparingInt((BoryaWorldData.CreateProductionPlan plan) -> switch (plan.status()) {
                    case "PENDING", "PRESSING", "MILLING", "MIXING" -> 0;
                    case "NEEDS_ATTENTION" -> 1;
                    case "COMPLETED" -> 2;
                    default -> 3;
                }).thenComparing(Comparator.comparingLong(BoryaWorldData.CreateProductionPlan::id).reversed()))
                .limit(4)
                .map(plan -> {
                    String status = switch (plan.status()) {
                        case "PENDING" -> "Ожидает материалов";
                        case "PRESSING" -> "В механическом прессе";
                        case "MILLING" -> "В мельнице";
                        case "MIXING" -> "В миксере";
                        case "COMPLETED" -> "Готово";
                        case "NEEDS_ATTENTION" -> "Нужна проверка";
                        case "CANCELLED" -> "Отменён";
                        default -> plan.status();
                    };
                    int progress = createPlanProgress(worldData, plan);
                    String inputName = tabletItemName(plan.inputItemId());
                    String outputName = tabletItemName(plan.outputItemId());
                    String notice = plan.lastNotice();
                    if (notice.length() > 96) notice = notice.substring(0, 95) + "…";
                    return new BoryaTabletStatePayload.CreatePlanView(
                            plan.id(), status, plan.inputAmount() + " × " + inputName,
                            outputName, notice, progress);
                })
                .toList();

        List<BoryaTabletStatePayload.IntegrationView> integrationRows = IntegrationManager.definitions().stream()
                .map(definition -> {
                    var progress = IntegrationManager.getProgress(player.server, definition.id());
                    List<BoryaTabletStatePayload.IntegrationSkillView> skills =
                            dev.boryaplus.compat.IntegrationSkillCatalog.skillsFor(definition.id()).stream()
                                    .map(skillDefinition -> {
                                        var skillProgress = IntegrationManager.getSkillProgress(
                                                player.server, definition.id(), skillDefinition.id());
                                        return new BoryaTabletStatePayload.IntegrationSkillView(
                                                skillDefinition.id(),
                                                skillDefinition.displayName(),
                                                skillDefinition.description(),
                                                skillProgress.level(),
                                                skillProgress.experience(),
                                                skillProgress.experienceToNextLevel()
                                        );
                                    })
                                    .toList();
                    return new BoryaTabletStatePayload.IntegrationView(
                            definition.id(),
                            definition.displayName(),
                            IntegrationManager.isBranchVisible(player.server, definition.id()),
                            IntegrationManager.isInstalled(definition.id()),
                            progress.everUsed(),
                            progress.level(),
                            progress.experience(),
                            skills
                    );
                })
                .toList();

        BoryaEntity borya = findBorya(player);
        ServerLevel createLevel = borya == null ? player.serverLevel() : (ServerLevel) borya.level();
        net.minecraft.core.BlockPos createCenter = borya == null ? player.blockPosition() : borya.blockPosition();
        CreateRecipeCatalog.Snapshot createSnapshot =
                CreateRecipeCatalog.inspect(createLevel, createCenter, 4);
        CreateRecipeCatalog.StorageSnapshot createStorage =
                CreateRecipeCatalog.inspectNearbyVaults(createLevel, createCenter, player);
        List<BoryaTabletStatePayload.CreateRecipeView> createRows = new ArrayList<>();
        if (createStorage.available()) {
            List<CreateRecipeCatalog.StorageItem> visibleStorageItems = java.util.stream.Stream.concat(
                    createStorage.items().stream().filter(item -> !item.protectedRare()).limit(2),
                    createStorage.items().stream().filter(CreateRecipeCatalog.StorageItem::protectedRare).limit(1)
            ).toList();
            String storageContents = visibleStorageItems.stream()
                    .map(item -> {
                        net.minecraft.resources.ResourceLocation itemId =
                                net.minecraft.resources.ResourceLocation.tryParse(item.itemId());
                        String itemName = itemId == null
                                ? item.itemId()
                                : new ItemStack(BuiltInRegistries.ITEM.get(itemId)).getHoverName().getString();
                        if (itemName.length() > 14) {
                            itemName = itemName.substring(0, 13) + "…";
                        }
                        return itemName + " ×" + item.count()
                                + (item.protectedRare() ? " [РЕДКИЙ]" : "");
                    })
                    .collect(java.util.stream.Collectors.joining(", "));
            if (storageContents.isBlank()) {
                storageContents = createStorage.vaults() == 0
                        ? (createStorage.message().isBlank()
                                ? "Рядом нет доступных хранилищ Create" : createStorage.message())
                        : "Найденные хранилища пусты";
            }
            if (storageContents.length() > 100) {
                storageContents = storageContents.substring(0, 99) + "…";
            }
            createRows.add(new BoryaTabletStatePayload.CreateRecipeView(
                    "Хранилища",
                    "Create Vault ×" + createStorage.vaults(),
                    "Содержимое рядом",
                    storageContents,
                    "Только просмотр; редкие ресурсы отмечены"
            ));
        }
        List<BoryaWorldData.CreateMaterialOrder> pendingCreateOrders = worldData.getCreateMaterialOrders()
                .stream()
                .filter(BoryaWorldData.CreateMaterialOrder::isOpen)
                .limit(2)
                .toList();
        if (!pendingCreateOrders.isEmpty()) {
            String orderSummary = pendingCreateOrders.stream()
                    .map(order -> {
                        net.minecraft.resources.ResourceLocation itemId =
                                net.minecraft.resources.ResourceLocation.tryParse(order.itemId());
                        String itemName = itemId == null ? order.itemId()
                                : BuiltInRegistries.ITEM.getOptional(itemId)
                                        .map(item -> item.getDescription().getString()).orElse(order.itemId());
                        return "#" + order.id() + " • " + order.amount() + " × " + itemName
                                + " • " + order.statusLabel();
                    })
                    .collect(java.util.stream.Collectors.joining("; "));
            if (orderSummary.length() > 100) {
                orderSummary = orderSummary.substring(0, 99) + "…";
            }
            String orderHint = pendingCreateOrders.stream()
                    .map(BoryaWorldData.CreateMaterialOrder::lastNotice)
                    .filter(notice -> !notice.isBlank())
                    .findFirst()
                    .orElse("Боря забирает материалы из хранилища Create в свой мешок и рюкзаки.");
            createRows.add(new BoryaTabletStatePayload.CreateRecipeView(
                    "Заказы",
                    "Материалы Create",
                    "Ожидают доставки",
                    orderSummary,
                    orderHint
            ));
        }
        int recipeRowsLimit = Math.max(0, 4 - createRows.size());
        createRows.addAll(createSnapshot.recipes().stream()
                .limit(recipeRowsLimit)
                .map(recipe -> new BoryaTabletStatePayload.CreateRecipeView(
                        recipe.category(),
                        recipe.recipeId(),
                        recipe.inputs(),
                        recipe.outputs(),
                        recipe.details()
                ))
                .toList());
        List<BoryaTabletStatePayload.CreateStationView> createStationRows = createSnapshot.stations().stream()
                .map(station -> new BoryaTabletStatePayload.CreateStationView(
                        station.name(),
                        station.role(),
                        station.x(),
                        station.y(),
                        station.z(),
                        station.status()
                ))
                .toList();

        if (borya == null) {
            PacketDistributor.sendToPlayer(
                    player,
                    BoryaTabletStatePayload.missing(
                            viewerIsOwner, openOrderCount, orderRows, List.of(), integrationRows,
                            createSnapshot.installed(), createSnapshot.available(), createSnapshot.totalRecipes(),
                            createSnapshot.message(), createRows, createSnapshot.stationCount(), createStationRows,
                            createPlanRows
                    )
            );
            return;
        }

        Container bag = borya.bag();
        int occupied = 0;
        Map<String, Integer> itemCounts = new LinkedHashMap<>();
        for (int i = 0; i < bag.getContainerSize(); i++) {
            ItemStack stack = bag.getItem(i);
            if (!stack.isEmpty()) {
                occupied++;
                String key = stack.getHoverName().getString();
                itemCounts.merge(key, stack.getCount(), Integer::sum);
            }
        }

        List<String> materialRows = new ArrayList<>();
        materialRows.addAll(summarizeCarriedBackpacks(bag));
        itemCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()))
                .limit(Math.max(0, 8 - materialRows.size()))
                .map(entry -> entry.getKey() + " ×" + entry.getValue())
                .forEach(materialRows::add);

        Map<String, Integer> supplyCounts = ResourceMonitor.countAvailableResources(borya);
        List<BoryaTabletStatePayload.SupplyView> supplyRows = ResourceMonitor.CATEGORIES.stream()
                .map(category -> new BoryaTabletStatePayload.SupplyView(
                        category.id(),
                        category.label(),
                        supplyCounts.getOrDefault(category.id(), 0),
                        worldData.getResourceThreshold(category.id())
                ))
                .toList();

        String currentCraftItem = "";
        var currentTask = borya.tasks().current();
        if (currentTask instanceof Мастерит craftingTask) {
            ItemStack preview = craftingTask.мастерит();
            if (!preview.isEmpty()) {
                currentCraftItem = preview.getHoverName().getString();
            }
        }

        BoryaTabletStatePayload snapshot = new BoryaTabletStatePayload(
                true,
                viewerIsOwner,
                borya.ordered(),
                borya.tasks().now(),
                currentCraftItem,
                borya.level().dimension().location().toString(),
                borya.getBlockX(),
                borya.getBlockY(),
                borya.getBlockZ(),
                borya.getHealth(),
                borya.getMaxHealth(),
                (float) borya.meters().value("сытость"),
                (float) borya.meters().value("энергия"),
                occupied,
                bag.getContainerSize(),
                materialRows,
                openOrderCount,
                orderRows,
                supplyRows,
                integrationRows,
                createSnapshot.installed(),
                createSnapshot.available(),
                createSnapshot.totalRecipes(),
                createSnapshot.message(),
                createRows,
                createSnapshot.stationCount(),
                createStationRows,
                createPlanRows
        );
        PacketDistributor.sendToPlayer(player, snapshot);
    }

    private static List<String> summarizeCarriedBackpacks(Container bag) {
        if (bag == null || !dev.boryaplus.compat.ModCompat.isLoaded(
                dev.boryaplus.compat.ModCompat.SOPHISTICATED_BACKPACKS)) {
            return List.of();
        }

        java.util.Set<java.util.UUID> visited = new java.util.HashSet<>();
        BackpackSummary summary = new BackpackSummary();
        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            ItemStack stack = bag.getItem(slot);
            if (isSophisticatedBackpackItem(stack)) {
                inspectBackpackTree(stack, visited, summary, 0);
            }
        }
        if (summary.backpacks == 0) return List.of();
        return List.of("Рюкзаки: " + summary.backpacks
                + " · занято " + summary.usedSlots + "/" + summary.totalSlots
                + " · улучшений " + summary.upgrades);
    }

    private static void inspectBackpackTree(
            ItemStack backpack, java.util.Set<java.util.UUID> visited, BackpackSummary summary, int depth
    ) {
        if (backpack == null || backpack.isEmpty() || depth >= 4) return;
        var snapshot = dev.boryaplus.compat.SophisticatedBackpackAdapter.inspect(backpack);
        if (snapshot == null || snapshot.contentsId() == null || !visited.add(snapshot.contentsId())) return;

        summary.backpacks++;
        summary.totalSlots += snapshot.inventorySlots();
        summary.upgrades += snapshot.upgrades().size();
        for (ItemStack content : snapshot.contents()) {
            if (content.isEmpty()) continue;
            summary.usedSlots++;
            if (isSophisticatedBackpackItem(content)) {
                inspectBackpackTree(content, visited, summary, depth + 1);
            }
        }
    }

    private static boolean isSophisticatedBackpackItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id != null
                && dev.boryaplus.compat.ModCompat.SOPHISTICATED_BACKPACKS.equals(id.getNamespace())
                && id.getPath().contains("backpack");
    }

    private static final class BackpackSummary {
        private int backpacks;
        private int usedSlots;
        private int totalSlots;
        private int upgrades;
    }

    private static int createPlanProgress(
            BoryaWorldData worldData, BoryaWorldData.CreateProductionPlan plan
    ) {
        if ("COMPLETED".equals(plan.status())) return 100;

        int expected = 0;
        int collected = 0;
        // A plan's stationType describes its final output, not necessarily
        // the stage currently running. Resolve the job from currentStage().
        switch (plan.currentStage().stationType()) {
            case "MILLSTONE" -> {
                BoryaWorldData.CreateMillstoneJob job = worldData.getCreateMillstoneJobs().stream()
                        .filter(candidate -> candidate.id() == plan.millstoneJobId()).findFirst().orElse(null);
                if (job != null) {
                    expected = job.expectedOutputCount();
                    collected = job.collectedOutputCount();
                }
            }
            case "MIXER", "COMPACTING" -> {
                BoryaWorldData.CreateMixerJob job = worldData.getCreateMixerJobs().stream()
                        .filter(candidate -> candidate.id() == plan.mixerJobId()).findFirst().orElse(null);
                if (job != null) {
                    expected = job.expectedOutputCount();
                    collected = job.collectedOutputCount();
                }
            }
            case "SAW" -> {
                BoryaWorldData.CreateSawJob job = worldData.getCreateSawJobs().stream()
                        .filter(candidate -> candidate.id() == plan.sawJobId()).findFirst().orElse(null);
                if (job != null) {
                    expected = job.expectedOutputs().values().stream().mapToInt(Integer::intValue).sum();
                    collected = job.collectedOutputs().values().stream().mapToInt(Integer::intValue).sum();
                }
            }
            case "DEPLOYER" -> {
                BoryaWorldData.CreateDeployerJob job = worldData.getCreateDeployerJobs().stream()
                        .filter(candidate -> candidate.id() == plan.deployerJobId()).findFirst().orElse(null);
                if (job != null) {
                    expected = job.expectedOutputs().values().stream().mapToInt(Integer::intValue).sum();
                    collected = job.collectedOutputs().values().stream().mapToInt(Integer::intValue).sum();
                }
            }
            default -> {
                BoryaWorldData.CreatePressJob job = worldData.getCreatePressJobs().stream()
                        .filter(candidate -> candidate.id() == plan.pressJobId()).findFirst().orElse(null);
                if (job != null) {
                    expected = job.expectedOutputCount();
                    collected = job.collectedOutputCount();
                }
            }
        }
        if (expected <= 0) return 0;
        return Math.max(0, Math.min(99, collected * 100 / expected));
    }

    private static String tabletItemName(String rawItemId) {
        net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryParse(rawItemId);
        if (id == null) return rawItemId;
        return BuiltInRegistries.ITEM.getOptional(id)
                .map(item -> item.getDescription().getString())
                .orElse(rawItemId);
    }

    private static BoryaEntity findBorya(ServerPlayer player) {
        var local = player.serverLevel()
                .getEntities(ModEntities.BORYA, BoryaEntity::isAlive);
        BoryaEntity nearest = local.stream()
                .min(Comparator.comparingDouble(player::distanceToSqr))
                .orElse(null);
        if (nearest != null) {
            return nearest;
        }

        for (ServerLevel level : player.server.getAllLevels()) {
            if (level == player.serverLevel()) {
                continue;
            }
            BoryaEntity inOtherDimension = level.getEntities(ModEntities.BORYA, BoryaEntity::isAlive)
                    .stream()
                    .findFirst()
                    .orElse(null);
            if (inOtherDimension != null) {
                return inOtherDimension;
            }
        }
        return null;
    }
}
