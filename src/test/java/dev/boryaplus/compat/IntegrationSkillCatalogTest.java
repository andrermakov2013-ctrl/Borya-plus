package dev.boryaplus.compat;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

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

    @Test
    void everyIntegrationHasUniqueWellFormedSkillsWithinTabletSyncLimit() {
        for (IntegrationManager.IntegrationDefinition integration : IntegrationManager.definitions()) {
            var skills = IntegrationSkillCatalog.skillsFor(integration.id());
            assertFalse(skills.isEmpty(), integration.id() + " must expose a skill branch");
            assertTrue(skills.size() <= 8,
                    integration.id() + " exceeds the tablet payload's per-integration skill limit");

            Set<String> ids = new HashSet<>();
            for (IntegrationSkillCatalog.SkillDefinition skill : skills) {
                assertNotNull(skill.id(), integration.id() + " contains a skill without an ID");
                assertTrue(skill.id().matches("[a-z0-9_]+"),
                        integration.id() + " has an invalid persisted skill ID: " + skill.id());
                assertTrue(ids.add(skill.id()),
                        integration.id() + " contains a duplicate persisted skill ID: " + skill.id());
                assertNotNull(skill.displayName());
                assertFalse(skill.displayName().isBlank(),
                        integration.id() + "/" + skill.id() + " has no display name");
                assertNotNull(skill.description());
                assertFalse(skill.description().isBlank(),
                        integration.id() + "/" + skill.id() + " has no description");
            }
        }
    }
}
