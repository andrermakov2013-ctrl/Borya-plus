package dev.boryaplus.resource;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ResourceMonitorTest {
    @Test
    void emptyInventoryCountsInitializeEveryCategoryToZero() {
        Map<String, Integer> counts = ResourceMonitor.emptyCategoryCounts();

        assertEquals(ResourceMonitor.CATEGORIES.size(), counts.size());
        for (ResourceMonitor.Category category : ResourceMonitor.CATEGORIES) {
            assertEquals(0, counts.get(category.id()));
        }
    }
}
