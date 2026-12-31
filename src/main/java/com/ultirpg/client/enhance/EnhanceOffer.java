package com.ultirpg.client.enhance;

import java.util.List;

/**
 * What one attempt on an item costs and how it can end. The chances are percentages.
 *
 * @param level      current level; a success leads to the next one
 * @param attack     attack power now
 * @param nextAttack attack power after a success
 * @param balance    money the player has now
 * @param materials  items the attempt uses up, at most two
 */
public record EnhanceOffer(int level, double attack, double nextAttack, double success, double failure,
                           double criticalFailure, long price, long balance, List<Material> materials) {

    /** @param held how many the player has */
    public record Material(String name, int amount, int held) {
    }

    public boolean affordable() {
        return balance >= price;
    }

    public boolean hasMaterials() {
        return materials.stream().allMatch(material -> material.held() >= material.amount());
    }
}
