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
    void normalizesUnsupportedPersistedExecutorsForManualReview() {
        assertEquals("WOOD", OrderRecordRules.normalizeExecutionAction("WOOD"));
        assertEquals("", OrderRecordRules.normalizeExecutionAction("UNKNOWN"));
        assertEquals("NEEDS_ATTENTION", OrderRecordRules.normalizeRestoredStatus("IN_PROGRESS", "UNKNOWN", true));
        assertEquals("NEEDS_ATTENTION", OrderRecordRules.normalizeRestoredStatus("IN_PROGRESS", "FOOD", false));
        assertEquals("IN_PROGRESS", OrderRecordRules.normalizeRestoredStatus("IN_PROGRESS", "WOOD", true));
        assertEquals("NEEDS_ATTENTION", OrderRecordRules.normalizeRestoredStatus("IN_PROGRESS", "", false));
        assertEquals("PENDING", OrderRecordRules.normalizeRestoredStatus("BROKEN", "WOOD", true));
    }

    @Test
    void sendsUnknownCreateStatusesToManualReview() {
        assertEquals("NEEDS_ATTENTION", OrderRecordRules.normalizeCreateMaterialStatus("BROKEN"));
        assertEquals("NEEDS_ATTENTION", OrderRecordRules.normalizeCreatePressStatus(null));
        assertEquals("NEEDS_ATTENTION", OrderRecordRules.normalizeCreateProcessingStatus("UNKNOWN"));
        assertEquals("NEEDS_ATTENTION", OrderRecordRules.normalizeCreatePlanStatus("UNKNOWN"));
        assertEquals("STARTED", OrderRecordRules.normalizeCreatePressStatus("STARTED"));
        assertEquals("RUNNING", OrderRecordRules.normalizeCreateProcessingStatus("RUNNING"));
        assertEquals("MIXING", OrderRecordRules.normalizeCreatePlanStatus("MIXING"));
        assertEquals("SAWING", OrderRecordRules.normalizeCreatePlanStatus("SAWING"));
        assertEquals("DEPLOYING", OrderRecordRules.normalizeCreatePlanStatus("DEPLOYING"));
    }

    @Test
    void validatesGenericPersistentIdsAndRejectsDuplicates() {
        java.util.Set<Long> ids = new java.util.LinkedHashSet<>();
        assertTrue(OrderRecordRules.isAllocatableId(1L));
        assertFalse(OrderRecordRules.isAllocatableId(0L));
        assertFalse(OrderRecordRules.isAllocatableId(Long.MAX_VALUE));
        assertTrue(OrderRecordRules.acceptRestoredId(1L, ids, 0, 64));
        assertFalse(OrderRecordRules.acceptRestoredId(1L, ids, 1, 64));
        assertFalse(OrderRecordRules.acceptRestoredId(2L, ids, 64, 64));
    }

    @Test
    void rejectsDuplicateIdsAndCapsRestoredOpenOrders() {
        java.util.Set<Long> ids = new java.util.LinkedHashSet<>();
        assertTrue(OrderRecordRules.acceptRestoredOrder(1L, true, ids, 0, 0, 64, 32));
        assertFalse(OrderRecordRules.acceptRestoredOrder(1L, false, ids, 1, 1, 64, 32));
        assertFalse(OrderRecordRules.acceptRestoredOrder(2L, true, ids, 1, 32, 64, 32));
        assertTrue(OrderRecordRules.acceptRestoredOrder(2L, false, ids, 1, 32, 64, 32));
        assertFalse(OrderRecordRules.acceptRestoredOrder(3L, false, ids, 64, 32, 64, 32));
        assertFalse(OrderRecordRules.acceptRestoredOrder(Long.MAX_VALUE, false, ids, 0, 0, 64, 32));
    }

}
