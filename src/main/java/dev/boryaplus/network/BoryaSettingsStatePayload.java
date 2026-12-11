package dev.boryaplus.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Authoritative preference state sent by the server to the requesting player. */
public record BoryaSettingsStatePayload(
        String communicationMode,
        boolean jokesEnabled,
        boolean autonomousSuggestionsEnabled
) implements CustomPacketPayload {
    public static final Type<BoryaSettingsStatePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("boryaplus", "settings_state")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, BoryaSettingsStatePayload> CODEC =
            StreamCodec.of((buffer, payload) -> payload.write(buffer), BoryaSettingsStatePayload::read);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeUtf(this.communicationMode, 16);
        buffer.writeBoolean(this.jokesEnabled);
        buffer.writeBoolean(this.autonomousSuggestionsEnabled);
    }

    private static BoryaSettingsStatePayload read(RegistryFriendlyByteBuf buffer) {
        return new BoryaSettingsStatePayload(
                buffer.readUtf(16),
                buffer.readBoolean(),
                buffer.readBoolean()
        );
    }
}
