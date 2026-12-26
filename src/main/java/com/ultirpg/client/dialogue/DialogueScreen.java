package com.ultirpg.client.dialogue;

import com.mojang.blaze3d.systems.RenderSystem;
import com.ultirpg.client.dialogue.DialogueImages.Image;
import com.ultirpg.client.dialogue.DialogueLayout.ChoiceBox;
import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import com.ultirpg.client.dialogue.DialogueScene.Choice;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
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
    private static final int VEIL_FADE_MS = 200;
    /** Ends a skip that runs through a loop of single answers. */
    private static final int MAX_SKIPPED_SCENES = 200;

    private static final int VEIL_COLOR = 0x303034;
    private static final int VEIL_ALPHA = 0x99;
    private static final int COLOR_GOLD = 0xFFFFD76A;
    private static final int COLOR_FRAME = 0xFFC9A45C;
    private static final int COLOR_CHOICE_FRAME = 0xFF8A7046;
    private static final int COLOR_ACCENT = 0xFF6D2430;

    private final DialogueHandler handler;
    private final DialogueImages images;
    private final DialogueLog log = new DialogueLog();
    /** Keys pressed in this window; they must not reach the game when it closes. */
    private final Set<Integer> pressedKeys = new HashSet<>();
    /** Keys already down when the window opened; their repeats are not input for the dialogue. */
    private final Set<Integer> heldBefore = new HashSet<>();

    private DialogueScene scene;
    private DialogueLayout layout;
    private List<StringVisitable> lines = List.of();
    private int page;
    /** Start of the choice animation, or -1 before the last page is reached. */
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
        this.images = images;
        setScene(first);
    }

    // ---- owner side

    /** Replaces the current scene, normally in response to {@link DialogueHandler#choose}. */
    public void show(DialogueScene next) {
        setScene(next);
        if (client != null) {
            relayout();
        }
        continueSkip();
    }

    /**
     * Ends the dialogue without calling {@link DialogueHandler#closed}. The last screen has no choices and
     * stays until the player dismisses it.
     */
    public void end() {
        notified = true;
        skipping = false;
        if (!scene.choices().isEmpty()) {
            leave();
        }
    }

    private void setScene(DialogueScene next) {
        scene = next;
        page = 0;
        chosen = -1;
        choicesSince = -1;
        log.addLine(next.speaker(), next.text());
    }

    // ---- state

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

    /** True once every choice of the last page has finished moving in. */
    public boolean choicesSettled() {
        return choicesSince >= 0 && (layout.choices().isEmpty()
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

    /** Recomputes everything for the current size while keeping the reading position. */
    private void relayout() {
        boolean wasLast = choicesSince >= 0;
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
        if (onLastPage() && !wasLast) {
            choicesSince = Util.getMeasuringTimeMs();
        }
        if (log.isOpen()) {
            log.layout(textRenderer, layout.log());
        }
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
        if (!onLastPage()) {
            page++;
            if (onLastPage()) {
                choicesSince = Util.getMeasuringTimeMs();
            }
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
        if (waiting() || !onLastPage() || index >= layout.choices().size()) {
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
                    page = pageCount() - 1;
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
        if (choicesSince >= 0 && !log.isOpen()) {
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
        Image picture = drawBackground(context);
        if (!scene.dimCharacter()) {
            drawVeil(context, picture);
        }
        drawCharacter(context);
        if (scene.dimCharacter()) {
            drawVeil(context, picture);
        }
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

    private boolean isPictureBackground() {
        return switch (scene.background()) {
            case DialogueScene.BACKGROUND_NONE, DialogueScene.BACKGROUND_DIM, DialogueScene.BACKGROUND_BLACK -> false;
            default -> true;
        };
    }

    private Image drawBackground(DrawContext context) {
        if (scene.background().equals(DialogueScene.BACKGROUND_BLACK)) {
            context.fill(0, 0, width, height, 0xFF000000);
        }
        Image picture = isPictureBackground() ? images.find(scene.background()) : null;
        if (picture != null) {
            // Cover the screen, keep the ratio and cut the edges that stick out.
            float scale = Math.max(width / (float) picture.width(), height / (float) picture.height());
            int visibleWidth = Math.min(picture.width(), Math.round(width / scale));
            int visibleHeight = Math.min(picture.height(), Math.round(height / scale));
            drawImage(context, picture, new Rect(0, 0, width, height),
                    (picture.width() - visibleWidth) / 2, (picture.height() - visibleHeight) / 2,
                    visibleWidth, visibleHeight);
        }
        return picture;
    }

    /** Drawn at most once per frame: always for dim, only behind choices for black and pictures. */
    private void drawVeil(DrawContext context, Image picture) {
        boolean black = scene.background().equals(DialogueScene.BACKGROUND_BLACK);
        float strength = 0;
        if (scene.background().equals(DialogueScene.BACKGROUND_DIM)) {
            strength = 1;
        } else if ((black || picture != null) && choicesSince >= 0 && !layout.choices().isEmpty()) {
            strength = MathHelper.clamp((Util.getMeasuringTimeMs() - choicesSince) / (float) VEIL_FADE_MS, 0, 1);
        }
        if (strength > 0) {
            context.fill(0, 0, width, height, withAlpha(black ? 0 : VEIL_COLOR, Math.round(VEIL_ALPHA * strength)));
        }
    }

    private void drawCharacter(DrawContext context) {
        Image image = scene.image() == null ? null : images.find(scene.image());
        if (image == null) {
            return;
        }
        int fullHeight = Math.min(height - 6, 380);
        int fullWidth = Math.round(fullHeight * image.width() / (float) image.height());
        int top = height - fullHeight;
        int visible = layout.box().y() - top;
        drawImage(context, image, new Rect(layout.box().right() - fullWidth + 2, top, fullWidth, visible),
                0, 0, image.width(), Math.round(image.height() * visible / (float) fullHeight));
    }

    private void drawImage(DrawContext context, Image image, Rect target, int u, int v, int regionWidth,
                           int regionHeight) {
        client.getTextureManager().getTexture(image.texture()).setFilter(true, false);
        RenderSystem.enableBlend();
        context.drawTexture(image.texture(), target.x(), target.y(), target.w(), target.h(), u, v,
                regionWidth, regionHeight, image.width(), image.height());
        RenderSystem.disableBlend();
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
        List<StringVisitable> visible = pageLines();
        for (int i = 0; i < visible.size(); i++) {
            context.drawText(textRenderer, Language.getInstance().reorder(visible.get(i)), layout.text().x(),
                    layout.text().y() + i * DialogueLayout.LINE_HEIGHT + 1, 0xFFFFFFFF, true);
        }

        boolean buttons = !log.isOpen();
        drawButton(context, textRenderer, layout.logButton(), Text.translatable("dialogue.ultirpg.log"),
                buttons && layout.logButton().contains(mouseX, mouseY));
        drawButton(context, textRenderer, layout.skipButton(), Text.translatable("dialogue.ultirpg.skip"),
                buttons && layout.skipButton().contains(mouseX, mouseY));

        boolean clickToContinue = !onLastPage() || (layout.choices().isEmpty() && !waiting());
        if (clickToContinue && Util.getMeasuringTimeMs() / 500 % 2 == 0) {
            String hint = pageCount() > 1 ? "▼ " + (page + 1) + "/" + pageCount() : "▼";
            context.drawText(textRenderer, hint, layout.logButton().x() - 6 - textRenderer.getWidth(hint),
                    layout.logButton().y() + 2, COLOR_GOLD, true);
        }
    }

    private void drawChoices(DrawContext context, int highlighted) {
        if (choicesSince < 0) {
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
