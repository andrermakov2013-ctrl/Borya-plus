package dev.boryaplus.data;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative, world-scoped memory owned by Borya Plus.
 *
 * This is the persistence foundation for multiplayer roles, individual
 * player preferences, world milestones and resource-restock decisions.
 * It deliberately contains no client-only or optional-mod references.
 */
public final class BoryaWorldData extends SavedData {
    private static final String DATA_NAME = "boryaplus_world";
    private static final int DATA_VERSION = 9;
    private static final int MAX_STORED_ORDERS = 64;
    private static final int MAX_OPEN_ORDERS = 32;
    private static final int MAX_ORDER_LENGTH = 120;
    private static final int MAX_RECENT_CONVERSATIONS = 20;

    public static final Factory<BoryaWorldData> FACTORY = new Factory<>(
            BoryaWorldData::new,
            BoryaWorldData::load,
            DataFixTypes.LEVEL
    );

    private UUID ownerId;
    private int boryaLevel = 1;
    private final Map<String, Integer> skillLevels = new LinkedHashMap<>();
    private final Map<String, Integer> skillExperience = new LinkedHashMap<>();
    private final Map<UUID, PlayerMemory> players = new LinkedHashMap<>();
    private final Set<String> completedWorldEvents = new LinkedHashSet<>();
    private final Set<String> declinedRestockCategories = new LinkedHashSet<>();
    private final Set<String> lowResourceAlerts = new LinkedHashSet<>();
    private final Map<String, Integer> resourceThresholds = new LinkedHashMap<>(defaultResourceThresholds());
    private final List<OrderRecord> orders = new ArrayList<>();
    private final List<CreateMaterialOrder> createMaterialOrders = new ArrayList<>();
    private final List<CreatePressJob> createPressJobs = new ArrayList<>();
    private final List<CreateMillstoneJob> createMillstoneJobs = new ArrayList<>();
    private final List<CreateMixerJob> createMixerJobs = new ArrayList<>();
    private final List<CreateSawJob> createSawJobs = new ArrayList<>();
    private final List<CreateDeployerJob> createDeployerJobs = new ArrayList<>();
    private final List<CreateProductionPlan> createProductionPlans = new ArrayList<>();
    private final Map<UUID, Boolean> helperOrderPermissions = new LinkedHashMap<>();
    private long nextOrderId = 1L;
    private long nextCreateMaterialOrderId = 1L;
    private long nextCreatePressJobId = 1L;
    private long nextCreateMillstoneJobId = 1L;
    private long nextCreateMixerJobId = 1L;
    private long nextCreateSawJobId = 1L;
    private long nextCreateDeployerJobId = 1L;
    private long nextCreateProductionPlanId = 1L;

    public static BoryaWorldData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    /**
     * Creates a profile for a joining player and assigns the first player
     * as world owner. UUID, not username, is used as the stable identity.
     */
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        BoryaWorldData data = get(server);
        data.registerPlayer(player.getUUID(), player.getGameProfile().getName());
        if (data.ownerId == null) {
            data.ownerId = player.getUUID();
            data.setDirty();
        }
    }

    private static BoryaWorldData load(CompoundTag tag, HolderLookup.Provider registries) {
        BoryaWorldData data = new BoryaWorldData();
        data.boryaLevel = Math.max(1, Math.min(100,
                tag.contains("BoryaLevel", Tag.TAG_INT) ? tag.getInt("BoryaLevel") : 1));
        CompoundTag skillLevelTag = tag.getCompound("SkillLevels");
        CompoundTag skillExperienceTag = tag.getCompound("SkillExperience");
        for (String id : skillIds()) {
            int level = Math.max(1, Math.min(SkillProgressRules.MAX_LEVEL,
                    skillLevelTag.contains(id, Tag.TAG_INT) ? skillLevelTag.getInt(id) : 1));
            int experience = skillExperienceTag.contains(id, Tag.TAG_INT)
                    ? skillExperienceTag.getInt(id) : 0;
            data.skillLevels.put(id, level);
            data.skillExperience.put(id, SkillProgressRules.normalizeExperience(level, experience));
        }
        if (tag.hasUUID("Owner")) {
            data.ownerId = tag.getUUID("Owner");
        }

        ListTag playerList = tag.getList("Players", Tag.TAG_COMPOUND);
        for (int i = 0; i < playerList.size(); i++) {
            CompoundTag entry = playerList.getCompound(i);
            try {
                UUID id = UUID.fromString(entry.getString("Uuid"));
                PlayerMemory memory = PlayerMemory.load(entry);
                data.players.put(id, memory);
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed player entries instead of preventing world load.
            }
        }

        readStringSet(tag.getList("CompletedWorldEvents", Tag.TAG_STRING), data.completedWorldEvents);
        readStringSet(tag.getList("DeclinedRestockCategories", Tag.TAG_STRING), data.declinedRestockCategories);
        readStringSet(tag.getList("LowResourceAlerts", Tag.TAG_STRING), data.lowResourceAlerts);
        CompoundTag thresholdTag = tag.getCompound("ResourceThresholds");
        defaultResourceThresholds().forEach((id, fallback) -> {
            int value = thresholdTag.contains(id, Tag.TAG_INT) ? thresholdTag.getInt(id) : fallback;
            // Migrate the former built-in defaults (64/128/256) to the new
            // uniform 15-item alert threshold, while preserving valid custom values.
            int legacyDefault = switch (id) {
                case "food", "metals", "fuel", "plants" -> 64;
                case "wood" -> 128;
                case "stone" -> 256;
                case "rare" -> 16;
                default -> fallback;
            };
            if (value == legacyDefault) value = fallback;
            data.resourceThresholds.put(id, ResourceThresholdRules.normalize(value));
        });
        data.nextOrderId = Math.max(1L, tag.getLong("NextOrderId"));
        ListTag helperList = tag.getList("HelperPermissions", Tag.TAG_COMPOUND);
        Map<UUID, Boolean> loadedHelperPermissions = new LinkedHashMap<>();
        for (int i = 0; i < helperList.size() && i < HelperPermissionCodec.MAX_HELPERS * 4
                && loadedHelperPermissions.size() < HelperPermissionCodec.MAX_HELPERS; i++) {
            CompoundTag entry = helperList.getCompound(i);
            if (!entry.getBoolean("CanCreateOrders")) continue;
            try {
                loadedHelperPermissions.put(UUID.fromString(entry.getString("Uuid")), true);
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed helper permission entries.
            }
        }
        data.helperOrderPermissions.putAll(HelperPermissionCodec.normalize(loadedHelperPermissions, data.ownerId));
        data.nextCreateMaterialOrderId = Math.max(1L, tag.getLong("NextCreateMaterialOrderId"));
        ListTag createMaterialList = tag.getList("CreateMaterialOrders", Tag.TAG_COMPOUND);
        Set<Long> loadedMaterialOrderIds = new LinkedHashSet<>();
        int loadedOpenMaterialOrderCount = 0;
        for (int i = 0; i < createMaterialList.size() && i < MAX_STORED_ORDERS * 4
                && data.createMaterialOrders.size() < MAX_STORED_ORDERS; i++) {
            try {
                CreateMaterialOrder order = CreateMaterialOrder.load(createMaterialList.getCompound(i));
                if (!OrderRecordRules.acceptRestoredOrder(order.id(), order.isOpen(), loadedMaterialOrderIds,
                        data.createMaterialOrders.size(), loadedOpenMaterialOrderCount,
                        MAX_STORED_ORDERS, MAX_OPEN_ORDERS)) continue;
                data.createMaterialOrders.add(order);
                if (order.isOpen()) loadedOpenMaterialOrderCount++;
                data.nextCreateMaterialOrderId = Math.max(data.nextCreateMaterialOrderId, order.id() + 1L);
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed material orders without preventing world load.
            }
        }
        data.nextCreatePressJobId = Math.max(1L, tag.getLong("NextCreatePressJobId"));
        ListTag createPressList = tag.getList("CreatePressJobs", Tag.TAG_COMPOUND);
        Set<Long> loadedPressJobIds = new LinkedHashSet<>();
        int loadedOpenPressJobCount = 0;
        for (int i = 0; i < createPressList.size() && i < MAX_STORED_ORDERS * 4
                && data.createPressJobs.size() < MAX_STORED_ORDERS; i++) {
            try {
                CreatePressJob job = CreatePressJob.load(createPressList.getCompound(i));
                if (!OrderRecordRules.acceptRestoredOrder(job.id(), job.isOpen(), loadedPressJobIds,
                        data.createPressJobs.size(), loadedOpenPressJobCount,
                        MAX_STORED_ORDERS, MAX_OPEN_ORDERS)) continue;
                data.createPressJobs.add(job);
                if (job.isOpen()) loadedOpenPressJobCount++;
                data.nextCreatePressJobId = Math.max(data.nextCreatePressJobId, job.id() + 1L);
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed press jobs without preventing world load.
            }
        }
        data.nextCreateMixerJobId = Math.max(1L, tag.getLong("NextCreateMixerJobId"));
        ListTag createMixerList = tag.getList("CreateMixerJobs", Tag.TAG_COMPOUND);
        Set<Long> loadedMixerJobIds = new LinkedHashSet<>();
        int loadedOpenMixerJobCount = 0;
        for (int i = 0; i < createMixerList.size() && i < MAX_STORED_ORDERS * 4
                && data.createMixerJobs.size() < MAX_STORED_ORDERS; i++) {
            try {
                CreateMixerJob job = CreateMixerJob.load(createMixerList.getCompound(i));
                if (!OrderRecordRules.acceptRestoredOrder(job.id(), job.isOpen(), loadedMixerJobIds,
                        data.createMixerJobs.size(), loadedOpenMixerJobCount,
                        MAX_STORED_ORDERS, MAX_OPEN_ORDERS)) continue;
                data.createMixerJobs.add(job);
                if (job.isOpen()) loadedOpenMixerJobCount++;
                data.nextCreateMixerJobId = Math.max(data.nextCreateMixerJobId, job.id() + 1L);
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed mixer jobs without preventing world load.
            }
        }
        data.nextCreateMillstoneJobId = Math.max(1L, tag.getLong("NextCreateMillstoneJobId"));
        ListTag createMillstoneList = tag.getList("CreateMillstoneJobs", Tag.TAG_COMPOUND);
        Set<Long> loadedMillstoneJobIds = new LinkedHashSet<>();
        int loadedOpenMillstoneJobCount = 0;
        for (int i = 0; i < createMillstoneList.size() && i < MAX_STORED_ORDERS * 4
                && data.createMillstoneJobs.size() < MAX_STORED_ORDERS; i++) {
            try {
                CreateMillstoneJob job = CreateMillstoneJob.load(createMillstoneList.getCompound(i));
                if (!OrderRecordRules.acceptRestoredOrder(job.id(), job.isOpen(), loadedMillstoneJobIds,
                        data.createMillstoneJobs.size(), loadedOpenMillstoneJobCount,
                        MAX_STORED_ORDERS, MAX_OPEN_ORDERS)) continue;
                data.createMillstoneJobs.add(job);
                if (job.isOpen()) loadedOpenMillstoneJobCount++;
                data.nextCreateMillstoneJobId = Math.max(data.nextCreateMillstoneJobId, job.id() + 1L);
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed millstone jobs without preventing world load.
            }
        }
        data.nextCreateSawJobId = Math.max(1L, tag.getLong("NextCreateSawJobId"));
        ListTag createSawList = tag.getList("CreateSawJobs", Tag.TAG_COMPOUND);
        Set<Long> loadedSawJobIds = new LinkedHashSet<>();
        int loadedOpenSawJobCount = 0;
        for (int i = 0; i < createSawList.size() && i < MAX_STORED_ORDERS * 4
                && data.createSawJobs.size() < MAX_STORED_ORDERS; i++) {
            try {
                CreateSawJob job = CreateSawJob.load(createSawList.getCompound(i));
                if (!OrderRecordRules.acceptRestoredOrder(job.id(), job.isOpen(), loadedSawJobIds,
                        data.createSawJobs.size(), loadedOpenSawJobCount,
                        MAX_STORED_ORDERS, MAX_OPEN_ORDERS)) continue;
                data.createSawJobs.add(job);
                if (job.isOpen()) loadedOpenSawJobCount++;
                data.nextCreateSawJobId = Math.max(data.nextCreateSawJobId, job.id() + 1L);
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed saw jobs without preventing world load.
            }
        }
        data.nextCreateDeployerJobId = Math.max(1L, tag.getLong("NextCreateDeployerJobId"));
        ListTag createDeployerList = tag.getList("CreateDeployerJobs", Tag.TAG_COMPOUND);
        Set<Long> loadedDeployerJobIds = new LinkedHashSet<>();
        int loadedOpenDeployerJobCount = 0;
        for (int i = 0; i < createDeployerList.size() && i < MAX_STORED_ORDERS * 4
                && data.createDeployerJobs.size() < MAX_STORED_ORDERS; i++) {
            try {
                CreateDeployerJob job = CreateDeployerJob.load(createDeployerList.getCompound(i));
                if (!OrderRecordRules.acceptRestoredOrder(job.id(), job.isOpen(), loadedDeployerJobIds,
                        data.createDeployerJobs.size(), loadedOpenDeployerJobCount,
                        MAX_STORED_ORDERS, MAX_OPEN_ORDERS)) continue;
                data.createDeployerJobs.add(job);
                if (job.isOpen()) loadedOpenDeployerJobCount++;
                data.nextCreateDeployerJobId = Math.max(data.nextCreateDeployerJobId, job.id() + 1L);
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed deployer jobs without preventing world load.
            }
        }
        data.nextCreateProductionPlanId = Math.max(1L, tag.getLong("NextCreateProductionPlanId"));
        ListTag productionPlanList = tag.getList("CreateProductionPlans", Tag.TAG_COMPOUND);
        Set<Long> loadedProductionPlanIds = new LinkedHashSet<>();
        int loadedOpenProductionPlanCount = 0;
        for (int i = 0; i < productionPlanList.size() && i < MAX_STORED_ORDERS * 4
                && data.createProductionPlans.size() < MAX_STORED_ORDERS; i++) {
            try {
                CreateProductionPlan plan = CreateProductionPlan.load(productionPlanList.getCompound(i));
                if (!OrderRecordRules.acceptRestoredOrder(plan.id(), plan.isOpen(), loadedProductionPlanIds,
                        data.createProductionPlans.size(), loadedOpenProductionPlanCount,
                        MAX_STORED_ORDERS, MAX_OPEN_ORDERS)) continue;
                data.createProductionPlans.add(plan);
                if (plan.isOpen()) loadedOpenProductionPlanCount++;
                data.nextCreateProductionPlanId = Math.max(data.nextCreateProductionPlanId, plan.id() + 1L);
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed production plans without preventing world load.
            }
        }
        ListTag orderList = tag.getList("Orders", Tag.TAG_COMPOUND);
        Set<Long> loadedOrderIds = new LinkedHashSet<>();
        int loadedOpenOrderCount = 0;
        for (int i = 0; i < orderList.size() && i < MAX_STORED_ORDERS * 4
                && data.orders.size() < MAX_STORED_ORDERS; i++) {
            try {
                OrderRecord order = OrderRecord.load(orderList.getCompound(i));
                if (!OrderRecordRules.acceptRestoredOrder(order.id(), order.isOpen(),
                        loadedOrderIds, data.orders.size(), loadedOpenOrderCount,
                        MAX_STORED_ORDERS, MAX_OPEN_ORDERS)) {
                    continue;
                }
                data.orders.add(order);
                if (order.isOpen()) loadedOpenOrderCount++;
                data.nextOrderId = Math.max(data.nextOrderId, order.id() + 1L);
            } catch (IllegalArgumentException ignored) {
                // A malformed order must not prevent the world from loading.
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("DataVersion", DATA_VERSION);
        tag.putInt("BoryaLevel", boryaLevel);
        CompoundTag skillLevelTag = new CompoundTag();
        CompoundTag skillExperienceTag = new CompoundTag();
        skillLevels.forEach(skillLevelTag::putInt);
        skillExperience.forEach(skillExperienceTag::putInt);
        tag.put("SkillLevels", skillLevelTag);
        tag.put("SkillExperience", skillExperienceTag);
        if (ownerId != null) {
            tag.putUUID("Owner", ownerId);
        }

        ListTag playerList = new ListTag();
        players.forEach((id, memory) -> {
            CompoundTag entry = memory.save();
            entry.putString("Uuid", id.toString());
            playerList.add(entry);
        });
        tag.put("Players", playerList);
        tag.put("CompletedWorldEvents", writeStringSet(completedWorldEvents));
        tag.put("DeclinedRestockCategories", writeStringSet(declinedRestockCategories));
        tag.put("LowResourceAlerts", writeStringSet(lowResourceAlerts));
        CompoundTag thresholdTag = new CompoundTag();
        resourceThresholds.forEach(thresholdTag::putInt);
        tag.put("ResourceThresholds", thresholdTag);
        tag.putLong("NextOrderId", nextOrderId);
        tag.putLong("NextCreateMaterialOrderId", nextCreateMaterialOrderId);
        ListTag createMaterialList = new ListTag();
        createMaterialOrders.forEach(order -> createMaterialList.add(order.save()));
        tag.put("CreateMaterialOrders", createMaterialList);
        tag.putLong("NextCreatePressJobId", nextCreatePressJobId);
        ListTag createPressList = new ListTag();
        createPressJobs.forEach(job -> createPressList.add(job.save()));
        tag.put("CreatePressJobs", createPressList);
        tag.putLong("NextCreateMixerJobId", nextCreateMixerJobId);
        ListTag createMixerList = new ListTag();
        createMixerJobs.forEach(job -> createMixerList.add(job.save()));
        tag.put("CreateMixerJobs", createMixerList);
        tag.putLong("NextCreateMillstoneJobId", nextCreateMillstoneJobId);
        ListTag createMillstoneList = new ListTag();
        createMillstoneJobs.forEach(job -> createMillstoneList.add(job.save()));
        tag.put("CreateMillstoneJobs", createMillstoneList);
        tag.putLong("NextCreateSawJobId", nextCreateSawJobId);
        ListTag createSawList = new ListTag();
        createSawJobs.forEach(job -> createSawList.add(job.save()));
        tag.put("CreateSawJobs", createSawList);
        tag.putLong("NextCreateDeployerJobId", nextCreateDeployerJobId);
        ListTag createDeployerList = new ListTag();
        createDeployerJobs.forEach(job -> createDeployerList.add(job.save()));
        tag.put("CreateDeployerJobs", createDeployerList);
        tag.putLong("NextCreateProductionPlanId", nextCreateProductionPlanId);
        ListTag productionPlanList = new ListTag();
        createProductionPlans.forEach(plan -> productionPlanList.add(plan.save()));
        tag.put("CreateProductionPlans", productionPlanList);
        ListTag orderList = new ListTag();
        orders.forEach(order -> orderList.add(order.save()));
        tag.put("Orders", orderList);
        ListTag helperList = new ListTag();
        HelperPermissionCodec.normalize(helperOrderPermissions, ownerId).forEach((id, canCreate) -> {
            CompoundTag entry = new CompoundTag();
            entry.putString("Uuid", id.toString());
            entry.putBoolean("CanCreateOrders", canCreate);
            helperList.add(entry);
        });
        tag.put("HelperPermissions", helperList);
        return tag;
    }

    public void registerPlayer(UUID playerId, String currentName) {
        PlayerMemory memory = players.computeIfAbsent(playerId, ignored -> new PlayerMemory());
        memory.setDirtyCallback(this::setDirty);
        if (currentName != null && !currentName.isBlank() && !currentName.equals(memory.lastKnownName)) {
            memory.lastKnownName = currentName;
            setDirty();
        }
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public static List<String> skillIds() {
        return List.of("mining", "building", "search", "intelligence", "mechanics", "social", "combat", "woodcutting");
    }

    public static String skillDisplayName(String id) {
        return switch (id) {
            case "mining" -> "Добыча";
            case "building" -> "Строительство";
            case "search" -> "Поиск ресурсов";
            case "intelligence" -> "Интеллект";
            case "mechanics" -> "Механика";
            case "social" -> "Общение";
            case "combat" -> "Бой";
            case "woodcutting" -> "Рубка деревьев";
            default -> id;
        };
    }

    public int getSkillLevel(String id) {
        return skillLevels.getOrDefault(id, 1);
    }

    public int getSkillExperience(String id) {
        return skillExperience.getOrDefault(id, 0);
    }

    public int getSkillExperienceToNextLevel(String id) {
        int level = getSkillLevel(id);
        return level >= 100 ? 0 : level * 100;
    }

    public boolean setSkillLevel(String id, int level) {
        if (!skillIds().contains(id)) return false;
        int safe = Math.max(1, Math.min(100, level));
        if (getSkillLevel(id) != safe) {
            skillLevels.put(id, safe);
            skillExperience.put(id, 0);
            setDirty();
        }
        return true;
    }

    public int addSkillLevels(String id, int amount) {
        if (!skillIds().contains(id)) return getSkillLevel(id);
        setSkillLevel(id, SkillProgressRules.addLevels(getSkillLevel(id), amount));
        return getSkillLevel(id);
    }

    /** Awards experience only for a recognized completed task. */
    public int awardSkillExperience(String id, int amount) {
        if (!skillIds().contains(id) || amount <= 0 || getSkillLevel(id) >= 100) return 0;
        SkillProgressRules.Progress progress = SkillProgressRules.awardExperience(
                getSkillLevel(id), getSkillExperience(id), amount);
        skillLevels.put(id, progress.level());
        skillExperience.put(id, progress.experience());
        setDirty();
        return progress.gainedLevels();
    }

    public static String skillForOrder(String description) {
        if (description == null) return null;
        String value = description.toLowerCase(java.util.Locale.ROOT);
        if (value.matches(".*(дерев|бревн|wood|log|руб).*")) return "mining";
        if (value.matches(".*(стро|дом|стен|постро|build|house).*")) return "building";
        if (value.matches(".*(ед|пищ|food|поиск|найти|найди).*")) return "search";
        if (value.matches(".*(create|механ|станц|производ|шестер|механизм).*")) return "mechanics";
        if (value.matches(".*(диалог|общен|поговор|социал|talk).*")) return "social";
        return "intelligence";
    }

    public int getBoryaLevel() {
        return boryaLevel;
    }

    /** Changes Borya's shared world level, persisted for every multiplayer player. */
    public void setBoryaLevel(int level) {
        int safeLevel = Math.max(1, Math.min(100, level));
        if (boryaLevel != safeLevel) {
            boryaLevel = safeLevel;
            setDirty();
        }
    }

    /** Grants levels without allowing the shared level to exceed its cap. */
    public int addBoryaLevels(int amount) {
        int safeAmount = Math.max(0, amount);
        long nextLevel = Math.min(100L, (long) boryaLevel + safeAmount);
        setBoryaLevel((int) nextLevel);
        return boryaLevel;
    }

    public boolean isOwner(UUID playerId) {
        return ownerId != null && ownerId.equals(playerId);
    }

    /**
     * Transfers ownership without resetting player or world memory.
     * Permission checks must be performed by the calling server-side command.
     */
    public boolean transferOwner(UUID newOwnerId) {
        if (newOwnerId == null || !players.containsKey(newOwnerId)) {
            return false;
        }
        if (!newOwnerId.equals(ownerId)) {
            if (ownerId != null) {
                helperOrderPermissions.put(ownerId, true);
            }
            helperOrderPermissions.remove(newOwnerId);
            ownerId = newOwnerId;
            setDirty();
        }
        return true;
    }

    /** Returns a stable snapshot of players currently allowed to submit orders. */
    public Map<UUID, Boolean> getHelperOrderPermissions() {
        return Map.copyOf(helperOrderPermissions);
    }

    /** Helpers receive no order permission unless the world owner grants it. */
    public boolean canSubmitOrders(UUID playerId) {
        return isOwner(playerId) || helperOrderPermissions.getOrDefault(playerId, false);
    }

    /** Permission changes are persisted with the world and keyed by player UUID. */
    public void setHelperOrderPermission(UUID helperId, boolean allowed) {
        if (helperId == null || helperId.equals(ownerId)) {
            return;
        }
        if (allowed && !helperOrderPermissions.containsKey(helperId)
                && helperOrderPermissions.size() >= HelperPermissionCodec.MAX_HELPERS) {
            return;
        }
        boolean changed = allowed
                ? !Boolean.TRUE.equals(helperOrderPermissions.put(helperId, true))
                : helperOrderPermissions.remove(helperId) != null;
        if (changed) {
            setDirty();
        }
    }

    public PlayerMemory getPlayerMemory(UUID playerId) {
        PlayerMemory memory = players.computeIfAbsent(playerId, ignored -> new PlayerMemory());
        memory.setDirtyCallback(this::setDirty);
        return memory;
    }

    public boolean hasCompletedWorldEvent(String eventId) {
        return completedWorldEvents.contains(eventId);
    }

    public boolean markWorldEventCompleted(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            return false;
        }
        boolean changed = completedWorldEvents.add(eventId);
        if (changed) {
            setDirty();
        }
        return changed;
    }

    public boolean hasDeclinedRestock(String categoryId) {
        return declinedRestockCategories.contains(categoryId);
    }

    public void setRestockDeclined(String categoryId, boolean declined) {
        if (categoryId == null || categoryId.isBlank()) {
            return;
        }
        boolean changed = declined
                ? declinedRestockCategories.add(categoryId)
                : declinedRestockCategories.remove(categoryId);
        if (changed) {
            setDirty();
        }
    }

    public static Map<String, Integer> defaultResourceThresholds() {
        return Map.of(
                "food", 15,
                "wood", 15,
                "stone", 15,
                "metals", 15,
                "rare", 15,
                "plants", 15,
                "fuel", 15
        );
    }

    public int getResourceThreshold(String categoryId) {
        return resourceThresholds.getOrDefault(categoryId, defaultResourceThresholds().getOrDefault(categoryId, 0));
    }

    public boolean setResourceThreshold(String categoryId, int amount) {
        if (categoryId == null || !resourceThresholds.containsKey(categoryId)) {
            return false;
        }
        int safeAmount = ResourceThresholdRules.normalize(amount);
        if (resourceThresholds.get(categoryId) != safeAmount) {
            resourceThresholds.put(categoryId, safeAmount);
            setDirty();
        }
        return true;
    }

    public boolean hasLowResourceAlert(String categoryId) {
        return lowResourceAlerts.contains(categoryId);
    }

    public void setLowResourceAlert(String categoryId, boolean alerted) {
        if (categoryId == null || !resourceThresholds.containsKey(categoryId)) {
            return;
        }
        boolean changed = alerted
                ? lowResourceAlerts.add(categoryId)
                : lowResourceAlerts.remove(categoryId);
        if (changed) {
            setDirty();
        }
    }

    public Set<String> getDeclinedRestockCategories() {
        return Set.copyOf(declinedRestockCategories);
    }

    /**
     * Adds a shared, persistent player order. This records the request only;
     * execution is deliberately left to a real task adapter, never simulated.
     */
    public OrderRecord addOrder(UUID requesterId, String requesterName, String description, long createdAt) {
        if (requesterId == null || description == null) {
            return null;
        }
        String cleanDescription = description.strip();
        if (cleanDescription.isBlank() || cleanDescription.length() > MAX_ORDER_LENGTH) {
            return null;
        }
        long openCount = orders.stream().filter(OrderRecord::isOpen).count();
        if (openCount >= MAX_OPEN_ORDERS) {
            return null;
        }
        if (orders.size() >= MAX_STORED_ORDERS) {
            orders.removeIf(order -> !order.isOpen());
        }
        if (orders.size() >= MAX_STORED_ORDERS || nextOrderId < 1L || nextOrderId == Long.MAX_VALUE) {
            return null;
        }
        long orderId = nextOrderId++;
        OrderRecord order = new OrderRecord(
                orderId,
                requesterId,
                requesterName == null ? "" : requesterName,
                cleanDescription,
                Math.max(0L, createdAt),
                "PENDING",
                null,
                0,
                "",
                0,
                0,
                0L
        );
        orders.add(order);
        setDirty();
        return order;
    }

    /**
     * Checks capacity for a complete recipe-material plan before any part of
     * that plan is inserted. This prevents a nearly-full queue from accepting
     * only the first few ingredients and leaving a misleading partial plan.
     */
    public boolean canAddCreateMaterialOrders(int count) {
        if (count < 1) return false;
        long openCount = createMaterialOrders.stream().filter(CreateMaterialOrder::isOpen).count();
        int retainedCount = createMaterialOrders.size() >= MAX_STORED_ORDERS
                ? (int) openCount : createMaterialOrders.size();
        return openCount + count <= MAX_OPEN_ORDERS
                && retainedCount + count <= MAX_STORED_ORDERS;
    }

    /** Adds a typed, world-persistent request for a real Create-related material. */
    public CreateMaterialOrder addCreateMaterialOrder(UUID requesterId, String requesterName,
                                                       String itemId, int amount, long createdAt) {
        if (requesterId == null || itemId == null || itemId.isBlank()
                || amount < 1 || amount > 100000) return null;
        long openCount = createMaterialOrders.stream().filter(CreateMaterialOrder::isOpen).count();
        if (openCount >= MAX_OPEN_ORDERS) return null;
        if (createMaterialOrders.size() >= MAX_STORED_ORDERS) {
            createMaterialOrders.removeIf(order -> !order.isOpen());
        }
        if (createMaterialOrders.size() >= MAX_STORED_ORDERS) return null;
        if (!OrderRecordRules.isAllocatableId(nextCreateMaterialOrderId)) return null;
        CreateMaterialOrder order = new CreateMaterialOrder(nextCreateMaterialOrderId++, requesterId,
                requesterName == null ? "" : requesterName, itemId, amount,
                Math.max(0L, createdAt), "PENDING");
        createMaterialOrders.add(order);
        setDirty();
        return order;
    }

    public List<CreateMaterialOrder> getCreateMaterialOrders() {
        return List.copyOf(createMaterialOrders);
    }

    /** Stores a concise explanation for a pending order without dirtying the save every tick. */
    public boolean updateCreateMaterialOrderNotice(long orderId, String notice) {
        CreateMaterialOrder order = createMaterialOrders.stream()
                .filter(candidate -> candidate.id() == orderId)
                .findFirst().orElse(null);
        if (order == null || !order.isOpen()) return false;
        String safeNotice = safeCreateOrderNotice(notice);
        if (order.lastNotice.equals(safeNotice)) return false;
        order.lastNotice = safeNotice;
        setDirty();
        return true;
    }

    private static String safeCreateOrderNotice(String notice) {
        if (notice == null || notice.isBlank()) return "";
        String normalized = notice.replaceAll("[\\r\\n\\t]+", " ").trim();
        return normalized.length() <= 120 ? normalized : normalized.substring(0, 119) + "…";
    }

    /** Marks a material order complete only after its items were transferred. */
    public boolean completeCreateMaterialOrder(long orderId) {
        CreateMaterialOrder order = createMaterialOrders.stream()
                .filter(candidate -> candidate.id() == orderId)
                .findFirst().orElse(null);
        if (order == null || !order.isOpen()) return false;
        order.status = "COMPLETED";
        order.lastNotice = "";
        setDirty();
        return true;
    }

    /**
     * Cancels an unstarted Create material request. Only its requester or the
     * world owner may cancel it; an order already being executed cannot be
     * silently withdrawn.
     */
    public boolean cancelCreateMaterialOrder(long orderId, UUID actorId) {
        if (actorId == null) return false;
        CreateMaterialOrder order = createMaterialOrders.stream()
                .filter(candidate -> candidate.id() == orderId)
                .findFirst().orElse(null);
        if (order == null || !order.isOpen()
                || (!isOwner(actorId) && !actorId.equals(order.requesterId()))) {
            return false;
        }
        order.status = "CANCELLED";
        setDirty();
        return true;
    }

    public static final class CreateMaterialOrder {
        private final long id;
        private final UUID requesterId;
        private final String requesterName;
        private final String itemId;
        private final int amount;
        private final long createdAt;
        private String status;
        private String lastNotice = "";

        private CreateMaterialOrder(long id, UUID requesterId, String requesterName,
                                    String itemId, int amount, long createdAt, String status) {
            this.id = Math.max(1L, id);
            this.requesterId = requesterId;
            this.requesterName = requesterName == null ? "" : requesterName;
            this.itemId = itemId;
            this.amount = Math.max(1, Math.min(100000, amount));
            this.createdAt = Math.max(0L, createdAt);
            this.status = OrderRecordRules.normalizeCreateMaterialStatus(status);
        }

        private static CreateMaterialOrder load(CompoundTag tag) {
            UUID requester = UUID.fromString(tag.getString("Requester"));
            String item = tag.getString("Item");
            int amount = tag.getInt("Amount");
            if (item.isBlank() || item.length() > 128 || amount < 1 || amount > 100000)
                throw new IllegalArgumentException("Invalid Create material order");
            long id = tag.getLong("Id");
            if (!OrderRecordRules.isAllocatableId(id)) throw new IllegalArgumentException("Invalid Create material order ID");
            CreateMaterialOrder order = new CreateMaterialOrder(id, requester,
                    tag.getString("RequesterName"), item, amount, tag.getLong("CreatedAt"), tag.getString("Status"));
            order.lastNotice = safeCreateOrderNotice(tag.getString("Notice"));
            return order;
        }

        private CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("Id", id);
            tag.putString("Requester", requesterId.toString());
            tag.putString("RequesterName", requesterName);
            tag.putString("Item", itemId);
            tag.putInt("Amount", amount);
            tag.putLong("CreatedAt", createdAt);
            tag.putString("Status", status);
            tag.putString("Notice", lastNotice);
            return tag;
        }

        public long id() { return id; }
        public UUID requesterId() { return requesterId; }
        public String requesterName() { return requesterName; }
        public String itemId() { return itemId; }
        public int amount() { return amount; }
        public long createdAt() { return createdAt; }
        public String status() { return status; }
        public String lastNotice() { return lastNotice; }
        public String statusLabel() {
            return switch (status) {
                case "CANCELLED" -> "отменён";
                case "COMPLETED" -> "выполнен";
                default -> "ожидает выполнения";
            };
        }
        public boolean isOpen() { return "PENDING".equals(status); }
    }

    /** Checks capacity before a batch of press inputs is spawned in the world. */
    public boolean canAddCreatePressJobs(int count) {
        if (count < 1) return false;
        long openCount = createPressJobs.stream().filter(CreatePressJob::isOpen).count();
        int retainedCount = createPressJobs.size() >= MAX_STORED_ORDERS
                ? (int) openCount : createPressJobs.size();
        return openCount + count <= MAX_OPEN_ORDERS
                && retainedCount + count <= MAX_STORED_ORDERS;
    }

    public CreatePressJob addCreatePressJob(UUID requesterId, String dimensionId,
                                            int pressX, int pressY, int pressZ,
                                            UUID inputEntityId, String inputItemId,
                                            String expectedOutputId, int amount,
                                            int outputCountPerInput, long createdAt) {
        if (expectedOutputId == null || outputCountPerInput < 1 || outputCountPerInput > 64) return null;
        return addCreatePressJob(requesterId, dimensionId, pressX, pressY, pressZ, inputEntityId,
                inputItemId, expectedOutputId, amount, Map.of(expectedOutputId, outputCountPerInput), createdAt);
    }

    public CreatePressJob addCreatePressJob(UUID requesterId, String dimensionId,
                                            int pressX, int pressY, int pressZ,
                                            UUID inputEntityId, String inputItemId,
                                            String primaryOutputId, int amount,
                                            Map<String, Integer> outputsPerInput, long createdAt) {
        Map<String, Integer> normalized = outputsPerInput == null
                ? null : new LinkedHashMap<>(outputsPerInput);
        Map<String, Integer> expected = normalized == null ? null
                : CreateMultiOutputRules.scaleExpected(normalized, amount);
        long totalExpected = expected == null ? Long.MAX_VALUE
                : expected.values().stream().mapToLong(Integer::longValue).sum();
        if (requesterId == null || inputEntityId == null || dimensionId == null
                || ResourceLocation.tryParse(dimensionId) == null
                || inputItemId == null || inputItemId.isBlank() || inputItemId.length() > 128
                || primaryOutputId == null || ResourceLocation.tryParse(primaryOutputId) == null
                || amount < 1 || amount > 64 || normalized == null || normalized.isEmpty()
                || normalized.size() > 9 || !normalized.containsKey(primaryOutputId)
                || normalized.entrySet().stream().anyMatch(entry ->
                entry.getKey() == null || ResourceLocation.tryParse(entry.getKey()) == null
                        || entry.getValue() == null || entry.getValue() < 1 || entry.getValue() > 64)
                || expected == null || totalExpected > 4096L || !canAddCreatePressJobs(1)) return null;
        if (createPressJobs.size() >= MAX_STORED_ORDERS) {
            createPressJobs.removeIf(job -> !job.isOpen());
        }
        if (!OrderRecordRules.isAllocatableId(nextCreatePressJobId)) return null;
        CreatePressJob job = new CreatePressJob(nextCreatePressJobId++, requesterId, dimensionId,
                pressX, pressY, pressZ, inputEntityId, inputItemId, primaryOutputId,
                amount, normalized, Math.max(0L, createdAt), "PENDING");
        createPressJobs.add(job);
        setDirty();
        return job;
    }

    public List<CreatePressJob> getCreatePressJobs() {
        return List.copyOf(createPressJobs);
    }

    public boolean markCreatePressJobStarted(long jobId) {
        CreatePressJob job = findCreatePressJob(jobId);
        if (job == null || !job.isOpen()) return false;
        if (!job.sawRunning) {
            job.sawRunning = true;
            job.status = "STARTED";
            setDirty();
        }
        return true;
    }

    public boolean updateCreatePressJobNotice(long jobId, String notice) {
        CreatePressJob job = findCreatePressJob(jobId);
        if (job == null || !job.isOpen()) return false;
        String safeNotice = safeCreateOrderNotice(notice);
        if (job.lastNotice.equals(safeNotice)) return false;
        job.lastNotice = safeNotice;
        setDirty();
        return true;
    }

    public boolean recordCreatePressOutputCollected(long jobId, int amount) {
        CreatePressJob job = findCreatePressJob(jobId);
        return job != null && recordCreatePressOutputCollected(jobId, job.expectedOutputId(), amount);
    }

    public boolean recordCreatePressOutputCollected(long jobId, String itemId, int amount) {
        CreatePressJob job = findCreatePressJob(jobId);
        if (job == null || !job.isOpen() || !job.recordOutput(itemId, amount)) return false;
        setDirty();
        return true;
    }

    public boolean completeCreatePressJob(long jobId) {
        CreatePressJob job = findCreatePressJob(jobId);
        if (job == null || !job.isOpen() || !job.outputsComplete()) return false;
        job.status = "COMPLETED";
        job.lastNotice = "";
        setDirty();
        return true;
    }

    public boolean flagCreatePressJobNeedsAttention(long jobId, String notice) {
        CreatePressJob job = findCreatePressJob(jobId);
        if (job == null || !job.isOpen()) return false;
        job.status = "NEEDS_ATTENTION";
        job.lastNotice = safeCreateOrderNotice(notice);
        setDirty();
        return true;
    }

    public boolean cancelCreatePressJob(long jobId) {
        CreatePressJob job = findCreatePressJob(jobId);
        if (job == null || !job.isOpen()) return false;
        job.status = "CANCELLED";
        setDirty();
        return true;
    }

    public boolean canAddCreateMixerJobs(int count) {
        if (count < 1) return false;
        long openCount = createMixerJobs.stream().filter(CreateMixerJob::isOpen).count();
        int retainedCount = createMixerJobs.size() >= MAX_STORED_ORDERS
                ? (int) openCount : createMixerJobs.size();
        return openCount + count <= MAX_OPEN_ORDERS
                && retainedCount + count <= MAX_STORED_ORDERS;
    }

    public CreateMixerJob addCreateMixerJob(UUID requesterId, String dimensionId,
                                             int x, int y, int z, String inputItemId,
                                             String outputItemId, int amount,
                                             int outputCountPerInput, long createdAt) {
        if (outputItemId == null || outputCountPerInput < 1 || outputCountPerInput > 64) return null;
        return addCreateMixerJob(requesterId, dimensionId, x, y, z,
                List.of(new CreateMixerIngredient(inputItemId, amount)), outputItemId,
                amount, Map.of(outputItemId, outputCountPerInput), createdAt);
    }

    public CreateMixerJob addCreateMixerJob(UUID requesterId, String dimensionId,
                                             int x, int y, int z, List<CreateMixerIngredient> ingredients,
                                             String outputItemId, int batches,
                                             int outputCountPerInput, long createdAt) {
        if (outputItemId == null || outputCountPerInput < 1 || outputCountPerInput > 64) return null;
        return addCreateMixerJob(requesterId, dimensionId, x, y, z, ingredients, outputItemId,
                batches, Map.of(outputItemId, outputCountPerInput), createdAt);
    }

    public CreateMixerJob addCreateMixerJob(UUID requesterId, String dimensionId,
                                             int x, int y, int z, List<CreateMixerIngredient> ingredients,
                                             String primaryOutputId, int batches,
                                             Map<String, Integer> outputsPerBatch, long createdAt) {
        return addCreateMixerJob(requesterId, dimensionId, x, y, z, ingredients,
                primaryOutputId, batches, outputsPerBatch, "MIXER", createdAt);
    }

    public CreateMixerJob addCreateMixerJob(UUID requesterId, String dimensionId,
                                             int x, int y, int z, List<CreateMixerIngredient> ingredients,
                                             String primaryOutputId, int batches,
                                             Map<String, Integer> outputsPerBatch,
                                             String processorType, long createdAt) {
        Map<String, Integer> normalized = outputsPerBatch == null
                ? null : new LinkedHashMap<>(outputsPerBatch);
        Map<String, Integer> expected = normalized == null ? null
                : CreateMultiOutputRules.scaleExpected(normalized, batches);
        long totalExpected = expected == null ? Long.MAX_VALUE
                : expected.values().stream().mapToLong(Integer::longValue).sum();
        if (requesterId == null || dimensionId == null || ResourceLocation.tryParse(dimensionId) == null
                || ingredients == null || ingredients.isEmpty() || ingredients.size() > 9
                || batches < 1 || batches > 64
                || ingredients.stream().anyMatch(ingredient -> ingredient == null || ingredient.amount() < batches)
                || !("MIXER".equals(processorType) || "COMPACTING".equals(processorType))
                || primaryOutputId == null || ResourceLocation.tryParse(primaryOutputId) == null
                || normalized == null || normalized.isEmpty() || normalized.size() > 9
                || !normalized.containsKey(primaryOutputId)
                || normalized.entrySet().stream().anyMatch(entry ->
                entry.getKey() == null || ResourceLocation.tryParse(entry.getKey()) == null
                        || entry.getValue() == null || entry.getValue() < 1 || entry.getValue() > 64)
                || expected == null || totalExpected > 4096L || !canAddCreateMixerJobs(1)) return null;
        if (createMixerJobs.size() >= MAX_STORED_ORDERS) createMixerJobs.removeIf(job -> !job.isOpen());
        if (!OrderRecordRules.isAllocatableId(nextCreateMixerJobId)) return null;
        CreateMixerJob job = new CreateMixerJob(nextCreateMixerJobId++, requesterId, dimensionId,
                x, y, z, List.copyOf(ingredients), primaryOutputId, batches, normalized,
                processorType, Math.max(0L, createdAt), "PENDING");
        createMixerJobs.add(job);
        setDirty();
        return job;
    }

    public List<CreateMixerJob> getCreateMixerJobs() { return List.copyOf(createMixerJobs); }

    public boolean updateCreateMixerJobAmount(long jobId, int amount) {
        CreateMixerJob job = findCreateMixerJob(jobId);
        if (job == null || !job.isOpen() || !job.canSetAmount(amount)) return false;
        job.amount = amount;
        setDirty();
        return true;
    }

    public boolean cancelCreateMixerJob(long jobId) {
        CreateMixerJob job = findCreateMixerJob(jobId);
        if (job == null || !job.isOpen()) return false;
        job.status = "CANCELLED";
        setDirty();
        return true;
    }

    public boolean markCreateMixerJobRunning(long jobId) {
        CreateMixerJob job = findCreateMixerJob(jobId);
        if (job == null || !job.isOpen()) return false;
        if (!"RUNNING".equals(job.status)) { job.status = "RUNNING"; setDirty(); }
        return true;
    }

    public boolean updateCreateMixerJobNotice(long jobId, String notice) {
        CreateMixerJob job = findCreateMixerJob(jobId);
        if (job == null || !job.isOpen()) return false;
        String safeNotice = safeCreateOrderNotice(notice);
        if (job.lastNotice.equals(safeNotice)) return false;
        job.lastNotice = safeNotice;
        setDirty();
        return true;
    }

    public boolean recordCreateMixerOutputCollected(long jobId, int amount) {
        CreateMixerJob job = findCreateMixerJob(jobId);
        return job != null && recordCreateMixerOutputCollected(jobId, job.outputItemId(), amount);
    }

    public boolean recordCreateMixerOutputCollected(long jobId, String itemId, int amount) {
        CreateMixerJob job = findCreateMixerJob(jobId);
        if (job == null || !job.isOpen() || !job.recordOutput(itemId, amount)) return false;
        setDirty();
        return true;
    }

    public boolean completeCreateMixerJob(long jobId) {
        CreateMixerJob job = findCreateMixerJob(jobId);
        if (job == null || !job.isOpen() || !job.outputsComplete()) return false;
        job.status = "COMPLETED"; job.lastNotice = ""; setDirty(); return true;
    }

    public boolean flagCreateMixerJobNeedsAttention(long jobId, String notice) {
        CreateMixerJob job = findCreateMixerJob(jobId);
        if (job == null || !job.isOpen()) return false;
        job.status = "NEEDS_ATTENTION"; job.lastNotice = safeCreateOrderNotice(notice); setDirty(); return true;
    }

    public boolean canAddCreateMillstoneJobs(int count) {
        if (count < 1) return false;
        long openCount = createMillstoneJobs.stream().filter(CreateMillstoneJob::isOpen).count();
        int retainedCount = createMillstoneJobs.size() >= MAX_STORED_ORDERS
                ? (int) openCount : createMillstoneJobs.size();
        return openCount + count <= MAX_OPEN_ORDERS
                && retainedCount + count <= MAX_STORED_ORDERS;
    }

    public CreateMillstoneJob addCreateMillstoneJob(UUID requesterId, String dimensionId,
                                                     int x, int y, int z, String inputItemId,
                                                     String outputItemId, int amount,
                                                     int outputCountPerInput, long createdAt) {
        if (outputItemId == null || outputCountPerInput < 1 || outputCountPerInput > 64) return null;
        return addCreateMillstoneJob(requesterId, dimensionId, x, y, z, inputItemId,
                outputItemId, amount, Map.of(outputItemId, outputCountPerInput), createdAt);
    }

    /** Registers a millstone job with every guaranteed item output per input. */
    public CreateMillstoneJob addCreateMillstoneJob(UUID requesterId, String dimensionId,
                                                     int x, int y, int z, String inputItemId,
                                                     String primaryOutputItemId, int amount,
                                                     Map<String, Integer> outputsPerInput, long createdAt) {
        Map<String, Integer> normalized = outputsPerInput == null
                ? null : new LinkedHashMap<>(outputsPerInput);
        Map<String, Integer> expected = normalized == null ? null
                : CreateMultiOutputRules.scaleExpected(normalized, amount);
        long totalExpected = expected == null ? Long.MAX_VALUE
                : expected.values().stream().mapToLong(Integer::longValue).sum();
        if (requesterId == null || dimensionId == null || ResourceLocation.tryParse(dimensionId) == null
                || inputItemId == null || ResourceLocation.tryParse(inputItemId) == null
                || primaryOutputItemId == null || ResourceLocation.tryParse(primaryOutputItemId) == null
                || amount < 1 || amount > 64 || normalized == null || normalized.isEmpty()
                || normalized.size() > 9 || !normalized.containsKey(primaryOutputItemId)
                || normalized.entrySet().stream().anyMatch(entry ->
                entry.getKey() == null || ResourceLocation.tryParse(entry.getKey()) == null
                        || entry.getValue() == null || entry.getValue() < 1 || entry.getValue() > 64)
                || expected == null || totalExpected > 4096L
                || !canAddCreateMillstoneJobs(1)) return null;
        if (createMillstoneJobs.size() >= MAX_STORED_ORDERS) {
            createMillstoneJobs.removeIf(job -> !job.isOpen());
        }
        if (!OrderRecordRules.isAllocatableId(nextCreateMillstoneJobId)) return null;
        CreateMillstoneJob job = new CreateMillstoneJob(nextCreateMillstoneJobId++, requesterId,
                dimensionId, x, y, z, inputItemId, primaryOutputItemId, amount,
                normalized, Math.max(0L, createdAt), "PENDING");
        createMillstoneJobs.add(job);
        setDirty();
        return job;
    }

    public List<CreateMillstoneJob> getCreateMillstoneJobs() {
        return List.copyOf(createMillstoneJobs);
    }

    public boolean updateCreateMillstoneJobAmount(long jobId, int amount) {
        CreateMillstoneJob job = findCreateMillstoneJob(jobId);
        if (job == null || !job.isOpen() || !job.canSetAmount(amount)) return false;
        job.amount = amount;
        setDirty();
        return true;
    }

    public boolean cancelCreateMillstoneJob(long jobId) {
        CreateMillstoneJob job = findCreateMillstoneJob(jobId);
        if (job == null || !job.isOpen()) return false;
        job.status = "CANCELLED";
        setDirty();
        return true;
    }

    public boolean markCreateMillstoneJobRunning(long jobId) {
        CreateMillstoneJob job = findCreateMillstoneJob(jobId);
        if (job == null || !job.isOpen()) return false;
        if (!"RUNNING".equals(job.status)) {
            job.status = "RUNNING";
            setDirty();
        }
        return true;
    }

    public boolean updateCreateMillstoneJobNotice(long jobId, String notice) {
        CreateMillstoneJob job = findCreateMillstoneJob(jobId);
        if (job == null || !job.isOpen()) return false;
        String safeNotice = safeCreateOrderNotice(notice);
        if (job.lastNotice.equals(safeNotice)) return false;
        job.lastNotice = safeNotice;
        setDirty();
        return true;
    }

    public boolean recordCreateMillstoneOutputCollected(long jobId, int amount) {
        CreateMillstoneJob job = findCreateMillstoneJob(jobId);
        return job != null && recordCreateMillstoneOutputCollected(jobId, job.outputItemId(), amount);
    }

    public boolean recordCreateMillstoneOutputCollected(long jobId, String itemId, int amount) {
        CreateMillstoneJob job = findCreateMillstoneJob(jobId);
        if (job == null || !job.isOpen() || !job.recordOutput(itemId, amount)) return false;
        setDirty();
        return true;
    }

    public boolean completeCreateMillstoneJob(long jobId) {
        CreateMillstoneJob job = findCreateMillstoneJob(jobId);
        if (job == null || !job.isOpen() || !job.outputsComplete()) return false;
        job.status = "COMPLETED";
        job.lastNotice = "";
        setDirty();
        return true;
    }

    public boolean flagCreateMillstoneJobNeedsAttention(long jobId, String notice) {
        CreateMillstoneJob job = findCreateMillstoneJob(jobId);
        if (job == null || !job.isOpen()) return false;
        job.status = "NEEDS_ATTENTION";
        job.lastNotice = safeCreateOrderNotice(notice);
        setDirty();
        return true;
    }

    public boolean canAddCreateProductionPlans(int count) {
        if (count < 1) return false;
        long openCount = createProductionPlans.stream().filter(CreateProductionPlan::isOpen).count();
        int retainedCount = createProductionPlans.size() >= MAX_STORED_ORDERS
                ? (int) openCount : createProductionPlans.size();
        return openCount + count <= MAX_OPEN_ORDERS
                && retainedCount + count <= MAX_STORED_ORDERS;
    }

    public CreateProductionPlan addCreateProductionPlan(UUID requesterId, String requesterName,
                                                         String recipeId, String outputItemId,
                                                         String inputItemId, int inputAmount,
                                                         int batches, long createdAt) {
        return addCreateProductionPlan(requesterId, requesterName, recipeId, outputItemId,
                inputItemId, inputAmount, batches, "PRESS", createdAt);
    }

    public CreateProductionPlan addCreateProductionPlan(UUID requesterId, String requesterName,
                                                         String recipeId, String outputItemId,
                                                         String inputItemId, int inputAmount,
                                                         int batches, String stationType, long createdAt) {
        return addCreateProductionPlan(requesterId, requesterName, recipeId, outputItemId,
                List.of(new CreateMixerIngredient(inputItemId, inputAmount)), batches, stationType, createdAt);
    }

    public CreateProductionPlan addCreateProductionPlan(UUID requesterId, String requesterName,
                                                         String recipeId, String outputItemId,
                                                         List<CreateMixerIngredient> ingredients,
                                                         int batches, String stationType, long createdAt) {
        if (ingredients == null || ingredients.isEmpty()) return null;
        CreateProductionStage stage;
        try {
            stage = new CreateProductionStage(recipeId, stationType, ingredients, outputItemId, batches);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        return addCreateProductionPlan(requesterId, requesterName, recipeId, outputItemId,
                ingredients, batches, stationType, List.of(stage), createdAt);
    }

    public CreateProductionPlan addCreateProductionPlan(UUID requesterId, String requesterName,
                                                         String recipeId, String outputItemId,
                                                         List<CreateMixerIngredient> legacyIngredients,
                                                         int batches, String stationType,
                                                         List<CreateProductionStage> stages, long createdAt) {
        if (requesterId == null || ResourceLocation.tryParse(recipeId) == null
                || ResourceLocation.tryParse(outputItemId) == null
                || legacyIngredients == null || legacyIngredients.isEmpty() || legacyIngredients.size() > 9
                || legacyIngredients.stream().anyMatch(ingredient -> ingredient == null
                || ingredient.amount() < batches)
                || stages == null || stages.isEmpty() || stages.size() > 32
                || stages.stream().anyMatch(stage -> stage == null)
                || !CreateProductionStageRules.isSupportedPlanStation(stationType)
                || batches < 1 || batches > 64 || !canAddCreateProductionPlans(1)) return null;
        CreateProductionStage finalStage = stages.getLast();
        if (!recipeId.equals(finalStage.recipeId()) || !outputItemId.equals(finalStage.outputItemId())
                || !stationType.equals(finalStage.stationType()) || batches != finalStage.batches()
                || !legacyIngredients.equals(finalStage.ingredients())) return null;
        if (createProductionPlans.size() >= MAX_STORED_ORDERS) {
            createProductionPlans.removeIf(plan -> !plan.isOpen());
        }
        if (!OrderRecordRules.isAllocatableId(nextCreateProductionPlanId)) return null;
        CreateProductionPlan plan = new CreateProductionPlan(nextCreateProductionPlanId++, requesterId,
                requesterName == null ? "" : requesterName, recipeId, outputItemId,
                List.copyOf(legacyIngredients), batches, Math.max(0L, createdAt), stationType, "PENDING",
                List.copyOf(stages));
        createProductionPlans.add(plan);
        setDirty();
        return plan;
    }

    public List<CreateProductionPlan> getCreateProductionPlans() {
        return List.copyOf(createProductionPlans);
    }

    public List<CreateProductionPlan> getOpenCreateProductionPlans() {
        return createProductionPlans.stream().filter(CreateProductionPlan::isOpen).toList();
    }

    public boolean attachCreateMaterialOrderToPlan(long planId, long materialOrderId) {
        CreateProductionPlan plan = findCreateProductionPlan(planId);
        CreateMaterialOrder order = createMaterialOrders.stream()
                .filter(candidate -> candidate.id() == materialOrderId).findFirst().orElse(null);
        boolean matchesIngredient = plan != null && order != null && plan.stages.stream()
                .flatMap(stage -> stage.ingredients().stream())
                .anyMatch(ingredient -> ingredient.itemId().equals(order.itemId()));
        if (plan == null || order == null || !"PENDING".equals(plan.status)
                || !plan.requesterId.equals(order.requesterId()) || !matchesIngredient
                || plan.materialOrderIds.contains(materialOrderId)) return false;
        plan.materialOrderIds.add(materialOrderId);
        if (plan.materialOrderId == 0L) plan.materialOrderId = materialOrderId;
        setDirty();
        return true;
    }

    public boolean markCreateProductionPlanAttempted(long planId, long gameTime) {
        CreateProductionPlan plan = findCreateProductionPlan(planId);
        if (plan == null || !"PENDING".equals(plan.status)) return false;
        long now = Math.max(0L, gameTime);
        if (plan.lastAttemptAt > 0L && now - plan.lastAttemptAt < 20L) return false;
        plan.lastAttemptAt = now;
        setDirty();
        return true;
    }

    public boolean markCreateProductionPlanPressing(long planId, long pressJobId) {
        CreateProductionPlan plan = findCreateProductionPlan(planId);
        if (plan == null || !"PENDING".equals(plan.status) || pressJobId < 1
                || !"PRESS".equals(plan.currentStage().stationType())) return false;
        plan.status = "PRESSING";
        plan.pressJobId = pressJobId;
        plan.lastNotice = "";
        setDirty();
        return true;
    }

    public boolean markCreateProductionPlanMilling(long planId, long millstoneJobId) {
        CreateProductionPlan plan = findCreateProductionPlan(planId);
        if (plan == null || !"PENDING".equals(plan.status) || millstoneJobId < 1
                || !"MILLSTONE".equals(plan.currentStage().stationType())) return false;
        plan.status = "MILLING";
        plan.millstoneJobId = millstoneJobId;
        plan.lastNotice = "";
        setDirty();
        return true;
    }

    public boolean markCreateProductionPlanMixing(long planId, long mixerJobId) {
        CreateProductionPlan plan = findCreateProductionPlan(planId);
        if (plan == null || !"PENDING".equals(plan.status) || mixerJobId < 1
                || !("MIXER".equals(plan.currentStage().stationType())
                || "COMPACTING".equals(plan.currentStage().stationType()))) return false;
        plan.status = "MIXING";
        plan.mixerJobId = mixerJobId;
        plan.lastNotice = "";
        setDirty();
        return true;
    }

    public boolean markCreateProductionPlanSawing(long planId, long sawJobId) {
        CreateProductionPlan plan = findCreateProductionPlan(planId);
        if (plan == null || !"PENDING".equals(plan.status) || sawJobId < 1
                || !"SAW".equals(plan.currentStage().stationType())) return false;
        plan.status = "SAWING";
        plan.sawJobId = sawJobId;
        plan.lastNotice = "";
        setDirty();
        return true;
    }

    public boolean flagCreateProductionPlanNeedsAttention(long planId, String notice) {
        CreateProductionPlan plan = findCreateProductionPlan(planId);
        if (plan == null || !plan.isOpen()) return false;
        plan.status = "NEEDS_ATTENTION";
        plan.lastNotice = safeCreateOrderNotice(notice);
        setDirty();
        return true;
    }

    public boolean updateCreateProductionPlanNotice(long planId, String notice) {
        CreateProductionPlan plan = findCreateProductionPlan(planId);
        if (plan == null || !plan.isOpen()) return false;
        String safeNotice = safeCreateOrderNotice(notice);
        if (plan.lastNotice.equals(safeNotice)) return false;
        plan.lastNotice = safeNotice;
        setDirty();
        return true;
    }

    public long completeCreateProductionPlanForPressJob(long pressJobId) {
        CreatePressJob job = findCreatePressJob(pressJobId);
        CreateProductionPlan plan = createProductionPlans.stream()
                .filter(candidate -> candidate.isOpen() && candidate.pressJobId == pressJobId)
                .findFirst().orElse(null);
        if (plan == null || job == null || !"COMPLETED".equals(job.status())
                || !"PRESSING".equals(plan.status)
                || !"PRESS".equals(plan.currentStage().stationType())
                || !job.requesterId().equals(plan.requesterId)
                || !job.expectedOutputId().equals(plan.currentStage().outputItemId())
                || !job.inputItemId().equals(plan.currentStage().ingredients().getFirst().itemId())
                || job.amount() != plan.currentStage().ingredients().getFirst().amount()
                || job.collectedOutputCount() != job.expectedOutputCount()) return 0L;
        if (!plan.advanceStage()) {
            plan.status = "COMPLETED";
            plan.lastNotice = "";
        }
        setDirty();
        return plan.id();
    }

    public long completeCreateProductionPlanForMillstoneJob(long millstoneJobId) {
        CreateMillstoneJob job = findCreateMillstoneJob(millstoneJobId);
        CreateProductionPlan plan = createProductionPlans.stream()
                .filter(candidate -> candidate.isOpen() && candidate.millstoneJobId == millstoneJobId)
                .findFirst().orElse(null);
        if (plan == null || job == null || !"COMPLETED".equals(job.status())
                || !"MILLING".equals(plan.status)
                || !"MILLSTONE".equals(plan.currentStage().stationType())
                || !job.requesterId().equals(plan.requesterId)
                || !job.outputItemId().equals(plan.currentStage().outputItemId())
                || !job.inputItemId().equals(plan.currentStage().ingredients().getFirst().itemId())
                || job.amount() != plan.currentStage().ingredients().getFirst().amount()
                || job.collectedOutputCount() != job.expectedOutputCount()) return 0L;
        if (!plan.advanceStage()) {
            plan.status = "COMPLETED";
            plan.lastNotice = "";
        }
        setDirty();
        return plan.id();
    }

    public long completeCreateProductionPlanForMixerJob(long mixerJobId) {
        CreateMixerJob job = findCreateMixerJob(mixerJobId);
        CreateProductionPlan plan = createProductionPlans.stream()
                .filter(candidate -> candidate.isOpen() && candidate.mixerJobId == mixerJobId)
                .findFirst().orElse(null);
        if (plan == null || job == null || !"COMPLETED".equals(job.status())
                || !"MIXING".equals(plan.status)
                || !job.processorType().equals(plan.currentStage().stationType())
                || !job.requesterId().equals(plan.requesterId)
                || !job.outputItemId().equals(plan.currentStage().outputItemId())
                || job.amount() != plan.currentStage().batches()
                || !job.ingredients().equals(plan.currentStage().ingredients())
                || !job.outputsComplete()) return 0L;
        if (!plan.advanceStage()) {
            plan.status = "COMPLETED";
            plan.lastNotice = "";
        }
        setDirty();
        return plan.id();
    }

    public long completeCreateProductionPlanForSawJob(long sawJobId) {
        CreateSawJob job = findCreateSawJob(sawJobId);
        CreateProductionPlan plan = createProductionPlans.stream()
                .filter(candidate -> candidate.isOpen() && candidate.sawJobId == sawJobId)
                .findFirst().orElse(null);
        if (plan == null || job == null || !"COMPLETED".equals(job.status())
                || !"SAWING".equals(plan.status)
                || !"SAW".equals(plan.currentStage().stationType())
                || !job.requesterId().equals(plan.requesterId)
                || !job.recipeId().equals(plan.currentStage().recipeId())
                || !job.inputItemId().equals(plan.currentStage().ingredients().getFirst().itemId())
                || job.amount() != plan.currentStage().ingredients().getFirst().amount()
                || !job.expectedOutputs().containsKey(plan.currentStage().outputItemId())
                || !job.outputsComplete()) return 0L;
        if (!plan.advanceStage()) {
            plan.status = "COMPLETED";
            plan.lastNotice = "";
        }
        setDirty();
        return plan.id();
    }

    public boolean markCreateProductionPlanDeploying(long planId, long deployerJobId) {
        CreateProductionPlan plan = findCreateProductionPlan(planId);
        if (plan == null || !"PENDING".equals(plan.status) || deployerJobId < 1
                || !"DEPLOYER".equals(plan.currentStage().stationType())) return false;
        plan.status = "DEPLOYING";
        plan.deployerJobId = deployerJobId;
        plan.lastNotice = "";
        setDirty();
        return true;
    }

    public long completeCreateProductionPlanForDeployerJob(long deployerJobId) {
        CreateDeployerJob job = findCreateDeployerJob(deployerJobId);
        CreateProductionPlan plan = createProductionPlans.stream()
                .filter(candidate -> candidate.isOpen() && candidate.deployerJobId == deployerJobId)
                .findFirst().orElse(null);
        if (plan == null || job == null || !"COMPLETED".equals(job.status())
                || !"DEPLOYING".equals(plan.status)
                || !"DEPLOYER".equals(plan.currentStage().stationType())
                || !job.requesterId().equals(plan.requesterId)
                || !job.recipeId().equals(plan.currentStage().recipeId())
                || !job.inputItemId().equals(plan.currentStage().ingredients().getFirst().itemId())
                || job.amount() != plan.currentStage().ingredients().getFirst().amount()
                || !job.expectedOutputs().containsKey(plan.currentStage().outputItemId())
                || !job.outputsComplete()) return 0L;
        if (!plan.advanceStage()) {
            plan.status = "COMPLETED";
            plan.lastNotice = "";
        }
        setDirty();
        return plan.id();
    }

    public boolean flagCreateProductionPlanForDeployerJob(long deployerJobId, String notice) {
        CreateProductionPlan plan = createProductionPlans.stream()
                .filter(candidate -> candidate.isOpen() && candidate.deployerJobId == deployerJobId)
                .findFirst().orElse(null);
        if (plan == null) return false;
        plan.status = "NEEDS_ATTENTION";
        plan.lastNotice = safeCreateOrderNotice(notice);
        setDirty();
        return true;
    }

    public boolean flagCreateProductionPlanForSawJob(long sawJobId, String notice) {
        CreateProductionPlan plan = createProductionPlans.stream()
                .filter(candidate -> candidate.isOpen() && candidate.sawJobId == sawJobId)
                .findFirst().orElse(null);
        if (plan == null) return false;
        plan.status = "NEEDS_ATTENTION";
        plan.lastNotice = safeCreateOrderNotice(notice);
        setDirty();
        return true;
    }

    public boolean flagCreateProductionPlanForMixerJob(long mixerJobId, String notice) {
        CreateProductionPlan plan = createProductionPlans.stream()
                .filter(candidate -> candidate.isOpen() && candidate.mixerJobId == mixerJobId)
                .findFirst().orElse(null);
        if (plan == null) return false;
        plan.status = "NEEDS_ATTENTION"; plan.lastNotice = safeCreateOrderNotice(notice); setDirty(); return true;
    }

    public boolean flagCreateProductionPlanForMillstoneJob(long millstoneJobId, String notice) {
        CreateProductionPlan plan = createProductionPlans.stream()
                .filter(candidate -> candidate.isOpen() && candidate.millstoneJobId == millstoneJobId)
                .findFirst().orElse(null);
        if (plan == null) return false;
        plan.status = "NEEDS_ATTENTION";
        plan.lastNotice = safeCreateOrderNotice(notice);
        setDirty();
        return true;
    }

    public boolean flagCreateProductionPlanForPressJob(long pressJobId, String notice) {
        CreateProductionPlan plan = createProductionPlans.stream()
                .filter(candidate -> candidate.isOpen() && candidate.pressJobId == pressJobId)
                .findFirst().orElse(null);
        if (plan == null) return false;
        plan.status = "NEEDS_ATTENTION";
        plan.lastNotice = safeCreateOrderNotice(notice);
        setDirty();
        return true;
    }

    public boolean cancelCreateProductionPlan(long planId, UUID actorId) {
        if (actorId == null) return false;
        CreateProductionPlan plan = findCreateProductionPlan(planId);
        if (plan == null || !"PENDING".equals(plan.status)
                || (!plan.requesterId.equals(actorId) && !isOwner(actorId))) return false;
        for (long orderId : plan.materialOrderIds) cancelCreateMaterialOrder(orderId, actorId);
        if (plan.materialOrderId > 0 && !plan.materialOrderIds.contains(plan.materialOrderId))
            cancelCreateMaterialOrder(plan.materialOrderId, actorId);
        plan.status = "CANCELLED";
        setDirty();
        return true;
    }

    public boolean canAddCreateDeployerJobs(int count) {
        if (count < 1) return false;
        long openCount = createDeployerJobs.stream().filter(CreateDeployerJob::isOpen).count();
        int retainedCount = createDeployerJobs.size() >= MAX_STORED_ORDERS
                ? (int) openCount : createDeployerJobs.size();
        return openCount + count <= MAX_OPEN_ORDERS
                && retainedCount + count <= MAX_STORED_ORDERS;
    }

    public CreateDeployerJob addCreateDeployerJob(
            UUID requesterId, String dimensionId, int x, int y, int z,
            String inputItemId, int amount, String recipeId,
            Map<String, Integer> outputsPerInput, long createdAt
    ) {
        Map<String, Integer> normalized = outputsPerInput == null
                ? null : new LinkedHashMap<>(outputsPerInput);
        Map<String, Integer> expected = normalized == null ? null
                : CreateMultiOutputRules.scaleExpected(normalized, amount);
        long totalExpected = expected == null ? Long.MAX_VALUE
                : expected.values().stream().mapToLong(Integer::longValue).sum();
        if (requesterId == null || dimensionId == null || ResourceLocation.tryParse(dimensionId) == null
                || inputItemId == null || ResourceLocation.tryParse(inputItemId) == null
                || recipeId == null || ResourceLocation.tryParse(recipeId) == null
                || amount < 1 || amount > 64 || normalized == null || normalized.isEmpty()
                || normalized.size() > 9 || normalized.entrySet().stream().anyMatch(entry ->
                entry.getKey() == null || ResourceLocation.tryParse(entry.getKey()) == null
                        || entry.getValue() == null || entry.getValue() < 1 || entry.getValue() > 64)
                || expected == null || totalExpected > 4096L || !canAddCreateDeployerJobs(1)) return null;
        if (createDeployerJobs.size() >= MAX_STORED_ORDERS)
            createDeployerJobs.removeIf(job -> !job.isOpen());
        if (!OrderRecordRules.isAllocatableId(nextCreateDeployerJobId)) return null;
        CreateDeployerJob job = new CreateDeployerJob(nextCreateDeployerJobId++, requesterId,
                dimensionId, x, y, z, inputItemId, amount, recipeId, normalized,
                Math.max(0L, createdAt), "PENDING");
        createDeployerJobs.add(job);
        setDirty();
        return job;
    }

    public List<CreateDeployerJob> getCreateDeployerJobs() {
        return List.copyOf(createDeployerJobs);
    }

    public boolean markCreateDeployerJobRunning(long jobId) {
        CreateDeployerJob job = findCreateDeployerJob(jobId);
        if (job == null || !job.isOpen()) return false;
        if (!"RUNNING".equals(job.status)) {
            job.status = "RUNNING";
            setDirty();
        }
        return true;
    }

    public boolean recordCreateDeployerOutputCollected(long jobId, String itemId, int amount) {
        CreateDeployerJob job = findCreateDeployerJob(jobId);
        if (job == null || !job.isOpen() || !job.recordOutput(itemId, amount)) return false;
        setDirty();
        return true;
    }

    public boolean completeCreateDeployerJob(long jobId) {
        CreateDeployerJob job = findCreateDeployerJob(jobId);
        if (job == null || !job.isOpen() || !job.outputsComplete()) return false;
        job.status = "COMPLETED";
        job.lastNotice = "";
        setDirty();
        return true;
    }

    public boolean updateCreateDeployerJobNotice(long jobId, String notice) {
        CreateDeployerJob job = findCreateDeployerJob(jobId);
        if (job == null || !job.isOpen()) return false;
        String safeNotice = safeCreateOrderNotice(notice);
        if (job.lastNotice.equals(safeNotice)) return false;
        job.lastNotice = safeNotice;
        setDirty();
        return true;
    }

    public boolean flagCreateDeployerJobNeedsAttention(long jobId, String notice) {
        CreateDeployerJob job = findCreateDeployerJob(jobId);
        if (job == null || !job.isOpen()) return false;
        job.status = "NEEDS_ATTENTION";
        job.lastNotice = safeCreateOrderNotice(notice);
        setDirty();
        return true;
    }

    public boolean cancelCreateDeployerJob(long jobId) {
        CreateDeployerJob job = findCreateDeployerJob(jobId);
        if (job == null || !job.isOpen()) return false;
        job.status = "CANCELLED";
        setDirty();
        return true;
    }

    private CreateDeployerJob findCreateDeployerJob(long jobId) {
        return createDeployerJobs.stream().filter(job -> job.id() == jobId).findFirst().orElse(null);
    }

    public boolean canAddCreateSawJobs(int count) {
        if (count < 1) return false;
        long openCount = createSawJobs.stream().filter(CreateSawJob::isOpen).count();
        int retainedCount = createSawJobs.size() >= MAX_STORED_ORDERS
                ? (int) openCount : createSawJobs.size();
        return openCount + count <= MAX_OPEN_ORDERS
                && retainedCount + count <= MAX_STORED_ORDERS;
    }

    public CreateSawJob addCreateSawJob(UUID requesterId, String dimensionId,
                                        int x, int y, int z, String inputItemId,
                                        int amount, String recipeId, long createdAt) {
        if (requesterId == null || dimensionId == null || ResourceLocation.tryParse(dimensionId) == null
                || inputItemId == null || ResourceLocation.tryParse(inputItemId) == null
                || recipeId == null || ResourceLocation.tryParse(recipeId) == null
                || amount < 1 || amount > 64 || !canAddCreateSawJobs(1)) return null;
        if (createSawJobs.size() >= MAX_STORED_ORDERS) createSawJobs.removeIf(job -> !job.isOpen());
        if (!OrderRecordRules.isAllocatableId(nextCreateSawJobId)) return null;
        CreateSawJob job = new CreateSawJob(nextCreateSawJobId++, requesterId, dimensionId,
                x, y, z, inputItemId, amount, recipeId, Math.max(0L, createdAt), "PENDING");
        createSawJobs.add(job);
        setDirty();
        return job;
    }

    public List<CreateSawJob> getCreateSawJobs() {
        return List.copyOf(createSawJobs);
    }

    public boolean markCreateSawJobRunning(long jobId) {
        CreateSawJob job = findCreateSawJob(jobId);
        if (job == null || !job.isOpen()) return false;
        if (!"RUNNING".equals(job.status)) {
            job.status = "RUNNING";
            setDirty();
        }
        return true;
    }

    public boolean setCreateSawExpectedOutputs(long jobId, Map<String, Integer> outputs) {
        CreateSawJob job = findCreateSawJob(jobId);
        if (job == null || !job.isOpen() || outputs == null || outputs.isEmpty()
                || outputs.size() > 31) return false;
        Map<String, Integer> normalized = new LinkedHashMap<>(outputs);
        long total = 0L;
        for (Map.Entry<String, Integer> entry : normalized.entrySet()) {
            if (entry.getKey() == null || ResourceLocation.tryParse(entry.getKey()) == null
                    || entry.getValue() == null || entry.getValue() < 1) return false;
            total += entry.getValue();
            if (total > 4096L) return false;
        }
        if (!job.expectedOutputs.isEmpty()) return job.expectedOutputs.equals(normalized);
        if (!job.collectedOutputs.isEmpty()) return false;
        job.expectedOutputs.putAll(normalized);
        setDirty();
        return true;
    }

    public boolean recordCreateSawOutputCollected(long jobId, String itemId, int amount) {
        CreateSawJob job = findCreateSawJob(jobId);
        if (job == null || !job.isOpen() || itemId == null || amount < 1
                || job.expectedOutputs.isEmpty()) return false;
        Map<String, Integer> updated = CreateMultiOutputRules.addObserved(job.collectedOutputs, itemId, amount);
        if (updated == null || !CreateMultiOutputRules.isWithinExpected(job.expectedOutputs, updated)) return false;
        job.collectedOutputs.clear();
        job.collectedOutputs.putAll(updated);
        setDirty();
        return true;
    }

    public boolean completeCreateSawJob(long jobId) {
        CreateSawJob job = findCreateSawJob(jobId);
        if (job == null || !job.isOpen() || !job.outputsComplete()) return false;
        job.status = "COMPLETED";
        job.lastNotice = "";
        setDirty();
        return true;
    }

    public boolean updateCreateSawJobNotice(long jobId, String notice) {
        CreateSawJob job = findCreateSawJob(jobId);
        if (job == null || !job.isOpen()) return false;
        String safeNotice = safeCreateOrderNotice(notice);
        if (job.lastNotice.equals(safeNotice)) return false;
        job.lastNotice = safeNotice;
        setDirty();
        return true;
    }

    public boolean flagCreateSawJobNeedsAttention(long jobId, String notice) {
        CreateSawJob job = findCreateSawJob(jobId);
        if (job == null || !job.isOpen()) return false;
        job.status = "NEEDS_ATTENTION";
        job.lastNotice = safeCreateOrderNotice(notice);
        setDirty();
        return true;
    }

    public boolean cancelCreateSawJob(long jobId) {
        CreateSawJob job = findCreateSawJob(jobId);
        if (job == null || !job.isOpen()) return false;
        job.status = "CANCELLED";
        setDirty();
        return true;
    }

    private CreateSawJob findCreateSawJob(long jobId) {
        return createSawJobs.stream().filter(job -> job.id() == jobId).findFirst().orElse(null);
    }

    private CreateMixerJob findCreateMixerJob(long jobId) {
        return createMixerJobs.stream().filter(job -> job.id() == jobId).findFirst().orElse(null);
    }

    private CreateMillstoneJob findCreateMillstoneJob(long jobId) {
        return createMillstoneJobs.stream().filter(job -> job.id() == jobId).findFirst().orElse(null);
    }

    private CreateProductionPlan findCreateProductionPlan(long planId) {
        return createProductionPlans.stream().filter(plan -> plan.id() == planId).findFirst().orElse(null);
    }

    private CreatePressJob findCreatePressJob(long jobId) {
        return createPressJobs.stream().filter(job -> job.id() == jobId).findFirst().orElse(null);
    }

    public static final class CreatePressJob {
        private final long id;
        private final UUID requesterId;
        private final String dimensionId;
        private final int pressX;
        private final int pressY;
        private final int pressZ;
        private final UUID inputEntityId;
        private final String inputItemId;
        private final String expectedOutputId;
        private final Map<String, Integer> outputsPerInput;
        private final Map<String, Integer> collectedOutputs = new LinkedHashMap<>();
        private final int amount;
        private final int outputCountPerInput;
        private final long createdAt;
        private String status;
        private boolean sawRunning;
        private String lastNotice = "";

        private CreatePressJob(long id, UUID requesterId, String dimensionId,
                               int pressX, int pressY, int pressZ, UUID inputEntityId,
                               String inputItemId, String expectedOutputId, int amount,
                               int outputCountPerInput, long createdAt, String status) {
            this(id, requesterId, dimensionId, pressX, pressY, pressZ, inputEntityId,
                    inputItemId, expectedOutputId, amount, Map.of(expectedOutputId, outputCountPerInput),
                    createdAt, status);
        }

        private CreatePressJob(long id, UUID requesterId, String dimensionId,
                               int pressX, int pressY, int pressZ, UUID inputEntityId,
                               String inputItemId, String expectedOutputId, int amount,
                               Map<String, Integer> outputsPerInput, long createdAt, String status) {
            this.id = Math.max(1L, id);
            this.requesterId = requesterId;
            this.dimensionId = dimensionId;
            this.pressX = pressX;
            this.pressY = pressY;
            this.pressZ = pressZ;
            this.inputEntityId = inputEntityId;
            this.inputItemId = inputItemId;
            this.expectedOutputId = expectedOutputId;
            this.outputsPerInput = Map.copyOf(outputsPerInput);
            this.amount = Math.max(1, Math.min(64, amount));
            this.outputCountPerInput = this.outputsPerInput.getOrDefault(expectedOutputId, 0);
            this.createdAt = Math.max(0L, createdAt);
            this.status = OrderRecordRules.normalizeCreatePressStatus(status);
        }

        private static CreatePressJob load(CompoundTag tag) {
            UUID requester = UUID.fromString(tag.getString("Requester"));
            UUID inputEntity = UUID.fromString(tag.getString("InputEntity"));
            String dimension = tag.getString("Dimension");
            String input = tag.getString("InputItem");
            String output = tag.getString("ExpectedOutput");
            int amount = tag.getInt("Amount");
            int outputCountPerInput = tag.getInt("OutputCountPerInput");
            Map<String, Integer> outputsPerInput = new LinkedHashMap<>();
            ListTag outputsTag = tag.getList("OutputsPerInput", Tag.TAG_COMPOUND);
            for (int i = 0; i < outputsTag.size() && outputsPerInput.size() < 9; i++) {
                CompoundTag entry = outputsTag.getCompound(i);
                outputsPerInput.put(entry.getString("Item"), entry.getInt("Amount"));
            }
            // Migrate saved jobs created before per-item output accounting.
            if (outputsPerInput.isEmpty()) outputsPerInput.put(output, outputCountPerInput);
            Map<String, Integer> expected = CreateMultiOutputRules.scaleExpected(outputsPerInput, amount);
            long totalExpected = expected == null ? Long.MAX_VALUE
                    : expected.values().stream().mapToLong(Integer::longValue).sum();
            if (ResourceLocation.tryParse(dimension) == null || input.isBlank() || input.length() > 128
                    || output.isBlank() || output.length() > 128 || amount < 1 || amount > 64
                    || outputsPerInput.isEmpty() || outputsPerInput.size() > 9
                    || !outputsPerInput.containsKey(output)
                    || outputsPerInput.entrySet().stream().anyMatch(entry ->
                    entry.getKey().isBlank() || ResourceLocation.tryParse(entry.getKey()) == null
                            || entry.getValue() < 1 || entry.getValue() > 64)
                    || expected == null || totalExpected > 4096L) {
                throw new IllegalArgumentException("Invalid Create press job");
            }
            long id = tag.getLong("Id");
            if (!OrderRecordRules.isAllocatableId(id)) throw new IllegalArgumentException("Invalid Create press job ID");
            CreatePressJob job = new CreatePressJob(id, requester, dimension,
                    tag.getInt("PressX"), tag.getInt("PressY"), tag.getInt("PressZ"),
                    inputEntity, input, output, amount, outputsPerInput,
                    tag.getLong("CreatedAt"), tag.getString("Status"));
            job.sawRunning = tag.getBoolean("SawRunning") || "STARTED".equals(job.status);
            ListTag collectedTag = tag.getList("CollectedOutputs", Tag.TAG_COMPOUND);
            for (int i = 0; i < collectedTag.size() && job.collectedOutputs.size() < 9; i++) {
                CompoundTag entry = collectedTag.getCompound(i);
                job.collectedOutputs.put(entry.getString("Item"), entry.getInt("Amount"));
            }
            if (job.collectedOutputs.isEmpty() && tag.getInt("CollectedOutputCount") > 0) {
                job.collectedOutputs.put(output, tag.getInt("CollectedOutputCount"));
            }
            if (!CreateMultiOutputRules.isWithinExpected(job.expectedOutputs(), job.collectedOutputs)) {
                throw new IllegalArgumentException("Invalid collected Create press outputs");
            }
            job.lastNotice = safeCreateOrderNotice(tag.getString("Notice"));
            return job;
        }

        private CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("Id", id);
            tag.putString("Requester", requesterId.toString());
            tag.putString("Dimension", dimensionId);
            tag.putInt("PressX", pressX);
            tag.putInt("PressY", pressY);
            tag.putInt("PressZ", pressZ);
            tag.putString("InputEntity", inputEntityId.toString());
            tag.putString("InputItem", inputItemId);
            tag.putString("ExpectedOutput", expectedOutputId);
            tag.putInt("Amount", amount);
            tag.putInt("OutputCountPerInput", outputCountPerInput);
            ListTag outputsTag = new ListTag();
            outputsPerInput.forEach((item, count) -> {
                CompoundTag entry = new CompoundTag();
                entry.putString("Item", item);
                entry.putInt("Amount", count);
                outputsTag.add(entry);
            });
            tag.put("OutputsPerInput", outputsTag);
            ListTag collectedTag = new ListTag();
            collectedOutputs.forEach((item, count) -> {
                CompoundTag entry = new CompoundTag();
                entry.putString("Item", item);
                entry.putInt("Amount", count);
                collectedTag.add(entry);
            });
            tag.put("CollectedOutputs", collectedTag);
            tag.putLong("CreatedAt", createdAt);
            tag.putString("Status", status);
            tag.putBoolean("SawRunning", sawRunning);
            tag.putInt("CollectedOutputCount", collectedOutputCount());
            tag.putString("Notice", lastNotice);
            return tag;
        }

        private boolean recordOutput(String itemId, int count) {
            if (itemId == null || count < 1) return false;
            Map<String, Integer> updated = CreateMultiOutputRules.addObserved(collectedOutputs, itemId, count);
            if (updated == null || !CreateMultiOutputRules.isWithinExpected(expectedOutputs(), updated)) return false;
            collectedOutputs.clear();
            collectedOutputs.putAll(updated);
            return true;
        }

        public long id() { return id; }
        public UUID requesterId() { return requesterId; }
        public String dimensionId() { return dimensionId; }
        public int pressX() { return pressX; }
        public int pressY() { return pressY; }
        public int pressZ() { return pressZ; }
        public UUID inputEntityId() { return inputEntityId; }
        public String inputItemId() { return inputItemId; }
        public String expectedOutputId() { return expectedOutputId; }
        public int amount() { return amount; }
        public int outputCountPerInput() { return outputCountPerInput; }
        public int expectedOutputCount() { return amount * outputCountPerInput; }
        public int expectedOutputTotalCount() {
            return expectedOutputs().values().stream().mapToInt(Integer::intValue).sum();
        }
        public int collectedOutputCount() {
            return collectedOutputs.values().stream().mapToInt(Integer::intValue).sum();
        }
        public Map<String, Integer> expectedOutputs() {
            return CreateMultiOutputRules.scaleExpected(outputsPerInput, amount);
        }
        public Map<String, Integer> collectedOutputs() { return Map.copyOf(collectedOutputs); }
        public boolean outputsComplete() {
            return CreateMultiOutputRules.isComplete(expectedOutputs(), collectedOutputs);
        }
        public long createdAt() { return createdAt; }
        public String status() { return status; }
        public boolean sawRunning() { return sawRunning; }
        public String lastNotice() { return lastNotice; }
        public boolean isOpen() { return "PENDING".equals(status) || "STARTED".equals(status); }
    }

    public record CreateMixerIngredient(String itemId, int amount) {
        public CreateMixerIngredient {
            if (ResourceLocation.tryParse(itemId) == null || amount < 1 || amount > 64)
                throw new IllegalArgumentException("Invalid Create mixer ingredient");
        }
    }

    /** One persisted operation in a multi-machine Create production chain. */
    public record CreateProductionStage(String recipeId, String stationType,
                                        List<CreateMixerIngredient> ingredients,
                                        String outputItemId, int batches) {
        public CreateProductionStage {
            if (ResourceLocation.tryParse(recipeId) == null
                    || ResourceLocation.tryParse(outputItemId) == null
                    || ingredients == null
                    || !CreateProductionStageRules.isValid(stationType,
                    ingredients.stream().map(ingredient -> ingredient == null ? null : ingredient.amount()).toList(),
                    batches)) {
                throw new IllegalArgumentException("Invalid Create production stage");
            }
            ingredients = List.copyOf(ingredients);
        }
    }

    public static final class CreateMixerJob {
        private final long id;
        private final UUID requesterId;
        private final String dimensionId;
        private final int x, y, z;
        private final String inputItemId;
        private final List<CreateMixerIngredient> ingredients;
        private final String outputItemId;
        private final String processorType;
        private final Map<String, Integer> outputsPerBatch;
        private final Map<String, Integer> collectedOutputs = new LinkedHashMap<>();
        private int amount;
        private final int outputCountPerInput;
        private final long createdAt;
        private String status;
        private String lastNotice = "";

        private CreateMixerJob(long id, UUID requesterId, String dimensionId, int x, int y, int z,
                               String inputItemId, String outputItemId, int amount,
                               int outputCountPerInput, long createdAt, String status) {
            this(id, requesterId, dimensionId, x, y, z,
                    List.of(new CreateMixerIngredient(inputItemId, amount)), outputItemId,
                    amount, Map.of(outputItemId, outputCountPerInput), "MIXER", createdAt, status);
        }

        private CreateMixerJob(long id, UUID requesterId, String dimensionId, int x, int y, int z,
                               List<CreateMixerIngredient> ingredients, String outputItemId, int batches,
                               Map<String, Integer> outputsPerBatch, String processorType,
                               long createdAt, String status) {
            this.id = Math.max(1L, id);
            this.requesterId = requesterId;
            this.dimensionId = dimensionId;
            this.x = x; this.y = y; this.z = z;
            this.ingredients = List.copyOf(ingredients);
            this.inputItemId = this.ingredients.getFirst().itemId();
            this.outputItemId = outputItemId;
            this.processorType = "COMPACTING".equals(processorType) ? "COMPACTING" : "MIXER";
            this.outputsPerBatch = Map.copyOf(outputsPerBatch);
            this.amount = Math.max(1, Math.min(64, batches));
            this.outputCountPerInput = this.outputsPerBatch.getOrDefault(outputItemId, 0);
            this.createdAt = Math.max(0L, createdAt);
            this.status = OrderRecordRules.normalizeCreateProcessingStatus(status);
        }

        private static CreateMixerJob load(CompoundTag tag) {
            UUID requester = UUID.fromString(tag.getString("Requester"));
            String dimension = tag.getString("Dimension"), output = tag.getString("OutputItem");
            int amount = tag.getInt("Amount"), outputCount = tag.getInt("OutputCountPerInput");
            String processorType = tag.contains("ProcessorType", Tag.TAG_STRING)
                    ? tag.getString("ProcessorType") : "MIXER";
            if (!("MIXER".equals(processorType) || "COMPACTING".equals(processorType)))
                throw new IllegalArgumentException("Invalid Create Basin processor type");
            List<CreateMixerIngredient> ingredients = new ArrayList<>();
            ListTag ingredientList = tag.getList("Ingredients", Tag.TAG_COMPOUND);
            for (int i = 0; i < ingredientList.size() && ingredients.size() < 9; i++) {
                CompoundTag ingredient = ingredientList.getCompound(i);
                ingredients.add(new CreateMixerIngredient(ingredient.getString("Item"), ingredient.getInt("Amount")));
            }
            // Older worlds stored only InputItem/Amount. Preserve those active jobs.
            if (ingredients.isEmpty()) ingredients.add(new CreateMixerIngredient(tag.getString("InputItem"), amount));
            Map<String, Integer> outputsPerBatch = new LinkedHashMap<>();
            ListTag outputsTag = tag.getList("OutputsPerBatch", Tag.TAG_COMPOUND);
            for (int i = 0; i < outputsTag.size() && outputsPerBatch.size() < 9; i++) {
                CompoundTag entry = outputsTag.getCompound(i);
                outputsPerBatch.put(entry.getString("Item"), entry.getInt("Amount"));
            }
            if (outputsPerBatch.isEmpty()) outputsPerBatch.put(output, outputCount);
            Map<String, Integer> expected = CreateMultiOutputRules.scaleExpected(outputsPerBatch, amount);
            long totalExpected = expected == null ? Long.MAX_VALUE
                    : expected.values().stream().mapToLong(Integer::longValue).sum();
            if (ResourceLocation.tryParse(dimension) == null || ResourceLocation.tryParse(output) == null
                    || amount < 1 || amount > 64 || ingredients.size() > 9
                    || ingredients.stream().anyMatch(ingredient -> ingredient.amount() < amount)
                    || outputsPerBatch.isEmpty() || outputsPerBatch.size() > 9
                    || !outputsPerBatch.containsKey(output)
                    || outputsPerBatch.entrySet().stream().anyMatch(entry ->
                    entry.getKey().isBlank() || ResourceLocation.tryParse(entry.getKey()) == null
                            || entry.getValue() < 1 || entry.getValue() > 64)
                    || expected == null || totalExpected > 4096L)
                throw new IllegalArgumentException("Invalid Create mixer job");
            long id = tag.getLong("Id");
            if (!OrderRecordRules.isAllocatableId(id)) throw new IllegalArgumentException("Invalid Create mixer job ID");
            CreateMixerJob job = new CreateMixerJob(id, requester, dimension,
                    tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"), ingredients, output,
                    amount, outputsPerBatch, processorType,
                    tag.getLong("CreatedAt"), tag.getString("Status"));
            ListTag collectedTag = tag.getList("CollectedOutputs", Tag.TAG_COMPOUND);
            for (int i = 0; i < collectedTag.size() && job.collectedOutputs.size() < 9; i++) {
                CompoundTag entry = collectedTag.getCompound(i);
                job.collectedOutputs.put(entry.getString("Item"), entry.getInt("Amount"));
            }
            if (job.collectedOutputs.isEmpty() && tag.getInt("CollectedOutputCount") > 0) {
                job.collectedOutputs.put(output, tag.getInt("CollectedOutputCount"));
            }
            if (!CreateMultiOutputRules.isWithinExpected(job.expectedOutputs(), job.collectedOutputs))
                throw new IllegalArgumentException("Invalid collected Create mixer outputs");
            job.lastNotice = safeCreateOrderNotice(tag.getString("Notice"));
            return job;
        }

        private CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("Id", id); tag.putString("Requester", requesterId.toString());
            tag.putString("Dimension", dimensionId); tag.putInt("X", x); tag.putInt("Y", y); tag.putInt("Z", z);
            tag.putString("InputItem", inputItemId); tag.putString("OutputItem", outputItemId);
            tag.putString("ProcessorType", processorType);
            tag.putInt("Amount", amount); tag.putInt("OutputCountPerInput", outputCountPerInput);
            ListTag ingredientList = new ListTag();
            for (CreateMixerIngredient ingredient : ingredients) {
                CompoundTag entry = new CompoundTag();
                entry.putString("Item", ingredient.itemId());
                entry.putInt("Amount", ingredient.amount());
                ingredientList.add(entry);
            }
            tag.put("Ingredients", ingredientList);
            ListTag outputsTag = new ListTag();
            outputsPerBatch.forEach((item, count) -> {
                CompoundTag entry = new CompoundTag();
                entry.putString("Item", item);
                entry.putInt("Amount", count);
                outputsTag.add(entry);
            });
            tag.put("OutputsPerBatch", outputsTag);
            ListTag collectedTag = new ListTag();
            collectedOutputs.forEach((item, count) -> {
                CompoundTag entry = new CompoundTag();
                entry.putString("Item", item);
                entry.putInt("Amount", count);
                collectedTag.add(entry);
            });
            tag.put("CollectedOutputs", collectedTag);
            tag.putLong("CreatedAt", createdAt); tag.putString("Status", status);
            tag.putInt("CollectedOutputCount", collectedOutputCount()); tag.putString("Notice", lastNotice);
            return tag;
        }

        private boolean canSetAmount(int newAmount) {
            if (newAmount < 1 || newAmount > amount) return false;
            Map<String, Integer> expected = CreateMultiOutputRules.scaleExpected(outputsPerBatch, newAmount);
            return expected != null && CreateMultiOutputRules.isWithinExpected(expected, collectedOutputs);
        }

        private boolean recordOutput(String itemId, int count) {
            if (itemId == null || count < 1) return false;
            Map<String, Integer> updated = CreateMultiOutputRules.addObserved(collectedOutputs, itemId, count);
            if (updated == null || !CreateMultiOutputRules.isWithinExpected(expectedOutputs(), updated)) return false;
            collectedOutputs.clear();
            collectedOutputs.putAll(updated);
            return true;
        }

        public long id() { return id; } public UUID requesterId() { return requesterId; }
        public String dimensionId() { return dimensionId; } public int x() { return x; }
        public int y() { return y; } public int z() { return z; }
        public String inputItemId() { return inputItemId; }
        public List<CreateMixerIngredient> ingredients() { return ingredients; }
        public String outputItemId() { return outputItemId; }
        public String processorType() { return processorType; }
        public int amount() { return amount; } public int outputCountPerInput() { return outputCountPerInput; }
        public int expectedOutputCount() { return amount * outputCountPerInput; }
        public int expectedOutputTotalCount() {
            return expectedOutputs().values().stream().mapToInt(Integer::intValue).sum();
        }
        public int collectedOutputCount() {
            return collectedOutputs.values().stream().mapToInt(Integer::intValue).sum();
        }
        public Map<String, Integer> expectedOutputs() {
            return CreateMultiOutputRules.scaleExpected(outputsPerBatch, amount);
        }
        public Map<String, Integer> collectedOutputs() { return Map.copyOf(collectedOutputs); }
        public boolean outputsComplete() {
            return CreateMultiOutputRules.isComplete(expectedOutputs(), collectedOutputs);
        }
        public long createdAt() { return createdAt; } public String status() { return status; }
        public String lastNotice() { return lastNotice; }
        public boolean isOpen() { return "PENDING".equals(status) || "RUNNING".equals(status); }
    }

    public static final class CreateMillstoneJob {
        private final long id;
        private final UUID requesterId;
        private final String dimensionId;
        private final int x;
        private final int y;
        private final int z;
        private final String inputItemId;
        private final String outputItemId;
        private final Map<String, Integer> outputsPerInput;
        private final Map<String, Integer> collectedOutputs = new LinkedHashMap<>();
        private int amount;
        private final int outputCountPerInput;
        private final long createdAt;
        private String status;
        private String lastNotice = "";

        private CreateMillstoneJob(long id, UUID requesterId, String dimensionId,
                                   int x, int y, int z, String inputItemId, String outputItemId,
                                   int amount, int outputCountPerInput, long createdAt, String status) {
            this(id, requesterId, dimensionId, x, y, z, inputItemId, outputItemId,
                    amount, Map.of(outputItemId, outputCountPerInput), createdAt, status);
        }

        private CreateMillstoneJob(long id, UUID requesterId, String dimensionId,
                                   int x, int y, int z, String inputItemId, String outputItemId,
                                   int amount, Map<String, Integer> outputsPerInput,
                                   long createdAt, String status) {
            this.id = Math.max(1L, id);
            this.requesterId = requesterId;
            this.dimensionId = dimensionId;
            this.x = x; this.y = y; this.z = z;
            this.inputItemId = inputItemId;
            this.outputItemId = outputItemId;
            this.outputsPerInput = Map.copyOf(outputsPerInput);
            this.amount = Math.max(1, Math.min(64, amount));
            this.outputCountPerInput = this.outputsPerInput.getOrDefault(outputItemId, 0);
            this.createdAt = Math.max(0L, createdAt);
            this.status = switch (status) {
                case "RUNNING", "COMPLETED", "NEEDS_ATTENTION", "CANCELLED" -> status;
                default -> "PENDING";
            };
        }

        private static CreateMillstoneJob load(CompoundTag tag) {
            UUID requester = UUID.fromString(tag.getString("Requester"));
            String dimension = tag.getString("Dimension");
            String input = tag.getString("InputItem");
            String output = tag.getString("OutputItem");
            int amount = tag.getInt("Amount");
            int outputCount = tag.getInt("OutputCountPerInput");
            Map<String, Integer> outputsPerInput = new LinkedHashMap<>();
            ListTag outputsTag = tag.getList("OutputsPerInput", Tag.TAG_COMPOUND);
            for (int i = 0; i < outputsTag.size() && outputsPerInput.size() < 9; i++) {
                CompoundTag entry = outputsTag.getCompound(i);
                outputsPerInput.put(entry.getString("Item"), entry.getInt("Amount"));
            }
            // Migrate jobs written before per-item output accounting existed.
            if (outputsPerInput.isEmpty()) outputsPerInput.put(output, outputCount);
            Map<String, Integer> expected = CreateMultiOutputRules.scaleExpected(outputsPerInput, amount);
            long totalExpected = expected == null ? Long.MAX_VALUE
                    : expected.values().stream().mapToLong(Integer::longValue).sum();
            if (ResourceLocation.tryParse(dimension) == null || ResourceLocation.tryParse(input) == null
                    || ResourceLocation.tryParse(output) == null || amount < 1 || amount > 64
                    || outputsPerInput.isEmpty() || outputsPerInput.size() > 9
                    || !outputsPerInput.containsKey(output)
                    || outputsPerInput.entrySet().stream().anyMatch(entry ->
                    ResourceLocation.tryParse(entry.getKey()) == null
                            || entry.getValue() < 1 || entry.getValue() > 64)
                    || expected == null || totalExpected > 4096L) {
                throw new IllegalArgumentException("Invalid Create millstone job");
            }
            long id = tag.getLong("Id");
            if (!OrderRecordRules.isAllocatableId(id)) throw new IllegalArgumentException("Invalid Create millstone job ID");
            CreateMillstoneJob job = new CreateMillstoneJob(id, requester, dimension,
                    tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"), input, output,
                    amount, outputsPerInput, tag.getLong("CreatedAt"), tag.getString("Status"));
            ListTag collectedTag = tag.getList("CollectedOutputs", Tag.TAG_COMPOUND);
            for (int i = 0; i < collectedTag.size() && job.collectedOutputs.size() < 9; i++) {
                CompoundTag entry = collectedTag.getCompound(i);
                job.collectedOutputs.put(entry.getString("Item"), entry.getInt("Amount"));
            }
            // Old worlds only stored the count of the primary output.
            if (job.collectedOutputs.isEmpty() && tag.getInt("CollectedOutputCount") > 0) {
                job.collectedOutputs.put(output, tag.getInt("CollectedOutputCount"));
            }
            if (!CreateMultiOutputRules.isWithinExpected(job.expectedOutputs(), job.collectedOutputs)) {
                throw new IllegalArgumentException("Invalid collected Create millstone outputs");
            }
            job.lastNotice = safeCreateOrderNotice(tag.getString("Notice"));
            return job;
        }

        private CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("Id", id);
            tag.putString("Requester", requesterId.toString());
            tag.putString("Dimension", dimensionId);
            tag.putInt("X", x); tag.putInt("Y", y); tag.putInt("Z", z);
            tag.putString("InputItem", inputItemId);
            tag.putString("OutputItem", outputItemId);
            tag.putInt("Amount", amount);
            tag.putInt("OutputCountPerInput", outputCountPerInput);
            ListTag outputsTag = new ListTag();
            outputsPerInput.forEach((item, count) -> {
                CompoundTag entry = new CompoundTag();
                entry.putString("Item", item);
                entry.putInt("Amount", count);
                outputsTag.add(entry);
            });
            tag.put("OutputsPerInput", outputsTag);
            ListTag collectedTag = new ListTag();
            collectedOutputs.forEach((item, count) -> {
                CompoundTag entry = new CompoundTag();
                entry.putString("Item", item);
                entry.putInt("Amount", count);
                collectedTag.add(entry);
            });
            tag.put("CollectedOutputs", collectedTag);
            tag.putLong("CreatedAt", createdAt);
            tag.putString("Status", status);
            tag.putInt("CollectedOutputCount", collectedOutputCount());
            tag.putString("Notice", lastNotice);
            return tag;
        }

        private boolean canSetAmount(int newAmount) {
            if (newAmount < 1 || newAmount > amount) return false;
            Map<String, Integer> expected = CreateMultiOutputRules.scaleExpected(outputsPerInput, newAmount);
            return expected != null && CreateMultiOutputRules.isWithinExpected(expected, collectedOutputs);
        }

        private boolean recordOutput(String itemId, int count) {
            if (itemId == null || count < 1) return false;
            Map<String, Integer> updated = CreateMultiOutputRules.addObserved(collectedOutputs, itemId, count);
            if (updated == null || !CreateMultiOutputRules.isWithinExpected(expectedOutputs(), updated)) return false;
            collectedOutputs.clear();
            collectedOutputs.putAll(updated);
            return true;
        }

        public long id() { return id; }
        public UUID requesterId() { return requesterId; }
        public String dimensionId() { return dimensionId; }
        public int x() { return x; }
        public int y() { return y; }
        public int z() { return z; }
        public String inputItemId() { return inputItemId; }
        public String outputItemId() { return outputItemId; }
        public int amount() { return amount; }
        public int outputCountPerInput() { return outputCountPerInput; }
        public int expectedOutputCount() { return amount * outputCountPerInput; }
        public int expectedOutputTotalCount() {
            return expectedOutputs().values().stream().mapToInt(Integer::intValue).sum();
        }
        public int collectedOutputCount() {
            return collectedOutputs.values().stream().mapToInt(Integer::intValue).sum();
        }
        public Map<String, Integer> expectedOutputs() {
            return CreateMultiOutputRules.scaleExpected(outputsPerInput, amount);
        }
        public Map<String, Integer> collectedOutputs() { return Map.copyOf(collectedOutputs); }
        public boolean outputsComplete() {
            return CreateMultiOutputRules.isComplete(expectedOutputs(), collectedOutputs);
        }
        public long createdAt() { return createdAt; }
        public String status() { return status; }
        public String lastNotice() { return lastNotice; }
        public boolean isOpen() { return "PENDING".equals(status) || "RUNNING".equals(status); }
    }

    /** A native Create deployer job with deterministic, per-item output accounting. */
    public static final class CreateDeployerJob {
        private final long id;
        private final UUID requesterId;
        private final String dimensionId;
        private final int x, y, z;
        private final String inputItemId;
        private final int amount;
        private final String recipeId;
        private final long createdAt;
        private final Map<String, Integer> outputsPerInput;
        private final Map<String, Integer> collectedOutputs = new LinkedHashMap<>();
        private String status;
        private String lastNotice = "";

        private CreateDeployerJob(long id, UUID requesterId, String dimensionId,
                                  int x, int y, int z, String inputItemId, int amount,
                                  String recipeId, Map<String, Integer> outputsPerInput,
                                  long createdAt, String status) {
            this.id = Math.max(1L, id);
            this.requesterId = requesterId;
            this.dimensionId = dimensionId;
            this.x = x; this.y = y; this.z = z;
            this.inputItemId = inputItemId;
            this.amount = Math.max(1, Math.min(64, amount));
            this.recipeId = recipeId;
            this.outputsPerInput = Map.copyOf(outputsPerInput);
            this.createdAt = Math.max(0L, createdAt);
            this.status = OrderRecordRules.normalizeCreateProcessingStatus(status);
        }

        private static CreateDeployerJob load(CompoundTag tag) {
            UUID requester = UUID.fromString(tag.getString("Requester"));
            String dimension = tag.getString("Dimension");
            String input = tag.getString("InputItem");
            String recipe = tag.getString("Recipe");
            int amount = tag.getInt("Amount");
            Map<String, Integer> outputs = new LinkedHashMap<>();
            ListTag outputsTag = tag.getList("OutputsPerInput", Tag.TAG_COMPOUND);
            for (int i = 0; i < outputsTag.size() && outputs.size() < 9; i++) {
                CompoundTag entry = outputsTag.getCompound(i);
                String itemId = entry.getString("Item");
                int count = entry.getInt("Amount");
                if (outputs.putIfAbsent(itemId, count) != null)
                    throw new IllegalArgumentException("Duplicate Create deployer output");
            }
            Map<String, Integer> expected = CreateMultiOutputRules.scaleExpected(outputs, amount);
            long totalExpected = expected == null ? Long.MAX_VALUE
                    : expected.values().stream().mapToLong(Integer::longValue).sum();
            if (ResourceLocation.tryParse(dimension) == null || ResourceLocation.tryParse(input) == null
                    || ResourceLocation.tryParse(recipe) == null || amount < 1 || amount > 64
                    || outputs.isEmpty() || outputs.size() > 9
                    || outputs.entrySet().stream().anyMatch(entry ->
                    ResourceLocation.tryParse(entry.getKey()) == null
                            || entry.getValue() < 1 || entry.getValue() > 64)
                    || expected == null || totalExpected > 4096L) {
                throw new IllegalArgumentException("Invalid Create deployer job");
            }
            long id = tag.getLong("Id");
            if (!OrderRecordRules.isAllocatableId(id))
                throw new IllegalArgumentException("Invalid Create deployer job ID");
            CreateDeployerJob job = new CreateDeployerJob(id, requester, dimension,
                    tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"), input, amount,
                    recipe, outputs, tag.getLong("CreatedAt"), tag.getString("Status"));
            ListTag collectedTag = tag.getList("CollectedOutputs", Tag.TAG_COMPOUND);
            for (int i = 0; i < collectedTag.size() && job.collectedOutputs.size() < 9; i++) {
                CompoundTag entry = collectedTag.getCompound(i);
                String itemId = entry.getString("Item");
                int count = entry.getInt("Amount");
                if (job.collectedOutputs.putIfAbsent(itemId, count) != null)
                    throw new IllegalArgumentException("Duplicate collected Create deployer output");
            }
            if (!CreateMultiOutputRules.isWithinExpected(job.expectedOutputs(), job.collectedOutputs)
                    || "COMPLETED".equals(job.status) && !job.outputsComplete()) {
                throw new IllegalArgumentException("Invalid collected Create deployer outputs");
            }
            job.lastNotice = safeCreateOrderNotice(tag.getString("Notice"));
            return job;
        }

        private CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("Id", id);
            tag.putString("Requester", requesterId.toString());
            tag.putString("Dimension", dimensionId);
            tag.putInt("X", x); tag.putInt("Y", y); tag.putInt("Z", z);
            tag.putString("InputItem", inputItemId);
            tag.putInt("Amount", amount);
            tag.putString("Recipe", recipeId);
            ListTag outputsTag = new ListTag();
            outputsPerInput.forEach((item, count) -> {
                CompoundTag entry = new CompoundTag();
                entry.putString("Item", item);
                entry.putInt("Amount", count);
                outputsTag.add(entry);
            });
            tag.put("OutputsPerInput", outputsTag);
            ListTag collectedTag = new ListTag();
            collectedOutputs.forEach((item, count) -> {
                CompoundTag entry = new CompoundTag();
                entry.putString("Item", item);
                entry.putInt("Amount", count);
                collectedTag.add(entry);
            });
            tag.put("CollectedOutputs", collectedTag);
            tag.putLong("CreatedAt", createdAt);
            tag.putString("Status", status);
            tag.putString("Notice", lastNotice);
            return tag;
        }

        private boolean recordOutput(String itemId, int count) {
            if (itemId == null || count < 1) return false;
            Map<String, Integer> updated = CreateMultiOutputRules.addObserved(collectedOutputs, itemId, count);
            if (updated == null || !CreateMultiOutputRules.isWithinExpected(expectedOutputs(), updated)) return false;
            collectedOutputs.clear();
            collectedOutputs.putAll(updated);
            return true;
        }

        public long id() { return id; }
        public UUID requesterId() { return requesterId; }
        public String dimensionId() { return dimensionId; }
        public int x() { return x; }
        public int y() { return y; }
        public int z() { return z; }
        public String inputItemId() { return inputItemId; }
        public int amount() { return amount; }
        public String recipeId() { return recipeId; }
        public long createdAt() { return createdAt; }
        public String status() { return status; }
        public String lastNotice() { return lastNotice; }
        public Map<String, Integer> expectedOutputs() {
            return CreateMultiOutputRules.scaleExpected(outputsPerInput, amount);
        }
        public Map<String, Integer> collectedOutputs() { return Map.copyOf(collectedOutputs); }
        public boolean outputsComplete() {
            return CreateMultiOutputRules.isComplete(expectedOutputs(), collectedOutputs);
        }
        public boolean isOpen() { return "PENDING".equals(status) || "RUNNING".equals(status); }
    }

    /** A native Create saw job whose randomized outputs are captured after processing. */
    public static final class CreateSawJob {
        private final long id;
        private final UUID requesterId;
        private final String dimensionId;
        private final int x, y, z;
        private final String inputItemId;
        private final int amount;
        private final String recipeId;
        private final long createdAt;
        private final Map<String, Integer> expectedOutputs = new LinkedHashMap<>();
        private final Map<String, Integer> collectedOutputs = new LinkedHashMap<>();
        private String status;
        private String lastNotice = "";

        private CreateSawJob(long id, UUID requesterId, String dimensionId, int x, int y, int z,
                              String inputItemId, int amount, String recipeId, long createdAt, String status) {
            this.id = Math.max(1L, id);
            this.requesterId = requesterId;
            this.dimensionId = dimensionId;
            this.x = x; this.y = y; this.z = z;
            this.inputItemId = inputItemId;
            this.amount = Math.max(1, Math.min(64, amount));
            this.recipeId = recipeId;
            this.createdAt = Math.max(0L, createdAt);
            this.status = OrderRecordRules.normalizeCreateProcessingStatus(status);
        }

        private static CreateSawJob load(CompoundTag tag) {
            UUID requester = UUID.fromString(tag.getString("Requester"));
            String dimension = tag.getString("Dimension");
            String input = tag.getString("InputItem");
            String recipe = tag.getString("Recipe");
            int amount = tag.getInt("Amount");
            if (ResourceLocation.tryParse(dimension) == null
                    || ResourceLocation.tryParse(input) == null
                    || ResourceLocation.tryParse(recipe) == null
                    || amount < 1 || amount > 64) {
                throw new IllegalArgumentException("Invalid Create saw job");
            }
            long id = tag.getLong("Id");
            if (!OrderRecordRules.isAllocatableId(id))
                throw new IllegalArgumentException("Invalid Create saw job ID");
            CreateSawJob job = new CreateSawJob(id, requester, dimension,
                    tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"),
                    input, amount, recipe, tag.getLong("CreatedAt"), tag.getString("Status"));
            readSawOutputMap(tag.getList("ExpectedOutputs", Tag.TAG_COMPOUND), job.expectedOutputs);
            readSawOutputMap(tag.getList("CollectedOutputs", Tag.TAG_COMPOUND), job.collectedOutputs);
            if (job.expectedOutputs.size() > 31 || job.collectedOutputs.size() > 31
                    || !validSawOutputMap(job.expectedOutputs)
                    || !job.expectedOutputs.isEmpty()
                    && !CreateMultiOutputRules.isWithinExpected(job.expectedOutputs, job.collectedOutputs)
                    || job.expectedOutputs.isEmpty() && !job.collectedOutputs.isEmpty()
                    || "RUNNING".equals(job.status) && job.expectedOutputs.isEmpty()
                    || "COMPLETED".equals(job.status) && !job.outputsComplete()) {
                throw new IllegalArgumentException("Invalid Create saw output accounting or state");
            }
            job.lastNotice = safeCreateOrderNotice(tag.getString("Notice"));
            return job;
        }

        private static void readSawOutputMap(ListTag source, Map<String, Integer> target) {
            for (int i = 0; i < source.size() && target.size() < 32; i++) {
                CompoundTag entry = source.getCompound(i);
                String itemId = entry.getString("Item");
                int amount = entry.getInt("Amount");
                if (target.putIfAbsent(itemId, amount) != null)
                    throw new IllegalArgumentException("Duplicate Create saw output");
            }
        }

        private static boolean validSawOutputMap(Map<String, Integer> outputs) {
            if (outputs.isEmpty()) return true;
            if (outputs.size() > 31) return false;
            long total = 0L;
            for (Map.Entry<String, Integer> entry : outputs.entrySet()) {
                if (ResourceLocation.tryParse(entry.getKey()) == null || entry.getValue() < 1) return false;
                total += entry.getValue();
                if (total > 4096L) return false;
            }
            return true;
        }

        private CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("Id", id);
            tag.putString("Requester", requesterId.toString());
            tag.putString("Dimension", dimensionId);
            tag.putInt("X", x); tag.putInt("Y", y); tag.putInt("Z", z);
            tag.putString("InputItem", inputItemId);
            tag.putInt("Amount", amount);
            tag.putString("Recipe", recipeId);
            ListTag expected = new ListTag();
            expectedOutputs.forEach((item, count) -> {
                CompoundTag entry = new CompoundTag();
                entry.putString("Item", item);
                entry.putInt("Amount", count);
                expected.add(entry);
            });
            tag.put("ExpectedOutputs", expected);
            ListTag collected = new ListTag();
            collectedOutputs.forEach((item, count) -> {
                CompoundTag entry = new CompoundTag();
                entry.putString("Item", item);
                entry.putInt("Amount", count);
                collected.add(entry);
            });
            tag.put("CollectedOutputs", collected);
            tag.putLong("CreatedAt", createdAt);
            tag.putString("Status", status);
            tag.putString("Notice", lastNotice);
            return tag;
        }

        public long id() { return id; }
        public UUID requesterId() { return requesterId; }
        public String dimensionId() { return dimensionId; }
        public int x() { return x; }
        public int y() { return y; }
        public int z() { return z; }
        public String inputItemId() { return inputItemId; }
        public int amount() { return amount; }
        public String recipeId() { return recipeId; }
        public long createdAt() { return createdAt; }
        public String status() { return status; }
        public String lastNotice() { return lastNotice; }
        public Map<String, Integer> expectedOutputs() { return Map.copyOf(expectedOutputs); }
        public Map<String, Integer> collectedOutputs() { return Map.copyOf(collectedOutputs); }
        public boolean outputsCaptured() { return !expectedOutputs.isEmpty(); }
        public boolean outputsComplete() {
            return outputsCaptured() && CreateMultiOutputRules.isComplete(expectedOutputs, collectedOutputs);
        }
        public boolean isOpen() { return "PENDING".equals(status) || "RUNNING".equals(status); }
    }

    public static final class CreateProductionPlan {
        private final long id;
        private final UUID requesterId;
        private final String requesterName;
        private final String recipeId;
        private final String outputItemId;
        private final String inputItemId;
        private final int inputAmount;
        private final List<CreateMixerIngredient> mixerIngredients;
        private final List<CreateProductionStage> stages;
        private int currentStageIndex;
        private final int batches;
        private final long createdAt;
        private final String stationType;
        private String status;
        private long pressJobId;
        private long millstoneJobId;
        private long mixerJobId;
        private long sawJobId;
        private long deployerJobId;
        private long materialOrderId;
        private final List<Long> materialOrderIds = new ArrayList<>();
        private long lastAttemptAt;
        private String lastNotice = "";

        private CreateProductionPlan(long id, UUID requesterId, String requesterName,
                                     String recipeId, String outputItemId, String inputItemId,
                                     int inputAmount, int batches, long createdAt, String stationType, String status) {
            this(id, requesterId, requesterName, recipeId, outputItemId,
                    List.of(new CreateMixerIngredient(inputItemId, inputAmount)),
                    batches, createdAt, stationType, status);
        }

        private CreateProductionPlan(long id, UUID requesterId, String requesterName,
                                     String recipeId, String outputItemId,
                                     List<CreateMixerIngredient> ingredients, int batches,
                                     long createdAt, String stationType, String status) {
            this(id, requesterId, requesterName, recipeId, outputItemId, ingredients, batches,
                    createdAt, stationType, status, List.of(new CreateProductionStage(
                            recipeId, stationType, ingredients, outputItemId, batches)));
        }

        private CreateProductionPlan(long id, UUID requesterId, String requesterName,
                                     String recipeId, String outputItemId,
                                     List<CreateMixerIngredient> ingredients, int batches,
                                     long createdAt, String stationType, String status,
                                     List<CreateProductionStage> stages) {
            this.id = Math.max(1L, id);
            this.requesterId = requesterId;
            this.requesterName = requesterName == null ? "" : requesterName;
            this.recipeId = recipeId;
            this.outputItemId = outputItemId;
            this.mixerIngredients = List.copyOf(ingredients);
            this.stages = List.copyOf(stages);
            this.currentStageIndex = 0;
            this.inputItemId = this.mixerIngredients.getFirst().itemId();
            this.inputAmount = this.mixerIngredients.getFirst().amount();
            this.batches = Math.max(1, Math.min(64, batches));
            this.createdAt = Math.max(0L, createdAt);
            this.stationType = switch (stationType) {
                case "MILLSTONE" -> "MILLSTONE";
                case "MIXER" -> "MIXER";
                case "COMPACTING" -> "COMPACTING";
                case "SAW" -> "SAW";
                case "DEPLOYER" -> "DEPLOYER";
                default -> "PRESS";
            };
            this.status = OrderRecordRules.normalizeCreatePlanStatus(status);
        }

        private static CreateProductionPlan load(CompoundTag tag) {
            UUID requester = UUID.fromString(tag.getString("Requester"));
            String recipe = tag.getString("Recipe");
            String output = tag.getString("OutputItem");
            String input = tag.getString("InputItem");
            int amount = tag.getInt("InputAmount");
            int batches = tag.getInt("Batches");
            List<CreateMixerIngredient> ingredients = new ArrayList<>();
            ListTag ingredientList = tag.getList("MixerIngredients", Tag.TAG_COMPOUND);
            for (int i = 0; i < ingredientList.size() && ingredients.size() < 9; i++) {
                CompoundTag ingredient = ingredientList.getCompound(i);
                ingredients.add(new CreateMixerIngredient(ingredient.getString("Item"), ingredient.getInt("Amount")));
            }
            if (ingredients.isEmpty()) ingredients.add(new CreateMixerIngredient(input, amount));
            if (ResourceLocation.tryParse(recipe) == null || ResourceLocation.tryParse(output) == null
                    || ResourceLocation.tryParse(input) == null || amount < 1 || amount > 64
                    || batches < 1 || batches > 64 || ingredients.size() > 9) {
                throw new IllegalArgumentException("Invalid Create production plan");
            }
            List<CreateProductionStage> stages = new ArrayList<>();
            ListTag stageList = tag.getList("Stages", Tag.TAG_COMPOUND);
            if (stageList.size() > 32) {
                throw new IllegalArgumentException("Create production plan has too many stages");
            }
            for (int i = 0; i < stageList.size(); i++) {
                CompoundTag stageTag = stageList.getCompound(i);
                List<CreateMixerIngredient> stageIngredients = new ArrayList<>();
                ListTag stageIngredientList = stageTag.getList("Ingredients", Tag.TAG_COMPOUND);
                for (int j = 0; j < stageIngredientList.size() && stageIngredients.size() < 9; j++) {
                    CompoundTag ingredient = stageIngredientList.getCompound(j);
                    stageIngredients.add(new CreateMixerIngredient(
                            ingredient.getString("Item"), ingredient.getInt("Amount")));
                }
                stages.add(new CreateProductionStage(stageTag.getString("Recipe"),
                        stageTag.getString("Station"), stageIngredients,
                        stageTag.getString("Output"), stageTag.getInt("Batches")));
            }
            if (stages.isEmpty()) stages.add(new CreateProductionStage(recipe,
                    tag.getString("StationType"), ingredients, output, batches));
            int currentStageIndex = tag.getInt("CurrentStageIndex");
            String status = tag.getString("Status");
            if (currentStageIndex < 0 || currentStageIndex >= stages.size()
                    || !("PENDING".equals(status) || "PRESSING".equals(status)
                    || "MILLING".equals(status) || "MIXING".equals(status)
                    || "SAWING".equals(status) || "DEPLOYING".equals(status) || "COMPLETED".equals(status) || "NEEDS_ATTENTION".equals(status)
                    || "CANCELLED".equals(status))) {
                throw new IllegalArgumentException("Invalid Create production plan state");
            }
            CreateProductionStage finalStage = stages.getLast();
            if (!finalStage.recipeId().equals(recipe) || !finalStage.outputItemId().equals(output)
                    || finalStage.batches() != batches) {
                throw new IllegalArgumentException("Create production plan final stage does not match target");
            }
            long id = tag.getLong("Id");
            if (!OrderRecordRules.isAllocatableId(id)) throw new IllegalArgumentException("Invalid Create production plan ID");
            CreateProductionPlan plan = new CreateProductionPlan(id, requester,
                    tag.getString("RequesterName"), recipe, output, ingredients, batches,
                    tag.getLong("CreatedAt"), tag.getString("StationType"), status, stages);
            plan.currentStageIndex = currentStageIndex;
            plan.pressJobId = Math.max(0L, tag.getLong("PressJobId"));
            plan.millstoneJobId = Math.max(0L, tag.getLong("MillstoneJobId"));
            plan.mixerJobId = Math.max(0L, tag.getLong("MixerJobId"));
            plan.sawJobId = Math.max(0L, tag.getLong("SawJobId"));
            plan.deployerJobId = Math.max(0L, tag.getLong("DeployerJobId"));
            if (("PRESSING".equals(status) && (!"PRESS".equals(plan.currentStage().stationType()) || plan.pressJobId < 1L))
                    || ("MILLING".equals(status) && (!"MILLSTONE".equals(plan.currentStage().stationType()) || plan.millstoneJobId < 1L))
                    || ("MIXING".equals(status)
                    && (!("MIXER".equals(plan.currentStage().stationType())
                    || "COMPACTING".equals(plan.currentStage().stationType())) || plan.mixerJobId < 1L))
                    || ("SAWING".equals(status) && (!"SAW".equals(plan.currentStage().stationType()) || plan.sawJobId < 1L))
                    || ("DEPLOYING".equals(status) && (!"DEPLOYER".equals(plan.currentStage().stationType()) || plan.deployerJobId < 1L))) {
                throw new IllegalArgumentException("Create production plan job does not match active stage");
            }
            plan.materialOrderId = Math.max(0L, tag.getLong("MaterialOrderId"));
            for (long orderId : tag.getLongArray("MaterialOrderIds")) {
                if (orderId > 0L && !plan.materialOrderIds.contains(orderId))
                    plan.materialOrderIds.add(orderId);
            }
            if (plan.materialOrderIds.isEmpty() && plan.materialOrderId > 0L)
                plan.materialOrderIds.add(plan.materialOrderId);
            plan.lastAttemptAt = Math.max(0L, tag.getLong("LastAttemptAt"));
            plan.lastNotice = safeCreateOrderNotice(tag.getString("Notice"));
            return plan;
        }

        private CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("Id", id);
            tag.putString("Requester", requesterId.toString());
            tag.putString("RequesterName", requesterName);
            tag.putString("Recipe", recipeId);
            tag.putString("OutputItem", outputItemId);
            tag.putString("InputItem", inputItemId);
            tag.putInt("InputAmount", inputAmount);
            tag.putInt("Batches", batches);
            ListTag ingredientList = new ListTag();
            for (CreateMixerIngredient ingredient : mixerIngredients) {
                CompoundTag entry = new CompoundTag();
                entry.putString("Item", ingredient.itemId());
                entry.putInt("Amount", ingredient.amount());
                ingredientList.add(entry);
            }
            tag.put("MixerIngredients", ingredientList);
            ListTag stageList = new ListTag();
            for (CreateProductionStage stage : stages) {
                CompoundTag stageTag = new CompoundTag();
                stageTag.putString("Recipe", stage.recipeId());
                stageTag.putString("Station", stage.stationType());
                stageTag.putString("Output", stage.outputItemId());
                stageTag.putInt("Batches", stage.batches());
                ListTag stageIngredients = new ListTag();
                for (CreateMixerIngredient ingredient : stage.ingredients()) {
                    CompoundTag entry = new CompoundTag();
                    entry.putString("Item", ingredient.itemId());
                    entry.putInt("Amount", ingredient.amount());
                    stageIngredients.add(entry);
                }
                stageTag.put("Ingredients", stageIngredients);
                stageList.add(stageTag);
            }
            tag.put("Stages", stageList);
            tag.putInt("CurrentStageIndex", currentStageIndex);
            tag.putLong("CreatedAt", createdAt);
            tag.putString("StationType", stationType);
            tag.putString("Status", status);
            tag.putLong("PressJobId", pressJobId);
            tag.putLong("MillstoneJobId", millstoneJobId);
            tag.putLong("MixerJobId", mixerJobId);
            tag.putLong("SawJobId", sawJobId);
            tag.putLong("DeployerJobId", deployerJobId);
            tag.putLong("MaterialOrderId", materialOrderId);
            tag.putLongArray("MaterialOrderIds", materialOrderIds.stream().mapToLong(Long::longValue).toArray());
            tag.putLong("LastAttemptAt", lastAttemptAt);
            tag.putString("Notice", lastNotice);
            return tag;
        }

        public long id() { return id; }
        public UUID requesterId() { return requesterId; }
        public String requesterName() { return requesterName; }
        public String recipeId() { return recipeId; }
        public String outputItemId() { return outputItemId; }
        public String inputItemId() { return inputItemId; }
        public int inputAmount() { return inputAmount; }
        public List<CreateMixerIngredient> mixerIngredients() { return mixerIngredients; }
        public List<CreateProductionStage> stages() { return stages; }
        public int currentStageIndex() { return currentStageIndex; }
        public CreateProductionStage currentStage() { return stages.get(currentStageIndex); }
        private boolean advanceStage() {
            if (currentStageIndex + 1 >= stages.size()) return false;
            currentStageIndex++;
            pressJobId = 0L; millstoneJobId = 0L; mixerJobId = 0L; sawJobId = 0L; deployerJobId = 0L;
            status = "PENDING"; lastNotice = ""; lastAttemptAt = 0L;
            return true;
        }
        public int batches() { return batches; }
        public long createdAt() { return createdAt; }
        public String status() { return status; }
        public String stationType() { return stationType; }
        public long pressJobId() { return pressJobId; }
        public long millstoneJobId() { return millstoneJobId; }
        public long mixerJobId() { return mixerJobId; }
        public long sawJobId() { return sawJobId; }
        public long deployerJobId() { return deployerJobId; }
        public long materialOrderId() { return materialOrderId; }
        public long lastAttemptAt() { return lastAttemptAt; }
        public String lastNotice() { return lastNotice; }
        public boolean isOpen() { return "PENDING".equals(status) || "PRESSING".equals(status)
                || "MILLING".equals(status) || "MIXING".equals(status)
                || "SAWING".equals(status) || "DEPLOYING".equals(status); }
    }

    /** Returns an immutable snapshot of all stored orders, including cancelled history. */
    public List<OrderRecord> getOrders() {
        return List.copyOf(orders);
    }

    public OrderRecord findOrder(long orderId) {
        return orders.stream().filter(order -> order.id() == orderId).findFirst().orElse(null);
    }

    public boolean canManageOrder(long orderId, UUID actorId) {
        if (actorId == null) return false;
        OrderRecord order = findOrder(orderId);
        return order != null && order.isOpen()
                && (isOwner(actorId) || actorId.equals(order.requesterId()));
    }

    public boolean hasActiveWoodExecution() {
        return orders.stream().anyMatch(order -> order.isOpen()
                && "IN_PROGRESS".equals(order.status)
                && "WOOD".equals(order.executionAction));
    }

    public boolean hasActiveOrderExecution() {
        return orders.stream().anyMatch(order -> order.isOpen()
                && "IN_PROGRESS".equals(order.status)
                && ("WOOD".equals(order.executionAction) || "FOOD".equals(order.executionAction)));
    }

    /** Starts the original McFriend food search for the player who dispatched it. */
    public boolean startFoodExecution(long orderId, UUID actorId, UUID executorId,
                                      int playerFoodBefore, long gameTime) {
        if (actorId == null || executorId == null || !canManageOrder(orderId, actorId)) {
            return false;
        }
        OrderRecord order = findOrder(orderId);
        if (order == null || order.status.equals("IN_PROGRESS")
                || (!order.status.equals("PENDING") && !order.status.equals("PAUSED")
                && !order.status.equals("NEEDS_ATTENTION"))) {
            return false;
        }
        order.status = "IN_PROGRESS";
        order.assigneeId = executorId;
        order.executionAction = "FOOD";
        order.targetCount = Math.max(0, playerFoodBefore);
        order.observedAmount = 0;
        order.dispatchedAt = Math.max(0L, gameTime);
        order.progress = 0;
        setDirty();
        return true;
    }

    /** Stores the number of edible items actually picked up during a food search. */
    public void observeFoodExecution(long orderId, UUID executorId, int pickedUpFood) {
        OrderRecord order = findOrder(orderId);
        if (order == null || !order.isOpen() || !"IN_PROGRESS".equals(order.status)
                || !"FOOD".equals(order.executionAction) || executorId == null
                || !executorId.equals(order.assigneeId)) {
            return;
        }
        int safeAmount = Math.max(0, pickedUpFood);
        if (safeAmount > order.observedAmount) {
            order.observedAmount = safeAmount;
            setDirty();
        }
    }

    /**
     * Confirms delivery only when the request ended and the recipient's food
     * inventory increased. Otherwise the task stays for manual review.
     */
    public boolean finishFoodExecution(long orderId, UUID executorId, int playerFoodAfter) {
        OrderRecord order = findOrder(orderId);
        if (order == null || !order.isOpen() || !"IN_PROGRESS".equals(order.status)
                || !"FOOD".equals(order.executionAction) || executorId == null
                || !executorId.equals(order.assigneeId)) {
            return false;
        }
        boolean delivered = order.observedAmount > 0 && playerFoodAfter > order.targetCount;
        order.status = delivered ? "COMPLETED" : "NEEDS_ATTENTION";
        if (delivered) {
            order.progress = 100;
            awardSkillExperience("search", 50);
        }
        setDirty();
        return delivered;
    }

    /** Persistently assigns a real original-McFriend wood request to Borya. */
    public boolean startWoodExecution(long orderId, UUID actorId, UUID executorId, long gameTime) {
        if (actorId == null || executorId == null || !canManageOrder(orderId, actorId)) {
            return false;
        }
        OrderRecord order = findOrder(orderId);
        if (order == null || order.status.equals("IN_PROGRESS")
                || (!order.status.equals("PENDING") && !order.status.equals("PAUSED")
                && !order.status.equals("NEEDS_ATTENTION"))) {
            return false;
        }
        order.status = "IN_PROGRESS";
        order.assigneeId = executorId;
        order.executionAction = "WOOD";
        order.targetCount = 0;
        order.observedAmount = 0;
        order.dispatchedAt = Math.max(0L, gameTime);
        order.progress = 0;
        setDirty();
        return true;
    }

    /** Records real logs harvested by the original Wood task. Progress never reaches 100 before delivery. */
    public void observeWoodExecution(long orderId, UUID executorId, int targetCount, int harvested) {
        OrderRecord order = findOrder(orderId);
        if (order == null || !order.isOpen() || !"IN_PROGRESS".equals(order.status)
                || !"WOOD".equals(order.executionAction) || executorId == null
                || !executorId.equals(order.assigneeId)) {
            return;
        }
        int safeTarget = Math.max(0, targetCount);
        int safeHarvested = Math.max(0, harvested);
        int safeProgress = safeTarget <= 0 ? 0
                : Math.min(95, (int) Math.floor(safeHarvested * 95.0 / safeTarget));
        if (order.targetCount != safeTarget || order.observedAmount != safeHarvested
                || order.progress != safeProgress) {
            order.targetCount = safeTarget;
            order.observedAmount = safeHarvested;
            order.progress = safeProgress;
            setDirty();
        }
    }

    /** Finishes only after the actual Borya request disappears; incomplete jobs need attention. */
    public boolean finishWoodExecution(long orderId, UUID executorId) {
        OrderRecord order = findOrder(orderId);
        if (order == null || !order.isOpen() || !"IN_PROGRESS".equals(order.status)
                || !"WOOD".equals(order.executionAction) || executorId == null
                || !executorId.equals(order.assigneeId)) {
            return false;
        }
        boolean completed = order.targetCount > 0 && order.observedAmount >= order.targetCount;
        order.status = completed ? "COMPLETED" : "NEEDS_ATTENTION";
        if (completed) {
            order.progress = 100;
            awardSkillExperience("search", 50);
        }
        setDirty();
        return completed;
    }

    /** Returns only orders that have not been cancelled or completed. */
    public List<OrderRecord> getOpenOrders() {
        return orders.stream().filter(OrderRecord::isOpen).toList();
    }

    /**
     * The owner may cancel any order. A helper may cancel only their own order,
     * so they cannot erase another player's request.
     */
    public boolean cancelOrder(long orderId, UUID actorId) {
        if (actorId == null) {
            return false;
        }
        for (OrderRecord order : orders) {
            if (order.id() == orderId && order.isOpen()
                    && (isOwner(actorId) || actorId.equals(order.requesterId()))) {
                order.status = "CANCELLED";
                setDirty();
                return true;
            }
        }
        return false;
    }

    /**
     * Updates an order's lifecycle on the logical server. Only the owner or
     * the player who submitted the order may change it.
     */
    public boolean updateOrder(long orderId, UUID actorId, String newStatus, int progress) {
        if (actorId == null || newStatus == null) {
            return false;
        }
        for (OrderRecord order : orders) {
            if (order.id() != orderId || !order.isOpen()
                    || (!isOwner(actorId) && !actorId.equals(order.requesterId()))) {
                continue;
            }
            if (!newStatus.equals("IN_PROGRESS") && !newStatus.equals("PAUSED")
                    && !newStatus.equals("COMPLETED") && !newStatus.equals("NEEDS_ATTENTION")) {
                return false;
            }
            // A dispatched wood task is completed only by the execution monitor,
            // which observes the original McFriend request and its real harvest count.
            if ("WOOD".equals(order.executionAction) && !newStatus.equals("PAUSED")) {
                return false;
            }
            // Food-search completion requires a positive inventory-delta check in
            // finishFoodExecution; manual completion is permitted only afterwards.
            if ("FOOD".equals(order.executionAction)
                    && !(newStatus.equals("PAUSED")
                    || newStatus.equals("COMPLETED") && "NEEDS_ATTENTION".equals(order.status))) {
                return false;
            }
            order.status = newStatus;
            if (progress >= 0) {
                order.progress = Math.max(0, Math.min(100, progress));
            }
            if (newStatus.equals("COMPLETED")) {
                order.progress = 100;
                if ("FOOD".equals(order.executionAction) && "NEEDS_ATTENTION".equals(order.status)) {
                    awardSkillExperience("search", 25);
                }
            }
            if (newStatus.equals("IN_PROGRESS")) {
                order.assigneeId = actorId;
            }
            setDirty();
            return true;
        }
        return false;
    }

    public static final class OrderRecord {
        private final long id;
        private final UUID requesterId;
        private final String requesterName;
        private final String description;
        private final long createdAt;
        private String status;
        private UUID assigneeId;
        private int progress;
        private String executionAction;
        private int targetCount;
        private int observedAmount;
        private long dispatchedAt;

        private OrderRecord(long id, UUID requesterId, String requesterName,
                            String description, long createdAt, String status,
                            UUID assigneeId, int progress, String executionAction,
                            int targetCount, int observedAmount, long dispatchedAt) {
            this.id = id;
            this.requesterId = requesterId;
            this.requesterName = requesterName;
            this.description = description;
            this.createdAt = createdAt;
            this.status = status;
            this.assigneeId = assigneeId;
            this.progress = Math.max(0, Math.min(100, progress));
            this.executionAction = executionAction == null ? "" : executionAction;
            this.targetCount = Math.max(0, targetCount);
            this.observedAmount = Math.max(0, observedAmount);
            this.dispatchedAt = Math.max(0L, dispatchedAt);
        }

        private static OrderRecord load(CompoundTag tag) {
            long id = tag.getLong("Id");
            if (id < 1L || id == Long.MAX_VALUE) {
                throw new IllegalArgumentException("Invalid order ID");
            }
            UUID requester = UUID.fromString(tag.getString("Requester"));
            String executionAction = tag.getString("ExecutionAction");
            String status = OrderRecordRules.normalizeRestoredStatus(
                    tag.getString("Status"), executionAction, tag.hasUUID("Assignee"));
            String description = tag.getString("Description");
            if (!OrderRecordRules.isValidDescription(description, MAX_ORDER_LENGTH)) {
                throw new IllegalArgumentException("Invalid order description");
            }
            return new OrderRecord(
                    id,
                    requester,
                    tag.getString("RequesterName"),
                    description,
                    OrderRecordRules.nonNegative(tag.getLong("CreatedAt")),
                    status,
                    tag.hasUUID("Assignee") ? tag.getUUID("Assignee") : null,
                    OrderRecordRules.clampProgress(tag.getInt("Progress")),
                    OrderRecordRules.normalizeExecutionAction(executionAction),
                    OrderRecordRules.nonNegative(tag.getInt("TargetCount")),
                    OrderRecordRules.nonNegative(tag.getInt("ObservedAmount")),
                    OrderRecordRules.nonNegative(tag.getLong("DispatchedAt"))
            );
        }

        private CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("Id", id);
            tag.putString("Requester", requesterId.toString());
            tag.putString("RequesterName", requesterName);
            tag.putString("Description", description);
            tag.putLong("CreatedAt", createdAt);
            tag.putString("Status", status);
            if (assigneeId != null) tag.putUUID("Assignee", assigneeId);
            tag.putInt("Progress", progress);
            tag.putString("ExecutionAction", executionAction);
            tag.putInt("TargetCount", targetCount);
            tag.putInt("ObservedAmount", observedAmount);
            tag.putLong("DispatchedAt", dispatchedAt);
            return tag;
        }

        public long id() { return id; }
        public UUID requesterId() { return requesterId; }
        public String requesterName() { return requesterName; }
        public String description() { return description; }
        public long createdAt() { return createdAt; }
        public String status() { return status; }
        public UUID assigneeId() { return assigneeId; }
        public int progress() { return progress; }
        public String executionAction() { return executionAction; }
        public int targetCount() { return targetCount; }
        public int observedAmount() { return observedAmount; }
        public long dispatchedAt() { return dispatchedAt; }
        public boolean isOpen() { return !status.equals("CANCELLED") && !status.equals("COMPLETED"); }
        public String statusLabel() {
            return switch (status) {
                case "IN_PROGRESS" -> switch (executionAction) {
                    case "WOOD" -> "Добывает дерево";
                    case "FOOD" -> "Ищет еду";
                    default -> "В работе";
                };
                case "PAUSED" -> "Приостановлено";
                case "COMPLETED" -> "Выполнено";
                case "CANCELLED" -> "Отменено";
                case "NEEDS_ATTENTION" -> "Требует внимания";
                default -> "Ожидает";
            };
        }
    }

    private static void readStringSet(ListTag list, Set<String> target) {
        for (int i = 0; i < list.size(); i++) {
            String value = list.getString(i);
            if (!value.isBlank()) {
                target.add(value);
            }
        }
    }

    private static ListTag writeStringSet(Set<String> values) {
        ListTag list = new ListTag();
        values.forEach(value -> list.add(StringTag.valueOf(value)));
        return list;
    }

    public static final class PlayerMemory {
        private String lastKnownName = "";
        private String communicationMode = "LIVELY";
        private boolean jokesEnabled = true;
        private boolean autonomousSuggestionsEnabled = true;
        private final List<String> recentConversationNotes = new ArrayList<>();
        private Runnable dirtyCallback = () -> { };

        private void setDirtyCallback(Runnable callback) {
            dirtyCallback = callback == null ? () -> { } : callback;
        }

        private void markChanged() {
            dirtyCallback.run();
        }

        private static PlayerMemory load(CompoundTag tag) {
            PlayerMemory memory = new PlayerMemory();
            memory.lastKnownName = tag.getString("LastKnownName");
            String mode = tag.getString("CommunicationMode");
            if (mode.equals("RESERVED") || mode.equals("LIVELY") || mode.equals("TALKATIVE")) {
                memory.communicationMode = mode;
            }
            if (tag.contains("JokesEnabled", Tag.TAG_BYTE)) {
                memory.jokesEnabled = tag.getBoolean("JokesEnabled");
            }
            if (tag.contains("AutonomousSuggestionsEnabled", Tag.TAG_BYTE)) {
                memory.autonomousSuggestionsEnabled = tag.getBoolean("AutonomousSuggestionsEnabled");
            }

            ListTag notes = tag.getList("RecentConversationNotes", Tag.TAG_STRING);
            for (int i = Math.max(0, notes.size() - MAX_RECENT_CONVERSATIONS); i < notes.size(); i++) {
                String note = notes.getString(i);
                if (!note.isBlank()) {
                    memory.recentConversationNotes.add(note);
                }
            }
            return memory;
        }

        private CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("LastKnownName", lastKnownName);
            tag.putString("CommunicationMode", communicationMode);
            tag.putBoolean("JokesEnabled", jokesEnabled);
            tag.putBoolean("AutonomousSuggestionsEnabled", autonomousSuggestionsEnabled);
            ListTag notes = new ListTag();
            recentConversationNotes.forEach(note -> notes.add(StringTag.valueOf(note)));
            tag.put("RecentConversationNotes", notes);
            return tag;
        }

        public String getLastKnownName() {
            return lastKnownName;
        }

        public String getCommunicationMode() {
            return communicationMode;
        }

        public void setCommunicationMode(String mode) {
            if (mode == null || !(mode.equals("RESERVED") || mode.equals("LIVELY") || mode.equals("TALKATIVE"))) {
                return;
            }
            if (!mode.equals(communicationMode)) {
                communicationMode = mode;
                markChanged();
            }
        }

        public boolean areJokesEnabled() {
            return jokesEnabled;
        }

        public void setJokesEnabled(boolean enabled) {
            if (jokesEnabled != enabled) {
                jokesEnabled = enabled;
                markChanged();
            }
        }

        public boolean areAutonomousSuggestionsEnabled() {
            return autonomousSuggestionsEnabled;
        }

        public void setAutonomousSuggestionsEnabled(boolean enabled) {
            if (autonomousSuggestionsEnabled != enabled) {
                autonomousSuggestionsEnabled = enabled;
                markChanged();
            }
        }

        public List<String> getRecentConversationNotes() {
            return List.copyOf(recentConversationNotes);
        }

        public void addConversationNote(String note) {
            if (note == null || note.isBlank()) {
                return;
            }
            recentConversationNotes.add(note);
            while (recentConversationNotes.size() > MAX_RECENT_CONVERSATIONS) {
                recentConversationNotes.remove(0);
            }
            markChanged();
        }
    }
}
