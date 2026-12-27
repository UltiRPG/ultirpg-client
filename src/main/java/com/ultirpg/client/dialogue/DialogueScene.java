package com.ultirpg.client.dialogue;

import java.util.List;
import java.util.Map;

/**
 * One dialogue screen as sent by its owner. The mod itself ships no lines or images.
 *
 * @param background   {@code none}, {@code dim}, {@code black} or an image ID
 * @param dimCharacter draws the characters below the veil instead of above it
 * @param picture      image ID of an illustration shown whole instead of the background, or empty
 * @param characters   character image ID per place, without the empty places
 * @param speaking     place of the character to emphasise, or null to show everyone alike
 * @param choices      empty on the last screen, which the player only dismisses
 */
public record DialogueScene(String speaker, String text, List<Choice> choices,
                            String background, boolean dimCharacter, String picture, Map<Place, String> characters,
                            Place speaking) {

    public static final String BACKGROUND_NONE = "none";
    public static final String BACKGROUND_DIM = "dim";
    public static final String BACKGROUND_BLACK = "black";

    /** Where a character stands. The protocol uses this order. */
    public enum Place { LEFT, CENTER, RIGHT }

    public DialogueScene {
        characters = Map.copyOf(characters);
        choices = List.copyOf(choices);
        background = background == null ? BACKGROUND_NONE : background;
    }

    /**
     * @param ends true when no line follows this answer, so skipping has to stop here
     */
    public record Choice(String text, boolean ends) {

        /** A blank answer has no button; the player moves on with a click or Space. */
        public boolean blank() {
            return DialogueText.parse(text).getString().isBlank();
        }
    }

    /** True when the only answer is blank. */
    boolean continuesWithoutButton() {
        return choices.size() == 1 && choices.get(0).blank();
    }
}
