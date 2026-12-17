package dev.boryaplus.compat;

import net.neoforged.fml.ModList;
import org.slf4j.Logger;

/**
 * Detects optional companion mods.
 *
 * Presence checks are deliberately non-fatal: Borya Plus remains playable
 * when an integration is not installed. Persistent integration history and
 * skill progress will be stored by Borya Plus itself, not by companion mods.
 */
public final class ModCompat {
    public static final String CREATE = "create";
    public static final String CREATE_AERONAUTICS = "create_aeronautics";
    public static final String SABLE = "sable";
    public static final String SOPHISTICATED_BACKPACKS = "sophisticatedbackpacks";
    public static final String SOPHISTICATED_CORE = "sophisticatedcore";
    public static final String STEAM_N_RAILS = "railways";
    public static final String FARMERS_DELIGHT = "farmersdelight";

    private ModCompat() {
    }

    public static boolean isLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }

    public static void logDetectedMods(Logger logger) {
        log(logger, "Create", CREATE);
        log(logger, "Create: Aeronautics", CREATE_AERONAUTICS);
        log(logger, "Sable", SABLE);
        log(logger, "Sophisticated Backpacks", SOPHISTICATED_BACKPACKS);
        log(logger, "Sophisticated Core", SOPHISTICATED_CORE);
        log(logger, "Create: Steam 'n' Rails", STEAM_N_RAILS);
        log(logger, "Farmers Delight", FARMERS_DELIGHT);
    }

    private static void log(Logger logger, String displayName, String modId) {
        if (isLoaded(modId)) {
            logger.info("Optional integration available: {}.", displayName);
        } else {
            logger.info("Optional integration unavailable: {}. Borya Plus will continue without it.", displayName);
        }
    }
}
