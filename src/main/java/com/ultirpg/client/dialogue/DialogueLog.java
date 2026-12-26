package com.ultirpg.client.dialogue;

import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.StringVisitable;
import net.minecraft.text.Text;
import net.minecraft.util.Language;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything said in the current dialogue. Lives and dies with its {@link DialogueScreen}.
 */
final class DialogueLog {

    private static final int HEADER = 22;
    private static final int LINE = 12;

    private record Entry(String speaker, String text, boolean answer) {
    }

    private record Block(Entry entry, boolean current, List<StringVisitable> lines, int y, int height) {
    }

    private final List<Entry> entries = new ArrayList<>();
    private List<Block> blocks = List.of();
    private int contentHeight;
    private double scroll;
    private boolean open;

    void addLine(String speaker, String text) {
        entries.add(new Entry(speaker, text, false));
    }

    void addAnswer(String player, String text) {
        entries.add(new Entry(player, text, true));
    }

    boolean isOpen() {
        return open;
    }

    void close() {
        open = false;
    }

    /** Opens at the most recent line. */
    void open(TextRenderer font, Rect panel) {
        open = true;
        layout(font, panel);
        scroll = maxScroll(panel);
    }

    void layout(TextRenderer font, Rect panel) {
        List<Block> result = new ArrayList<>();
        int y = 6;
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            List<StringVisitable> lines = DialogueLayout.wrap(font.getTextHandler(),
                    DialogueText.parse(entry.text), panel.w() - (entry.answer ? 46 : 34));
            int height = LINE + lines.size() * LINE;
            result.add(new Block(entry, i == entries.size() - 1, lines, y, height));
            y += height + 7;
        }
        blocks = result;
        contentHeight = y;
        scroll = Math.min(scroll, maxScroll(panel));
    }

    void scroll(double amount, Rect panel) {
        scroll = MathHelper.clamp(scroll - amount * LINE * 2, 0, maxScroll(panel));
    }

    private static int viewHeight(Rect panel) {
        return panel.h() - HEADER - 4;
    }

    private int maxScroll(Rect panel) {
        return Math.max(0, contentHeight - viewHeight(panel));
    }

    static Rect closeButton(Rect panel) {
        return new Rect(panel.right() - 44, panel.y() + 4, 34, 13);
    }

    void render(DrawContext context, TextRenderer font, Rect panel, int mouseX, int mouseY) {
        context.fill(0, 0, context.getScaledWindowWidth(), context.getScaledWindowHeight(), 0x99000000);
        context.fill(panel.x(), panel.y(), panel.right(), panel.bottom(), 0xFF17131A);
        context.drawBorder(panel.x(), panel.y(), panel.w(), panel.h(), 0xFFC9A45C);
        context.drawText(font, Text.translatable("dialogue.ultirpg.history"),
                panel.x() + 10, panel.y() + 7, 0xFFFFD76A, true);
        DialogueScreen.drawButton(context, font, closeButton(panel),
                Text.translatable("dialogue.ultirpg.close"), closeButton(panel).contains(mouseX, mouseY));
        context.fill(panel.x() + 8, panel.y() + 20, panel.right() - 10, panel.y() + 21, 0xFF5B4B3D);

        int top = panel.y() + HEADER;
        int view = viewHeight(panel);
        context.enableScissor(panel.x() + 1, top, panel.right() - 1, top + view);
        for (Block block : blocks) {
            int y = top + block.y - (int) scroll;
            if (y + block.height >= top && y - 3 < top + view) {
                renderBlock(context, font, panel, block, y);
            }
        }
        context.disableScissor();

        int max = maxScroll(panel);
        if (max > 0) {
            int bar = Math.max(12, view * view / contentHeight);
            int y = top + (int) ((view - bar) * scroll / max);
            context.fill(panel.right() - 6, y, panel.right() - 3, y + bar, 0xFF8A7046);
        }
    }

    private static void renderBlock(DrawContext context, TextRenderer font, Rect panel, Block block, int y) {
        int x = panel.x();
        boolean answer = block.entry.answer;
        if (answer || block.current) {
            context.fill(x + 8, y - 3, panel.right() - 16, y + block.height, answer ? 0xFF1B2A38 : 0xFF2B2430);
            context.fill(x + 8, y - 3, x + 10, y + block.height, answer ? 0xFF8FD0FF : 0xFFFFD76A);
        }
        int nameEnd = context.drawText(font, DialogueText.parse(block.entry.speaker), x + 14, y,
                answer ? 0xFF8FD0FF : 0xFFFFD76A, true);
        if (answer || block.current) {
            context.drawText(font, Text.translatable(answer
                    ? "dialogue.ultirpg.chosen" : "dialogue.ultirpg.current"), nameEnd + 6, y, 0xFFA89F92, true);
        }
        if (answer) {
            context.drawText(font, "▶", x + 14, y + LINE, 0xFF8FD0FF, true);
        }
        for (int i = 0; i < block.lines.size(); i++) {
            context.drawText(font, Language.getInstance().reorder(block.lines.get(i)),
                    x + (answer ? 26 : 14), y + LINE + i * LINE, 0xFFFFFFFF, true);
        }
    }
}
