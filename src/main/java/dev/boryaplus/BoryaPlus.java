package dev.boryaplus;

import dev.boryaplus.chat.BoryaChatManager;
import dev.boryaplus.chat.BoryaAmbientTalk;
import dev.boryaplus.client.BoryaClient;
import dev.boryaplus.command.BoryaCommands;
import dev.boryaplus.compat.IntegrationManager;
import dev.boryaplus.compat.ModCompat;
import dev.boryaplus.compat.RailwayTransportAdapter;
import dev.boryaplus.compat.AeronauticsTransportAdapter;
import dev.boryaplus.data.BoryaWorldData;
import dev.boryaplus.network.BoryaNetwork;
import dev.boryaplus.order.OrderExecutionMonitor;
import dev.boryaplus.resource.ResourceMonitor;
import net.donila.friend.neoforge.McFriendNeoForge;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Borya Plus entry point. It boots the original Borya game systems inside this
 * mod container, then registers Borya Plus world-persistent integrations.
 */
@Mod(BoryaPlus.MOD_ID)
public final class BoryaPlus {
    public static final String MOD_ID = "boryaplus";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public BoryaPlus(IEventBus modBus) {
        LOGGER.info("Borya Plus {} initializing.", "0.1.0");
        ModCompat.logDetectedMods(LOGGER);

        // These NeoForge payload handlers are independent of the original
        // McFriend channel, which is intentionally closed by its entry point.
        modBus.addListener(BoryaNetwork::register);
        if (FMLEnvironment.dist.isClient()) {
            BoryaClient.register(modBus);
        }

        // The original McFriend entry point is deliberately not annotated with
        // @Mod in the generated source. It initializes the original entity,
        // AI, dialogue, skills, screens, networking, mixins and resources here.
        new McFriendNeoForge(modBus);

        NeoForge.EVENT_BUS.addListener(IntegrationManager::onServerStarted);
        NeoForge.EVENT_BUS.addListener(RailwayTransportAdapter::onServerTick);
        NeoForge.EVENT_BUS.addListener(AeronauticsTransportAdapter::onServerTick);
        NeoForge.EVENT_BUS.addListener(RailwayTransportAdapter::onServerStopping);
        NeoForge.EVENT_BUS.addListener(AeronauticsTransportAdapter::onServerStopping);
        NeoForge.EVENT_BUS.addListener(BoryaWorldData::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(BoryaCommands::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(BoryaChatManager::onServerChat);
        NeoForge.EVENT_BUS.addListener(BoryaAmbientTalk::onServerTick);
        NeoForge.EVENT_BUS.addListener(ResourceMonitor::onServerTick);
        NeoForge.EVENT_BUS.addListener(OrderExecutionMonitor::onServerTick);
        LOGGER.info("Borya Plus original Borya core and integrations initialized.");
    }
}
