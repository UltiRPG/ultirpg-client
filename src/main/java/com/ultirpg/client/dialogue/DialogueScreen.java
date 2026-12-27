package com.ultirpg.client.dialogue;

import com.ultirpg.client.dialogue.DialogueLayout.ChoiceBox;
import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import com.ultirpg.client.dialogue.DialogueScene.Choice;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.OrderedText;
import net.minecraft.text.StringVisitable;
import net.minecraft.text.Text;
import net.minecraft.util.Language;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The dialogue window. Its owner feeds scenes through {@link #show} and finishes with {@link #end};
 * one instance stays open for the whole dialogue so the log covers all of it.
 */
public final class DialogueScreen extends Screen {

    private static final int CHOICE_DELAY_MS = 120;
    private static final int CHOICE_INTERVAL_MS = 80;
    private static final int CHOICE_DROP_MS = 180;
    /** 40 letters a second. */
    private static final int LETTER_MS = 25;
    /** Ends a skip that runs through a loop of single answers. */
    private static final int MAX_SKIPPED_SCENES = 200;

    private static final int COLOR_GOLD = 0xFFFFD76A;
    private static final int COLOR_FRAME = 0xFFC9A45C;
    private static final int COLOR_CHOICE_FRAME = 0xFF8A7046;
    private static final int COLOR_ACCENT = 0xFF6D2430;

    private final DialogueHandler handler;
    private final DialogueStage stage;
    private final DialogueLog log = new DialogueLog();
    /** Keys pressed in this window; they must not reach the game when it closes. */
    private final Set<Integer> pressedKeys = new HashSet<>();
    /** Keys already down when the window opened; their repeats are not input for the dialogue. */
    private final Set<Integer> heldBefore = new HashSet<>();

    private DialogueScene scene;
    private DialogueLayout layout;
    private List<StringVisitable> lines = List.of();
    private int page;
    private int pageLetters;
    /** When the page started to type itself, or 0 when all of it shows. */
    private long typingSince;
    /** Start of the choice animation, still ahead while the last page is typed, or -1 before the last page. */
    private long choicesSince = -1;
    private int chosen = -1;
    private boolean notified;
    private boolean opened;

    private boolean skipping;
    private boolean insideSkip;
    private int skippedScenes;

    public DialogueScreen(DialogueScene first, DialogueHandler handler, DialogueImages images) {
        super(DialogueText.parse(first.speaker()));
        this.handler = handler;
        stage = new DialogueStage(images);
        setScene(first);
    }

    // ---- owner side

    /** Replaces the current scene, normally in response to {@link DialogueHandler#choose}. */
    public void show(DialogueScene next) {
        setScene(next);
        if (skipping) {
            stage.snap();
        }
        if (client != null) {
            relayout();
        }
        continueSkip();
    }

    /**
     * Ends the dialogue. The last screen has no choices and stays until the player dismisses it, which
     * {@link DialogueHandler#closed} still reports. Any other screen closes here without that.
     */
    public void end() {
        skipping = false;
        if (!scene.choices().isEmpty()) {
            notified = true;
            leave();
        }
    }

    private void setScene(DialogueScene next) {
        scene = next;
        lines = List.of();
        page = 0;
        chosen = -1;
        choicesSince = -1;
        log.addLine(next.speaker(), next.text());
    }

    // ---- state

    public DialogueScene scene() {
        return scene;
    }

    public DialogueLayout layout() {
        return layout;
    }

    public int page() {
        return page;
    }

    public int pageCount() {
        return Math.max(1, MathHelper.ceilDiv(lines.size(), DialogueLayout.LINES_PER_PAGE));
    }

    public List<StringVisitable> pageLines() {
        int from = page * DialogueLayout.LINES_PER_PAGE;
        return lines.subList(from, Math.min(lines.size(), from + DialogueLayout.LINES_PER_PAGE));
    }

    public boolean isLogOpen() {
        return log.isOpen();
    }

    /** True while the letters of this page are still appearing. */
    public boolean isTyping() {
        return lettersShown() < pageLetters;
    }

    private long lettersShown() {
        return typingSince == 0 ? pageLetters : (Util.getMeasuringTimeMs() - typingSince) / LETTER_MS;
    }

    /** True once backgrounds and characters have finished changing. */
    public boolean isStageStill() {
        return stage.isStill();
    }

    private boolean choicesShown() {
        return choicesSince >= 0 && Util.getMeasuringTimeMs() >= choicesSince;
    }

    /** True once every choice of the last page has finished moving in. */
    public boolean choicesSettled() {
        return choicesShown() && (layout.choices().isEmpty()
                || choiceProgress(layout.choices().size() - 1) >= 1);
    }

    private boolean onLastPage() {
        return page >= pageCount() - 1;
    }

    private boolean waiting() {
        return chosen >= 0;
    }

    private float choiceProgress(int index) {
        long elapsed = Util.getMeasuringTimeMs() - choicesSince - CHOICE_DELAY_MS - (long) index * CHOICE_INTERVAL_MS;
        return choicesSince < 0 ? 0 : MathHelper.clamp(elapsed / (float) CHOICE_DROP_MS, 0, 1);
    }

    @Override
    protected void init() {
        if (!opened) {
            opened = true;
            long window = client.getWindow().getHandle();
            for (int key = GLFW.GLFW_KEY_SPACE; key <= GLFW.GLFW_KEY_KP_9; key++) {
                if (isDialogueKey(key) && InputUtil.isKeyPressed(window, key)) {
                    heldBefore.add(key);
                }
            }
        }
        relayout();
    }

    /** Lays out a new scene, or the current one again for another size while keeping the reading position. */
    private void relayout() {
        boolean fresh = lines.isEmpty();
        boolean wasLast = !fresh && onLastPage();
        int readBefore = lettersBefore(page * DialogueLayout.LINES_PER_PAGE);

        List<Text> buttons = scene.continuesWithoutButton() ? List.of() : scene.choices().stream()
                .map(choice -> choice.blank() ? Text.literal("…") : (Text) DialogueText.parse(choice.text())).toList();
        layout = DialogueLayout.compute(width, height, textRenderer.getTextHandler(),
                DialogueText.parse(scene.speaker()), buttons);
        lines = DialogueLayout.wrap(textRenderer.getTextHandler(), DialogueText.parse(scene.text()),
                layout.text().w());

        page = 0;
        while (!onLastPage()
                && (wasLast || lettersBefore((page + 1) * DialogueLayout.LINES_PER_PAGE) <= readBefore)) {
            page++;
        }
        if (fresh) {
            turnTo(0, !skipping);
        } else {
            long since = choicesShown() ? choicesSince : Util.getMeasuringTimeMs();
            turnTo(page, false);
            choicesSince = onLastPage() ? since : -1;
        }
        if (skipping) {
            choicesSince = -1; // no choices while lines fly by
        }
        if (log.isOpen()) {
            log.layout(textRenderer, layout.log());
        }
    }

    private void turnTo(int next, boolean type) {
        page = next;
        pageLetters = pageLines().stream().map(StringVisitable::getString)
                .mapToInt(line -> line.codePointCount(0, line.length())).sum();
        long now = Util.getMeasuringTimeMs();
        typingSince = type ? now : 0;
        choicesSince = onLastPage() ? now + (type ? (long) pageLetters * LETTER_MS : 0) : -1;
    }

    /** Wrapping drops spaces at line ends, so positions are counted without spaces. */
    private int lettersBefore(int line) {
        return lines.stream().limit(line)
                .mapToInt(text -> (int) text.getString().chars().filter(c -> !Character.isWhitespace(c)).count())
                .sum();
    }

    // ---- actions

    private void advance() {
        if (waiting()) {
            return;
        }
        if (isTyping()) {
            turnTo(page, false);
        } else if (!onLastPage()) {
            turnTo(page + 1, true);
        } else if (scene.choices().isEmpty()) {
            leave();
        } else if (scene.continuesWithoutButton()) {
            choose(0);
        } else {
            finishAnimation();
        }
    }

    private void finishAnimation() {
        if (!choicesSettled()) {
            choicesSince = 0;
        }
    }

    private void pick(int index) {
        if (waiting() || !choicesShown() || index >= layout.choices().size()) {
            return;
        }
        if (choiceProgress(index) < 1) {
            finishAnimation();
        } else {
            choose(index);
        }
    }

    private void choose(int index) {
        Choice choice = scene.choices().get(index);
        chosen = index;
        if (!choice.blank()) {
            log.addAnswer(client.getSession().getUsername(), choice.text());
        }
        handler.choose(index);
    }

    private void skip() {
        if (!waiting() && !skipping) {
            skipping = true;
            skippedScenes = 0;
            stage.snap();
            continueSkip();
        }
    }

    /** Answers single choices until a real decision or the end. The owner may reply immediately or later. */
    private void continueSkip() {
        if (insideSkip) {
            return;
        }
        insideSkip = true;
        try {
            while (skipping && !waiting()) {
                if (scene.choices().size() != 1 || scene.choices().get(0).ends()
                        || skippedScenes++ >= MAX_SKIPPED_SCENES) {
                    skipping = false;
                    turnTo(pageCount() - 1, false);
                    choicesSince = 0;
                } else {
                    choose(0);
                }
            }
        } finally {
            insideSkip = false;
        }
    }

    private void toggleLog() {
        if (log.isOpen()) {
            log.close();
        } else {
            log.open(textRenderer, layout.log());
        }
    }

    // ---- closing

    @Override
    public void close() {
        leave();
    }

    private void leave() {
        MinecraftClient minecraft = MinecraftClient.getInstance();
        if (minecraft.currentScreen != this) {
            return;
        }
        minecraft.setScreen(null);
        // Closing restores every physically held key. Without this, Space would make the player jump.
        for (int key : pressedKeys) {
            KeyBinding.setKeyPressed(InputUtil.Type.KEYSYM.createFromCode(key), false);
        }
    }

    @Override
    public void removed() {
        if (!notified) {
            notified = true;
            handler.closed();
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    // ---- input

    private static boolean isDialogueKey(int key) {
        return key == GLFW.GLFW_KEY_SPACE || key == GLFW.GLFW_KEY_S || key == GLFW.GLFW_KEY_L || digit(key) > 0;
    }

    private static int digit(int key) {
        if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_9) {
            return key - GLFW.GLFW_KEY_0;
        }
        return key >= GLFW.GLFW_KEY_KP_1 && key <= GLFW.GLFW_KEY_KP_9 ? key - GLFW.GLFW_KEY_KP_0 : 0;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (log.isOpen()) {
                log.close();
            } else {
                leave();
            }
            return true;
        }
        if (!isDialogueKey(key)) {
            return false;
        }
        // A held key repeats. Only the first press counts, or holding a key would answer scene after scene.
        if (heldBefore.contains(key) || !pressedKeys.add(key)
                || (modifiers & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) != 0) {
            return true;
        }
        if (key == GLFW.GLFW_KEY_L) {
            toggleLog();
        } else if (log.isOpen()) {
            return true;
        } else if (key == GLFW.GLFW_KEY_SPACE) {
            advance();
        } else if (key == GLFW.GLFW_KEY_S) {
            skip();
        } else {
            pick(digit(key) - 1);
        }
        return true;
    }

    @Override
    public boolean keyReleased(int key, int scanCode, int modifiers) {
        heldBefore.remove(key);
        return pressedKeys.remove(key);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return true;
        }
        if (log.isOpen()) {
            if (!layout.log().contains(mouseX, mouseY)
                    || DialogueLog.closeButton(layout.log()).contains(mouseX, mouseY)) {
                log.close();
            }
        } else if (layout.logButton().contains(mouseX, mouseY)) {
            toggleLog();
        } else if (layout.skipButton().contains(mouseX, mouseY)) {
            skip();
        } else {
            int hovered = choiceAt(mouseX, mouseY);
            if (hovered >= 0) {
                pick(hovered);
            } else {
                advance();
            }
        }
        return true;
    }

    private int choiceAt(double mouseX, double mouseY) {
        if (choicesShown() && !log.isOpen()) {
            for (int i = 0; i < layout.choices().size(); i++) {
                if (layout.choices().get(i).rect().contains(mouseX, mouseY)) {
                    return i;
                }
            }
        }
        return -1;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (log.isOpen()) {
            log.scroll(vertical, layout.log());
        }
        return true;
    }

    // ---- drawing

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        stage.render(context, scene, layout, width, height, choicesShown());
        drawBox(context, mouseX, mouseY);
        drawChoices(context, waiting() ? chosen : choiceAt(mouseX, mouseY));
        if (log.isOpen()) {
            // Glyphs sit slightly in front of fills, so the panel has to move forward to cover the text below it.
            context.getMatrices().push();
            context.getMatrices().translate(0, 0, 100);
            log.render(context, textRenderer, layout.log(), mouseX, mouseY);
            context.getMatrices().pop();
        }
    }

    private void drawBox(DrawContext context, int mouseX, int mouseY) {
        Rect box = layout.box();
        context.fill(box.x(), box.y(), box.right(), box.bottom(), 0xE617131A);
        context.drawBorder(box.x(), box.y(), box.w(), box.h(), COLOR_FRAME);
        context.drawBorder(box.x() + 1, box.y() + 1, box.w() - 2, box.h() - 2, 0xFF000000);
        context.drawBorder(box.x() + 2, box.y() + 2, box.w() - 4, box.h() - 4, 0xFF4A3A2A);

        if (!scene.speaker().isBlank()) {
            Rect name = layout.name();
            context.fill(name.x(), name.y(), name.right(), name.bottom(), COLOR_ACCENT);
            context.drawBorder(name.x(), name.y(), name.w(), name.h(), COLOR_FRAME);
            context.drawText(textRenderer, DialogueText.parse(scene.speaker()), name.x() + 8, name.y() + 4,
                    COLOR_GOLD, true);
        }
        long letters = lettersShown();
        List<StringVisitable> visible = pageLines();
        for (int i = 0; i < visible.size() && letters > 0; i++) {
            context.drawText(textRenderer, firstLetters(visible.get(i), letters), layout.text().x(),
                    layout.text().y() + i * DialogueLayout.LINE_HEIGHT + 1, 0xFFFFFFFF, true);
            String line = visible.get(i).getString();
            letters -= line.codePointCount(0, line.length());
        }

        boolean buttons = !log.isOpen();
        drawButton(context, textRenderer, layout.logButton(), Text.translatable("dialogue.ultirpg.log"),
                buttons && layout.logButton().contains(mouseX, mouseY));
        drawButton(context, textRenderer, layout.skipButton(), Text.translatable("dialogue.ultirpg.skip"),
                buttons && layout.skipButton().contains(mouseX, mouseY));

        boolean clickToContinue = !isTyping() && (!onLastPage() || layout.choices().isEmpty() && !waiting());
        if (clickToContinue) {
            int arrowX = layout.hintRight() - textRenderer.getWidth("▼");
            if (Util.getMeasuringTimeMs() / 500 % 2 == 0) {
                context.drawText(textRenderer, "▼", arrowX, layout.hintY(), COLOR_GOLD, true);
            }
            if (pageCount() > 1) {
                String progress = (page + 1) + "/" + pageCount();
                context.drawText(textRenderer, progress, arrowX - 5 - textRenderer.getWidth(progress), layout.hintY(),
                        COLOR_GOLD, true);
            }
        }
    }

    private static OrderedText firstLetters(StringVisitable line, long count) {
        OrderedText whole = Language.getInstance().reorder(line);
        return visitor -> {
            long[] left = {count}; // the shadow and the text each visit once
            return whole.accept((index, style, letter) -> left[0]-- > 0 && visitor.accept(index, style, letter));
        };
    }

    private void drawChoices(DrawContext context, int highlighted) {
        if (!choicesShown()) {
            return;
        }
        for (int i = 0; i < layout.choices().size(); i++) {
            float linear = choiceProgress(i);
            float progress = 1 - (1 - linear) * (1 - linear);
            int opaque = Math.round(255 * progress);
            if (opaque < 8) {
                continue; // the font renderer treats near-zero alpha as opaque
            }
            ChoiceBox choice = layout.choices().get(i);
            Rect rect = choice.rect();
            boolean active = i == highlighted;
            int y = rect.y() - Math.round(10 * (1 - progress));
            context.fill(rect.x(), y, rect.right(), y + rect.h(),
                    withAlpha(active ? COLOR_ACCENT : 0x1D1820, Math.round((active ? 0xE6 : 0xCC) * progress)));
            context.drawBorder(rect.x(), y, rect.w(), rect.h(),
                    withAlpha(active ? COLOR_GOLD : COLOR_CHOICE_FRAME, opaque));
            int textY = y + (rect.h() - choice.lines().size() * DialogueLayout.CHOICE_LINE_HEIGHT) / 2 + 1;
            context.drawText(textRenderer, String.valueOf(i + 1), rect.x() + 9, textY,
                    withAlpha(COLOR_GOLD, opaque), true);
            for (int line = 0; line < choice.lines().size(); line++) {
                context.drawText(textRenderer, Language.getInstance().reorder(choice.lines().get(line)),
                        rect.x() + 23, textY + line * DialogueLayout.CHOICE_LINE_HEIGHT,
                        withAlpha(0xFFFFFF, opaque), true);
            }
        }
    }

    static void drawButton(DrawContext context, TextRenderer font, Rect rect, Text label, boolean hovered) {
        context.fill(rect.x(), rect.y(), rect.right(), rect.bottom(), hovered ? COLOR_ACCENT : 0xFF2B2430);
        context.drawBorder(rect.x(), rect.y(), rect.w(), rect.h(), COLOR_CHOICE_FRAME);
        context.drawText(font, label, rect.x() + (rect.w() - font.getWidth(label)) / 2, rect.y() + 2,
                0xFFE9DCC0, true);
    }

    private static int withAlpha(int rgb, int alpha) {
        return (rgb & 0xFFFFFF) | alpha << 24;
    }
}
