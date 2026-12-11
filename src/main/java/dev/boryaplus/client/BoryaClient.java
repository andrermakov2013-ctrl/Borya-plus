package dev.boryaplus.client;

import dev.boryaplus.network.BoryaNetwork;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;

import com.mojang.blaze3d.platform.InputConstants;

/** Client-only key binding and screen lifecycle for Borya Plus settings. */
public final class BoryaClient {
    private static final KeyMapping OPEN_SETTINGS = new KeyMapping(
            "key.boryaplus.settings",
            InputConstants.Type.KEYSYM,
            79,
            "category.boryaplus"
    );

    private BoryaClient() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(OPEN_SETTINGS));
        BoryaNetwork.setClientReceiver(BoryaSettingsScreen::acceptSettings);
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
    }
}
