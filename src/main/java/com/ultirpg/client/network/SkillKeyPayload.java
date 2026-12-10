package com.ultirpg.client.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * C2S custom payload carrying a custom skill key slot index (0-4) and action type.
 */
public record SkillKeyPayload(byte slotIndex, byte actionType) implements CustomPayload {

    public static final byte ACTION_PRESS = 0;
    public static final byte ACTION_HOLD_START = 1;
    public static final byte ACTION_RELEASE = 2;

    public static final Identifier CHANNEL_ID = Identifier.of("ultirpg", "skill_key");
    public static final CustomPayload.Id<SkillKeyPayload> ID = new CustomPayload.Id<>(CHANNEL_ID);

    // Paper PluginMessageListener reads raw bytes in the exact write order: slotIndex, actionType.
    public static final PacketCodec<RegistryByteBuf, SkillKeyPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.BYTE, SkillKeyPayload::slotIndex,
            PacketCodecs.BYTE, SkillKeyPayload::actionType,
            SkillKeyPayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
