package dev.boryaplus.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Encodes stable UUID-based helper permissions in world SavedData. */
final class HelperPermissionCodec {
    static final int MAX_HELPERS = 256;

    private HelperPermissionCodec() {
    }

    static Map<UUID, Boolean> read(ListTag entries, UUID ownerId) {
        Map<UUID, Boolean> permissions = new LinkedHashMap<>();
        if (entries == null) return permissions;

        for (int i = 0; i < entries.size() && permissions.size() < MAX_HELPERS; i++) {
            CompoundTag entry = entries.getCompound(i);
            if (!entry.getBoolean("CanCreateOrders")) continue;
            try {
                UUID id = UUID.fromString(entry.getString("Uuid"));
                if (!id.equals(ownerId)) permissions.put(id, true);
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed UUID entries and continue loading the world.
            }
        }
        return permissions;
    }

    static ListTag write(Map<UUID, Boolean> permissions, UUID ownerId) {
        ListTag entries = new ListTag();
        if (permissions == null) return entries;

        permissions.forEach((id, allowed) -> {
            if (id == null || id.equals(ownerId) || !Boolean.TRUE.equals(allowed)
                    || entries.size() >= MAX_HELPERS) return;
            CompoundTag entry = new CompoundTag();
            entry.putString("Uuid", id.toString());
            entry.putBoolean("CanCreateOrders", true);
            entries.add(entry);
        });
        return entries;
    }
}
