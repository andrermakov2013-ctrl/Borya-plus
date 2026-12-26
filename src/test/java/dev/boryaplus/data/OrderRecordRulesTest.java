package dev.boryaplus.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OrderRecordRulesTest {
    @Test
    void normalizesUnknownStatusesToPending() {
        assertEquals("PENDING", OrderRecordRules.normalizeStatus("BROKEN"));
        assertEquals("PENDING", OrderRecordRules.normalizeStatus(null));
        assertEquals("IN_PROGRESS", OrderRecordRules.normalizeStatus("IN_PROGRESS"));
    }

    @Test
    void validatesDescriptionLengthAndBlankValues() {
        assertTrue(OrderRecordRules.isValidDescription("Collect wood", 120));
        assertFalse(OrderRecordRules.isValidDescription(" ", 120));
        assertFalse(OrderRecordRules.isValidDescription("Too long", 3));
        assertFalse(OrderRecordRules.isValidDescription(null, 120));
    }

    @Test
    void clampsProgressAndCounters() {
        assertEquals(0, OrderRecordRules.clampProgress(-10));
        assertEquals(100, OrderRecordRules.clampProgress(140));
        assertEquals(0, OrderRecordRules.nonNegative(-5));
        assertEquals(0L, OrderRecordRules.nonNegative(-7L));
    }
    @Test
    void checksGracePeriodWithoutTreatingClockRollbackAsElapsedTime() {
        assertFalse(OrderRecordRules.hasExceededGracePeriod(100L, 299L, 200L));
        assertTrue(OrderRecordRules.hasExceededGracePeriod(100L, 300L, 200L));
        assertFalse(OrderRecordRules.hasExceededGracePeriod(300L, 100L, 200L));
        assertFalse(OrderRecordRules.hasExceededGracePeriod(-1L, 500L, 200L));
    }

    @Test
    void rejectsDuplicateIdsAndCapsRestoredOpenOrders() {
        java.util.Set<Long> ids = new java.util.LinkedHashSet<>();
        assertTrue(OrderRecordRules.acceptRestoredOrder(1L, true, ids, 0, 0, 64, 32));
        assertFalse(OrderRecordRules.acceptRestoredOrder(1L, false, ids, 1, 1, 64, 32));
        assertFalse(OrderRecordRules.acceptRestoredOrder(2L, true, ids, 1, 32, 64, 32));
        assertTrue(OrderRecordRules.acceptRestoredOrder(2L, false, ids, 1, 32, 64, 32));
        assertFalse(OrderRecordRules.acceptRestoredOrder(3L, false, ids, 64, 32, 64, 32));
    }

}
