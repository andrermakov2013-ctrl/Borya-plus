package dev.boryaplus.compat;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * World-persistent memory for optional integrations.
 * This data belongs to Borya Plus and survives removal of companion mods.
 */
public final class IntegrationSaveData extends SavedData {
    private static final String DATA_NAME = "boryaplus_integrations";
    private static final int DATA_VERSION = 1;

    public static final Factory<IntegrationSaveData> FACTORY = new Factory<>(
            IntegrationSaveData::new,
            IntegrationSaveData::load,
            DataFixTypes.LEVEL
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
            if (id.isBlank()) {
                continue;
            }

            MutableProgress progress = new MutableProgress();
            progress.everSeen = entry.getBoolean("EverSeen");
            progress.everUsed = entry.getBoolean("EverUsed");
            progress.level = Math.max(0, entry.getInt("Level"));
            progress.experience = Math.max(0L, entry.getLong("Experience"));

            ListTag unlocked = entry.getList("Unlocked", Tag.TAG_STRING);
            for (int j = 0; j < unlocked.size(); j++) {
                String skillId = unlocked.getString(j);
                if (!skillId.isBlank()) {
                    progress.unlockedSkills.add(skillId);
                }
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
        if (progress == null) {
            return new IntegrationProgress(false, false, 0, 0L, Set.of());
        }
        return new IntegrationProgress(
                progress.everSeen,
                progress.everUsed,
                progress.level,
                progress.experience,
                Set.copyOf(progress.unlockedSkills)
        );
    }

    public void markSeen(String integrationId) {
        MutableProgress progress = integrations.computeIfAbsent(integrationId, ignored -> new MutableProgress());
        if (!progress.everSeen) {
            progress.everSeen = true;
            setDirty();
        }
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
        if (skillId == null || skillId.isBlank()) {
            return;
        }
        MutableProgress progress = integrations.computeIfAbsent(integrationId, ignored -> new MutableProgress());
        if (progress.unlockedSkills.add(skillId)) {
            setDirty();
        }
    }

    public record IntegrationProgress(
            boolean everSeen,
            boolean everUsed,
            int level,
            long experience,
            Set<String> unlockedSkills
    ) {
    }

    private static final class MutableProgress {
        private boolean everSeen;
        private boolean everUsed;
        private int level;
        private long experience;
        private final Set<String> unlockedSkills = new LinkedHashSet<>();
    }
}
