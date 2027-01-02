package dev.boryaplus.compat;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.List;
import java.util.Optional;

/**
 * Public server-side API for optional integration discovery and progress.
 *
 * Call recordUse only after Borya has successfully interacted with the
 * corresponding integration. Merely having a companion mod installed does
 * not grant skill levels or mark the integration as used.
 */
public final class IntegrationManager {
    public static final String CREATE = "create";
    public static final String AERONAUTICS = "aeronautics";
    public static final String BACKPACKS = "backpacks";
    public static final String STEAM_N_RAILS = "steam_n_rails";
    public static final String FARMERS_DELIGHT = "farmers_delight";

    private static final List<IntegrationDefinition> DEFINITIONS = List.of(
            new IntegrationDefinition(CREATE, "Create", ModCompat.CREATE),
            new IntegrationDefinition(AERONAUTICS, "Create: Aeronautics", ModCompat.CREATE_AERONAUTICS),
            new IntegrationDefinition(BACKPACKS, "Sophisticated Backpacks", ModCompat.SOPHISTICATED_BACKPACKS),
            new IntegrationDefinition(STEAM_N_RAILS, "Create: Steam 'n' Rails", ModCompat.STEAM_N_RAILS),
            new IntegrationDefinition(FARMERS_DELIGHT, "Farmers Delight", ModCompat.FARMERS_DELIGHT)
    );

    private IntegrationManager() {
    }

    /**
     * Server startup does not count as discovery. An integration becomes
     * visible only after a Borya adapter records a real encounter or use.
     */
    public static void onServerStarted(ServerStartedEvent event) {
        // Intentionally do not create history entries from mod presence alone.
    }

    public static List<IntegrationDefinition> definitions() {
        return DEFINITIONS;
    }

    /**
     * Refreshes availability for integrations Borya has already discovered.
     * This deliberately creates no records for mods he has never encountered.
     */
    public static void refreshAvailability(MinecraftServer server) {
        IntegrationSaveData data = IntegrationSaveData.get(server);
        for (IntegrationDefinition definition : DEFINITIONS) {
            if (data.hasBeenSeen(definition.id())) {
                data.refreshAvailability(definition.id(), isInstalled(definition.id()));
            }
        }
    }

    /**
     * Delivers queued notices only when a nearby Borya can actually speak.
     * Notices are persisted, so being away from Borya does not lose them.
     */
    public static Optional<AvailabilityNotice> consumeNextPendingNotice(MinecraftServer server) {
        IntegrationSaveData data = IntegrationSaveData.get(server);
        for (IntegrationDefinition definition : DEFINITIONS) {
            String state = data.consumePendingNotice(definition.id());
            if (!state.isBlank()) {
                return Optional.of(new AvailabilityNotice(
                        definition.id(), definition.displayName(), state));
            }
        }
        return Optional.empty();
    }

    public static Optional<IntegrationDefinition> find(String integrationId) {
        return DEFINITIONS.stream()
                .filter(definition -> definition.id().equals(integrationId))
                .findFirst();
    }

    /** Returns true only for a known integration whose mod is currently loaded. */
    public static boolean isInstalled(String integrationId) {
        return find(integrationId)
                .map(definition -> ModCompat.isLoaded(definition.modId()))
                .orElse(false);
    }

    /** A branch is visible after the integration has been encountered in this world. */
    public static boolean isBranchVisible(MinecraftServer server, String integrationId) {
        return isKnown(integrationId)
                && IntegrationSaveData.get(server).hasBeenSeen(integrationId);
    }

    /** A previously discovered branch is active only while its mod is installed. */
    public static boolean isBranchActive(MinecraftServer server, String integrationId) {
        return isBranchVisible(server, integrationId) && isInstalled(integrationId);
    }

    /**
     * Records first-hand discovery without granting experience or claiming
     * that Borya has successfully used the integration.
     *
     * Adapters should call this only after Borya has genuinely encountered
     * an integration feature in the world (for example, inspected a machine
     * or recognized a supported workstation).
     */
    public static void recordEncounter(MinecraftServer server, String integrationId) {
        if (isInstalled(integrationId) && isKnown(integrationId)) {
            IntegrationSaveData.get(server).markSeen(integrationId);
        }
    }

    /**
     * Records discovery when Borya actually receives or picks up an item
     * registered by an optional integration. Registry namespaces are used
     * instead of optional-mod classes, so absent mods are never linked.
     */
    public static void recordEncounterForItem(MinecraftServer server, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (key == null) return;
        String namespace = key.getNamespace();
        for (IntegrationDefinition definition : DEFINITIONS) {
            if (definition.modId().equals(namespace)) {
                recordEncounter(server, definition.id());
                return;
            }
        }
        // Sophisticated Core supplies shared upgrade/storage components used
        // by Sophisticated Backpacks. Treat those encounters as backpack
        // integration discoveries without requiring optional API linkage.
        if (ModCompat.SOPHISTICATED_CORE.equals(namespace)) {
            recordEncounter(server, BACKPACKS);
        }
    }

    /**
     * Records discovery when Borya comes close enough to inspect a block
     * supplied by an optional integration. This is discovery only, not use.
     */
    public static void recordEncounterForBlock(MinecraftServer server, BlockState state) {
        if (state == null || state.isAir()) return;
        var key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (key == null) return;
        String namespace = key.getNamespace();
        for (IntegrationDefinition definition : DEFINITIONS) {
            if (definition.modId().equals(namespace)) {
                recordEncounter(server, definition.id());
                return;
            }
        }
        if (ModCompat.SOPHISTICATED_CORE.equals(namespace)) {
            recordEncounter(server, BACKPACKS);
        }
    }

    /**
     * Records successful use. Adapters must call this only after the actual
     * interaction succeeds, never merely when a screen or block is opened.
     * Successful use also implies discovery.
     */
    public static void recordUse(MinecraftServer server, String integrationId) {
        if (isInstalled(integrationId) && isKnown(integrationId)) {
            IntegrationSaveData.get(server).markUsed(integrationId);
        }
    }

    public static IntegrationSaveData.IntegrationProgress getProgress(
            MinecraftServer server,
            String integrationId
    ) {
        if (!isKnown(integrationId)) {
            return new IntegrationSaveData.IntegrationProgress(false, false, 0, 0L, java.util.Set.of(), "", "");
        }
        return IntegrationSaveData.get(server).getProgress(integrationId);
    }

    public static void setSkillProgress(
            MinecraftServer server,
            String integrationId,
            int level,
            long experience
    ) {
        if (isInstalled(integrationId)) {
            IntegrationSaveData data = IntegrationSaveData.get(server);
            data.markUsed(integrationId);
            data.setSkillProgress(integrationId, level, experience);
        }
    }

    public static void unlockSkill(MinecraftServer server, String integrationId, String skillId) {
        if (isInstalled(integrationId)) {
            IntegrationSaveData data = IntegrationSaveData.get(server);
            data.markUsed(integrationId);
            data.unlockSkill(integrationId, skillId);
        }
    }

    /**
     * Adds experience to one named branch skill. Only server-side adapters
     * should call this after Borya completes a real action successfully.
     */
    public static IntegrationSaveData.SkillProgress awardSkillExperience(
            MinecraftServer server, String integrationId, String skillId, int amount
    ) {
        if (!isInstalled(integrationId) || !IntegrationSkillCatalog.contains(integrationId, skillId)) {
            return IntegrationSaveData.get(server).getSkillProgress(integrationId, skillId);
        }
        IntegrationSaveData data = IntegrationSaveData.get(server);
        data.markUsed(integrationId);
        return data.awardSkillExperience(integrationId, skillId, amount);
    }

    /** Sets a named integration skill directly for administrative testing. */
    public static IntegrationSaveData.SkillProgress setBranchSkillLevel(
            MinecraftServer server, String integrationId, String skillId, int level
    ) {
        if (!isInstalled(integrationId) || !IntegrationSkillCatalog.contains(integrationId, skillId)) {
            return IntegrationSaveData.get(server).getSkillProgress(integrationId, skillId);
        }
        IntegrationSaveData data = IntegrationSaveData.get(server);
        data.markUsed(integrationId);
        return data.setBranchSkillLevel(integrationId, skillId, level);
    }

    public static IntegrationSaveData.SkillProgress getSkillProgress(
            MinecraftServer server, String integrationId, String skillId
    ) {
        if (!isKnown(integrationId) || !IntegrationSkillCatalog.contains(integrationId, skillId)) {
            return new IntegrationSaveData.SkillProgress(0, 0L, 0L);
        }
        return IntegrationSaveData.get(server).getSkillProgress(integrationId, skillId);
    }

    private static boolean isKnown(String integrationId) {
        return find(integrationId).isPresent();
    }

    public record IntegrationDefinition(String id, String displayName, String modId) {
    }

    public record AvailabilityNotice(String integrationId, String displayName, String state) {
    }
}
