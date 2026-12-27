package dev.boryaplus.compat;

import java.util.Optional;
import java.util.UUID;

/**
 * Normalizes the storage identity exposed by different Sophisticated Backpacks
 * API versions. Some versions return UUID directly, others wrap it in Optional.
 */
public final class BackpackContentsIdentity {
    private BackpackContentsIdentity() {
    }

    public static UUID from(Object value) {
        if (value instanceof UUID uuid) return uuid;
        if (value instanceof Optional<?> optional) {
            Object nested = optional.orElse(null);
            return nested instanceof UUID uuid ? uuid : null;
        }
        return null;
    }

    public static boolean hasContents(Object value) {
        return from(value) != null;
    }
}
