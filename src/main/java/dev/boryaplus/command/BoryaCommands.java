package dev.boryaplus.command;

import com.mojang.brigadier.CommandDispatcher;
import dev.boryaplus.data.BoryaWorldData;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.UUID;

/**
 * Server-side commands for inspecting and transferring Borya's world owner.
 * Ownership is stored by UUID and therefore survives player name changes.
 */
public final class BoryaCommands {
    private BoryaCommands() {
    }

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("borya")
                .then(Commands.literal("owner")
                        .executes(context -> showOwner(context.getSource())))
                .then(Commands.literal("transfer")
                        .requires(source -> source.getEntity() instanceof ServerPlayer)
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(context -> transferOwner(
                                        context.getSource(),
                                        EntityArgument.getPlayer(context, "player")
                                )))));
    }

    private static int showOwner(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        BoryaWorldData data = BoryaWorldData.get(server);
        UUID ownerId = data.getOwnerId();

        if (ownerId == null) {
            source.sendFailure(Component.literal(
                    "Главный игрок Бори ещё не назначен. Первый вошедший игрок станет владельцем."
            ));
            return 0;
        }

        ServerPlayer onlineOwner = server.getPlayerList().getPlayer(ownerId);
        String ownerName = onlineOwner != null
                ? onlineOwner.getGameProfile().getName()
                : data.getPlayerMemory(ownerId).getLastKnownName();
        if (ownerName == null || ownerName.isBlank()) {
            ownerName = ownerId.toString();
        }

        final String displayName = ownerName;
        String status = onlineOwner != null ? "в сети" : "не в сети";
        source.sendSuccess(() -> Component.literal(
                "Главный игрок Бори: " + displayName + " (" + status + ")."
        ), false);
        return 1;
    }

    private static int transferOwner(CommandSourceStack source, ServerPlayer target) {
        if (!(source.getEntity() instanceof ServerPlayer sender)) {
            source.sendFailure(Component.literal(
                    "Передать роль главного игрока может только игрок-владелец."
            ));
            return 0;
        }

        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.isOwner(sender.getUUID())) {
            source.sendFailure(Component.literal(
                    "Только текущий главный игрок может передать эту роль."
            ));
            return 0;
        }
        if (sender.getUUID().equals(target.getUUID())) {
            source.sendFailure(Component.literal("Ты уже главный игрок Бори."));
            return 0;
        }

        data.registerPlayer(target.getUUID(), target.getGameProfile().getName());
        if (!data.transferOwner(target.getUUID())) {
            source.sendFailure(Component.literal(
                    "Не удалось передать роль. Данные игрока не найдены."
            ));
            return 0;
        }

        String targetName = target.getGameProfile().getName();
        source.sendSuccess(() -> Component.literal(
                "Роль главного игрока Бори передана игроку " + targetName + "."
        ), false);
        target.sendSystemMessage(Component.literal(
                "Теперь ты главный игрок Бори. Твои права и настройки сохранены в этом мире."
        ));
        return 1;
    }
}
