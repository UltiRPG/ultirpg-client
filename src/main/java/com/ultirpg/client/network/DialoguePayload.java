package com.ultirpg.client.network;

import com.ultirpg.client.dialogue.DialogueImageStore.Item;
import com.ultirpg.client.dialogue.DialogueImageStore.Listing;
import com.ultirpg.client.dialogue.DialogueScene;
import com.ultirpg.client.dialogue.DialogueScene.Choice;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * S2C custom payload that opens, updates or ends the dialogue window, or lists the images. The server only sends it to clients whose
 * {@link DialogueReplyPayload#hello} matched its version.
 *
 * @param scene     only for {@link #OPEN} and {@link #UPDATE}, otherwise null
 * @param choiceIds server-side IDs of the scene's choices, in the same order
 * @param images    only for {@link #IMAGES}, otherwise null
 */
public record DialoguePayload(byte type, int session, int screen, DialogueScene scene, List<String> choiceIds,
                              Listing images) implements CustomPayload {

    public static final byte OPEN = 0;
    public static final byte UPDATE = 1;
    public static final byte END = 2;
    public static final byte IMAGES = 3;

    private static final int HASH_BYTES = 32;

    public static final Identifier CHANNEL_ID = Identifier.of("ultirpg", "dialogue");
    public static final CustomPayload.Id<DialoguePayload> ID = new CustomPayload.Id<>(CHANNEL_ID);

    public static final PacketCodec<RegistryByteBuf, DialoguePayload> CODEC = PacketCodec.of(
            (payload, buf) -> {
                throw new UnsupportedOperationException("Only the server sends dialogue screens");
            },
            DialoguePayload::read
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    private static DialoguePayload read(RegistryByteBuf buf) {
        byte type = buf.readByte();
        if (type == IMAGES) {
            return new DialoguePayload(type, 0, 0, null, List.of(), readImages(buf));
        }
        int session = buf.readInt();
        if (type == END) {
            return new DialoguePayload(type, session, 0, null, List.of(), null);
        }
        if (type != OPEN && type != UPDATE) {
            throw new DecoderException("Unknown dialogue message " + type);
        }
        int screen = buf.readInt();
        String speaker = readText(buf);
        String text = readText(buf);
        String background = readText(buf);
        boolean dimCharacter = buf.readBoolean();
        String image = readText(buf);
        int count = buf.readUnsignedByte();
        List<String> ids = new ArrayList<>(count);
        List<Choice> choices = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ids.add(readText(buf));
            choices.add(new Choice(readText(buf), buf.readBoolean()));
        }
        return new DialoguePayload(type, session, screen, new DialogueScene(speaker, text, choices, background,
                dimCharacter, image.isEmpty() ? null : image), List.copyOf(ids), null);
    }

    private static Listing readImages(RegistryByteBuf buf) {
        String address = readText(buf);
        int count = buf.readUnsignedShort();
        List<Item> items = new ArrayList<>();
        byte[] hash = new byte[HASH_BYTES];
        for (int i = 0; i < count; i++) {
            String id = readText(buf);
            buf.readBytes(hash);
            items.add(new Item(id, HexFormat.of().formatHex(hash), buf.readInt()));
        }
        return new Listing(address, items);
    }

    /** Unsigned short byte count followed by UTF-8. */
    private static String readText(RegistryByteBuf buf) {
        return buf.readCharSequence(buf.readUnsignedShort(), StandardCharsets.UTF_8).toString();
    }
}
