package com.ultirpg.client.enhance;

import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import com.ultirpg.client.enhance.EnhanceOffer.Material;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.util.List;

/** Frame, tabs, button and inventory that the enhancement and the inheritance window share. */
public abstract class ForgeScreen extends Screen {

    static final int STAGE_X = 8;
    static final int STAGE_Y = 18;
    static final int INFO_X = STAGE_X + EnhanceStage.WIDTH + 8;
    static final int INFO_WIDTH = 162;
    static final int NOTHING = -1;

    static final int COLOR_GOLD = 0xFFFFD76A;
    static final int COLOR_FRAME = 0xFFC9A45C;
    static final int COLOR_DARK_FRAME = 0xFF4A3A2A;
    static final int COLOR_TEXT = 0xFFE9DCC0;
    static final int COLOR_FAINT = 0xFF9A90A0;
    static final int COLOR_ACCENT = 0xFF6D2430;
    static final int COLOR_WARNING = 0xFFE0523F;

    private static final int WIDTH = 320;
    private static final int HEIGHT = 214;
    private static final int INVENTORY_Y = 130;
    private static final int SLOT = 18;
    private static final int TAB_WIDTH = 40;
    private static final int TAB_HEIGHT = 13;
    private static final int RESULT_POP_MS = 180;

    int left;
    int top;

    private final ForgeHandler handler;
    private final ForgeTab tab;
    private boolean switching;

    ForgeScreen(ForgeTab tab, ForgeHandler handler) {
        super(Text.translatable(tab.key));
        this.tab = tab;
        this.handler = handler;
    }

    /** True while a motion runs. The player can only close the window then. */
    public abstract boolean isStriking();

    /** The item to show in an inventory slot, which may still be the one from before the attempt. */
    abstract ItemStack stack(int slot);

    /** The item on the stage under the mouse. */
    abstract ItemStack stageItem(double x, double y);

    /** @return color of the border around a chosen slot, or 0 */
    abstract int mark(int slot);

    boolean isDimmed(int slot) {
        return false;
    }

    abstract void click(double x, double y);

    // ---- places

    public Rect tab(ForgeTab tab) {
        return new Rect(left + STAGE_X - 1 + tab.ordinal() * (TAB_WIDTH + 2), top + 4, TAB_WIDTH, TAB_HEIGHT);
    }

    public Rect button() {
        return new Rect(left + INFO_X, top + 109, INFO_WIDTH, 17);
    }

    public Rect slot(int slot) {
        int row = slot < PlayerInventory.getHotbarSize() ? 3 : slot / 9 - 1;
        return new Rect(left + INFO_X + slot % 9 * SLOT, top + INVENTORY_Y + row * SLOT + (row == 3 ? 4 : 0),
                SLOT, SLOT);
    }

    Rect stageSlot(int y) {
        return new Rect(left + STAGE_X + EnhanceStage.SLOT_X, top + STAGE_Y + y, EnhanceStage.SLOT_SIZE,
                EnhanceStage.SLOT_SIZE);
    }

    int slotAt(double x, double y) {
        for (int i = 0; i < PlayerInventory.MAIN_SIZE; i++) {
            if (slot(i).contains(x, y)) {
                return i;
            }
        }
        return NOTHING;
    }

    @Override
    protected void init() {
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void removed() {
        if (!switching) {
            handler.closed();
        }
    }

    // ---- input

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (client.options.inventoryKey.matchesKey(key, scanCode)) {
            close();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT || isStriking()) {
            return true;
        }
        for (ForgeTab other : ForgeTab.values()) {
            if (other != tab && tab(other).contains(x, y)) {
                playClick();
                switching = true;
                handler.open(other);
                return true;
            }
        }
        click(x, y);
        return true;
    }

    void playClick() {
        client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 1));
    }

    // ---- drawing

    void drawFrame(DrawContext context) {
        context.fill(left, top, left + WIDTH, top + HEIGHT, 0xF217131A);
        context.drawBorder(left, top, WIDTH, HEIGHT, COLOR_FRAME);
        context.drawBorder(left + 1, top + 1, WIDTH - 2, HEIGHT - 2, 0xFF000000);
        context.drawBorder(left + 2, top + 2, WIDTH - 4, HEIGHT - 4, COLOR_DARK_FRAME);
        for (ForgeTab each : ForgeTab.values()) {
            Rect rect = tab(each);
            boolean open = each == tab;
            context.fill(rect.x(), rect.y(), rect.right(), rect.bottom(), open ? COLOR_ACCENT : 0xFF231D28);
            context.drawBorder(rect.x(), rect.y(), rect.w(), rect.h(), open ? COLOR_FRAME : COLOR_DARK_FRAME);
            context.drawCenteredTextWithShadow(textRenderer, Text.translatable(each.key), rect.x() + rect.w() / 2,
                    rect.y() + 3, open ? COLOR_GOLD : COLOR_FAINT);
        }
    }

    void drawStageBorder(DrawContext context) {
        context.drawBorder(left + STAGE_X - 1, top + STAGE_Y - 1, EnhanceStage.WIDTH + 2, EnhanceStage.HEIGHT + 2,
                COLOR_DARK_FRAME);
    }

    /** Large text on the stage that shrinks into place. */
    void drawResult(DrawContext context, Text text, int color, int y, long revealed) {
        float progress = Math.min(1, (Util.getMeasuringTimeMs() - revealed) / (float) RESULT_POP_MS);
        float scale = 2 + 1.2f * (1 - progress) * (1 - progress);
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.translate(left + STAGE_X + EnhanceStage.WIDTH / 2f, top + STAGE_Y + y, 450);
        matrices.scale(scale, scale, 1);
        context.drawText(textRenderer, text, -textRenderer.getWidth(text) / 2, -4, color, true);
        matrices.pop();
    }

    void drawHint(DrawContext context, Text text, int y, int color) {
        context.drawCenteredTextWithShadow(textRenderer, text, left + INFO_X + INFO_WIDTH / 2, top + y, color);
    }

    /** Name and levels of the item, and the line below everything that describes it. */
    void drawHeading(DrawContext context, int y, Text name, int from, int to) {
        int x = left + INFO_X;
        String level = "+" + from + " → +" + to;
        int levelWidth = textRenderer.getWidth(level);
        context.enableScissor(x, top, x + INFO_WIDTH - levelWidth - 6, top + HEIGHT);
        context.drawText(textRenderer, name, x, top + y, COLOR_TEXT, true);
        context.disableScissor();
        context.drawText(textRenderer, level, x + INFO_WIDTH - levelWidth, top + y, COLOR_GOLD, true);
        drawLine(context, 33);
    }

    void drawLine(DrawContext context, int y) {
        context.fill(left + INFO_X, top + y, left + INFO_X + INFO_WIDTH, top + y + 1, COLOR_DARK_FRAME);
    }

    void drawRow(DrawContext context, int y, Text label, Text value, int color) {
        int x = left + INFO_X;
        context.drawText(textRenderer, label, x, top + y, COLOR_FAINT, true);
        context.drawText(textRenderer, value, x + INFO_WIDTH - textRenderer.getWidth(value), top + y, color, true);
    }

    void drawAttack(DrawContext context, int y, double from, double to) {
        drawRow(context, y, Text.translatable("enhance.ultirpg.attack"),
                Text.literal(number(from) + " → " + number(to)), COLOR_GOLD);
    }

    /** Where chances and costs go. The rows move together to make room for materials. */
    record CostLayout(int chanceY, int chanceStep, int lineY, int costY, int costStep) {

        static CostLayout of(int materials) {
            return switch (materials) {
                case 0 -> new CostLayout(39, 13, 78, 84, 12);
                case 1 -> new CostLayout(38, 11, 71, 75, 11);
                default -> new CostLayout(36, 9, 64, 67, 10);
            };
        }
    }

    void drawCost(DrawContext context, List<Material> materials, long price, long balance) {
        CostLayout layout = CostLayout.of(materials.size());
        drawLine(context, layout.lineY());
        int y = layout.costY();
        for (Material material : materials) {
            drawRow(context, y, Text.literal(material.name()), Text.literal(material.held() + "/" + material.amount()),
                    material.held() >= material.amount() ? COLOR_TEXT : COLOR_WARNING);
            y += layout.costStep();
        }
        drawRow(context, y, Text.translatable("enhance.ultirpg.price"), Text.literal(String.format("%,d", price)),
                balance >= price ? COLOR_GOLD : COLOR_WARNING);
        drawRow(context, y + layout.costStep(), Text.translatable("enhance.ultirpg.balance"),
                Text.literal(String.format("%,d", balance)), COLOR_TEXT);
    }

    /** Attack power with at most one decimal. */
    static String number(double value) {
        DecimalFormat format = new DecimalFormat("#,##0.#");
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(value);
    }

    static String percent(double value) {
        return new DecimalFormat("0.##").format(value) + "%";
    }

    /** @param urgent draws the button in a warning color */
    void drawButton(DrawContext context, int mouseX, int mouseY, String key, boolean active, boolean urgent) {
        Rect rect = button();
        boolean hovered = active && rect.contains(mouseX, mouseY);
        context.fill(rect.x(), rect.y(), rect.right(), rect.bottom(),
                urgent ? 0xFFB3352B : hovered ? 0xFF8E3040 : active ? COLOR_ACCENT : 0xFF2B2430);
        context.drawBorder(rect.x(), rect.y(), rect.w(), rect.h(),
                hovered || urgent ? COLOR_GOLD : active ? COLOR_FRAME : COLOR_DARK_FRAME);
        context.drawCenteredTextWithShadow(textRenderer, Text.translatable(key), rect.x() + rect.w() / 2,
                rect.y() + 5, urgent ? 0xFFFFFFFF : active ? COLOR_GOLD : COLOR_FAINT);
    }

    void drawInventory(DrawContext context, int mouseX, int mouseY) {
        int hovered = slotAt(mouseX, mouseY);
        for (int i = 0; i < PlayerInventory.MAIN_SIZE; i++) {
            Rect rect = slot(i);
            ItemStack stack = stack(i);
            context.fill(rect.x(), rect.y(), rect.right(), rect.bottom(), COLOR_DARK_FRAME);
            context.fill(rect.x() + 1, rect.y() + 1, rect.right() - 1, rect.bottom() - 1, 0xFF0F0C12);
            context.drawItem(stack, rect.x() + 1, rect.y() + 1);
            context.drawItemInSlot(textRenderer, stack, rect.x() + 1, rect.y() + 1);
            int cover = !stack.isEmpty() && isDimmed(i) ? 0xC00F0C12 : i == hovered && !isStriking() ? 0x50FFFFFF : 0;
            if (cover != 0) {
                context.fill(rect.x() + 1, rect.y() + 1, rect.right() - 1, rect.bottom() - 1, 200, cover);
            }
        }
        for (int i = 0; i < PlayerInventory.MAIN_SIZE; i++) {
            if (mark(i) != 0) {
                Rect rect = slot(i);
                context.drawBorder(rect.x(), rect.y(), rect.w(), rect.h(), mark(i));
            }
        }
        ItemStack pointed = hovered != NOTHING ? stack(hovered) : stageItem(mouseX, mouseY);
        if (!pointed.isEmpty() && !isStriking()) {
            context.getMatrices().push();
            context.getMatrices().translate(0, 0, 200); // the hammer sits at the depth of a normal tooltip
            context.drawItemTooltip(textRenderer, pointed, mouseX, mouseY);
            context.getMatrices().pop();
        }
    }
}
