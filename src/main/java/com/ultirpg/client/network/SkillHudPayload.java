package com.ultirpg.client.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * S2C custom payload carrying the 6 bound skill slots' icons, mana states, and cooldowns.
 */
public record SkillHudPayload(boolean visible, List<SlotData> slots) implements CustomPayload {

    public static final byte PROTOCOL_VERSION = 1;
    public static final int SLOT_COUNT = 6;
    private static final int MAX_ITEM_ID_BYTES = 256;

    public static final Identifier CHANNEL_ID = Identifier.of("ultirpg", "skill_hud");
    public static final CustomPayload.Id<SkillHudPayload> ID = new CustomPayload.Id<>(CHANNEL_ID);

    public static final PacketCodec<RegistryByteBuf, SkillHudPayload> CODEC = PacketCodec.of(
            (payload, buf) -> payload.write(buf),
            SkillHudPayload::read
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    private void write(RegistryByteBuf buf) {
        buf.writeByte(PROTOCOL_VERSION);
        buf.writeByte(visible ? 0x01 : 0x00);
        buf.writeByte(slots.size());
        for (SlotData slot : slots) {
            int stateFlags = (slot.bound() ? 0x01 : 0)
                    | (slot.outOfMana() ? 0x02 : 0)
                    | (slot.passive() ? 0x04 : 0);
            buf.writeByte(stateFlags);
            if (slot.bound()) {
                byte[] idBytes = slot.itemId().getBytes(StandardCharsets.UTF_8);
                buf.writeShort(idBytes.length);
                buf.writeBytes(idBytes);
                buf.writeInt(slot.customModelData());
                buf.writeInt(slot.remainingCooldownMs());
                buf.writeInt(slot.totalCooldownMs());
            }
        }
    }

    private static SkillHudPayload read(RegistryByteBuf buf) {
        byte version = buf.readByte();
        if (version != PROTOCOL_VERSION) {
            if (buf.readableBytes() > 0) {
                buf.skipBytes(buf.readableBytes());
            }
            return emptyHidden();
        }

        byte flags = buf.readByte();
        boolean visible = (flags & 0x01) != 0;
        int count = buf.readUnsignedByte();

        List<SlotData> parsed = new ArrayList<>(SLOT_COUNT);
        for (int i = 0; i < count; i++) {
            int stateFlags = buf.readUnsignedByte();
            boolean bound = (stateFlags & 0x01) != 0;
            boolean outOfMana = (stateFlags & 0x02) != 0;
            boolean passive = (stateFlags & 0x04) != 0;

            SlotData slot = SlotData.UNBOUND;
            if (bound) {
                int idLen = buf.readUnsignedShort();
                if (idLen > MAX_ITEM_ID_BYTES || idLen > buf.readableBytes()) {
                    if (buf.readableBytes() > 0) {
                        buf.skipBytes(buf.readableBytes());
                    }
                    return emptyHidden();
                }
                byte[] idBytes = new byte[idLen];
                buf.readBytes(idBytes);
                String itemId = new String(idBytes, StandardCharsets.UTF_8);
                int customModelData = buf.readInt();
                int remainingMs = Math.max(0, buf.readInt());
                int totalMs = Math.max(remainingMs, buf.readInt());
                slot = new SlotData(true, outOfMana, passive, itemId, customModelData, remainingMs, totalMs);
            }
            if (i < SLOT_COUNT) {
                parsed.add(slot);
            }
        }

        while (parsed.size() < SLOT_COUNT) {
            parsed.add(SlotData.UNBOUND);
        }
        return new SkillHudPayload(visible, List.copyOf(parsed));
    }

    private static SkillHudPayload emptyHidden() {
        List<SlotData> empty = new ArrayList<>(SLOT_COUNT);
        for (int i = 0; i < SLOT_COUNT; i++) {
            empty.add(SlotData.UNBOUND);
        }
        return new SkillHudPayload(false, List.copyOf(empty));
    }

    public record SlotData(
            boolean bound,
            boolean outOfMana,
            boolean passive,
            String itemId,
            int customModelData,
            int remainingCooldownMs,
            int totalCooldownMs
    ) {
        public static final SlotData UNBOUND = new SlotData(false, false, false, "", 0, 0, 0);
    }
}
