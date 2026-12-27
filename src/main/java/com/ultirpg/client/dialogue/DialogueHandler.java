package com.ultirpg.client.dialogue;

/**
 * Receives what the player does in a {@link DialogueScreen}.
 */
public interface DialogueHandler {

    /**
     * The player answered. Called at most once per scene; the screen ignores input until
     * {@link DialogueScreen#show} or {@link DialogueScreen#end} follows.
     */
    void choose(int index);

    /** The player closed the window, also after the last screen of an ended dialogue. Called at most once. */
    void closed();
}
