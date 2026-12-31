package com.ultirpg.client.enhance;

import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.text.DecimalFormat;

/**
 * The enhancement window. It only shows things: the item never leaves the inventory, and the owner decides
 * chances, price and result.
 */
public final class EnhanceScreen extends Screen {

    private static final int WIDTH = 320;
    private static final int HEIGHT = 214;
    private static final int STAGE_X = 8;
    private static final int STAGE_Y = 18;
    private static final int INFO_X = STAGE_X + EnhanceStage.WIDTH + 8;
    private static final int INFO_WIDTH = 162;
    private static final int INVENTORY_Y = 130;
    private static final int SLOT = 18;
    private static final int NOTHING = -1;

    private static final int COLOR_GOLD = 0xFFFFD76A;
    private static final int COLOR_FRAME = 0xFFC9A45C;
    private static final int COLOR_DARK_FRAME = 0xFF4A3A2A;
    private static final int COLOR_TEXT = 0xFFE9DCC0;
    private static final int COLOR_FAINT = 0xFF9A90A0;
    private static final int COLOR_ACCENT = 0xFF6D2430;
    private static final int COLOR_WARNING = 0xFFE0523F;

    private static final int RESULT_POP_MS = 180;

    private final EnhanceHandler handler;
    private final EnhanceStage stage = new EnhanceStage();

    private int selected = NOTHING;
    /** The selected item as it looked before the attempt, so the inventory cannot reveal the result early. */
    private ItemStack item = ItemStack.EMPTY;
    private EnhanceOffer offer;
    private boolean refused;

    private EnhanceResult result;
    private EnhanceOffer nextOffer;
    /** When the result appeared, or 0 while it is unknown or still hidden. */
    private long revealed;

    private int left;
    private int top;

    public EnhanceScreen(EnhanceHandler handler) {
        super(Text.translatable("enhance.ultirpg.title"));
        this.handler = handler;
    }

    // ---- owner side

    /** Shows chances and price of the selected item. */
    public void show(int slot, EnhanceOffer offer) {
        if (slot == selected && !stage.isStriking()) {
            this.offer = offer;
            refused = false;
        }
    }

    /** The selected item cannot be enhanced. */
    public void refuse(int slot) {
        if (slot == selected && !stage.isStriking()) {
            offer = null;
            refused = true;
        }
    }

    /**
     * Ends an attempt. The player sees the result when the last hit lands.
     *
     * @param next the following attempt on the same item, or null when there is none
     */
    public void finish(EnhanceResult result, EnhanceOffer next) {
        if (stage.isStriking()) {
            this.result = result;
            nextOffer = next;
            stage.release(result);
        }
    }

    // ---- state

    public boolean isStriking() {
        return stage.isStriking();
    }

    public Rect button() {
        return new Rect(left + INFO_X, top + 109, INFO_WIDTH, 17);
    }

    public Rect slot(int slot) {
        int row = slot < PlayerInventory.getHotbarSize() ? 3 : slot / 9 - 1;
        return new Rect(left + INFO_X + slot % 9 * SLOT, top + INVENTORY_Y + row * SLOT + (row == 3 ? 4 : 0),
                SLOT, SLOT);
    }

    private Rect stageSlot() {
        return new Rect(left + STAGE_X + EnhanceStage.SLOT_X, top + STAGE_Y + EnhanceStage.SLOT_Y,
                EnhanceStage.SLOT_SIZE, EnhanceStage.SLOT_SIZE);
    }

    private boolean ready() {
        return offer != null && offer.affordable() && !stage.isStriking();
    }

    private int slotAt(double x, double y) {
        for (int i = 0; i < PlayerInventory.MAIN_SIZE; i++) {
            if (slot(i).contains(x, y)) {
                return i;
            }
        }
        return NOTHING;
    }

    private ItemStack stack(int slot) {
        return slot == selected ? item : client.player.getInventory().getStack(slot);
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
        handler.closed();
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
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT || stage.isStriking()) {
            return true;
        }
        int slot = slotAt(x, y);
        if (button().contains(x, y) && ready()) {
            result = null;
            revealed = 0;
            stage.strike();
            handler.enhance(selected);
        } else if (stageSlot().contains(x, y) && selected != NOTHING) {
            place(NOTHING);
        } else if (slot != NOTHING && slot != selected && !stack(slot).isEmpty()) {
            place(slot);
            handler.select(slot);
        }
        return true;
    }

    private void place(int slot) {
        item = slot == NOTHING ? ItemStack.EMPTY : client.player.getInventory().getStack(slot).copy();
        selected = slot;
        offer = null;
        refused = false;
        result = null;
        revealed = 0;
        stage.clear();
        client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 1));
    }

    private void reveal() {
        revealed = Util.getMeasuringTimeMs();
        item = client.player.getInventory().getStack(selected).copy();
        offer = nextOffer;
        if (item.isEmpty()) {
            selected = NOTHING;
        } else {
            refused = offer == null;
        }
    }

    // ---- drawing

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        stage.update();
        if (stage.hasLanded() && result != null && revealed == 0) {
            reveal();
        }
        renderInGameBackground(context);
        int stillLeft = left;
        int stillTop = top;
        float shake = stage.windowShake();
        left += Math.round(shake * MathHelper.sin(Util.getMeasuringTimeMs() * 0.09f));
        top += Math.round(shake * 0.7f * MathHelper.cos(Util.getMeasuringTimeMs() * 0.11f));
        drawWindow(context, mouseX, mouseY);
        left = stillLeft;
        top = stillTop;
    }

    private void drawWindow(DrawContext context, int mouseX, int mouseY) {
        context.fill(left, top, left + WIDTH, top + HEIGHT, 0xF217131A);
        context.drawBorder(left, top, WIDTH, HEIGHT, COLOR_FRAME);
        context.drawBorder(left + 1, top + 1, WIDTH - 2, HEIGHT - 2, 0xFF000000);
        context.drawBorder(left + 2, top + 2, WIDTH - 4, HEIGHT - 4, COLOR_DARK_FRAME);
        context.drawText(textRenderer, title, left + STAGE_X + 1, top + 7, COLOR_GOLD, true);

        stage.render(context, left + STAGE_X, top + STAGE_Y, item);
        context.drawBorder(left + STAGE_X - 1, top + STAGE_Y - 1, EnhanceStage.WIDTH + 2, EnhanceStage.HEIGHT + 2,
                COLOR_DARK_FRAME);
        if (revealed != 0) {
            drawResult(context);
        }
        drawInfo(context, left + INFO_X);
        drawButton(context, mouseX, mouseY);
        drawInventory(context, mouseX, mouseY);
    }

    private void drawResult(DrawContext context) {
        float progress = Math.min(1, (Util.getMeasuringTimeMs() - revealed) / (float) RESULT_POP_MS);
        float scale = 2 + 1.2f * (1 - progress) * (1 - progress);
        Text text = Text.translatable(result.key);
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.translate(left + STAGE_X + EnhanceStage.WIDTH / 2f, top + STAGE_Y + 17, 450);
        matrices.scale(scale, scale, 1);
        context.drawText(textRenderer, text, -textRenderer.getWidth(text) / 2, -4, result.color, true);
        matrices.pop();
    }

    private void drawInfo(DrawContext context, int x) {
        if (offer == null) {
            String key = refused ? "enhance.ultirpg.refused"
                    : selected == NOTHING ? "enhance.ultirpg.choose" : "enhance.ultirpg.checking";
            context.drawCenteredTextWithShadow(textRenderer, Text.translatable(key), x + INFO_WIDTH / 2, top + 58,
                    refused ? COLOR_WARNING : COLOR_FAINT);
            return;
        }
        String level = "+" + offer.level() + " → +" + (offer.level() + 1);
        int levelWidth = textRenderer.getWidth(level);
        context.enableScissor(x, top, x + INFO_WIDTH - levelWidth - 6, top + HEIGHT);
        context.drawText(textRenderer, item.getName(), x, top + 21, COLOR_TEXT, true);
        context.disableScissor();
        context.drawText(textRenderer, level, x + INFO_WIDTH - levelWidth, top + 21, COLOR_GOLD, true);
        context.fill(x, top + 33, x + INFO_WIDTH, top + 34, COLOR_DARK_FRAME);

        drawChance(context, x, top + 39, EnhanceResult.SUCCESS, offer.success());
        drawChance(context, x, top + 52, EnhanceResult.FAILURE, offer.failure());
        drawChance(context, x, top + 65, EnhanceResult.CRITICAL_FAILURE, offer.criticalFailure());

        context.fill(x, top + 78, x + INFO_WIDTH, top + 79, COLOR_DARK_FRAME);
        drawMoney(context, x, top + 84, "enhance.ultirpg.price", offer.price(),
                offer.affordable() ? COLOR_GOLD : COLOR_WARNING);
        drawMoney(context, x, top + 96, "enhance.ultirpg.balance", offer.balance(), COLOR_TEXT);
    }

    private void drawChance(DrawContext context, int x, int y, EnhanceResult kind, double percent) {
        context.drawText(textRenderer, Text.translatable(kind.key), x, y, kind.color, true);
        int barX = x + 42;
        int barWidth = 82;
        context.fill(barX, y + 1, barX + barWidth, y + 7, 0xFF0C090E);
        int filled = MathHelper.clamp((int) Math.round(barWidth * percent / 100), percent > 0 ? 1 : 0, barWidth);
        context.fill(barX, y + 1, barX + filled, y + 7, kind.color);
        context.fill(barX, y + 5, barX + filled, y + 7, 0x40000000);
        String number = new DecimalFormat("0.##").format(percent) + "%";
        context.drawText(textRenderer, number, x + INFO_WIDTH - textRenderer.getWidth(number), y, COLOR_TEXT, true);
    }

    private void drawMoney(DrawContext context, int x, int y, String key, long amount, int color) {
        String number = String.format("%,d", amount);
        context.drawText(textRenderer, Text.translatable(key), x, y, COLOR_FAINT, true);
        context.drawText(textRenderer, number, x + INFO_WIDTH - textRenderer.getWidth(number), y, color, true);
    }

    private void drawButton(DrawContext context, int mouseX, int mouseY) {
        Rect rect = button();
        boolean active = ready();
        boolean hovered = active && rect.contains(mouseX, mouseY);
        context.fill(rect.x(), rect.y(), rect.right(), rect.bottom(),
                hovered ? 0xFF8E3040 : active ? COLOR_ACCENT : 0xFF2B2430);
        context.drawBorder(rect.x(), rect.y(), rect.w(), rect.h(),
                hovered ? COLOR_GOLD : active ? COLOR_FRAME : COLOR_DARK_FRAME);
        boolean poor = offer != null && !offer.affordable() && !stage.isStriking();
        context.drawCenteredTextWithShadow(textRenderer,
                Text.translatable(poor ? "enhance.ultirpg.poor" : stage.isStriking() ? "enhance.ultirpg.striking"
                        : "enhance.ultirpg.enhance"),
                rect.x() + rect.w() / 2, rect.y() + 5, active ? COLOR_GOLD : COLOR_FAINT);
    }

    private void drawInventory(DrawContext context, int mouseX, int mouseY) {
        int hovered = slotAt(mouseX, mouseY);
        for (int i = 0; i < PlayerInventory.MAIN_SIZE; i++) {
            Rect rect = slot(i);
            ItemStack stack = stack(i);
            context.fill(rect.x(), rect.y(), rect.right(), rect.bottom(), COLOR_DARK_FRAME);
            context.fill(rect.x() + 1, rect.y() + 1, rect.right() - 1, rect.bottom() - 1, 0xFF0F0C12);
            context.drawItem(stack, rect.x() + 1, rect.y() + 1);
            context.drawItemInSlot(textRenderer, stack, rect.x() + 1, rect.y() + 1);
            if (i == hovered && !stage.isStriking()) {
                context.fill(rect.x() + 1, rect.y() + 1, rect.right() - 1, rect.bottom() - 1, 200, 0x50FFFFFF);
            }
        }
        if (selected != NOTHING) {
            Rect rect = slot(selected);
            context.drawBorder(rect.x(), rect.y(), rect.w(), rect.h(), COLOR_GOLD);
        }
        ItemStack pointed = hovered != NOTHING ? stack(hovered)
                : stageSlot().contains(mouseX, mouseY) ? item : ItemStack.EMPTY;
        if (!pointed.isEmpty() && !stage.isStriking()) {
            context.getMatrices().push();
            context.getMatrices().translate(0, 0, 200); // the hammer sits at the depth of a normal tooltip
            context.drawItemTooltip(textRenderer, pointed, mouseX, mouseY);
            context.getMatrices().pop();
        }
    }
}
