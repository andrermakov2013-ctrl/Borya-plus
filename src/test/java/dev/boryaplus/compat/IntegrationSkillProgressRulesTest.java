package dev.boryaplus.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IntegrationSkillProgressRulesTest {
    @Test
    void awardCanAdvanceSeveralLevelsAndCarryRemainder() {
        var result = IntegrationSkillProgressRules.award(0, 0L, 350);
        assertEquals(2, result.level());
        assertEquals(50L, result.experience());
        assertEquals(2, result.gainedLevels());
    }

    @Test
    void awardUsesTheCurrentLevelRequirement() {
        var result = IntegrationSkillProgressRules.award(1, 150L, 50);
        assertEquals(2, result.level());
        assertEquals(0L, result.experience());
        assertEquals(1, result.gainedLevels());
    }

    @Test
    void invalidStoredExperienceIsClampedBeforeAward() {
        var result = IntegrationSkillProgressRules.award(1, Long.MAX_VALUE, 1);
        assertEquals(2, result.level());
        assertEquals(0L, result.experience());
        assertEquals(1, result.gainedLevels());
    }

    @Test
    void negativeStoredExperienceIsClampedToZero() {
        var result = IntegrationSkillProgressRules.award(1, -50L, 25);
        assertEquals(1, result.level());
        assertEquals(25L, result.experience());
        assertEquals(0, result.gainedLevels());
    }

    @Test
    void nonPositiveAwardPreservesNormalizedStoredExperience() {
        var zero = IntegrationSkillProgressRules.award(1, 75L, 0);
        assertEquals(1, zero.level());
        assertEquals(75L, zero.experience());
        assertEquals(0, zero.gainedLevels());

        var negative = IntegrationSkillProgressRules.award(1, Long.MAX_VALUE, -10);
        assertEquals(1, negative.level());
        assertEquals(199L, negative.experience());
        assertEquals(0, negative.gainedLevels());
    }

    @Test
    void maximumLevelDoesNotAccumulateExperience() {
        var result = IntegrationSkillProgressRules.award(100, Long.MAX_VALUE, Integer.MAX_VALUE);
        assertEquals(100, result.level());
        assertEquals(0L, result.experience());
        assertEquals(0, result.gainedLevels());
    }

    @Test
    void experienceRequirementIsSafeAtExtremeLevels() {
        assertEquals(100L, IntegrationSkillProgressRules.experienceToNextLevel(Integer.MIN_VALUE));
        assertEquals(10_000L, IntegrationSkillProgressRules.experienceToNextLevel(99));
        assertEquals(0L, IntegrationSkillProgressRules.experienceToNextLevel(Integer.MAX_VALUE));
    }
}
