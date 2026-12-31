package com.ultirpg.client.enhance;

/** What both tabs of the forge window tell their owner. Slots are player inventory slots, 0 to 35. */
public interface ForgeHandler {

    /** The player chose the other tab. Show its window right away; {@link #closed} is not called for this one. */
    void open(ForgeTab tab);

    /** The window closed, possibly before the motion finished. */
    void closed();
}
