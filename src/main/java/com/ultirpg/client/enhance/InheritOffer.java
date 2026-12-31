package com.ultirpg.client.enhance;

/**
 * What inheriting changes and costs.
 *
 * @param damage     extra damage of the receiving item now, in percent
 * @param nextDamage extra damage after inheriting, in percent
 * @param gems       gems that disappear with the source
 * @param balance    money the player has now
 */
public record InheritOffer(double damage, double nextDamage, int gems, long price, long balance) {

    public boolean affordable() {
        return balance >= price;
    }
}
