package com.ultirpg.client.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/**
 * C2S custom payload on the dialogue channel: the client's version, an answer, a closed window,
 * or a request for a piece of an image.
 *
 * @param value  version for {@link #HELLO}, offset for {@link #GET}, otherwise the session
 * @param screen only used by {@link #ANSWER}
 * @param text   choice for {@link #ANSWER}, image hash for {@link #GET}
 * @param urgent only used by {@link #GET}
 */
public record DialogueReplyPayload(byte type, int value, int screen, String text, boolean urgent)
        implements CustomPayload {

    /** Raise together with DialogueChannel.VERSION in the core plugin whenever either payload changes. */
    public static final int PROTOCOL_VERSION = 5;

    public static final byte HELLO = 0;
    public static final byte ANSWER = 1;
    public static final byte CLOSE = 2;
    public static final byte GET = 3;

    public static final CustomPayload.Id<DialogueReplyPayload> ID = new CustomPayload.Id<>(DialoguePayload.CHANNEL_ID);

    public static final PacketCodec<RegistryByteBuf, DialogueReplyPayload> CODEC = PacketCodec.of(
            DialogueReplyPayload::write,
            buf -> {
                throw new UnsupportedOperationException("Only the client sends dialogue replies");
            }
    );

    /** Servers of every version read this message, so its layout must never change. */
    public static DialogueReplyPayload hello(int version) {
        return new DialogueReplyPayload(HELLO, version, 0, "", false);
    }

    public static DialogueReplyPayload answer(int session, int screen, String choice) {
        return new DialogueReplyPayload(ANSWER, session, screen, choice, false);
    }

    public static DialogueReplyPayload close(int session) {
        return new DialogueReplyPayload(CLOSE, session, 0, "", false);
    }

    public static DialogueReplyPayload get(String hash, int offset, boolean urgent) {
        return new DialogueReplyPayload(GET, offset, 0, hash, urgent);
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    private void write(RegistryByteBuf buf) {
        buf.writeByte(type);
        if (type == GET) {
            buf.writeBytes(HexFormat.of().parseHex(text));
            buf.writeInt(value);
            buf.writeBoolean(urgent);
            return;
        }
        buf.writeInt(value);
        if (type == ANSWER) {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            buf.writeInt(screen);
            buf.writeShort(bytes.length);
            buf.writeBytes(bytes);
        }
    }
}
