package com.ultirpg.client.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;

import java.nio.charset.StandardCharsets;

/**
 * C2S custom payload on the dialogue channel: the client's version, an answer, or a closed window.
 *
 * @param value  version for {@link #HELLO}, otherwise the session
 * @param screen only used by {@link #ANSWER}
 * @param choice only used by {@link #ANSWER}
 */
public record DialogueReplyPayload(byte type, int value, int screen, String choice) implements CustomPayload {

    /** Raise together with DialogueChannel.VERSION in the core plugin whenever either payload changes. */
    public static final int PROTOCOL_VERSION = 2;

    public static final byte HELLO = 0;
    public static final byte ANSWER = 1;
    public static final byte CLOSE = 2;

    public static final CustomPayload.Id<DialogueReplyPayload> ID = new CustomPayload.Id<>(DialoguePayload.CHANNEL_ID);

    public static final PacketCodec<RegistryByteBuf, DialogueReplyPayload> CODEC = PacketCodec.of(
            DialogueReplyPayload::write,
            buf -> {
                throw new UnsupportedOperationException("Only the client sends dialogue replies");
            }
    );

    /** Servers of every version read this message, so its layout must never change. */
    public static DialogueReplyPayload hello(int version) {
        return new DialogueReplyPayload(HELLO, version, 0, "");
    }

    public static DialogueReplyPayload answer(int session, int screen, String choice) {
        return new DialogueReplyPayload(ANSWER, session, screen, choice);
    }

    public static DialogueReplyPayload close(int session) {
        return new DialogueReplyPayload(CLOSE, session, 0, "");
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    private void write(RegistryByteBuf buf) {
        buf.writeByte(type);
        buf.writeInt(value);
        if (type == ANSWER) {
            byte[] bytes = choice.getBytes(StandardCharsets.UTF_8);
            buf.writeInt(screen);
            buf.writeShort(bytes.length);
            buf.writeBytes(bytes);
        }
    }
}
