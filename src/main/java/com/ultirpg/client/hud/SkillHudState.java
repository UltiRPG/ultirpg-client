package com.ultirpg.client.hud;

import com.ultirpg.client.network.SkillHudPayload;
import com.ultirpg.client.network.SkillHudPayload.SlotData;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.CustomModelDataComponent;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.List;

/**
 * Holds the latest synced 6-slot skill HUD state with client-side ItemStack caching
 * and monotonic nanosecond cooldown interpolation.
 */
public class SkillHudState {

    private final SlotEntry[] slots = new SlotEntry[SkillHudPayload.SLOT_COUNT];
    private boolean visible;
    private long updatedAtNanos;

    public SkillHudState() {
        clear();
    }

    public void update(SkillHudPayload payload) {
        this.visible = payload.visible();
        this.updatedAtNanos = System.nanoTime();

        List<SlotData> incoming = payload.slots();
        for (int i = 0; i < SkillHudPayload.SLOT_COUNT; i++) {
            SlotData next = i < incoming.size() ? incoming.get(i) : SlotData.UNBOUND;
            SlotEntry prev = slots[i];

            ItemStack stack = ItemStack.EMPTY;
            if (next.bound()) {
                if (prev != null && prev.data().bound()
                        && prev.data().itemId().equals(next.itemId())
                        && prev.data().customModelData() == next.customModelData()
                        && !prev.stack().isEmpty()) {
                    stack = prev.stack();
                } else {
                    stack = buildItemStack(next.itemId(), next.customModelData());
                }
            }
            slots[i] = new SlotEntry(next, stack);
        }
    }

    public void clear() {
        this.visible = false;
        this.updatedAtNanos = 0L;
        for (int i = 0; i < SkillHudPayload.SLOT_COUNT; i++) {
            slots[i] = SlotEntry.EMPTY;
        }
    }

    public boolean isVisible() {
        return visible;
    }

    public SlotEntry getSlot(int index) {
        return slots[index];
    }

    public long getRemainingCooldownMs(int index, long nowNanos) {
        SlotData data = slots[index].data();
        if (!data.bound() || data.remainingCooldownMs() <= 0 || updatedAtNanos == 0L) {
            return 0L;
        }
        long elapsedMs = Math.max(0L, (nowNanos - updatedAtNanos) / 1_000_000L);
        return Math.max(0L, data.remainingCooldownMs() - elapsedMs);
    }

    public float getCooldownProgress(int index, long nowNanos) {
        long remainingMs = getRemainingCooldownMs(index, nowNanos);
        int totalMs = slots[index].data().totalCooldownMs();
        if (remainingMs <= 0L || totalMs <= 0) {
            return 0.0f;
        }
        return Math.min(1.0f, Math.max(0.0f, (float) remainingMs / (float) totalMs));
    }

    private static ItemStack buildItemStack(String itemId, int customModelData) {
        Identifier identifier = Identifier.tryParse(itemId);
        Item item = (identifier != null && Registries.ITEM.containsId(identifier))
                ? Registries.ITEM.get(identifier)
                : Items.BOOK;
        ItemStack stack = new ItemStack(item);
        if (customModelData != 0) {
            stack.set(DataComponentTypes.CUSTOM_MODEL_DATA, new CustomModelDataComponent(customModelData));
        }
        return stack;
    }

    public record SlotEntry(SlotData data, ItemStack stack) {
        public static final SlotEntry EMPTY = new SlotEntry(SlotData.UNBOUND, ItemStack.EMPTY);
    }
}
