package com.ultirpg.client.enhance;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;

/**
 * The enhancement window. It only shows things: the item never leaves the inventory, and the owner decides
 * chances, price and result.
 */
public final class EnhanceScreen extends ForgeScreen {

    private final EnhanceHandler handler;
    private final EnhanceStage stage = new EnhanceStage();

    private int selected = NOTHING;
    /** The selected item as it looked before the attempt, so the inventory cannot reveal the result early. */
    private ItemStack item = ItemStack.EMPTY;
    private EnhanceOffer offer;
    /** Why there is no offer, or null while one may still come. */
    private String notice;

    private EnhanceResult result;
    private EnhanceOffer nextOffer;
    /** When the result appeared, or 0 while it is unknown or still hidden. */
    private long revealed;

    public EnhanceScreen(EnhanceHandler handler) {
        super(ForgeTab.ENHANCE, handler);
        this.handler = handler;
    }

    // ---- owner side

    /** Shows chances and price of the selected item. */
    public void show(int slot, EnhanceOffer offer) {
        if (slot == selected && !stage.isStriking()) {
            this.offer = offer;
            notice = null;
        }
    }

    /**
     * The selected item cannot be enhanced.
     *
     * @param highest because it already has the highest level
     */
    public void refuse(int slot, boolean highest) {
        if (slot == selected && !stage.isStriking()) {
            offer = null;
            notice = highest ? "enhance.ultirpg.highest" : "enhance.ultirpg.refused";
        }
    }

    /**
     * Ends an attempt. The player sees the result when the last hit lands.
     *
     * @param next the following attempt on the same item, or null at the highest level
     */
    public void finish(EnhanceResult result, EnhanceOffer next) {
        if (stage.isStriking()) {
            this.result = result;
            nextOffer = next;
            stage.release(result);
        }
    }

    /** The attempt did not happen, or no answer came. */
    public void cancel() {
        if (stage.isStriking() && result == null) {
            stage.stop();
            selected = NOTHING;
            item = ItemStack.EMPTY;
            offer = null;
            notice = "forge.ultirpg.cancelled";
        }
    }

    // ---- state

    @Override
    public boolean isStriking() {
        return stage.isStriking();
    }

    private boolean ready() {
        return offer != null && offer.affordable() && offer.hasMaterials() && !stage.isStriking();
    }

    @Override
    ItemStack stack(int slot) {
        return slot == selected ? item : client.player.getInventory().getStack(slot);
    }

    @Override
    ItemStack stageItem(double x, double y) {
        return stageSlot(EnhanceStage.SLOT_Y).contains(x, y) ? item : ItemStack.EMPTY;
    }

    @Override
    int mark(int slot) {
        return slot == selected ? COLOR_GOLD : 0;
    }

    // ---- input

    @Override
    void click(double x, double y) {
        int slot = slotAt(x, y);
        if (button().contains(x, y) && ready()) {
            result = null;
            revealed = 0;
            stage.strike();
            handler.enhance(selected);
        } else if (stageSlot(EnhanceStage.SLOT_Y).contains(x, y) && selected != NOTHING) {
            place(NOTHING);
        } else if (slot != NOTHING && slot != selected && !stack(slot).isEmpty()) {
            place(slot);
            handler.select(slot);
        }
    }

    private void place(int slot) {
        item = slot == NOTHING ? ItemStack.EMPTY : client.player.getInventory().getStack(slot).copy();
        selected = slot;
        offer = null;
        notice = null;
        result = null;
        revealed = 0;
        stage.clear();
        playClick();
    }

    private void reveal() {
        revealed = Util.getMeasuringTimeMs();
        item = client.player.getInventory().getStack(selected).copy();
        offer = nextOffer;
        if (item.isEmpty()) {
            selected = NOTHING;
        } else {
            notice = offer == null ? "enhance.ultirpg.highest" : null;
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
        drawFrame(context);
        stage.render(context, left + STAGE_X, top + STAGE_Y, item);
        drawStageBorder(context);
        if (revealed != 0) {
            drawResult(context, Text.translatable(result.key), result.color, 17, revealed);
        }
        drawInfo(context);
        drawButton(context, mouseX, mouseY, buttonKey(), ready(), false);
        drawInventory(context, mouseX, mouseY);
    }

    private String buttonKey() {
        if (stage.isStriking()) {
            return "enhance.ultirpg.striking";
        }
        if (offer != null && !offer.affordable()) {
            return "enhance.ultirpg.poor";
        }
        return offer != null && !offer.hasMaterials() ? "enhance.ultirpg.missing" : "enhance.ultirpg.enhance";
    }

    private void drawInfo(DrawContext context) {
        if (offer == null) {
            String key = notice != null ? notice
                    : selected == NOTHING ? "enhance.ultirpg.choose" : "enhance.ultirpg.checking";
            drawHint(context, Text.translatable(key), 58, notice != null ? COLOR_WARNING : COLOR_FAINT);
            return;
        }
        drawHeading(context, 9, item.getName(), offer.level(), offer.level() + 1);
        drawAttack(context, 21, offer.attack(), offer.nextAttack());
        CostLayout layout = CostLayout.of(offer.materials().size());
        int y = top + layout.chanceY();
        drawChance(context, y, EnhanceResult.SUCCESS, offer.success());
        drawChance(context, y + layout.chanceStep(), EnhanceResult.FAILURE, offer.failure());
        drawChance(context, y + 2 * layout.chanceStep(), EnhanceResult.CRITICAL_FAILURE, offer.criticalFailure());
        drawCost(context, offer.materials(), offer.price(), offer.balance());
    }

    private void drawChance(DrawContext context, int y, EnhanceResult kind, double percent) {
        int x = left + INFO_X;
        context.drawText(textRenderer, Text.translatable(kind.key), x, y, kind.color, true);
        int barX = x + 42;
        int barWidth = 82;
        context.fill(barX, y + 1, barX + barWidth, y + 7, 0xFF0C090E);
        int filled = MathHelper.clamp((int) Math.round(barWidth * percent / 100), percent > 0 ? 1 : 0, barWidth);
        context.fill(barX, y + 1, barX + filled, y + 7, kind.color);
        context.fill(barX, y + 5, barX + filled, y + 7, 0x40000000);
        String number = percent(percent);
        context.drawText(textRenderer, number, x + INFO_WIDTH - textRenderer.getWidth(number), y, COLOR_TEXT, true);
    }
}
