package com.ultirpg.client.enhance;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The part of the server's enhancement settings that items are described with. Items only carry their level, so a
 * changed setting shows on every item right away.
 *
 * @param damages extra damage in percent for each tier; the index is the level, up to the highest one
 * @param items   tier of each item that can be enhanced, by MMOItems type and ID ("SWORD EXAMPLE")
 */
public record ForgeSettings(Map<Integer, double[]> damages, Map<String, Integer> items) {

    static final ForgeSettings NONE = new ForgeSettings(Map.of(), Map.of());

    /** Written by EnhanceData in the core plugin. */
    private static final String LEVEL = "ULTIRPG_ENHANCE_LEVEL";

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

    /** Adds the level to the name and explains tier and effect below it. */
    void describe(ItemStack stack, List<Text> lines) {
        ForgeRank rank = rank(stack);
        if (rank == null || lines.isEmpty()) {
            return;
        }
        double[] damage = damages.get(rank.tier());
        int highest = damage.length - 1;
        List<Text> added = new ArrayList<>();
        added.add(Text.translatable("forge.ultirpg.tier", rank.tier()).formatted(Formatting.GRAY));
        if (rank.level() > 0) {
            lines.set(0, Text.literal("+" + rank.level() + " ").formatted(Formatting.GOLD).append(lines.getFirst()));
            // A level above a lowered maximum keeps only the effect of the maximum
            added.add(line("forge.ultirpg.effect", damage[Math.min(rank.level(), highest)], Formatting.YELLOW));
        }
        added.add(rank.level() < highest ? line("forge.ultirpg.next", damage[rank.level() + 1], Formatting.DARK_GRAY)
                : Text.translatable("forge.ultirpg.highest").formatted(Formatting.DARK_GRAY));
        lines.addAll(1, added);
    }

    private static MutableText line(String key, double damage, Formatting color) {
        return Text.translatable(key, ForgeScreen.percent(damage)).formatted(color);
    }
}
