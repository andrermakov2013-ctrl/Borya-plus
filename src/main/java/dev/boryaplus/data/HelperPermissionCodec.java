package dev.boryaplus.data;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Bounds and normalizes UUID-based helper permissions independently of Minecraft NBT. */
final class HelperPermissionCodec {
    static final int MAX_HELPERS = 256;

    private HelperPermissionCodec() {
    }

    static Map<UUID, Boolean> normalize(Map<UUID, Boolean> source, UUID ownerId) {
        Map<UUID, Boolean> result = new LinkedHashMap<>();
        if (source == null) return result;
        for (Map.Entry<UUID, Boolean> entry : source.entrySet()) {
            UUID id = entry.getKey();
            if (id == null || id.equals(ownerId) || !Boolean.TRUE.equals(entry.getValue())) continue;
            if (result.size() >= MAX_HELPERS) break;
            result.put(id, true);
        }
        return result;
    }
}
