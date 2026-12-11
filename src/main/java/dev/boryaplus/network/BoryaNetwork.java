package dev.boryaplus.network;

import dev.boryaplus.data.BoryaWorldData;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * NeoForge payload bridge for per-player Borya settings.
 * The server remains authoritative; only the requesting player receives their state.
 */
public final class BoryaNetwork {
    private static volatile Consumer<BoryaSettingsStatePayload> clientReceiver;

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
    }

    public static void setClientReceiver(Consumer<BoryaSettingsStatePayload> receiver) {
        clientReceiver = receiver;
    }

    public static void requestSettings() {
        PacketDistributor.sendToServer(new BoryaSettingsPayload(true, "LIVELY", true, true));
    }

    public static void updateSettings(String mode, boolean jokes, boolean suggestions) {
        PacketDistributor.sendToServer(new BoryaSettingsPayload(false, mode, jokes, suggestions));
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
}
