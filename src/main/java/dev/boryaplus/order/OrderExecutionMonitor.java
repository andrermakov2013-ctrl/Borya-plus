package dev.boryaplus.order;

import dev.boryaplus.data.BoryaWorldData;
import dev.boryaplus.compat.CreateRecipeCatalog;
import dev.boryaplus.compat.IntegrationManager;
import dev.boryaplus.resource.ResourceMonitor;
import net.donila.friend.entity.BoryaEntity;
import net.donila.friend.wood.Request;
import net.minecraft.network.chat.Component;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;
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
        if (server.getTickCount() % CHECK_INTERVAL_TICKS != 0) {
            return;
        }

        BoryaWorldData data = BoryaWorldData.get(server);
        List<BoryaWorldData.OrderRecord> running = data.getOpenOrders().stream()
                .filter(order -> "IN_PROGRESS".equals(order.status()))
                .filter(order -> "WOOD".equals(order.executionAction())
                        || "FOOD".equals(order.executionAction()))
                .toList();
        boolean hasCreateMaterialOrders = data.getCreateMaterialOrders().stream()
                .anyMatch(BoryaWorldData.CreateMaterialOrder::isOpen);
        if (running.isEmpty() && !hasCreateMaterialOrders) {
            return;
        }

        BoryaEntity borya = ResourceMonitor.findBorya(server);
        if (borya == null) {
            return;
        }

        executeCreateMaterialOrders(server, data, borya);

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
                        String miningNotice = mining.message() + " Цель: " + mining.target().toShortString();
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
            // Release the previous material filter after each fulfilled order. If
            // another order is waiting, it can establish its own ore preference.
            dev.boryaplus.compat.CreateMiningAdapter.clearMiningPreference(borya);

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
