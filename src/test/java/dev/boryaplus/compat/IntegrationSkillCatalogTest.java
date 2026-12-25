package dev.boryaplus.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IntegrationSkillCatalogTest {
    @Test
    void experienceRequirementScalesWithCurrentLevel() {
        assertEquals(100L, IntegrationSkillCatalog.experienceToNextLevel(0));
        assertEquals(200L, IntegrationSkillCatalog.experienceToNextLevel(1));
        assertEquals(5_000L, IntegrationSkillCatalog.experienceToNextLevel(49));
        assertEquals(10_000L, IntegrationSkillCatalog.experienceToNextLevel(99));
    }

    @Test
    void experienceRequirementIsZeroAtAndAboveMaximumLevel() {
        assertEquals(0L, IntegrationSkillCatalog.experienceToNextLevel(100));
        assertEquals(0L, IntegrationSkillCatalog.experienceToNextLevel(101));
    }

    @Test
    void negativeLevelUsesTheFirstLevelRequirement() {
        assertEquals(100L, IntegrationSkillCatalog.experienceToNextLevel(-1));
        assertEquals(100L, IntegrationSkillCatalog.experienceToNextLevel(Integer.MIN_VALUE));
    }

    @Test
    void optionalIntegrationBranchesExposeStableSkillIds() {
        assertTrue(IntegrationSkillCatalog.contains(IntegrationManager.CREATE, "processing"));
        assertTrue(IntegrationSkillCatalog.contains(IntegrationManager.CREATE, "logistics"));
        assertTrue(IntegrationSkillCatalog.contains(IntegrationManager.BACKPACKS, "capacity"));
        assertTrue(IntegrationSkillCatalog.contains(IntegrationManager.AERONAUTICS, "flight"));
        assertTrue(IntegrationSkillCatalog.contains(IntegrationManager.STEAM_N_RAILS, "routing"));
        assertTrue(IntegrationSkillCatalog.contains(IntegrationManager.FARMERS_DELIGHT, "cooking"));
        assertFalse(IntegrationSkillCatalog.contains(IntegrationManager.CREATE, "unknown"));
        assertFalse(IntegrationSkillCatalog.contains("missing_integration", "processing"));
    }
}
