package com.ultirpg.client.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;

/** C2S custom payload on the forge channel. Slots are player inventory slots, 0 to 35. */
public record ForgeReplyPayload(byte[] content) implements CustomPayload {

    /** Raise together with EnhanceChannel.VERSION in the core plugin whenever either payload changes. */
    public static final int PROTOCOL_VERSION = 2;

    private static final byte HELLO = 0;
    private static final byte CLOSE = 1;
    private static final byte SELECT = 2;
    private static final byte ENHANCE = 3;
    private static final byte SELECT_INHERIT = 4;
    private static final byte INHERIT = 5;

    public static final CustomPayload.Id<ForgeReplyPayload> ID = new CustomPayload.Id<>(ForgePayload.CHANNEL_ID);

    public static final PacketCodec<RegistryByteBuf, ForgeReplyPayload> CODEC = PacketCodec.of(
            (payload, buf) -> buf.writeBytes(payload.content),
            buf -> {
                throw new UnsupportedOperationException("Only the client sends forge requests");
            }
    );

    /** Servers of every version read this message, so its layout must never change. */
    public static ForgeReplyPayload hello(int version) {
        return withNumber(HELLO, version);
    }

    public static ForgeReplyPayload close(int session) {
        return withNumber(CLOSE, session);
    }

    public static ForgeReplyPayload select(int slot) {
        return new ForgeReplyPayload(new byte[]{SELECT, (byte) slot});
    }

    public static ForgeReplyPayload enhance(int offer) {
        return withNumber(ENHANCE, offer);
    }

    public static ForgeReplyPayload selectInherit(int source, int target) {
        return new ForgeReplyPayload(new byte[]{SELECT_INHERIT, (byte) source, (byte) target});
    }

    public static ForgeReplyPayload inherit(int offer) {
        return withNumber(INHERIT, offer);
    }

    private static ForgeReplyPayload withNumber(byte type, int number) {
        return new ForgeReplyPayload(new byte[]{type, (byte) (number >> 24), (byte) (number >> 16),
                (byte) (number >> 8), (byte) number});
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
