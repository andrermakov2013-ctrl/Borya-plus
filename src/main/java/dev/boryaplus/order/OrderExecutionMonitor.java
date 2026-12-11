package dev.boryaplus.order;

import dev.boryaplus.data.BoryaWorldData;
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
        if (running.isEmpty()) {
            return;
        }

        BoryaEntity borya = ResourceMonitor.findBorya(server);
        if (borya == null) {
            return;
        }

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
