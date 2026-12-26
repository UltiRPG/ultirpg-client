package com.ultirpg.client.dialogue;

import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Turns the {@code &} and {@code §} color codes used in dialogue files into styled text.
 */
public final class DialogueText {

    private DialogueText() {
    }

    public static MutableText parse(String raw) {
        MutableText result = Text.empty();
        StringBuilder run = new StringBuilder();
        Style style = Style.EMPTY;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\r') {
                continue;
            }
            Formatting code = (c == '&' || c == '§') && i + 1 < raw.length()
                    ? Formatting.byCode(raw.charAt(i + 1)) : null;
            if (code == null) {
                run.append(c);
                continue;
            }
            if (!run.isEmpty()) {
                result.append(Text.literal(run.toString()).setStyle(style));
                run.setLength(0);
            }
            style = style.withExclusiveFormatting(code);
            i++;
        }
        return result.append(Text.literal(run.toString()).setStyle(style));
    }
}
