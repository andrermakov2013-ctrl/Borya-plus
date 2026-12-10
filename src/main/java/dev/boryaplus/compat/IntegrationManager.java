package dev.boryaplus.compat;

import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.List;

/**
 * Records which optional integrations have appeared in this world.
 * No companion-mod classes are referenced here, so missing mods are safe.
 */
public final class IntegrationManager {
    private static final List<IntegrationDefinition> DEFINITIONS = List.of(
            new IntegrationDefinition("create", "Create", ModCompat.CREATE),
            new IntegrationDefinition("aeronautics", "Create: Aeronautics", ModCompat.CREATE_AERONAUTICS),
            new IntegrationDefinition("backpacks", "Sophisticated Backpacks", ModCompat.SOPHISTICATED_BACKPACKS),
            new IntegrationDefinition("steam_n_rails", "Create: Steam 'n' Rails", ModCompat.STEAM_N_RAILS)
    );

    private IntegrationManager() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        IntegrationSaveData data = IntegrationSaveData.get(event.getServer());
        for (IntegrationDefinition definition : DEFINITIONS) {
            if (ModCompat.isLoaded(definition.modId())) {
                data.markSeen(definition.id());
            }
        }
    }

    public static List<IntegrationDefinition> definitions() {
        return DEFINITIONS;
    }

    public record IntegrationDefinition(String id, String displayName, String modId) {
    }
}
