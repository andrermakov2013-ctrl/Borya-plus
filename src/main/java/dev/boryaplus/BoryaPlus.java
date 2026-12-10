package dev.boryaplus;

import dev.boryaplus.compat.IntegrationManager;
import dev.boryaplus.compat.ModCompat;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Main entry point for the standalone Borya Plus mod.
 *
 * Companion mods are optional integrations. The original McFriend mod is
 * not a separate runtime dependency.
 */
@Mod(BoryaPlus.MOD_ID)
public final class BoryaPlus {
    public static final String MOD_ID = "boryaplus";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public BoryaPlus() {
        LOGGER.info("Borya Plus {} initialized.", "0.1.0");
        ModCompat.logDetectedMods(LOGGER);
        NeoForge.EVENT_BUS.addListener(IntegrationManager::onServerStarted);
    }
}
