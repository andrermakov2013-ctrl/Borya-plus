package dev.boryaplus.compat;

import net.neoforged.fml.ModList;
import org.slf4j.Logger;

/**
 * Detects optional companion mods without copying or modifying their code.
 *
 * This is only a presence check. It deliberately does not claim that a
 * gameplay bridge to McFriend, Create, or other mods exists yet.
 */
public final class ModCompat {
    public static final String MCFRIEND = "mcfriend";
    public static final String CREATE = "create";
    public static final String SOPHISTICATED_BACKPACKS = "sophisticatedbackpacks";
    public static final String CREATE_AERONAUTICS = "create_aeronautics";

    private ModCompat() {
    }

    public static void logDetectedMods(Logger logger) {
        log(logger, "McFriend", MCFRIEND);
        log(logger, "Create", CREATE);
        log(logger, "Sophisticated Backpacks", SOPHISTICATED_BACKPACKS);
        log(logger, "Create: Aeronautics", CREATE_AERONAUTICS);
    }

    public static boolean isLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }

    private static void log(Logger logger, String displayName, String modId) {
        if (isLoaded(modId)) {
            logger.info("{} detected. Compatibility bridge status: not implemented yet.", displayName);
        } else {
            logger.info("{} not found. Its optional features will remain unavailable.", displayName);
        }
    }
}
