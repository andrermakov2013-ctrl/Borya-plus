package dev.boryaplus.data;

/** Overflow-safe arithmetic for Borya's persistent skill progression. */
public final class SkillProgressRules {
    public static final int MAX_LEVEL = 100;

    private SkillProgressRules() {
    }

    public static int addLevels(int currentLevel, int amount) {
        int level = Math.max(1, Math.min(MAX_LEVEL, currentLevel));
        return (int) Math.min(MAX_LEVEL, (long) level + Math.max(0L, amount));
    }

    public static int normalizeExperience(int currentLevel, int currentExperience) {
        int level = Math.max(1, Math.min(MAX_LEVEL, currentLevel));
        if (level >= MAX_LEVEL) {
            return 0;
        }
        long required = (long) level * 100L;
        return (int) Math.max(0L, Math.min(required - 1L, currentExperience));
    }

    public static Progress awardExperience(int currentLevel, int currentExperience, int amount) {
        int level = Math.max(1, Math.min(MAX_LEVEL, currentLevel));
        if (level >= MAX_LEVEL) {
            return new Progress(level, 0, 0);
        }

        long required = (long) level * 100L;
        long experience = normalizeExperience(level, currentExperience);
        if (amount <= 0) {
            return new Progress(level, (int) experience, 0);
        }
        long remaining = amount;
        int gained = 0;
        while (remaining > 0L && level < MAX_LEVEL) {
            required = (long) level * 100L;
            long added = Math.min(remaining, required - experience);
            experience += added;
            remaining -= added;
            if (experience >= required) {
                level++;
                gained++;
                experience = 0L;
            }
        }
        return new Progress(level, (int) experience, gained);
    }

    public record Progress(int level, int experience, int gainedLevels) {
    }
}
