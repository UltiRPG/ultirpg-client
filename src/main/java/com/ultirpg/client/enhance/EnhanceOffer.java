package com.ultirpg.client.enhance;

/**
 * What one attempt on an item costs and how it can end. The chances are percentages.
 *
 * @param level   current level; a success leads to the next one
 * @param balance money the player has now
 */
public record EnhanceOffer(int level, double success, double failure, double criticalFailure, long price,
                           long balance) {

    public boolean affordable() {
        return balance >= price;
    }
}
