package dev.boryaplus.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HelperPermissionCodecTest {
    @Test
    void roundTripsGrantedHelpersByUuid() {
        UUID helper = UUID.randomUUID();
        Map<UUID, Boolean> permissions = Map.of(helper, true);

        ListTag encoded = HelperPermissionCodec.write(permissions, null);
        Map<UUID, Boolean> decoded = HelperPermissionCodec.read(encoded, null);

        assertEquals(Map.of(helper, true), decoded);
    }

    @Test
    void neverPersistsOrRestoresCurrentOwnerAsHelper() {
        UUID owner = UUID.randomUUID();
        ListTag encoded = HelperPermissionCodec.write(Map.of(owner, true), owner);
        assertTrue(encoded.isEmpty());

        ListTag legacy = new ListTag();
        CompoundTag entry = new CompoundTag();
        entry.putString("Uuid", owner.toString());
        entry.putBoolean("CanCreateOrders", true);
        legacy.add(entry);

        assertTrue(HelperPermissionCodec.read(legacy, owner).isEmpty());
    }

    @Test
    void ignoresMalformedAndRevokedEntries() {
        ListTag entries = new ListTag();
        CompoundTag malformed = new CompoundTag();
        malformed.putString("Uuid", "not-a-uuid");
        malformed.putBoolean("CanCreateOrders", true);
        entries.add(malformed);

        CompoundTag revoked = new CompoundTag();
        revoked.putString("Uuid", UUID.randomUUID().toString());
        revoked.putBoolean("CanCreateOrders", false);
        entries.add(revoked);

        assertTrue(HelperPermissionCodec.read(entries, null).isEmpty());
    }

    @Test
    void capsRestoredAndSavedHelperCount() {
        Map<UUID, Boolean> permissions = new LinkedHashMap<>();
        for (int i = 0; i < HelperPermissionCodec.MAX_HELPERS + 20; i++) {
            permissions.put(UUID.randomUUID(), true);
        }

        ListTag encoded = HelperPermissionCodec.write(permissions, null);
        assertEquals(HelperPermissionCodec.MAX_HELPERS, encoded.size());
        assertEquals(HelperPermissionCodec.MAX_HELPERS,
                HelperPermissionCodec.read(encoded, null).size());
    }
}
