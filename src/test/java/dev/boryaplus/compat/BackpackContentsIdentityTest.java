package dev.boryaplus.compat;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BackpackContentsIdentityTest {
    private static final UUID ID = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

    @Test
    void acceptsDirectUuid() {
        assertEquals(ID, BackpackContentsIdentity.from(ID));
        assertTrue(BackpackContentsIdentity.hasContents(ID));
    }

    @Test
    void acceptsOptionalUuid() {
        assertEquals(ID, BackpackContentsIdentity.from(Optional.of(ID)));
        assertTrue(BackpackContentsIdentity.hasContents(Optional.of(ID)));
    }

    @Test
    void rejectsMissingOrUnexpectedValues() {
        assertNull(BackpackContentsIdentity.from(null));
        assertNull(BackpackContentsIdentity.from(Optional.empty()));
        assertNull(BackpackContentsIdentity.from(Optional.of("not-a-uuid")));
        assertNull(BackpackContentsIdentity.from("not-a-uuid"));
        assertFalse(BackpackContentsIdentity.hasContents(null));
        assertFalse(BackpackContentsIdentity.hasContents(Optional.empty()));
        assertFalse(BackpackContentsIdentity.hasContents(Optional.of("not-a-uuid")));
    }
}
