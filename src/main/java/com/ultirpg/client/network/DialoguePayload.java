package com.ultirpg.client.network;

import com.ultirpg.client.dialogue.DialogueImageStore.Item;
import com.ultirpg.client.dialogue.DialogueScene;
import com.ultirpg.client.dialogue.DialogueScene.Choice;
import com.ultirpg.client.dialogue.DialogueScene.Place;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * S2C custom payload that opens, updates or ends the dialogue window, lists the images or carries a part of one. The server only sends it to clients whose
 * {@link DialogueReplyPayload#hello} matched its version.
 *
 * @param scene     only for {@link #OPEN} and {@link #UPDATE}, otherwise null
 * @param choiceIds server-side IDs of the scene's choices, in the same order
 * @param images    only for {@link #IMAGES}, otherwise empty
 * @param piece     only for {@link #PIECE}, otherwise null
 */
public record DialoguePayload(byte type, int session, int screen, DialogueScene scene, List<String> choiceIds,
                              List<Item> images, Piece piece) implements CustomPayload {

    /** Part of an image file. */
    public record Piece(String hash, int offset, byte[] content) {
    }

    public static final byte OPEN = 0;
    public static final byte UPDATE = 1;
    public static final byte END = 2;
    public static final byte IMAGES = 3;
    public static final byte PIECE = 4;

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
            return new DialoguePayload(type, 0, 0, null, List.of(), readImages(buf), null);
        }
        if (type == PIECE) {
            return new DialoguePayload(type, 0, 0, null, List.of(), List.of(), readPiece(buf));
        }
        int session = buf.readInt();
        if (type == END) {
            return new DialoguePayload(type, session, 0, null, List.of(), List.of(), null);
        }
        if (type != OPEN && type != UPDATE) {
            throw new DecoderException("Unknown dialogue message " + type);
        }
        int screen = buf.readInt();
        String speaker = readText(buf);
        String text = readText(buf);
        String background = readText(buf);
        boolean dimCharacter = buf.readBoolean();
        String picture = readText(buf);
        Map<Place, String> characters = new EnumMap<>(Place.class);
        for (Place place : Place.values()) {
            String image = readText(buf);
            if (!image.isEmpty()) {
                characters.put(place, image);
            }
        }
        int speaking = buf.readUnsignedByte();
        if (speaking > Place.values().length) {
            throw new DecoderException("Unknown dialogue place " + speaking);
        }
        int count = buf.readUnsignedByte();
        List<String> ids = new ArrayList<>(count);
        List<Choice> choices = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ids.add(readText(buf));
            choices.add(new Choice(readText(buf), buf.readBoolean()));
        }
        return new DialoguePayload(type, session, screen, new DialogueScene(speaker, text, choices, background,
                dimCharacter, picture, characters, speaking == 0 ? null : Place.values()[speaking - 1]), List.copyOf(ids),
                List.of(), null);
    }

    private static List<Item> readImages(RegistryByteBuf buf) {
        int count = buf.readUnsignedShort();
        List<Item> items = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String id = readText(buf);
            items.add(new Item(id, readHash(buf), buf.readInt()));
        }
        return items;
    }

    private static Piece readPiece(RegistryByteBuf buf) {
        String hash = readHash(buf);
        int offset = buf.readInt();
        byte[] content = new byte[buf.readableBytes()];
        buf.readBytes(content);
        return new Piece(hash, offset, content);
    }

    private static String readHash(RegistryByteBuf buf) {
        byte[] hash = new byte[HASH_BYTES];
        buf.readBytes(hash);
        return HexFormat.of().formatHex(hash);
    }

    /** Unsigned short byte count followed by UTF-8. */
    private static String readText(RegistryByteBuf buf) {
        return buf.readCharSequence(buf.readUnsignedShort(), StandardCharsets.UTF_8).toString();
    }
}
