package com.ultirpg.client.network;

import com.ultirpg.client.enhance.EnhanceOffer;
import com.ultirpg.client.enhance.EnhanceResult;
import com.ultirpg.client.enhance.ForgeSettings;
import com.ultirpg.client.enhance.InheritOffer;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * S2C custom payload for the enhancement and inheritance windows. The server only sends it to clients whose
 * {@link ForgeReplyPayload#hello} matched its version.
 */
public record ForgePayload(Message message) implements CustomPayload {

    public sealed interface Message {
    }

    public record Settings(ForgeSettings settings) implements Message {
    }

    public record Open(int session) implements Message {
    }

    public record End() implements Message {
    }

    /** @param id what the client sends back to accept this offer */
    public record Offer(int slot, int id, EnhanceOffer offer) implements Message {
    }

    /** @param highest the item already has the highest level */
    public record Refuse(int slot, boolean highest) implements Message {
    }

    /** @param next the following attempt, or null at the highest level */
    public record Result(EnhanceResult result, int id, EnhanceOffer next) implements Message {
    }

    public record OfferInherit(int source, int target, int id, InheritOffer offer) implements Message {
    }

    public record RefuseInherit(int source, int target) implements Message {
    }

    public record Inherited() implements Message {
    }

    /** The requested attempt or inheritance did not happen. */
    public record Cancel() implements Message {
    }

    public static final Identifier CHANNEL_ID = Identifier.of("ultirpg", "forge");
    public static final CustomPayload.Id<ForgePayload> ID = new CustomPayload.Id<>(CHANNEL_ID);

    public static final PacketCodec<RegistryByteBuf, ForgePayload> CODEC = PacketCodec.of(
            (payload, buf) -> {
                throw new UnsupportedOperationException("Only the server sends forge messages");
            },
            buf -> new ForgePayload(read(buf))
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    private static Message read(RegistryByteBuf buf) {
        byte type = buf.readByte();
        return switch (type) {
            case 0 -> new Settings(readSettings(buf));
            case 1 -> new Open(buf.readInt());
            case 2 -> new End();
            case 3 -> new Offer(buf.readByte(), buf.readInt(), readOffer(buf));
            case 4 -> new Refuse(buf.readByte(), buf.readBoolean());
            case 5 -> {
                EnhanceResult result = readResult(buf);
                yield buf.readBoolean() ? new Result(result, buf.readInt(), readOffer(buf)) : new Result(result, 0, null);
            }
            case 6 -> new OfferInherit(buf.readByte(), buf.readByte(), buf.readInt(), new InheritOffer(buf.readDouble(),
                    buf.readDouble(), buf.readUnsignedByte(), buf.readLong(), buf.readLong()));
            case 7 -> new RefuseInherit(buf.readByte(), buf.readByte());
            case 8 -> new Inherited();
            case 9 -> new Cancel();
            default -> throw new DecoderException("Unknown forge message " + type);
        };
    }

    private static ForgeSettings readSettings(RegistryByteBuf buf) {
        Map<Integer, double[]> attacks = new HashMap<>();
        Map<String, Integer> items = new HashMap<>();
        int tiers = buf.readUnsignedByte();
        for (int i = 0; i < tiers; i++) {
            int tier = buf.readUnsignedByte();
            double[] attack = new double[buf.readUnsignedByte() + 1];
            for (int level = 1; level < attack.length; level++) {
                attack[level] = buf.readDouble();
            }
            attacks.put(tier, attack);
            int count = buf.readUnsignedShort();
            for (int item = 0; item < count; item++) {
                items.put(readText(buf), tier);
            }
        }
        return new ForgeSettings(attacks, items);
    }

    private static EnhanceResult readResult(RegistryByteBuf buf) {
        int result = buf.readUnsignedByte();
        if (result >= EnhanceResult.values().length) {
            throw new DecoderException("Unknown enhancement result " + result);
        }
        return EnhanceResult.values()[result];
    }

    private static EnhanceOffer readOffer(RegistryByteBuf buf) {
        int level = buf.readUnsignedByte();
        double attack = buf.readDouble();
        double nextAttack = buf.readDouble();
        double success = buf.readDouble();
        double failure = buf.readDouble();
        double criticalFailure = buf.readDouble();
        long price = buf.readLong();
        long balance = buf.readLong();
        int count = buf.readUnsignedByte();
        List<EnhanceOffer.Material> materials = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            materials.add(new EnhanceOffer.Material(readText(buf), buf.readInt(), buf.readInt()));
        }
        return new EnhanceOffer(level, attack, nextAttack, success, failure, criticalFailure, price, balance,
                materials);
    }

    /** Unsigned short byte count followed by UTF-8. */
    private static String readText(RegistryByteBuf buf) {
        return buf.readCharSequence(buf.readUnsignedShort(), StandardCharsets.UTF_8).toString();
    }
}
