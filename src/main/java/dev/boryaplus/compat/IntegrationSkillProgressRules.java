package dev.boryaplus.compat;

/** Overflow-safe rules for per-integration skill progression (levels 0..100). */
public final class IntegrationSkillProgressRules {
    public static final int MAX_LEVEL = 100;
    private static final long BASE_EXPERIENCE = 100L;

    private IntegrationSkillProgressRules() {
    }

    public static long experienceToNextLevel(int currentLevel) {
        int level = Math.max(0, Math.min(MAX_LEVEL, currentLevel));
        return level >= MAX_LEVEL ? 0L : BASE_EXPERIENCE * (level + 1L);
    }

    public static Progress normalize(int currentLevel, long currentExperience) {
        int level = Math.max(0, Math.min(MAX_LEVEL, currentLevel));
        if (level >= MAX_LEVEL) {
            return new Progress(level, 0L, 0);
        }
        long required = experienceToNextLevel(level);
        long experience = Math.max(0L, Math.min(required - 1L, currentExperience));
        return new Progress(level, experience, 0);
    }

    public static Progress award(int currentLevel, long currentExperience, int amount) {
        int level = Math.max(0, Math.min(MAX_LEVEL, currentLevel));
        if (level >= MAX_LEVEL) {
            return new Progress(level, 0L, 0);
        }

        Progress normalized = normalize(level, currentExperience);
        level = normalized.level();
        long experience = normalized.experience();
        if (amount <= 0) {
            return normalized;
        }
        long remaining = amount;
        int gainedLevels = 0;
        while (remaining > 0L && level < MAX_LEVEL) {
            required = experienceToNextLevel(level);
            long added = Math.min(remaining, required - experience);
            experience += added;
            remaining -= added;
            if (experience >= required) {
                level++;
                gainedLevels++;
                experience = 0L;
            }
        }
        return new Progress(level, experience, gainedLevels);
    }

    public record Progress(int level, long experience, int gainedLevels) {
    }
}
