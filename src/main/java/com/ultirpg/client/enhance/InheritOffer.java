package com.ultirpg.client.enhance;

/**
 * What inheriting changes and costs.
 *
 * @param attack     attack power of the receiving item now
 * @param nextAttack its attack power after inheriting
 * @param gems       gems that disappear with the source
 * @param balance    money the player has now
 */
public record InheritOffer(double attack, double nextAttack, int gems, long price, long balance) {

    public boolean affordable() {
        return balance >= price;
    }
}
