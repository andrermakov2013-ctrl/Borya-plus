package dev.boryaplus.network;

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
        List<OrderView> orders
) implements CustomPacketPayload {
    public static final Type<BoryaTabletStatePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("boryaplus", "tablet_state")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, BoryaTabletStatePayload> CODEC =
            StreamCodec.of((buffer, payload) -> payload.write(buffer), BoryaTabletStatePayload::read);

    public BoryaTabletStatePayload {
        currentActivity = currentActivity == null ? "" : currentActivity;
        dimension = dimension == null ? "" : dimension;
        materials = materials == null ? List.of() : List.copyOf(materials);
        orders = orders == null ? List.of() : List.copyOf(orders);
        openOrderCount = Math.max(0, openOrderCount);
    }

    public static BoryaTabletStatePayload missing(
            boolean viewerIsOwner, int openOrderCount, List<OrderView> orders) {
        return new BoryaTabletStatePayload(
                false, viewerIsOwner, false, "", "", 0, 0, 0,
                0.0F, 20.0F, 0.0F, 0.0F, 0, 0, List.of(),
                openOrderCount, orders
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
    }

    private static BoryaTabletStatePayload read(RegistryFriendlyByteBuf buffer) {
        boolean present = buffer.readBoolean();
        boolean owner = buffer.readBoolean();
        boolean order = buffer.readBoolean();
        String activity = buffer.readUtf(128);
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
        return new BoryaTabletStatePayload(
                present, owner, order, activity, dimension, x, y, z,
                health, maxHealth, satiety, energy, occupied, total,
                materials, openOrderCount, orders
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
}
