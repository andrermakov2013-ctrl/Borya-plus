package dev.boryaplus.network;

import dev.boryaplus.compat.IntegrationSkillCatalog;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Server-authoritative tablet snapshot, including the shared persistent order queue. */
public record BoryaTabletStatePayload(
        boolean present,
        boolean viewerIsOwner,
        boolean playerOrder,
        String currentActivity,
        String currentCraftItem,
        String dimension,
        int x,
        int y,
        int z,
        float health,
        float maxHealth,
        float satiety,
        float energy,
        int occupiedSlots,
        int totalSlots,
        List<String> materials,
        int openOrderCount,
        List<OrderView> orders,
        List<SupplyView> supplies,
        List<IntegrationView> integrations,
        boolean createInstalled,
        boolean createAvailable,
        int createRecipeCount,
        String createMessage,
        List<CreateRecipeView> createRecipes,
        int createStationCount,
        List<CreateStationView> createStations,
        List<CreatePlanView> createPlans
) implements CustomPacketPayload {
    public static final Type<BoryaTabletStatePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("boryaplus", "tablet_state")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, BoryaTabletStatePayload> CODEC =
            StreamCodec.of((buffer, payload) -> payload.write(buffer), BoryaTabletStatePayload::read);

    public BoryaTabletStatePayload {
        currentActivity = currentActivity == null ? "" : currentActivity;
        currentCraftItem = currentCraftItem == null ? "" : currentCraftItem;
        dimension = dimension == null ? "" : dimension;
        materials = materials == null ? List.of() : List.copyOf(materials);
        orders = orders == null ? List.of() : List.copyOf(orders);
        supplies = supplies == null ? List.of() : List.copyOf(supplies);
        integrations = integrations == null ? List.of() : List.copyOf(integrations);
        createRecipeCount = Math.max(0, createRecipeCount);
        createMessage = createMessage == null ? "" : createMessage;
        createRecipes = createRecipes == null ? List.of() : List.copyOf(createRecipes);
        createStationCount = Math.max(0, createStationCount);
        createStations = createStations == null ? List.of() : List.copyOf(createStations);
        createPlans = createPlans == null ? List.of() : List.copyOf(createPlans);
        openOrderCount = Math.max(0, openOrderCount);
    }

    public static BoryaTabletStatePayload missing(
            boolean viewerIsOwner, int openOrderCount, List<OrderView> orders, List<SupplyView> supplies,
            List<IntegrationView> integrations, boolean createInstalled, boolean createAvailable,
            int createRecipeCount, String createMessage, List<CreateRecipeView> createRecipes,
            int createStationCount, List<CreateStationView> createStations,
            List<CreatePlanView> createPlans) {
        return new BoryaTabletStatePayload(
                false, viewerIsOwner, false, "", "", "", 0, 0, 0,
                0.0F, 20.0F, 0.0F, 0.0F, 0, 0, List.of(),
                openOrderCount, orders, supplies, integrations,
                createInstalled, createAvailable, createRecipeCount, createMessage, createRecipes,
                createStationCount, createStations, createPlans
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeBoolean(this.present);
        buffer.writeBoolean(this.viewerIsOwner);
        buffer.writeBoolean(this.playerOrder);
        buffer.writeUtf(this.currentActivity, 128);
        buffer.writeUtf(this.currentCraftItem, 96);
        buffer.writeUtf(this.dimension, 128);
        buffer.writeVarInt(this.x);
        buffer.writeVarInt(this.y);
        buffer.writeVarInt(this.z);
        buffer.writeFloat(this.health);
        buffer.writeFloat(this.maxHealth);
        buffer.writeFloat(this.satiety);
        buffer.writeFloat(this.energy);
        buffer.writeVarInt(this.occupiedSlots);
        buffer.writeVarInt(this.totalSlots);
        int materialSize = Math.min(this.materials.size(), 8);
        buffer.writeVarInt(materialSize);
        for (int i = 0; i < materialSize; i++) {
            buffer.writeUtf(this.materials.get(i), 96);
        }
        buffer.writeVarInt(this.openOrderCount);
        int orderSize = Math.min(this.orders.size(), 8);
        buffer.writeVarInt(orderSize);
        for (int i = 0; i < orderSize; i++) {
            OrderView order = this.orders.get(i);
            buffer.writeLong(order.id());
            buffer.writeUtf(order.status(), 32);
            buffer.writeVarInt(order.progress());
            buffer.writeUtf(order.description(), 120);
            buffer.writeUtf(order.requesterName(), 32);
        }
        int supplySize = Math.min(this.supplies.size(), 7);
        buffer.writeVarInt(supplySize);
        for (int i = 0; i < supplySize; i++) {
            SupplyView supply = this.supplies.get(i);
            buffer.writeUtf(supply.id(), 32);
            buffer.writeUtf(supply.label(), 32);
            buffer.writeVarInt(supply.amount());
            buffer.writeVarInt(supply.threshold());
        }
        int integrationSize = Math.min(this.integrations.size(), 5);
        buffer.writeVarInt(integrationSize);
        for (int i = 0; i < integrationSize; i++) {
            IntegrationView integration = this.integrations.get(i);
            buffer.writeUtf(integration.id(), 32);
            buffer.writeUtf(integration.displayName(), 64);
            buffer.writeBoolean(integration.seen());
            buffer.writeBoolean(integration.installed());
            buffer.writeBoolean(integration.used());
            buffer.writeVarInt(integration.level());
            buffer.writeLong(integration.experience());
            int skillSize = Math.min(integration.skills().size(), 8);
            buffer.writeVarInt(skillSize);
            for (int skillIndex = 0; skillIndex < skillSize; skillIndex++) {
                IntegrationSkillView skill = integration.skills().get(skillIndex);
                buffer.writeUtf(skill.id(), 48);
                buffer.writeUtf(skill.displayName(), 64);
                buffer.writeUtf(skill.description(), 96);
                buffer.writeVarInt(skill.level());
                buffer.writeLong(skill.experience());
                buffer.writeLong(skill.experienceToNextLevel());
            }
        }
        buffer.writeBoolean(this.createInstalled);
        buffer.writeBoolean(this.createAvailable);
        buffer.writeVarInt(this.createRecipeCount);
        buffer.writeUtf(this.createMessage, 128);
        int createSize = Math.min(this.createRecipes.size(), 4);
        buffer.writeVarInt(createSize);
        for (int i = 0; i < createSize; i++) {
            CreateRecipeView recipe = this.createRecipes.get(i);
            buffer.writeUtf(recipe.category(), 48);
            buffer.writeUtf(recipe.recipeId(), 96);
            buffer.writeUtf(recipe.inputs(), 100);
            buffer.writeUtf(recipe.outputs(), 100);
            buffer.writeUtf(recipe.details(), 96);
        }
        buffer.writeVarInt(this.createStationCount);
        int stationSize = Math.min(this.createStations.size(), 6);
        buffer.writeVarInt(stationSize);
        for (int i = 0; i < stationSize; i++) {
            CreateStationView station = this.createStations.get(i);
            buffer.writeUtf(station.name(), 48);
            buffer.writeUtf(station.role(), 32);
            buffer.writeVarInt(station.x());
            buffer.writeVarInt(station.y());
            buffer.writeVarInt(station.z());
            buffer.writeUtf(station.status(), 48);
        }
        int planSize = Math.min(this.createPlans.size(), 4);
        buffer.writeVarInt(planSize);
        for (int i = 0; i < planSize; i++) {
            CreatePlanView plan = this.createPlans.get(i);
            buffer.writeLong(plan.id());
            buffer.writeUtf(plan.status(), 48);
            buffer.writeUtf(plan.input(), 64);
            buffer.writeUtf(plan.output(), 64);
            buffer.writeUtf(plan.notice(), 96);
            buffer.writeVarInt(plan.progress());
        }
    }

    private static BoryaTabletStatePayload read(RegistryFriendlyByteBuf buffer) {
        boolean present = buffer.readBoolean();
        boolean owner = buffer.readBoolean();
        boolean order = buffer.readBoolean();
        String activity = buffer.readUtf(128);
        String currentCraftItem = buffer.readUtf(96);
        String dimension = buffer.readUtf(128);
        int x = buffer.readVarInt();
        int y = buffer.readVarInt();
        int z = buffer.readVarInt();
        float health = buffer.readFloat();
        float maxHealth = buffer.readFloat();
        float satiety = buffer.readFloat();
        float energy = buffer.readFloat();
        int occupied = buffer.readVarInt();
        int total = buffer.readVarInt();
        int materialSize = Math.max(0, Math.min(8, buffer.readVarInt()));
        List<String> materials = new ArrayList<>(materialSize);
        for (int i = 0; i < materialSize; i++) {
            materials.add(buffer.readUtf(96));
        }
        int openOrderCount = Math.max(0, buffer.readVarInt());
        int orderSize = Math.max(0, Math.min(8, buffer.readVarInt()));
        List<OrderView> orders = new ArrayList<>(orderSize);
        for (int i = 0; i < orderSize; i++) {
            long id = buffer.readLong();
            String status = buffer.readUtf(32);
            int progress = Math.max(0, Math.min(100, buffer.readVarInt()));
            String description = buffer.readUtf(120);
            String requesterName = buffer.readUtf(32);
            orders.add(new OrderView(id, status, progress, description, requesterName));
        }
        int supplySize = Math.max(0, Math.min(7, buffer.readVarInt()));
        List<SupplyView> supplies = new ArrayList<>(supplySize);
        for (int i = 0; i < supplySize; i++) {
            String id = buffer.readUtf(32);
            String label = buffer.readUtf(32);
            int amount = Math.max(0, buffer.readVarInt());
            int threshold = Math.max(0, buffer.readVarInt());
            supplies.add(new SupplyView(id, label, amount, threshold));
        }
        int integrationSize = Math.max(0, Math.min(5, buffer.readVarInt()));
        List<IntegrationView> integrations = new ArrayList<>(integrationSize);
        for (int i = 0; i < integrationSize; i++) {
            String id = buffer.readUtf(32);
            String displayName = buffer.readUtf(64);
            boolean seen = buffer.readBoolean();
            boolean installed = buffer.readBoolean();
            boolean used = buffer.readBoolean();
            int level = Math.max(0, buffer.readVarInt());
            long experience = Math.max(0L, buffer.readLong());
            int skillSize = Math.max(0, Math.min(8, buffer.readVarInt()));
            List<IntegrationSkillView> skills = new ArrayList<>(skillSize);
            for (int skillIndex = 0; skillIndex < skillSize; skillIndex++) {
                skills.add(new IntegrationSkillView(
                        buffer.readUtf(48),
                        buffer.readUtf(64),
                        buffer.readUtf(96),
                        buffer.readVarInt(),
                        buffer.readLong(),
                        buffer.readLong()
                ));
            }
            integrations.add(new IntegrationView(id, displayName, seen, installed, used, level, experience, skills));
        }
        boolean createInstalled = buffer.readBoolean();
        boolean createAvailable = buffer.readBoolean();
        int createRecipeCount = Math.max(0, buffer.readVarInt());
        String createMessage = buffer.readUtf(128);
        int createSize = Math.max(0, Math.min(4, buffer.readVarInt()));
        List<CreateRecipeView> createRecipes = new ArrayList<>(createSize);
        for (int i = 0; i < createSize; i++) {
            createRecipes.add(new CreateRecipeView(
                    buffer.readUtf(48),
                    buffer.readUtf(96),
                    buffer.readUtf(100),
                    buffer.readUtf(100),
                    buffer.readUtf(96)
            ));
        }
        int createStationCount = Math.max(0, buffer.readVarInt());
        int stationSize = Math.max(0, Math.min(6, buffer.readVarInt()));
        List<CreateStationView> createStations = new ArrayList<>(stationSize);
        for (int i = 0; i < stationSize; i++) {
            createStations.add(new CreateStationView(
                    buffer.readUtf(48),
                    buffer.readUtf(32),
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    buffer.readUtf(48)
            ));
        }
        int planSize = Math.max(0, Math.min(4, buffer.readVarInt()));
        List<CreatePlanView> createPlans = new ArrayList<>(planSize);
        for (int i = 0; i < planSize; i++) {
            createPlans.add(new CreatePlanView(
                    buffer.readLong(), buffer.readUtf(48), buffer.readUtf(64),
                    buffer.readUtf(64), buffer.readUtf(96), buffer.readVarInt()));
        }
        return new BoryaTabletStatePayload(
                present, owner, order, activity, currentCraftItem, dimension, x, y, z,
                health, maxHealth, satiety, energy, occupied, total,
                materials, openOrderCount, orders, supplies, integrations,
                createInstalled, createAvailable, createRecipeCount, createMessage, createRecipes,
                createStationCount, createStations, createPlans
        );
    }

    public record OrderView(long id, String status, int progress, String description, String requesterName) {
        public OrderView {
            status = status == null ? "Ожидает" : status;
            progress = Math.max(0, Math.min(100, progress));
            description = description == null ? "" : description;
            requesterName = requesterName == null ? "" : requesterName;
        }
    }

    public record SupplyView(String id, String label, int amount, int threshold) {
        public SupplyView {
            id = id == null ? "" : id;
            label = label == null ? "" : label;
            amount = Math.max(0, amount);
            threshold = Math.max(0, threshold);
        }
    }

    public record IntegrationView(
            String id,
            String displayName,
            boolean seen,
            boolean installed,
            boolean used,
            int level,
            long experience,
            List<IntegrationSkillView> skills
    ) {
        public IntegrationView {
            id = id == null ? "" : id;
            displayName = displayName == null ? "" : displayName;
            level = Math.max(0, level);
            experience = Math.max(0L, experience);
            skills = skills == null ? List.of() : List.copyOf(skills);
        }
    }

    public record IntegrationSkillView(
            String id,
            String displayName,
            String description,
            int level,
            long experience,
            long experienceToNextLevel
    ) {
        public IntegrationSkillView {
            id = id == null ? "" : id;
            displayName = displayName == null ? "" : displayName;
            description = description == null ? "" : description;
            level = Math.max(0, Math.min(IntegrationSkillCatalog.MAX_LEVEL, level));
            experience = Math.max(0L, experience);
            experienceToNextLevel = Math.max(0L, experienceToNextLevel);
        }
    }

    public record CreateRecipeView(
            String category,
            String recipeId,
            String inputs,
            String outputs,
            String details
    ) {
        public CreateRecipeView {
            category = category == null ? "" : category;
            recipeId = recipeId == null ? "" : recipeId;
            inputs = inputs == null ? "" : inputs;
            outputs = outputs == null ? "" : outputs;
            details = details == null ? "" : details;
        }
    }

    public record CreatePlanView(long id, String status, String input, String output,
                                 String notice, int progress) {
        public CreatePlanView {
            id = Math.max(0L, id);
            status = status == null ? "" : status;
            input = input == null ? "" : input;
            output = output == null ? "" : output;
            notice = notice == null ? "" : notice;
            progress = Math.max(0, Math.min(100, progress));
        }
    }

    public record CreateStationView(String name, String role, int x, int y, int z, String status) {
        public CreateStationView {
            name = name == null ? "" : name;
            role = role == null ? "" : role;
            status = status == null ? "Состояние неизвестно" : status;
        }

        public String coordinates() {
            return x + " " + y + " " + z;
        }
    }
}
