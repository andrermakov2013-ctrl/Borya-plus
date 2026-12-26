package dev.boryaplus.order;

import dev.boryaplus.data.BoryaWorldData;
import dev.boryaplus.compat.CreateRecipeCatalog;
import dev.boryaplus.compat.CreatePressAdapter;
import dev.boryaplus.compat.CreateMillstoneAdapter;
import dev.boryaplus.compat.CreateMixerAdapter;
import dev.boryaplus.compat.CreateSawAdapter;
import dev.boryaplus.compat.CreateDeployerAdapter;
import dev.boryaplus.compat.IntegrationManager;
import dev.boryaplus.resource.ResourceMonitor;
import net.donila.friend.entity.BoryaEntity;
import net.donila.friend.wood.Request;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tracks original McFriend executors: wood gathering and food search.
 * Wood progress comes from Request.нарублено. Food completion requires that
 * the search request ended and the recipient's inventory gained edible items.
 * A food search without a confirmed inventory increase requires manual review.
 */
public final class OrderExecutionMonitor {
    private static final int CHECK_INTERVAL_TICKS = 20;
    private static final long START_GRACE_TICKS = 200L;

    private OrderExecutionMonitor() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        BoryaWorldData data = BoryaWorldData.get(server);
        executeCreatePressJobs(server, data);
        CreateMillstoneAdapter.tickJobs(server, data);
        CreateMixerAdapter.tickJobs(server, data);
        CreateSawAdapter.tickJobs(server, data);
        CreateDeployerAdapter.tickJobs(server, data);
        reconcileCreateProductionPlanJobs(data);
        if (server.getTickCount() % CHECK_INTERVAL_TICKS != 0) {
            return;
        }

        List<BoryaWorldData.OrderRecord> running = data.getOpenOrders().stream()
                .filter(order -> "IN_PROGRESS".equals(order.status()))
                .filter(order -> "WOOD".equals(order.executionAction())
                        || "FOOD".equals(order.executionAction()))
                .toList();
        boolean hasCreateMaterialOrders = data.getCreateMaterialOrders().stream()
                .anyMatch(BoryaWorldData.CreateMaterialOrder::isOpen);
        boolean hasCreateProductionPlans = !data.getOpenCreateProductionPlans().isEmpty();
        boolean hasCreatePressJobs = data.getCreatePressJobs().stream()
                .anyMatch(BoryaWorldData.CreatePressJob::isOpen);
        boolean hasCreateMillstoneJobs = data.getCreateMillstoneJobs().stream()
                .anyMatch(BoryaWorldData.CreateMillstoneJob::isOpen);
        boolean hasCreateMixerJobs = data.getCreateMixerJobs().stream()
                .anyMatch(BoryaWorldData.CreateMixerJob::isOpen);
        boolean hasCreateSawJobs = data.getCreateSawJobs().stream()
                .anyMatch(BoryaWorldData.CreateSawJob::isOpen);
        boolean hasCreateDeployerJobs = data.getCreateDeployerJobs().stream()
                .anyMatch(BoryaWorldData.CreateDeployerJob::isOpen);
        if (running.isEmpty() && !hasCreateMaterialOrders && !hasCreateProductionPlans
                && !hasCreatePressJobs && !hasCreateMillstoneJobs && !hasCreateMixerJobs
                && !hasCreateSawJobs && !hasCreateDeployerJobs) {
            return;
        }

        BoryaEntity borya = ResourceMonitor.findBorya(server);
        if (borya == null) {
            return;
        }

        executeCreateMaterialOrders(server, data, borya);
        executeCreateProductionPlans(server, data, borya);

        Request request = borya.дрова();
        long gameTime = server.overworld().getGameTime();

        for (BoryaWorldData.OrderRecord order : running) {
            UUID executorId = order.assigneeId();
            if (executorId == null) {
                continue;
            }

            if ("WOOD".equals(order.executionAction())) {
                if (request != null && executorId.equals(request.чей)) {
                    data.observeWoodExecution(
                            order.id(),
                            executorId,
                            request.сколько,
                            request.нарублено
                    );
                    continue;
                }

                if (gameTime - order.dispatchedAt() < START_GRACE_TICKS) {
                    continue;
                }

                boolean completed = data.finishWoodExecution(order.id(), executorId);
                notifyPlayers(server, order, completed);
                continue;
            }

            if ("FOOD".equals(order.executionAction())) {
                if (executorId.equals(borya.найдиЕды())) {
                    data.observeFoodExecution(order.id(), executorId, countFoodPickedUpSince(borya, order.dispatchedAt()));
                    continue;
                }

                if (gameTime - order.dispatchedAt() < START_GRACE_TICKS) {
                    continue;
                }

                ServerPlayer recipient = server.getPlayerList().getPlayer(executorId);
                int foodAfter = recipient == null
                        ? order.targetCount()
                        : ResourceMonitor.countFood(recipient.getInventory());
                boolean delivered = data.finishFoodExecution(order.id(), executorId, foodAfter);
                notifyPlayers(server, order, delivered);
            }
        }
    }

    /**
     * A production plan must never remain in an active station state after its
     * referenced adapter job disappears. Do not retry automatically: the machine
     * may still contain inputs or outputs whose state cannot be reconstructed.
     */
    private static void awardCreateProcessingProgress(
            net.minecraft.server.MinecraftServer server,
            dev.boryaplus.data.BoryaWorldData data,
            long completedPlanId
    ) {
        IntegrationManager.awardSkillExperience(server, IntegrationManager.CREATE, "processing", 3);
        if (completedPlanId > 0 && data.getCreateProductionPlans().stream()
                .anyMatch(plan -> plan.id() == completedPlanId && "COMPLETED".equals(plan.status()))) {
            IntegrationManager.awardSkillExperience(server, IntegrationManager.CREATE, "automation", 5);
        }
    }

    private static void reconcileCreateProductionPlanJobs(BoryaWorldData data) {
        for (BoryaWorldData.CreateProductionPlan plan : data.getCreateProductionPlans()) {
            BoryaWorldData.CreateProductionStage stage = plan.currentStage();
            String notice;
            switch (plan.status()) {
                case "PRESSING" -> {
                    boolean jobMatches = data.getCreatePressJobs().stream()
                            .anyMatch(job -> job.id() == plan.pressJobId() && job.isOpen()
                                    && job.requesterId().equals(plan.requesterId())
                                    && job.expectedOutputId().equals(stage.outputItemId())
                                    && job.inputItemId().equals(stage.ingredients().getFirst().itemId())
                                    && job.amount() == stage.ingredients().getFirst().amount());
                    if (jobMatches) continue;
                    notice = "Запись задания пресса отсутствует или не совпадает с текущим этапом. Цепочка остановлена: проверь станок вручную.";
                }
                case "MILLING" -> {
                    boolean jobMatches = data.getCreateMillstoneJobs().stream()
                            .anyMatch(job -> job.id() == plan.millstoneJobId() && job.isOpen()
                                    && job.requesterId().equals(plan.requesterId())
                                    && job.outputItemId().equals(stage.outputItemId())
                                    && job.inputItemId().equals(stage.ingredients().getFirst().itemId())
                                    && job.amount() == stage.ingredients().getFirst().amount());
                    if (jobMatches) continue;
                    notice = "Запись задания мельницы отсутствует или не совпадает с текущим этапом. Цепочка остановлена: проверь станок вручную.";
                }
                case "MIXING" -> {
                    boolean jobMatches = data.getCreateMixerJobs().stream()
                            .anyMatch(job -> job.id() == plan.mixerJobId() && job.isOpen()
                                    && job.requesterId().equals(plan.requesterId())
                                    && job.outputItemId().equals(stage.outputItemId())
                                    && job.processorType().equals(stage.stationType())
                                    && job.amount() == stage.batches()
                                    && sameMixerIngredients(job.ingredients(), stage.ingredients()));
                    if (jobMatches) continue;
                    notice = "Запись задания миксера отсутствует или не совпадает с текущим этапом. Цепочка остановлена: проверь Basin вручную.";
                }
                case "SAWING" -> {
                    boolean jobMatches = data.getCreateSawJobs().stream()
                            .anyMatch(job -> job.id() == plan.sawJobId() && job.isOpen()
                                    && job.requesterId().equals(plan.requesterId())
                                    && job.recipeId().equals(stage.recipeId())
                                    && job.inputItemId().equals(stage.ingredients().getFirst().itemId())
                                    && job.amount() == stage.ingredients().getFirst().amount());
                    if (jobMatches) continue;
                    notice = "Запись задания механической пилы отсутствует или не совпадает с текущим этапом. Цепочка остановлена.";
                }
                case "DEPLOYING" -> {
                    boolean jobMatches = data.getCreateDeployerJobs().stream()
                            .anyMatch(job -> job.id() == plan.deployerJobId() && job.isOpen()
                                    && job.requesterId().equals(plan.requesterId())
                                    && job.recipeId().equals(stage.recipeId())
                                    && job.inputItemId().equals(stage.ingredients().getFirst().itemId())
                                    && job.amount() == stage.ingredients().getFirst().amount());
                    if (jobMatches) continue;
                    notice = "Запись задания деплойера отсутствует или не совпадает с текущим этапом. Цепочка остановлена.";
                }
                default -> {
                    continue;
                }
            }
            data.flagCreateProductionPlanNeedsAttention(plan.id(), notice);
        }
    }

    private static boolean sameMixerIngredients(
            List<BoryaWorldData.CreateMixerIngredient> actual,
            List<BoryaWorldData.CreateMixerIngredient> expected
    ) {
        if (actual.size() != expected.size()) return false;
        for (int i = 0; i < actual.size(); i++) {
            BoryaWorldData.CreateMixerIngredient left = actual.get(i);
            BoryaWorldData.CreateMixerIngredient right = expected.get(i);
            if (!left.itemId().equals(right.itemId()) || left.amount() != right.amount()) return false;
        }
        return true;
    }

    /**
     * Executes the active stage of a persisted Create production chain only after
     * every required ingredient has been placed in Borya's finite inventory.
     */
    private static void executeCreateProductionPlans(
            MinecraftServer server, BoryaWorldData data, BoryaEntity borya
    ) {
        if (!(borya.level() instanceof ServerLevel level) || !borya.isAlive()
                || borya.isSleeping() || borya.вОбмороке()) return;

        boolean explainedBlocker = false;
        for (BoryaWorldData.CreateProductionPlan plan : data.getOpenCreateProductionPlans()) {
            if (!"PENDING".equals(plan.status())) continue;
            BoryaWorldData.CreateProductionStage stage = plan.currentStage();
            ServerPlayer requester = server.getPlayerList().getPlayer(plan.requesterId());
            if (requester == null || requester.serverLevel() != level
                    || !data.canSubmitOrders(plan.requesterId())
                    || borya.distanceToSqr(requester) > 36.0) continue;
            if (!data.markCreateProductionPlanAttempted(plan.id(), level.getGameTime())) continue;

            int slot = -1;
            List<CreateMixerAdapter.BagIngredient> mixerFeeds = new ArrayList<>();
            if ("MIXER".equals(stage.stationType()) || "COMPACTING".equals(stage.stationType())) {
                boolean allReady = true;
                for (BoryaWorldData.CreateMixerIngredient ingredient : stage.ingredients()) {
                    CreateRecipeCatalog.consolidateMaterialIntoMainBag(borya, ingredient.itemId(), ingredient.amount());
                    int ingredientSlot = findOrConsolidateBagSlot(
                            borya.bag(), ingredient.itemId(), ingredient.amount());
                    if (ingredientSlot < 0) { allReady = false; break; }
                    mixerFeeds.add(new CreateMixerAdapter.BagIngredient(
                            ingredientSlot, ingredient.itemId(), ingredient.amount()));
                }
                if (!allReady) {
                    String notice = "Жду все ингредиенты рецепта в мешке Бори перед подачей в "
                            + ("COMPACTING".equals(stage.stationType())
                            ? "компактирующий пресс." : "механический миксер.");
                    if (data.updateCreateProductionPlanNotice(plan.id(), notice) && !explainedBlocker) {
                        borya.bubble().сказать("План Create #" + plan.id() + ": пока не хватает одного или нескольких ингредиентов.");
                        explainedBlocker = true;
                    }
                    continue;
                }
            } else {
                CreateRecipeCatalog.consolidateMaterialIntoMainBag(borya, stage.ingredients().getFirst().itemId(), stage.ingredients().getFirst().amount());
                slot = findOrConsolidateBagSlot(borya.bag(), stage.ingredients().getFirst().itemId(), stage.ingredients().getFirst().amount());
                if (slot < 0) {
                    String targetStation = switch (stage.stationType()) {
                        case "MILLSTONE" -> "мельницу";
                        case "SAW" -> "механическую пилу";
                        case "DEPLOYER" -> "механический деплойер";
                        default -> "пресс";
                    };
                    String notice = "Жду " + stage.ingredients().getFirst().amount() + " × " + stage.ingredients().getFirst().itemId()
                            + " в мешке Бори перед подачей в " + targetStation + ".";
                    if (data.updateCreateProductionPlanNotice(plan.id(), notice) && !explainedBlocker) {
                        borya.bubble().сказать("План Create #" + plan.id() + ": пока не хватает материалов в моём мешке.");
                        explainedBlocker = true;
                    }
                    continue;
                }
            }

            boolean handedOff;
            long jobId;
            String handoffMessage;
            String stationLabel;
            boolean linked;
            if ("MIXER".equals(stage.stationType()) || "COMPACTING".equals(stage.stationType())) {
                boolean compacting = "COMPACTING".equals(stage.stationType());
                CreateMixerAdapter.FeedResult result = compacting
                        ? CreateMixerAdapter.feedNearestCompactingPress(
                        level, requester, borya, mixerFeeds, stage.batches(),
                        stage.outputItemId(), stage.recipeId())
                        : CreateMixerAdapter.feedNearestMixer(
                        level, requester, borya, mixerFeeds, stage.batches(),
                        stage.outputItemId(), stage.recipeId());
                handedOff = result.success();
                jobId = result.jobId();
                handoffMessage = result.message();
                stationLabel = compacting ? "компактирующий пресс" : "механический миксер";
                linked = handedOff && data.markCreateProductionPlanMixing(plan.id(), jobId);
            } else if ("MILLSTONE".equals(stage.stationType())) {
                CreateMillstoneAdapter.FeedResult result = CreateMillstoneAdapter.feedNearestMillstone(
                        level, requester, borya, slot, stage.ingredients().getFirst().amount(), stage.outputItemId());
                handedOff = result.success();
                jobId = result.jobId();
                handoffMessage = result.message();
                stationLabel = "мельницу";
                linked = handedOff && data.markCreateProductionPlanMilling(plan.id(), jobId);
            } else if ("SAW".equals(stage.stationType())) {
                CreateSawAdapter.FeedResult result = CreateSawAdapter.feedNearestSaw(
                        level, requester, borya, slot, stage.ingredients().getFirst().amount(), stage.recipeId());
                handedOff = result.success();
                jobId = result.jobId();
                handoffMessage = result.message();
                stationLabel = "механическую пилу";
                linked = handedOff && data.markCreateProductionPlanSawing(plan.id(), jobId);
            } else if ("DEPLOYER".equals(stage.stationType())) {
                CreateDeployerAdapter.FeedResult result = CreateDeployerAdapter.feedNearestDeployer(
                        level, requester, borya, slot, stage.ingredients().getFirst().amount(),
                        stage.outputItemId(), stage.recipeId());
                handedOff = result.success();
                jobId = result.jobId();
                handoffMessage = result.message();
                stationLabel = "механический деплойер";
                linked = handedOff && data.markCreateProductionPlanDeploying(plan.id(), jobId);
            } else {
                CreatePressAdapter.FeedResult result = CreatePressAdapter.feedNearestPress(
                        level, requester, borya, slot, stage.ingredients().getFirst().amount(), stage.outputItemId());
                handedOff = result.success();
                jobId = result.jobId();
                handoffMessage = result.message();
                stationLabel = "механический пресс";
                linked = handedOff && data.markCreateProductionPlanPressing(plan.id(), jobId);
            }
            if (!handedOff) {
                if (data.updateCreateProductionPlanNotice(plan.id(), handoffMessage) && !explainedBlocker) {
                    borya.bubble().сказать("План Create #" + plan.id() + " пока ждёт. " + handoffMessage);
                    explainedBlocker = true;
                }
                continue;
            }

            if (!linked) {
                data.flagCreateProductionPlanNeedsAttention(plan.id(),
                        "Материалы уже переданы в станок, но план не смог связать задание обработки. Проверь станок вручную.");
                requester.sendSystemMessage(Component.literal(
                        "План Create #" + plan.id() + ": станок получил предметы, но связь задания требует проверки."));
                continue;
            }
            borya.bubble().сказать("Подал ингредиенты плана Create #" + plan.id()
                    + " в " + stationLabel + ". Теперь дождусь и заберу результат.");
            requester.sendSystemMessage(Component.literal(
                    "План Create #" + plan.id() + ": ингредиенты поданы в " + stationLabel + "."));
        }
    }

    private static int findOrConsolidateBagSlot(Container bag, String itemId, int amount) {
        ResourceLocation wantedId = ResourceLocation.tryParse(itemId);
        if (wantedId == null || amount < 1) return -1;
        int targetSlot = -1;
        ItemStack template = null;
        int total = 0;
        for (int slot = 0; slot < bag.getContainerSize(); slot++) {
            ItemStack stack = bag.getItem(slot);
            if (stack.isEmpty() || !wantedId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) continue;
            if (targetSlot < 0 && stack.getMaxStackSize() >= amount && bag.canPlaceItem(slot, stack)) {
                targetSlot = slot;
                template = stack.copyWithCount(1);
            }
            if (template != null && ItemStack.isSameItemSameComponents(template, stack)) {
                total += stack.getCount();
            }
        }
        if (targetSlot < 0 || template == null || total < amount) return -1;

        ItemStack target = bag.getItem(targetSlot);
        if (target.getCount() >= amount) return targetSlot;
        for (int slot = 0; slot < bag.getContainerSize() && target.getCount() < amount; slot++) {
            if (slot == targetSlot) continue;
            ItemStack source = bag.getItem(slot);
            if (source.isEmpty() || !ItemStack.isSameItemSameComponents(template, source)) continue;
            int moved = Math.min(amount - target.getCount(),
                    Math.min(source.getCount(), target.getMaxStackSize() - target.getCount()));
            if (moved <= 0) continue;
            target.grow(moved);
            source.shrink(moved);
            bag.setItem(slot, source.isEmpty() ? ItemStack.EMPTY : source);
        }
        bag.setItem(targetSlot, target);
        bag.setChanged();
        return target.getCount() >= amount ? targetSlot : -1;
    }

    /**
     * Press jobs are inspected every server tick because a fast Create press can
     * complete its native cycle in only a few ticks. Each input has its own UUID
     * and expected result, so only a verified output is moved into Borya's bag.
     */
    private static void executeCreatePressJobs(MinecraftServer server, BoryaWorldData data) {
        List<BoryaWorldData.CreatePressJob> jobs = data.getCreatePressJobs().stream()
                .filter(BoryaWorldData.CreatePressJob::isOpen).toList();
        if (jobs.isEmpty()) return;

        BoryaEntity borya = ResourceMonitor.findBorya(server);
        for (BoryaWorldData.CreatePressJob job : jobs) {
            ResourceLocation dimensionId = ResourceLocation.tryParse(job.dimensionId());
            if (dimensionId == null) continue;
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimensionId));
            if (level == null) continue;
            BlockPos pressPos = new BlockPos(job.pressX(), job.pressY(), job.pressZ());
            if (!level.isLoaded(pressPos)) continue;

            CreatePressAdapter.PressState pressState = CreatePressAdapter.readPressState(level, pressPos);
            long age = Math.max(0L, level.getGameTime() - job.createdAt());
            if (pressState == CreatePressAdapter.PressState.RUNNING) {
                data.markCreatePressJobStarted(job.id());
            }

            AABB processingArea = new AABB(pressPos.below()).inflate(0.5);
            List<ItemEntity> entities = level.getEntitiesOfClass(ItemEntity.class, processingArea);
            boolean unexpectedItem = false;
            int collected = job.collectedOutputCount();
            int expected = job.expectedOutputTotalCount();
            int availableOutputCount = 0;
            Map<String, Integer> observedOutputs = new java.util.LinkedHashMap<>();
            Map<String, Integer> collectedOutputs = new java.util.LinkedHashMap<>(job.collectedOutputs());
            ServerPlayer requester = server.getPlayerList().getPlayer(job.requesterId());
            boolean requesterCanAccess = requester != null && requester.serverLevel() == level
                    && requester.mayInteract(level, pressPos);
            boolean boryaNearby = requesterCanAccess && borya != null && borya.level() == level && borya.isAlive()
                    && borya.distanceToSqr(pressPos.getX() + 0.5, pressPos.getY() + 0.5,
                    pressPos.getZ() + 0.5) <= 64.0;

            // Validate the entire processing area before moving any output.
            // Otherwise a valid-looking first stack could be collected before a
            // later stack reveals that the press produced unexpected/extra items.
            for (ItemEntity item : entities) {
                if (!item.isAlive() || item.getItem().isEmpty()) continue;
                String itemId = BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).toString();
                if (job.expectedOutputs().containsKey(itemId)) {
                    Map<String, Integer> updated = dev.boryaplus.data.CreateMultiOutputRules.addObserved(
                            observedOutputs, itemId, item.getItem().getCount());
                    if (updated == null) {
                        unexpectedItem = true;
                        break;
                    }
                    observedOutputs = updated;
                    availableOutputCount += item.getItem().getCount();
                    item.setPickUpDelay(32767);
                } else if (!(item.getUUID().equals(job.inputEntityId())
                        && job.inputItemId().equals(itemId))) {
                    unexpectedItem = true;
                }
            }

            Map<String, Integer> allObservedOutputs = new java.util.LinkedHashMap<>(collectedOutputs);
            for (var entry : observedOutputs.entrySet()) {
                Map<String, Integer> updated = dev.boryaplus.data.CreateMultiOutputRules.addObserved(
                        allObservedOutputs, entry.getKey(), entry.getValue());
                if (updated == null) {
                    unexpectedItem = true;
                    break;
                }
                allObservedOutputs = updated;
            }

            if (unexpectedItem || !dev.boryaplus.data.CreateMultiOutputRules.isWithinExpected(
                    job.expectedOutputs(), allObservedOutputs)) {
                flagPressJobNeedsAttention(server, data, job, borya,
                        "В зоне пресса найден посторонний или лишний результат. Автосбор остановлен, чтобы не перепутать предметы.");
                continue;
            }

            for (ItemEntity item : entities) {
                if (!item.isAlive() || item.getItem().isEmpty()) continue;
                String itemId = BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).toString();
                if (!job.expectedOutputs().containsKey(itemId)) continue;
                int remainingExpected = Math.max(0,
                        job.expectedOutputs().getOrDefault(itemId, 0)
                                - collectedOutputs.getOrDefault(itemId, 0));
                if (remainingExpected <= 0 || !boryaNearby) continue;

                int fit = CreateRecipeCatalog.insertIntoBoryaBag(
                        borya, item.getItem(), Math.min(remainingExpected, item.getItem().getCount()), true);
                int inserted = fit <= 0 ? 0 : CreateRecipeCatalog.insertIntoBoryaBag(
                        borya, item.getItem(), fit, false);
                if (inserted > 0) {
                    ItemStack remainder = item.getItem().copy();
                    remainder.shrink(inserted);
                    if (remainder.isEmpty()) {
                        item.discard();
                    } else {
                        item.setItem(remainder);
                        item.setPickUpDelay(32767);
                    }
                    data.recordCreatePressOutputCollected(job.id(), itemId, inserted);
                    Map<String, Integer> updated = dev.boryaplus.data.CreateMultiOutputRules.addObserved(
                            collectedOutputs, itemId, inserted);
                    if (updated != null) collectedOutputs = updated;
                    collected += inserted;
                } else {
                    String notice = "Результат готов, но мешок Бори заполнен. Освободи место у пресса.";
                    if (data.updateCreatePressJobNotice(job.id(), notice)) {
                        borya.bubble().сказать(notice);
                    }
                }
            }

            Entity inputEntity = level.getEntity(job.inputEntityId());
            boolean inputStillPending = inputEntity instanceof ItemEntity input && input.isAlive()
                    && !input.getItem().isEmpty()
                    && job.inputItemId().equals(BuiltInRegistries.ITEM.getKey(input.getItem().getItem()).toString());

            if (dev.boryaplus.data.CreateMultiOutputRules.isComplete(
                    job.expectedOutputs(), collectedOutputs) && !inputStillPending) {
                if (data.completeCreatePressJob(job.id())) {
                    IntegrationManager.awardSkillExperience(
                            server, IntegrationManager.CREATE, "mechanisms", 1);
                    long completedPlanId = data.completeCreateProductionPlanForPressJob(job.id());
                    awardCreateProcessingProgress(server, data, completedPlanId);
                    if (boryaNearby) {
                        borya.bubble().сказать("Готовый результат пресса я забрал в свой мешок.");
                    }
                    if (requester != null) {
                        requester.sendSystemMessage(Component.literal(completedPlanId > 0
                                ? "План Create #" + completedPlanId + " выполнен: готовый результат помещён в мешок Бори."
                                : "Заказ пресса #" + job.id() + " выполнен: результат помещён в мешок Бори."));
                    }
                }
                continue;
            }

            if (availableOutputCount > 0 && !boryaNearby) {
                data.updateCreatePressJobNotice(job.id(),
                        "Готовый результат ждёт, пока Боря вернётся к прессу.");
            }

            if (pressState == CreatePressAdapter.PressState.UNKNOWN && age >= START_GRACE_TICKS) {
                flagPressJobNeedsAttention(server, data, job, borya,
                        "Не удалось проверить состояние пресса. Проверь вход и результат под прессом.");
            } else if (!job.sawRunning() && age >= START_GRACE_TICKS && inputStillPending) {
                flagPressJobNeedsAttention(server, data, job, borya,
                        "Пресс не начал цикл. Проверь кинетическое питание и предмет под прессом.");
            } else if (!inputStillPending && collected < expected && entities.stream()
                    .noneMatch(item -> item.isAlive() && !item.getItem().isEmpty()
                            && job.expectedOutputs().containsKey(
                            BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).toString()))
                    && age >= START_GRACE_TICKS) {
                flagPressJobNeedsAttention(server, data, job, borya,
                        "Вход исчез, но ожидаемый результат не найден. Проверь зону обработки.");
            } else if (age >= 24000L && collected < expected) {
                flagPressJobNeedsAttention(server, data, job, borya,
                        "Цикл пресса слишком долго не завершался. Проверь механизм и предмет под ним.");
            }
        }
    }

    private static void flagPressJobNeedsAttention(MinecraftServer server, BoryaWorldData data,
                                                    BoryaWorldData.CreatePressJob job,
                                                    BoryaEntity borya, String notice) {
        if (!data.flagCreatePressJobNeedsAttention(job.id(), notice)) return;
        data.flagCreateProductionPlanForPressJob(job.id(), notice);
        ResourceLocation dimensionId = ResourceLocation.tryParse(job.dimensionId());
        if (dimensionId != null) {
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimensionId));
            if (level != null) {
                BlockPos pressPos = new BlockPos(job.pressX(), job.pressY(), job.pressZ());
                if (level.isLoaded(pressPos)) {
                    for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class,
                            new AABB(pressPos.below()).inflate(0.5))) {
                        item.setPickUpDelay(0);
                    }
                }
            }
        }
        ServerPlayer requester = server.getPlayerList().getPlayer(job.requesterId());
        if (requester != null) {
            requester.sendSystemMessage(Component.literal("Заказ пресса #" + job.id() + ": " + notice));
        }
        if (borya != null && borya.level() instanceof ServerLevel level
                && dimensionId != null && level.dimension().location().equals(dimensionId)) {
            borya.bubble().сказать(notice);
        }
    }

    /**
     * Create material orders are fulfilled only when Borya is beside their
     * requester, a loaded nearby vault contains the full amount, and his own
     * finite bag has enough room. No rare materials are withdrawn.
     */
    private static void executeCreateMaterialOrders(
            MinecraftServer server,
            BoryaWorldData data,
            BoryaEntity borya
    ) {
        if (!(borya.level() instanceof net.minecraft.server.level.ServerLevel level)
                || !borya.isAlive() || borya.isSleeping() || borya.вОбмороке()) {
            return;
        }

        boolean explainedBlocker = false;
        for (BoryaWorldData.CreateMaterialOrder order : data.getCreateMaterialOrders()) {
            if (!order.isOpen()) continue;
            ServerPlayer requester = server.getPlayerList().getPlayer(order.requesterId());
            if (requester == null || requester.serverLevel() != level
                    || !data.canSubmitOrders(order.requesterId())
                    || borya.distanceToSqr(requester) > 36.0) {
                continue;
            }

            CreateRecipeCatalog.TransferResult result = CreateRecipeCatalog.deliverFromNearbyVaults(
                    level, borya.blockPosition(), requester, borya, order.itemId(), order.amount());
            if (!result.success()) {
                boolean mayNeedWorldMining = result.message().contains("недостаточно")
                        || result.message().contains("нет доступных хранилищ Create");
                if (mayNeedWorldMining) {
                    dev.boryaplus.compat.CreateMiningAdapter.MiningResult mining =
                            dev.boryaplus.compat.CreateMiningAdapter.tryStartForMaterial(
                                    level, requester, borya, order.itemId());
                    if (mining.started()) {
                        String miningNotice = mining.message();
                        boolean miningNoticeChanged = data.updateCreateMaterialOrderNotice(
                                order.id(), miningNotice);
                        if (miningNoticeChanged && !explainedBlocker) {
                            borya.bubble().сказать(mining.message());
                            explainedBlocker = true;
                        }
                        continue;
                    }
                }
                boolean noticeChanged = data.updateCreateMaterialOrderNotice(order.id(), result.message());
                if (noticeChanged && !explainedBlocker) {
                    borya.bubble().сказать("Пока не могу выполнить заказ Create #" + order.id()
                            + ". " + result.message());
                    explainedBlocker = true;
                }
                continue;
            }
            if (!data.completeCreateMaterialOrder(order.id())) continue;

            // Award progression only after the vault transfer has succeeded and
            // the persistent order has been marked complete.
            IntegrationManager.recordUse(server, IntegrationManager.CREATE);
            IntegrationManager.awardSkillExperience(
                    server, IntegrationManager.CREATE, "automation", 5
            );

            String itemName = net.minecraft.core.registries.BuiltInRegistries.ITEM
                    .getOptional(net.minecraft.resources.ResourceLocation.tryParse(order.itemId()))
                    .map(item -> item.getDescription().getString()).orElse(order.itemId());
            int totalInBoryaInventory = result.alreadyAvailable() + result.delivered();
            if (result.alreadyAvailable() > 0 && result.delivered() > 0) {
                borya.bubble().сказать("У меня уже было " + result.alreadyAvailable() + " × " + itemName
                        + ", а из Create я забрал ещё " + result.delivered() + " и положил в свой мешок.");
            } else if (result.alreadyAvailable() > 0) {
                borya.bubble().сказать("Все " + result.alreadyAvailable() + " × " + itemName
                        + " уже были у меня в мешке и рюкзаках. Заказ выполнен.");
            } else {
                borya.bubble().сказать("Забрал из хранилища Create " + result.delivered()
                        + " × " + itemName + " и положил к себе в мешок.");
            }
            requester.sendSystemMessage(Component.literal("Боря выполнил заказ Create #"
                    + order.id() + ": у него теперь " + totalInBoryaInventory + " × " + itemName
                    + " в собственном инвентаре."));
        }
    }

    private static int countFoodPickedUpSince(BoryaEntity borya, long dispatchedAt) {
        int total = 0;
        for (BoryaEntity.Подобрал pickup : borya.подобрано()) {
            if (pickup.когда() >= dispatchedAt
                    && !pickup.что().isEmpty()
                    && pickup.что().get(DataComponents.FOOD) != null) {
                total += pickup.что().getCount();
            }
        }
        return total;
    }

    private static void notifyPlayers(
            MinecraftServer server,
            BoryaWorldData.OrderRecord order,
            boolean completed
    ) {
        String message;
        if ("FOOD".equals(order.executionAction())) {
            message = completed
                    ? "Боря нашёл еду и передал её тебе. Поручение #" + order.id() + " выполнено."
                    : "Боря закончил поиск еды, но получение еды не удалось подтвердить. Проверь инвентарь и предметы рядом с собой. Если ты получил еду, можешь подтвердить поручение: /borya order complete " + order.id() + ".";
        } else {
            message = completed
                    ? "Боря завершил поручение #" + order.id() + ": " + order.description()
                    : "Поручение #" + order.id() + " остановлено до выполнения. Проверь, что произошло, и при необходимости отправь его снова.";
        }

        ServerPlayer requester = server.getPlayerList().getPlayer(order.requesterId());
        ServerPlayer assignee = order.assigneeId() == null
                ? null
                : server.getPlayerList().getPlayer(order.assigneeId());

        if (requester != null) {
            requester.sendSystemMessage(Component.literal(message));
        }
        if (assignee != null && (requester == null || !assignee.getUUID().equals(requester.getUUID()))) {
            assignee.sendSystemMessage(Component.literal(message));
        }
    }
}
