package dev.boryaplus.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SkillProgressRulesTest {
    @Test
    void addingLevelsSaturatesWithoutIntegerOverflow() {
        assertEquals(100, SkillProgressRules.addLevels(1, Integer.MAX_VALUE));
        assertEquals(100, SkillProgressRules.addLevels(99, 2));
        assertEquals(1, SkillProgressRules.addLevels(1, -5));
    }

    @Test
    void normalizesStoredExperienceForEveryLevelIncludingMaximum() {
        assertEquals(99, SkillProgressRules.normalizeExperience(1, Integer.MAX_VALUE));
        assertEquals(199, SkillProgressRules.normalizeExperience(2, Integer.MAX_VALUE));
        assertEquals(0, SkillProgressRules.normalizeExperience(100, Integer.MAX_VALUE));
        assertEquals(0, SkillProgressRules.normalizeExperience(2, -10));
    }

    @Test
    void experienceCanCrossMultipleLevels() {
        var result = SkillProgressRules.awardExperience(1, 0, 350);
        assertEquals(3, result.level());
        assertEquals(50, result.experience());
        assertEquals(2, result.gainedLevels());
    }

    @Test
    void maximumExperienceGrantStopsAtMaximumLevel() {
        var result = SkillProgressRules.awardExperience(99, 9_999, Integer.MAX_VALUE);
        assertEquals(100, result.level());
        assertEquals(0, result.experience());
        assertEquals(1, result.gainedLevels());
    }

    @Test
    void invalidStoredExperienceIsNormalizedBeforeAward() {
        var result = SkillProgressRules.awardExperience(2, Integer.MAX_VALUE, 1);
        assertEquals(3, result.level());
        assertEquals(0, result.experience());
        assertEquals(1, result.gainedLevels());
    }

    @Test
    void nonPositiveAwardStillNormalizesStoredExperience() {
        var zero = SkillProgressRules.awardExperience(2, Integer.MAX_VALUE, 0);
        assertEquals(2, zero.level());
        assertEquals(199, zero.experience());
        assertEquals(0, zero.gainedLevels());

        var negative = SkillProgressRules.awardExperience(2, -50, -10);
        assertEquals(2, negative.level());
        assertEquals(0, negative.experience());
        assertEquals(0, negative.gainedLevels());
    }

    @Test
    void cappedSkillDoesNotAccumulateExperience() {
        var result = SkillProgressRules.awardExperience(100, Integer.MAX_VALUE, 500);
        assertEquals(100, result.level());
        assertEquals(0, result.experience());
        assertEquals(0, result.gainedLevels());
    }
}
