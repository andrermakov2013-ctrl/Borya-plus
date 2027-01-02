package dev.boryaplus.compat;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** World-persistent integration history and per-skill progression. */
public final class IntegrationSaveData extends SavedData {
    private static final String DATA_NAME = "boryaplus_integrations";
    private static final int DATA_VERSION = 4;

    public static final Factory<IntegrationSaveData> FACTORY = new Factory<>(
            IntegrationSaveData::new, IntegrationSaveData::load, DataFixTypes.LEVEL
    );

    private final Map<String, MutableProgress> integrations = new LinkedHashMap<>();

    public static IntegrationSaveData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    private static IntegrationSaveData load(CompoundTag tag, HolderLookup.Provider registries) {
        IntegrationSaveData data = new IntegrationSaveData();
        int storedVersion = tag.contains("DataVersion", Tag.TAG_INT) ? tag.getInt("DataVersion") : 1;
        ListTag list = tag.getList("Integrations", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            String id = entry.getString("Id");
            if (id.isBlank()) continue;

            MutableProgress progress = new MutableProgress();
            progress.everSeen = entry.getBoolean("EverSeen");
            progress.everUsed = entry.getBoolean("EverUsed");
            progress.level = Math.max(0, entry.getInt("Level"));
            progress.experience = Math.max(0L, entry.getLong("Experience"));

            // Version 3 adds discovery-version metadata. Older saves migrate
            // in place while preserving every previously stored progress value.
            progress.firstSeenVersion = entry.getString("FirstSeenVersion");
            progress.lastSeenVersion = entry.getString("LastSeenVersion");
            progress.missingEpisode = entry.getBoolean("MissingEpisode");
            progress.pendingNotice = entry.getString("PendingNotice");
            if (!progress.pendingNotice.equals("MISSING") && !progress.pendingNotice.equals("RESTORED")) {
                progress.pendingNotice = "";
            }
            if (storedVersion < 3 && progress.everSeen) {
                String currentVersion = currentGameVersion();
                if (progress.firstSeenVersion.isBlank()) progress.firstSeenVersion = currentVersion;
                if (progress.lastSeenVersion.isBlank()) progress.lastSeenVersion = currentVersion;
            }

            ListTag unlocked = entry.getList("Unlocked", Tag.TAG_STRING);
            for (int j = 0; j < unlocked.size(); j++) {
                String skillId = unlocked.getString(j);
                if (!skillId.isBlank()) progress.unlockedSkills.add(skillId);
            }

            // Version 1 saves have no per-skill list; branch progress is retained.
            ListTag skills = entry.getList("Skills", Tag.TAG_COMPOUND);
            for (int j = 0; j < skills.size(); j++) {
                CompoundTag skillTag = skills.getCompound(j);
                String skillId = skillTag.getString("Id");
                if (skillId.isBlank() || !IntegrationSkillCatalog.contains(id, skillId)) continue;
                int skillLevel = Math.max(0, Math.min(
                        IntegrationSkillCatalog.MAX_LEVEL, skillTag.getInt("Level")));
                long maxStoredExperience = skillLevel >= IntegrationSkillCatalog.MAX_LEVEL
                        ? 0L : IntegrationSkillCatalog.experienceToNextLevel(skillLevel) - 1L;
                long storedExperience = skillTag.getLong("Experience");
                long skillExperience = Math.max(0L, Math.min(maxStoredExperience, storedExperience));
                if (skillLevel != skillTag.getInt("Level") || skillExperience != storedExperience) {
                    data.setDirty();
                }
                progress.skills.put(skillId, new MutableSkillProgress(skillLevel, skillExperience));
            }
            data.integrations.put(id, progress);
        }
        // Persist schema upgrades even when no gameplay event dirties this data later.
        if (storedVersion < DATA_VERSION) {
            data.setDirty();
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("DataVersion", DATA_VERSION);
        ListTag list = new ListTag();
        integrations.forEach((id, progress) -> {
            CompoundTag entry = new CompoundTag();
            entry.putString("Id", id);
            entry.putBoolean("EverSeen", progress.everSeen);
            entry.putBoolean("EverUsed", progress.everUsed);
            entry.putInt("Level", progress.level);
            entry.putLong("Experience", progress.experience);
            entry.putString("FirstSeenVersion", progress.firstSeenVersion);
            entry.putString("LastSeenVersion", progress.lastSeenVersion);
            entry.putBoolean("MissingEpisode", progress.missingEpisode);
            entry.putString("PendingNotice", progress.pendingNotice);

            ListTag unlocked = new ListTag();
            progress.unlockedSkills.forEach(skill -> unlocked.add(StringTag.valueOf(skill)));
            entry.put("Unlocked", unlocked);

            ListTag skills = new ListTag();
            progress.skills.forEach((skillId, skill) -> {
                CompoundTag skillTag = new CompoundTag();
                skillTag.putString("Id", skillId);
                skillTag.putInt("Level", skill.level);
                skillTag.putLong("Experience", skill.experience);
                skills.add(skillTag);
            });
            entry.put("Skills", skills);
            list.add(entry);
        });
        tag.put("Integrations", list);
        return tag;
    }

    public boolean hasBeenSeen(String integrationId) {
        MutableProgress progress = integrations.get(integrationId);
        return progress != null && progress.everSeen;
    }

    public IntegrationProgress getProgress(String integrationId) {
        MutableProgress progress = integrations.get(integrationId);
        if (progress == null) return new IntegrationProgress(false, false, 0, 0L, Set.of(), "", "");
        return new IntegrationProgress(progress.everSeen, progress.everUsed,
                progress.level, progress.experience, Set.copyOf(progress.unlockedSkills),
                progress.firstSeenVersion, progress.lastSeenVersion);
    }

    /**
     * Tracks whether a previously discovered optional mod is currently absent.
     * A transition creates one persisted notice, which is delivered when Borya
     * is next near a player. Unknown or never-discovered integrations are ignored.
     */
    public void refreshAvailability(String integrationId, boolean installed) {
        MutableProgress progress = integrations.get(integrationId);
        if (progress == null || !progress.everSeen) return;

        if (!installed && !progress.missingEpisode) {
            progress.missingEpisode = true;
            progress.pendingNotice = "MISSING";
            setDirty();
        } else if (installed && progress.missingEpisode) {
            progress.missingEpisode = false;
            progress.pendingNotice = "RESTORED";
            setDirty();
        }
    }

    /** Returns and clears one queued lifecycle notice. */
    public String consumePendingNotice(String integrationId) {
        MutableProgress progress = integrations.get(integrationId);
        if (progress == null || progress.pendingNotice.isBlank()) return "";
        String notice = progress.pendingNotice;
        progress.pendingNotice = "";
        setDirty();
        return notice;
    }

    public SkillProgress getSkillProgress(String integrationId, String skillId) {
        MutableProgress branch = integrations.get(integrationId);
        MutableSkillProgress skill = branch == null ? null : branch.skills.get(skillId);
        return skill == null ? new SkillProgress(0, 0L, 0L)
                : new SkillProgress(skill.level, skill.experience,
                IntegrationSkillCatalog.experienceToNextLevel(skill.level));
    }

    /** Sets one integration branch skill to an exact level and clears partial XP. */
    public SkillProgress setBranchSkillLevel(String integrationId, String skillId, int level) {
        if (!IntegrationSkillCatalog.contains(integrationId, skillId)) {
            return getSkillProgress(integrationId, skillId);
        }
        MutableProgress branch = integrations.computeIfAbsent(integrationId, ignored -> new MutableProgress());
        MutableSkillProgress skill = branch.skills.computeIfAbsent(skillId, ignored -> new MutableSkillProgress());
        int safeLevel = Math.max(0, Math.min(IntegrationSkillProgressRules.MAX_LEVEL, level));
        if (skill.level != safeLevel || skill.experience != 0L) {
            skill.level = safeLevel;
            skill.experience = 0L;
            setDirty();
        }
        return new SkillProgress(skill.level, skill.experience,
                IntegrationSkillCatalog.experienceToNextLevel(skill.level));
    }

    public SkillProgress awardSkillExperience(String integrationId, String skillId, int amount) {
        if (amount <= 0 || !IntegrationSkillCatalog.contains(integrationId, skillId)) {
            return getSkillProgress(integrationId, skillId);
        }
        MutableProgress branch = integrations.computeIfAbsent(integrationId, ignored -> new MutableProgress());
        MutableSkillProgress skill = branch.skills.computeIfAbsent(skillId, ignored -> new MutableSkillProgress());
        IntegrationSkillProgressRules.Progress result =
                IntegrationSkillProgressRules.award(skill.level, skill.experience, amount);
        if (skill.level != result.level() || skill.experience != result.experience()) {
            skill.level = result.level();
            skill.experience = result.experience();
            setDirty();
        }
        return new SkillProgress(skill.level, skill.experience,
                IntegrationSkillCatalog.experienceToNextLevel(skill.level));
    }

    public void markSeen(String integrationId) {
        markSeen(integrationId, currentGameVersion());
    }

    public void markSeen(String integrationId, String gameVersion) {
        MutableProgress progress = integrations.computeIfAbsent(integrationId, ignored -> new MutableProgress());
        boolean changed = false;
        if (!progress.everSeen) {
            progress.everSeen = true;
            progress.firstSeenVersion = safeVersion(gameVersion);
            changed = true;
        }
        String version = safeVersion(gameVersion);
        if (!version.equals(progress.lastSeenVersion)) {
            progress.lastSeenVersion = version;
            changed = true;
        }
        if (changed) setDirty();
    }

    public void markUsed(String integrationId) {
        markUsed(integrationId, currentGameVersion());
    }

    public void markUsed(String integrationId, String gameVersion) {
        MutableProgress progress = integrations.computeIfAbsent(integrationId, ignored -> new MutableProgress());
        boolean changed = false;
        if (!progress.everSeen) {
            progress.everSeen = true;
            progress.firstSeenVersion = safeVersion(gameVersion);
            changed = true;
        }
        if (!progress.everUsed) {
            progress.everUsed = true;
            changed = true;
        }
        String version = safeVersion(gameVersion);
        if (!version.equals(progress.lastSeenVersion)) {
            progress.lastSeenVersion = version;
            changed = true;
        }
        if (changed) setDirty();
    }

    public void setSkillProgress(String integrationId, int level, long experience) {
        MutableProgress progress = integrations.computeIfAbsent(integrationId, ignored -> new MutableProgress());
        IntegrationSkillProgressRules.Progress normalized =
                IntegrationSkillProgressRules.normalize(level, experience);
        int safeLevel = normalized.level();
        long safeExperience = normalized.experience();
        if (progress.level != safeLevel || progress.experience != safeExperience) {
            progress.level = safeLevel;
            progress.experience = safeExperience;
            setDirty();
        }
    }

    public void unlockSkill(String integrationId, String skillId) {
        if (skillId == null || skillId.isBlank()) return;
        MutableProgress progress = integrations.computeIfAbsent(integrationId, ignored -> new MutableProgress());
        if (progress.unlockedSkills.add(skillId)) setDirty();
    }

    private static String currentGameVersion() {
        return SharedConstants.getCurrentVersion().getName();
    }

    private static String safeVersion(String version) {
        return version == null || version.isBlank() ? "unknown" : version;
    }

    public record IntegrationProgress(boolean everSeen, boolean everUsed, int level,
                                      long experience, Set<String> unlockedSkills,
                                      String firstSeenVersion, String lastSeenVersion) { }
    public record SkillProgress(int level, long experience, long experienceToNextLevel) { }

    private static final class MutableProgress {
        private boolean everSeen;
        private boolean everUsed;
        private int level;
        private long experience;
        private String firstSeenVersion = "";
        private String lastSeenVersion = "";
        private boolean missingEpisode;
        private String pendingNotice = "";
        private final Set<String> unlockedSkills = new LinkedHashSet<>();
        private final Map<String, MutableSkillProgress> skills = new LinkedHashMap<>();
    }

    private static final class MutableSkillProgress {
        private int level;
        private long experience;
        private MutableSkillProgress() { }
        private MutableSkillProgress(int level, long experience) {
            this.level = level;
            this.experience = experience;
        }
    }
}
