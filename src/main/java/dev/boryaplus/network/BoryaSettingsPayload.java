package dev.boryaplus.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client request or update for one player's saved Borya preferences. */
public record BoryaSettingsPayload(
        boolean request,
        String communicationMode,
        boolean jokesEnabled,
        boolean autonomousSuggestionsEnabled
) implements CustomPacketPayload {
    public static final Type<BoryaSettingsPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("boryaplus", "settings")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, BoryaSettingsPayload> CODEC =
            StreamCodec.of((buffer, payload) -> payload.write(buffer), BoryaSettingsPayload::read);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeBoolean(this.request);
        buffer.writeUtf(this.communicationMode, 16);
        buffer.writeBoolean(this.jokesEnabled);
        buffer.writeBoolean(this.autonomousSuggestionsEnabled);
    }

    private static BoryaSettingsPayload read(RegistryFriendlyByteBuf buffer) {
        return new BoryaSettingsPayload(
                buffer.readBoolean(),
                buffer.readUtf(16),
                buffer.readBoolean(),
                buffer.readBoolean()
        );
    }
}
