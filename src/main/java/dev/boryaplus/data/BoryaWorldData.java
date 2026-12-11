package dev.boryaplus.data;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative, world-scoped memory owned by Borya Plus.
 *
 * This is the persistence foundation for multiplayer roles, individual
 * player preferences, world milestones and resource-restock decisions.
 * It deliberately contains no client-only or optional-mod references.
 */
public final class BoryaWorldData extends SavedData {
    private static final String DATA_NAME = "boryaplus_world";
    private static final int DATA_VERSION = 1;
    private static final int MAX_RECENT_CONVERSATIONS = 20;

    public static final Factory<BoryaWorldData> FACTORY = new Factory<>(
            BoryaWorldData::new,
            BoryaWorldData::load,
            DataFixTypes.LEVEL
    );

    private UUID ownerId;
    private final Map<UUID, PlayerMemory> players = new LinkedHashMap<>();
    private final Set<String> completedWorldEvents = new LinkedHashSet<>();
    private final Set<String> declinedRestockCategories = new LinkedHashSet<>();

    public static BoryaWorldData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    /**
     * Creates a profile for a joining player and assigns the first player
     * as world owner. UUID, not username, is used as the stable identity.
     */
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        BoryaWorldData data = get(server);
        data.registerPlayer(player.getUUID(), player.getGameProfile().getName());
        if (data.ownerId == null) {
            data.ownerId = player.getUUID();
            data.setDirty();
        }
    }

    private static BoryaWorldData load(CompoundTag tag, HolderLookup.Provider registries) {
        BoryaWorldData data = new BoryaWorldData();
        if (tag.hasUUID("Owner")) {
            data.ownerId = tag.getUUID("Owner");
        }

        ListTag playerList = tag.getList("Players", Tag.TAG_COMPOUND);
        for (int i = 0; i < playerList.size(); i++) {
            CompoundTag entry = playerList.getCompound(i);
            try {
                UUID id = UUID.fromString(entry.getString("Uuid"));
                PlayerMemory memory = PlayerMemory.load(entry);
                data.players.put(id, memory);
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed player entries instead of preventing world load.
            }
        }

        readStringSet(tag.getList("CompletedWorldEvents", Tag.TAG_STRING), data.completedWorldEvents);
        readStringSet(tag.getList("DeclinedRestockCategories", Tag.TAG_STRING), data.declinedRestockCategories);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("DataVersion", DATA_VERSION);
        if (ownerId != null) {
            tag.putUUID("Owner", ownerId);
        }

        ListTag playerList = new ListTag();
        players.forEach((id, memory) -> {
            CompoundTag entry = memory.save();
            entry.putString("Uuid", id.toString());
            playerList.add(entry);
        });
        tag.put("Players", playerList);
        tag.put("CompletedWorldEvents", writeStringSet(completedWorldEvents));
        tag.put("DeclinedRestockCategories", writeStringSet(declinedRestockCategories));
        return tag;
    }

    public void registerPlayer(UUID playerId, String currentName) {
        PlayerMemory memory = players.computeIfAbsent(playerId, ignored -> new PlayerMemory());
        memory.setDirtyCallback(this::setDirty);
        if (currentName != null && !currentName.isBlank() && !currentName.equals(memory.lastKnownName)) {
            memory.lastKnownName = currentName;
            setDirty();
        }
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public boolean isOwner(UUID playerId) {
        return ownerId != null && ownerId.equals(playerId);
    }

    /**
     * Transfers ownership without resetting player or world memory.
     * Permission checks must be performed by the calling server-side command.
     */
    public boolean transferOwner(UUID newOwnerId) {
        if (newOwnerId == null || !players.containsKey(newOwnerId)) {
            return false;
        }
        if (!newOwnerId.equals(ownerId)) {
            ownerId = newOwnerId;
            setDirty();
        }
        return true;
    }

    public PlayerMemory getPlayerMemory(UUID playerId) {
        PlayerMemory memory = players.computeIfAbsent(playerId, ignored -> new PlayerMemory());
        memory.setDirtyCallback(this::setDirty);
        return memory;
    }

    public boolean hasCompletedWorldEvent(String eventId) {
        return completedWorldEvents.contains(eventId);
    }

    public boolean markWorldEventCompleted(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            return false;
        }
        boolean changed = completedWorldEvents.add(eventId);
        if (changed) {
            setDirty();
        }
        return changed;
    }

    public boolean hasDeclinedRestock(String categoryId) {
        return declinedRestockCategories.contains(categoryId);
    }

    public void setRestockDeclined(String categoryId, boolean declined) {
        if (categoryId == null || categoryId.isBlank()) {
            return;
        }
        boolean changed = declined
                ? declinedRestockCategories.add(categoryId)
                : declinedRestockCategories.remove(categoryId);
        if (changed) {
            setDirty();
        }
    }

    private static void readStringSet(ListTag list, Set<String> target) {
        for (int i = 0; i < list.size(); i++) {
            String value = list.getString(i);
            if (!value.isBlank()) {
                target.add(value);
            }
        }
    }

    private static ListTag writeStringSet(Set<String> values) {
        ListTag list = new ListTag();
        values.forEach(value -> list.add(StringTag.valueOf(value)));
        return list;
    }

    public static final class PlayerMemory {
        private String lastKnownName = "";
        private String communicationMode = "LIVELY";
        private boolean jokesEnabled = true;
        private boolean autonomousSuggestionsEnabled = true;
        private final List<String> recentConversationNotes = new ArrayList<>();
        private Runnable dirtyCallback = () -> { };

        private void setDirtyCallback(Runnable callback) {
            dirtyCallback = callback == null ? () -> { } : callback;
        }

        private void markChanged() {
            dirtyCallback.run();
        }

        private static PlayerMemory load(CompoundTag tag) {
            PlayerMemory memory = new PlayerMemory();
            memory.lastKnownName = tag.getString("LastKnownName");
            String mode = tag.getString("CommunicationMode");
            if (mode.equals("RESERVED") || mode.equals("LIVELY") || mode.equals("TALKATIVE")) {
                memory.communicationMode = mode;
            }
            if (tag.contains("JokesEnabled", Tag.TAG_BYTE)) {
                memory.jokesEnabled = tag.getBoolean("JokesEnabled");
            }
            if (tag.contains("AutonomousSuggestionsEnabled", Tag.TAG_BYTE)) {
                memory.autonomousSuggestionsEnabled = tag.getBoolean("AutonomousSuggestionsEnabled");
            }

            ListTag notes = tag.getList("RecentConversationNotes", Tag.TAG_STRING);
            for (int i = Math.max(0, notes.size() - MAX_RECENT_CONVERSATIONS); i < notes.size(); i++) {
                String note = notes.getString(i);
                if (!note.isBlank()) {
                    memory.recentConversationNotes.add(note);
                }
            }
            return memory;
        }

        private CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("LastKnownName", lastKnownName);
            tag.putString("CommunicationMode", communicationMode);
            tag.putBoolean("JokesEnabled", jokesEnabled);
            tag.putBoolean("AutonomousSuggestionsEnabled", autonomousSuggestionsEnabled);
            ListTag notes = new ListTag();
            recentConversationNotes.forEach(note -> notes.add(StringTag.valueOf(note)));
            tag.put("RecentConversationNotes", notes);
            return tag;
        }

        public String getLastKnownName() {
            return lastKnownName;
        }

        public String getCommunicationMode() {
            return communicationMode;
        }

        public void setCommunicationMode(String mode) {
            if (mode == null || !(mode.equals("RESERVED") || mode.equals("LIVELY") || mode.equals("TALKATIVE"))) {
                return;
            }
            if (!mode.equals(communicationMode)) {
                communicationMode = mode;
                markChanged();
            }
        }

        public boolean areJokesEnabled() {
            return jokesEnabled;
        }

        public void setJokesEnabled(boolean enabled) {
            if (jokesEnabled != enabled) {
                jokesEnabled = enabled;
                markChanged();
            }
        }

        public boolean areAutonomousSuggestionsEnabled() {
            return autonomousSuggestionsEnabled;
        }

        public void setAutonomousSuggestionsEnabled(boolean enabled) {
            if (autonomousSuggestionsEnabled != enabled) {
                autonomousSuggestionsEnabled = enabled;
                markChanged();
            }
        }

        public List<String> getRecentConversationNotes() {
            return List.copyOf(recentConversationNotes);
        }

        public void addConversationNote(String note) {
            if (note == null || note.isBlank()) {
                return;
            }
            recentConversationNotes.add(note);
            while (recentConversationNotes.size() > MAX_RECENT_CONVERSATIONS) {
                recentConversationNotes.remove(0);
            }
            markChanged();
        }
    }
}
