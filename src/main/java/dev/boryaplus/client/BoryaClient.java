package dev.boryaplus.client;

import dev.boryaplus.network.BoryaNetwork;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;

import com.mojang.blaze3d.platform.InputConstants;

/** Client-only key bindings and screen lifecycle for Borya Plus. */
public final class BoryaClient {
    private static final KeyMapping OPEN_SETTINGS = new KeyMapping(
            "key.boryaplus.settings",
            InputConstants.Type.KEYSYM,
            79,
            "category.boryaplus"
    );
    private static final KeyMapping OPEN_TABLET = new KeyMapping(
            "key.boryaplus.tablet",
            InputConstants.Type.KEYSYM,
            80,
            "category.boryaplus"
    );

    private BoryaClient() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent event) -> {
            event.register(OPEN_SETTINGS);
            event.register(OPEN_TABLET);
        });
        BoryaNetwork.setClientReceiver(BoryaSettingsScreen::acceptSettings);
        BoryaNetwork.setTabletReceiver(BoryaTabletScreen::acceptState);
        NeoForge.EVENT_BUS.addListener(BoryaClient::onClientTick);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        while (OPEN_SETTINGS.consumeClick()) {
            if (minecraft.player != null && minecraft.screen == null) {
                minecraft.setScreen(new BoryaSettingsScreen());
                BoryaNetwork.requestSettings();
            }
        }
        while (OPEN_TABLET.consumeClick()) {
            if (minecraft.player != null && minecraft.screen == null) {
                BoryaTabletScreen screen = new BoryaTabletScreen();
                minecraft.setScreen(screen);
                screen.requestInitialSnapshot();
            }
        }

        if (minecraft.screen instanceof BoryaTabletScreen screen) {
            screen.clientTick();
        }
    }
}
