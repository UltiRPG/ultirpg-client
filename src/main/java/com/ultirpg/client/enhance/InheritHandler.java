package com.ultirpg.client.enhance;

import net.minecraft.item.ItemStack;

/** Receives what the player does in an {@link InheritScreen}. */
public interface InheritHandler extends ForgeHandler {

    /** @return null for an item that cannot be enhanced at all */
    ForgeRank rank(ItemStack stack);

    /** Both items are chosen. Answer with {@link InheritScreen#show} or {@link InheritScreen#refuse}. */
    void select(int source, int target);

    /**
     * The player confirmed. Answer with {@link InheritScreen#finish} or {@link InheritScreen#cancel}; the source
     * glows and waits until then.
     */
    void inherit(int source, int target);
}
