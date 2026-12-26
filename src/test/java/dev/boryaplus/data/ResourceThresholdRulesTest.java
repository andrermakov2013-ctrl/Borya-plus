package dev.boryaplus.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ResourceThresholdRulesTest {
    @Test
    void enforcesMinimumThresholdOfFifteen() {
        assertEquals(15, ResourceThresholdRules.normalize(-1));
        assertEquals(15, ResourceThresholdRules.normalize(0));
        assertEquals(15, ResourceThresholdRules.normalize(14));
        assertEquals(15, ResourceThresholdRules.normalize(15));
    }

    @Test
    void preservesValidCustomThresholdsAndCapsExtremeValues() {
        assertEquals(16, ResourceThresholdRules.normalize(16));
        assertEquals(128, ResourceThresholdRules.normalize(128));
        assertEquals(100_000, ResourceThresholdRules.normalize(100_000));
        assertEquals(100_000, ResourceThresholdRules.normalize(100_001));
    }
}
