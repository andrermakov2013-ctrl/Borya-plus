package dev.boryaplus.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client request for a fresh server-authoritative Borya tablet snapshot. */
public record BoryaTabletRequestPayload() implements CustomPacketPayload {
    public static final Type<BoryaTabletRequestPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("boryaplus", "tablet_request")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, BoryaTabletRequestPayload> CODEC =
            StreamCodec.unit(new BoryaTabletRequestPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
