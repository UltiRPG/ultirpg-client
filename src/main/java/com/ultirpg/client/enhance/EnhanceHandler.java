package com.ultirpg.client.enhance;

/** Receives what the player does in an {@link EnhanceScreen}. Slots are player inventory slots, 0 to 35. */
public interface EnhanceHandler {

    /** Answer with {@link EnhanceScreen#show} or {@link EnhanceScreen#refuse}. */
    void select(int slot);

    /** Answer with {@link EnhanceScreen#finish}. The hammer waits for it before the last hit. */
    void enhance(int slot);

    /** The window closed, possibly before the hammer finished. */
    void closed();
}
