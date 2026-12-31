package com.ultirpg.client.enhance;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The part of the server's enhancement settings that items are described with. Items only carry their level, so a
 * changed setting shows on every item right away.
 *
 * @param attacks how much higher the attack power is than at +0, in percent, for each tier; the index is the level, up
 *                to the highest one
 * @param items   tier of each item that can be enhanced, by MMOItems type and ID ("SWORD EXAMPLE")
 */
public record ForgeSettings(Map<Integer, double[]> attacks, Map<String, Integer> items) {

    static final ForgeSettings NONE = new ForgeSettings(Map.of(), Map.of());

    /** Written by EnhanceData in the core plugin. */
    private static final String LEVEL = "ULTIRPG_ENHANCE_LEVEL";
    /** Written by MMOItems: attack power with gems, without enhancement. */
    private static final String ATTACK = "MMOITEMS_ATTACK_DAMAGE";

    /** @return null for an item that cannot be enhanced */
    @SuppressWarnings("deprecation") // the copying getter would copy every item in the inventory on every frame
    ForgeRank rank(ItemStack stack) {
        NbtComponent data = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (data == null || stack.getCount() != 1) {
            return null;
        }
        NbtCompound nbt = data.getNbt();
        Integer tier = items.get(nbt.getString("MMOITEMS_ITEM_TYPE") + " " + nbt.getString("MMOITEMS_ITEM_ID"));
        return tier == null ? null : new ForgeRank(tier, nbt.getInt(LEVEL));
    }

    /** Adds the level to the name and explains tier and attack power below it. */
    @SuppressWarnings("deprecation") // rank has made sure that there is data
    void describe(ItemStack stack, List<Text> lines) {
        ForgeRank rank = rank(stack);
        if (rank == null || lines.isEmpty()) {
            return;
        }
        double[] added = attacks.get(rank.tier());
        int highest = added.length - 1;
        double base = stack.get(DataComponentTypes.CUSTOM_DATA).getNbt().getDouble(ATTACK);
        List<Text> explained = new ArrayList<>();
        explained.add(Text.translatable("forge.ultirpg.tier", rank.tier()).formatted(Formatting.GRAY));
        if (rank.level() > 0) {
            lines.set(0, Text.literal("+" + rank.level() + " ").formatted(Formatting.GOLD).append(lines.getFirst()));
            // A level above a lowered maximum keeps only the effect of the maximum
            double bonus = base * added[Math.min(rank.level(), highest)] / 100;
            explained.add(Text.translatable("forge.ultirpg.attack", ForgeScreen.number(base + bonus),
                    ForgeScreen.number(bonus)).formatted(Formatting.YELLOW));
        }
        explained.add((rank.level() < highest ? Text.translatable("forge.ultirpg.next",
                ForgeScreen.number(base * (1 + added[rank.level() + 1] / 100)))
                : Text.translatable("forge.ultirpg.highest")).formatted(Formatting.DARK_GRAY));
        lines.addAll(1, explained);
    }
}
