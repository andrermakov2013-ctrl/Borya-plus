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
}
