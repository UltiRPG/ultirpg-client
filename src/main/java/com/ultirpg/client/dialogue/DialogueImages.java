package com.ultirpg.client.dialogue;

import net.minecraft.util.Identifier;

/**
 * Looks up character and background images by ID. Returning null draws the scene without the image.
 */
@FunctionalInterface
public interface DialogueImages {

    Image find(String id);

    /** The texture's colours are multiplied by its alpha, so transparent pixels cannot tint the edges. */
    record Image(Identifier texture, int width, int height) {
    }
}
