package com.ultirpg.client.enhance;

/** Receives what the player does in an {@link EnhanceScreen}. */
public interface EnhanceHandler extends ForgeHandler {

    /** Answer with {@link EnhanceScreen#show} or {@link EnhanceScreen#refuse}. */
    void select(int slot);

    /**
     * Answer with {@link EnhanceScreen#finish} or {@link EnhanceScreen#cancel}. The hammer waits for it before the
     * last hit.
     */
    void enhance(int slot);
}
