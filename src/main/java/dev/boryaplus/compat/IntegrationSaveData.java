package dev.boryaplus.compat;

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
    private static final int DATA_VERSION = 2;

    public static final Factory<IntegrationSaveData> FACTORY = new Factory<>(
            IntegrationSaveData::new, IntegrationSaveData::load, DataFixTypes.LEVEL
    );

    private final Map<String, MutableProgress> integrations = new LinkedHashMap<>();

    public static IntegrationSaveData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    private static IntegrationSaveData load(CompoundTag tag, HolderLookup.Provider registries) {
        IntegrationSaveData data = new IntegrationSaveData();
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

            ListTag unlocked = entry.getList("Unlocked", Tag.TAG_STRING);
            for (int j = 0; j < unlocked.size(); j++) {
                String skillId = unlocked.getString(j);
                if (!skillId.isBlank()) progress.unlockedSkills.add(skillId);
            }

            // Version 1 saves have no per-skill list; their existing branch
            // level/experience values are retained without being discarded.
            ListTag skills = entry.getList("Skills", Tag.TAG_COMPOUND);
            for (int j = 0; j < skills.size(); j++) {
                CompoundTag skillTag = skills.getCompound(j);
                String skillId = skillTag.getString("Id");
                if (skillId.isBlank() || !IntegrationSkillCatalog.contains(id, skillId)) continue;
                progress.skills.put(skillId, new MutableSkillProgress(
                        Math.max(0, Math.min(IntegrationSkillCatalog.MAX_LEVEL, skillTag.getInt("Level"))),
                        Math.max(0L, skillTag.getLong("Experience"))
                ));
            }
            data.integrations.put(id, progress);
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
        if (progress == null) return new IntegrationProgress(false, false, 0, 0L, Set.of());
        return new IntegrationProgress(progress.everSeen, progress.everUsed,
                progress.level, progress.experience, Set.copyOf(progress.unlockedSkills));
    }

    public SkillProgress getSkillProgress(String integrationId, String skillId) {
        MutableProgress branch = integrations.get(integrationId);
        MutableSkillProgress skill = branch == null ? null : branch.skills.get(skillId);
        return skill == null ? new SkillProgress(0, 0L, 0L)
                : new SkillProgress(skill.level, skill.experience,
                IntegrationSkillCatalog.experienceToNextLevel(skill.level));
    }

    public SkillProgress awardSkillExperience(String integrationId, String skillId, int amount) {
        if (amount <= 0 || !IntegrationSkillCatalog.contains(integrationId, skillId)) {
            return getSkillProgress(integrationId, skillId);
        }
        MutableProgress branch = integrations.computeIfAbsent(integrationId, ignored -> new MutableProgress());
        MutableSkillProgress skill = branch.skills.computeIfAbsent(skillId, ignored -> new MutableSkillProgress());
        long remaining = amount;
        while (remaining > 0 && skill.level < IntegrationSkillCatalog.MAX_LEVEL) {
            long required = IntegrationSkillCatalog.experienceToNextLevel(skill.level);
            long needed = required - skill.experience;
            long added = Math.min(remaining, needed);
            skill.experience += added;
            remaining -= added;
            if (skill.experience >= required) {
                skill.level++;
                skill.experience = 0L;
            }
        }
        setDirty();
        return new SkillProgress(skill.level, skill.experience,
                IntegrationSkillCatalog.experienceToNextLevel(skill.level));
    }

    public void markSeen(String integrationId) {
        MutableProgress progress = integrations.computeIfAbsent(integrationId, ignored -> new MutableProgress());
        if (!progress.everSeen) { progress.everSeen = true; setDirty(); }
    }

    public void markUsed(String integrationId) {
        MutableProgress progress = integrations.computeIfAbsent(integrationId, ignored -> new MutableProgress());
        if (!progress.everSeen || !progress.everUsed) {
            progress.everSeen = true;
            progress.everUsed = true;
            setDirty();
        }
    }

    public void setSkillProgress(String integrationId, int level, long experience) {
        MutableProgress progress = integrations.computeIfAbsent(integrationId, ignored -> new MutableProgress());
        int safeLevel = Math.max(0, level);
        long safeExperience = Math.max(0L, experience);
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

    public record IntegrationProgress(boolean everSeen, boolean everUsed, int level,
                                      long experience, Set<String> unlockedSkills) { }
    public record SkillProgress(int level, long experience, long experienceToNextLevel) { }

    private static final class MutableProgress {
        private boolean everSeen;
        private boolean everUsed;
        private int level;
        private long experience;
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
