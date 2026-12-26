package dev.boryaplus.data;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HelperPermissionCodecTest {
    @Test
    void retainsGrantedHelpersAndExcludesOwnerAndRevokedEntries() {
        UUID owner = UUID.randomUUID();
        UUID allowed = UUID.randomUUID();
        UUID revoked = UUID.randomUUID();
        Map<UUID, Boolean> source = new LinkedHashMap<>();
        source.put(owner, true);
        source.put(allowed, true);
        source.put(revoked, false);

        assertEquals(Map.of(allowed, true), HelperPermissionCodec.normalize(source, owner));
    }

    @Test
    void ignoresNullEntriesAndCapsHelperCount() {
        Map<UUID, Boolean> source = new LinkedHashMap<>();
        source.put(null, true);
        for (int i = 0; i < HelperPermissionCodec.MAX_HELPERS + 20; i++) {
            source.put(UUID.randomUUID(), true);
        }

        Map<UUID, Boolean> normalized = HelperPermissionCodec.normalize(source, null);
        assertEquals(HelperPermissionCodec.MAX_HELPERS, normalized.size());
        assertTrue(normalized.values().stream().allMatch(Boolean.TRUE::equals));
    }

    @Test
    void returnsEmptyMapForNullInput() {
        assertTrue(HelperPermissionCodec.normalize(null, null).isEmpty());
    }
}
