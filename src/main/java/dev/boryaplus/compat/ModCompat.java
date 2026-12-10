package dev.boryaplus.compat;

import net.neoforged.fml.ModList;
import org.slf4j.Logger;

/**
 * Reports the required companion mods for the standalone Borya Plus setup.
 * Runtime requirements are declared in neoforge.mods.toml.
 */
public final class ModCompat {
    public static final String CREATE = "create";
    public static final String CREATE_AERONAUTICS = "create_aeronautics";
    public static final String SABLE = "sable";
    public static final String SOPHISTICATED_BACKPACKS = "sophisticatedbackpacks";
    public static final String SOPHISTICATED_CORE = "sophisticatedcore";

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
    }

    private static void log(Logger logger, String displayName, String modId) {
        if (isLoaded(modId)) {
            logger.info("{} detected.", displayName);
        } else {
            logger.error("{} is missing. It is a required dependency of Borya Plus.", displayName);
        }
    }
}
