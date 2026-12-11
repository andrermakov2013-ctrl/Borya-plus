package dev.boryaplus.order;

import dev.boryaplus.data.BoryaWorldData;
import dev.boryaplus.resource.ResourceMonitor;
import net.donila.friend.entity.BoryaEntity;
import net.donila.friend.wood.Request;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;
import java.util.UUID;

/**
 * Tracks real progress for the first supported Borya Plus executor:
 * the original McFriend wood-gathering request.
 *
 * It observes Request.нарублено and only marks a job complete after the
 * original request has ended at its target. It never simulates progress.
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
                .filter(order -> "WOOD".equals(order.executionAction()))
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
        }
    }

    private static void notifyPlayers(
            MinecraftServer server,
            BoryaWorldData.OrderRecord order,
            boolean completed
    ) {
        String message = completed
                ? "Боря завершил поручение #" + order.id() + ": " + order.description()
                : "Поручение #" + order.id() + " остановлено до выполнения. Проверь, что произошло, и при необходимости отправь его снова.";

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
