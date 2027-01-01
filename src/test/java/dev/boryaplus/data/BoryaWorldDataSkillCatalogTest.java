package dev.boryaplus.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

class BoryaWorldDataSkillCatalogTest {
    @Test
    void includesProgressionForOriginalCombatAndWoodcuttingActivities() {
        assertTrue(BoryaWorldData.skillIds().contains("woodcutting"));
        assertEquals("Рубка деревьев", BoryaWorldData.skillDisplayName("woodcutting"));
    }
}
