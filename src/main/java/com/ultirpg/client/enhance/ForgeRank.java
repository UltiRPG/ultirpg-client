package com.ultirpg.client.enhance;

/** What decides whether one item can inherit from another. */
public record ForgeRank(int tier, int level) {

    boolean canGive() {
        return level > 0;
    }

    boolean canReceive(ForgeRank source) {
        return tier == source.tier && level < source.level;
    }
}
