package com.ultirpg.client.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * C2S custom payload carrying a custom RPG menu index (0-4).
 */
public record MenuKeyPayload(byte menuIndex) implements CustomPayload {

    public static final Identifier CHANNEL_ID = Identifier.of("ultirpg", "menu_key");
    public static final CustomPayload.Id<MenuKeyPayload> ID = new CustomPayload.Id<>(CHANNEL_ID);

    public static final PacketCodec<RegistryByteBuf, MenuKeyPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.BYTE, MenuKeyPayload::menuIndex,
            MenuKeyPayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
