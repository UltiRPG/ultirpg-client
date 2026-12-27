package com.ultirpg.client.dialogue;

import com.ultirpg.client.dialogue.DialogueScene.Place;
import net.minecraft.client.font.TextHandler;
import net.minecraft.text.StringVisitable;
import net.minecraft.text.Style;

import java.util.ArrayList;
import java.util.List;

/**
 * Positions of every dialogue element in GUI pixels, computed from the scaled screen size only.
 */
public record DialogueLayout(Rect box, Rect name, Rect text, Rect logButton, Rect skipButton, Rect log,
                             int choiceTextWidth, List<ChoiceBox> choices) {

    public static final int LINES_PER_PAGE = 4;
    public static final int LINE_HEIGHT = 13;
    public static final int CHOICE_LINE_HEIGHT = 10;

    private static final int BOX_HEIGHT = 88;
    private static final int MAX_CHARACTER_HEIGHT = 380;
    private static final int PADDING = 11;
    private static final int MAX_TEXT_WIDTH = 606;
    /** Border, number and right margin around the choice text. */
    private static final int CHOICE_EXTRA_WIDTH = 31;

    public record Rect(int x, int y, int w, int h) {
        public boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }

        public int right() {
            return x + w;
        }

        public int bottom() {
            return y + h;
        }
    }

    public record ChoiceBox(Rect rect, List<StringVisitable> lines) {
    }

    public static DialogueLayout compute(int width, int height, TextHandler font,
                                         StringVisitable speaker, List<? extends StringVisitable> choices) {
        Rect box = new Rect(6, height - BOX_HEIGHT - 4, width - 12, BOX_HEIGHT);
        Rect name = new Rect(box.x + 6, box.y - 15, (int) Math.ceil(font.getWidth(speaker)) + 16, 16);
        Rect text = new Rect(box.x + PADDING, box.y + PADDING,
                Math.min(box.w - PADDING * 2, MAX_TEXT_WIDTH), LINES_PER_PAGE * LINE_HEIGHT);
        // Above the box, on the same row as the name.
        Rect skip = new Rect(box.right() - 6 - 34, name.y, 34, 13);
        Rect logButton = new Rect(skip.x - 38, skip.y, 34, 13);
        int logWidth = Math.min(width - 40, 440);
        Rect log = new Rect((width - logWidth) / 2, 14, logWidth, height - 28);

        double longest = choices.stream().mapToDouble(font::getWidth).max().orElse(0);
        int choiceWidth = Math.max(Math.max(180, Math.round(width * 0.38f)),
                (int) Math.ceil(longest) + CHOICE_EXTRA_WIDTH + 1);
        choiceWidth = Math.min(choiceWidth, Math.min(width - 24, Math.max(320, Math.round(width * 0.5f))));
        int choiceTextWidth = choiceWidth - CHOICE_EXTRA_WIDTH;
        return new DialogueLayout(box, name, text, logButton, skip, log, choiceTextWidth,
                placeChoices(width, height, name.y - 6, choiceWidth, wrapAll(font, choices, choiceTextWidth)));
    }

    /** Right end and top of the "continue" arrow, in the lower right corner of the box. */
    public int hintRight() {
        return box.right() - PADDING;
    }

    public int hintY() {
        return box.bottom() - 18;
    }

    /** The whole picture, standing on the bottom of the screen. Only the part above the box is drawn. */
    public Rect character(Place place, int imageWidth, int imageHeight) {
        int screenHeight = box.bottom() + 4;
        int h = Math.min(screenHeight - 6, MAX_CHARACTER_HEIGHT);
        int w = Math.round(h * imageWidth / (float) imageHeight);
        int x = switch (place) {
            case LEFT -> box.x - 2;
            case CENTER -> box.x + (box.w - w) / 2;
            case RIGHT -> box.right() - w + 2;
        };
        return new Rect(x, screenHeight - h, w, h);
    }

    /** An illustration, as large as fits above the box without cutting anything off. */
    public Rect picture(int imageWidth, int imageHeight) {
        float scale = Math.min((box.w + 12) / (float) imageWidth, box.y / (float) imageHeight);
        int w = Math.round(imageWidth * scale);
        int h = Math.round(imageHeight * scale);
        return new Rect(box.x + (box.w - w) / 2, (box.y - h) / 2, w, h);
    }

    private static List<List<StringVisitable>> wrapAll(TextHandler font, List<? extends StringVisitable> texts,
                                                       int width) {
        List<List<StringVisitable>> result = new ArrayList<>();
        for (StringVisitable text : texts) {
            result.add(wrap(font, text, width));
        }
        return result;
    }

    /** Centers the choices, moves them up when they would reach the dialogue box, and tightens them if needed. */
    private static List<ChoiceBox> placeChoices(int width, int height, int bottomLimit, int choiceWidth,
                                                List<List<StringVisitable>> rows) {
        int lineCount = rows.stream().mapToInt(List::size).sum();
        int gap = 5;
        int padding = height >= 330 ? 15 : 11;
        int total = total(rows.size(), lineCount, gap, padding);
        while (total > bottomLimit - 4 && (gap > 1 || padding > 5)) {
            if (gap > 1) {
                gap--;
            } else {
                padding--;
            }
            total = total(rows.size(), lineCount, gap, padding);
        }
        int y = Math.max(2, Math.min((height - total) / 2, bottomLimit - total));
        List<ChoiceBox> result = new ArrayList<>();
        for (List<StringVisitable> lines : rows) {
            Rect rect = new Rect((width - choiceWidth) / 2, y, choiceWidth,
                    lines.size() * CHOICE_LINE_HEIGHT + padding);
            result.add(new ChoiceBox(rect, lines));
            y += rect.h + gap;
        }
        return List.copyOf(result);
    }

    private static int total(int rows, int lines, int gap, int padding) {
        return lines * CHOICE_LINE_HEIGHT + rows * padding + Math.max(0, rows - 1) * gap;
    }

    /** Word wrap that always returns at least one line. */
    public static List<StringVisitable> wrap(TextHandler font, StringVisitable text, int width) {
        List<StringVisitable> lines = font.wrapLines(text, width, Style.EMPTY);
        return lines.isEmpty() ? List.of(StringVisitable.EMPTY) : lines;
    }
}
