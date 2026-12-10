package dev.boryaplus;

import dev.boryaplus.compat.ModCompat;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Main entry point for the standalone Borya Plus addon.
 *
 * Original McFriend code and assets are intentionally not bundled here.
 */
@Mod(BoryaPlus.MOD_ID)
public final class BoryaPlus {
    public static final String MOD_ID = "boryaplus";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public BoryaPlus() {
        LOGGER.info("Borya Plus {} initialized.", "0.1.0");
        ModCompat.logDetectedMods(LOGGER);
    }
}
