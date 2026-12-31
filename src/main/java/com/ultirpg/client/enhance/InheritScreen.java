package com.ultirpg.client.enhance;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Util;

import java.util.List;

/**
 * The inheritance window: one item gives its level to another of the same tier and disappears. Like the enhancement
 * window it only shows things; the owner checks the items, takes the money and changes the inventory.
 */
public final class InheritScreen extends ForgeScreen {

    private enum State {
        /** Items are being chosen, or the offer is on its way. */
        CHOOSING,
        REFUSED,
        OFFERED,
        /** The button was pressed once. */
        CONFIRMING,
        RUNNING,
        FINISHED,
        /** The owner did not go through with it. */
        CANCELLED
    }

    private final InheritHandler handler;
    private final InheritStage stage = new InheritStage();

    private State state = State.CHOOSING;
    private int source = NOTHING;
    private int target = NOTHING;
    /** The items as they were chosen, so the inventory cannot reveal the end early. */
    private ItemStack sourceItem = ItemStack.EMPTY;
    private ItemStack targetItem = ItemStack.EMPTY;
    private ForgeRank sourceRank;
    private ForgeRank targetRank;
    private InheritOffer offer;
    private long revealed;

    public InheritScreen(InheritHandler handler) {
        super(ForgeTab.INHERIT, handler);
        this.handler = handler;
    }

    // ---- owner side

    /** Shows what inheriting between the chosen items does and costs. */
    public void show(int source, int target, InheritOffer offer) {
        if (isWaitingFor(source, target)) {
            this.offer = offer;
            state = State.OFFERED;
        }
    }

    /** The target cannot inherit from the source. */
    public void refuse(int source, int target) {
        if (isWaitingFor(source, target)) {
            offer = null;
            state = State.REFUSED;
        }
    }

    /** It is done and the changed items are in the inventory. The player sees them when the light arrives. */
    public void finish() {
        if (state == State.RUNNING) {
            stage.release();
        }
    }

    /** The inheritance did not happen, or no answer came. */
    public void cancel() {
        if (state == State.RUNNING && !stage.hasLanded()) {
            reset();
            state = State.CANCELLED;
        }
    }

    private boolean isWaitingFor(int source, int target) {
        return source == this.source && target == this.target && target != NOTHING
                && (state == State.CHOOSING || state == State.OFFERED || state == State.CONFIRMING);
    }

    // ---- state

    @Override
    public boolean isStriking() {
        return stage.isRunning();
    }

    @Override
    ItemStack stack(int slot) {
        return slot == source ? sourceItem : slot == target ? targetItem : client.player.getInventory().getStack(slot);
    }

    @Override
    ItemStack stageItem(double x, double y) {
        return stageSlot(InheritStage.SOURCE_Y).contains(x, y) ? sourceItem
                : stageSlot(InheritStage.TARGET_Y).contains(x, y) ? targetItem : ItemStack.EMPTY;
    }

    @Override
    int mark(int slot) {
        return slot == source ? COLOR_WARNING : slot == target ? COLOR_GOLD : 0;
    }

    /** Dims everything that cannot be chosen next. */
    @Override
    boolean isDimmed(int slot) {
        if (slot == source || slot == target) {
            return false;
        }
        ForgeRank rank = handler.rank(stack(slot));
        return rank == null || (source == NOTHING ? !rank.canGive() : !rank.canReceive(sourceRank));
    }

    private void reset() {
        state = State.CHOOSING;
        source = NOTHING;
        sourceItem = ItemStack.EMPTY;
        sourceRank = null;
        clearTarget();
    }

    private void clearTarget() {
        state = State.CHOOSING;
        target = NOTHING;
        targetItem = ItemStack.EMPTY;
        targetRank = null;
        offer = null;
        revealed = 0;
        stage.clear();
    }

    private boolean ready() {
        return (state == State.OFFERED || state == State.CONFIRMING) && offer.affordable();
    }

    // ---- input

    @Override
    void click(double x, double y) {
        int slot = slotAt(x, y);
        if (button().contains(x, y)) {
            if (ready()) {
                press();
            }
            return;
        }
        if (state == State.CONFIRMING) {
            state = State.OFFERED;
        }
        if (stageSlot(InheritStage.SOURCE_Y).contains(x, y) && source != NOTHING || slot != NOTHING && slot == source) {
            reset();
            playClick();
        } else if (stageSlot(InheritStage.TARGET_Y).contains(x, y) && target != NOTHING
                || slot != NOTHING && slot == target && source != NOTHING) {
            clearTarget();
            playClick();
        } else if (slot != NOTHING && !stack(slot).isEmpty()) {
            choose(slot);
        }
    }

    private void press() {
        playClick();
        if (state == State.OFFERED) {
            state = State.CONFIRMING;
            return;
        }
        state = State.RUNNING;
        stage.run(sourceItem);
        handler.inherit(source, target);
    }

    private void choose(int slot) {
        ItemStack item = client.player.getInventory().getStack(slot).copy();
        ForgeRank rank = handler.rank(item);
        if (source == NOTHING) {
            if (rank == null || !rank.canGive()) {
                return;
            }
            reset(); // removes what the last inheritance left on the stage
            source = slot;
            sourceItem = item;
            sourceRank = rank;
            playClick();
        } else if (rank != null && rank.canReceive(sourceRank)) {
            clearTarget();
            target = slot;
            targetItem = item;
            targetRank = rank;
            playClick();
            handler.select(source, target);
        }
    }

    private void reveal() {
        revealed = Util.getMeasuringTimeMs();
        state = State.FINISHED;
        targetItem = client.player.getInventory().getStack(target).copy();
        source = NOTHING;
        sourceItem = ItemStack.EMPTY;
    }

    // ---- drawing

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        stage.update();
        if (state == State.RUNNING && stage.hasLanded()) {
            reveal();
        }
        renderInGameBackground(context);
        drawFrame(context);
        stage.render(context, textRenderer, left + STAGE_X, top + STAGE_Y, sourceItem, sourceRank, targetItem,
                state == State.FINISHED ? new ForgeRank(targetRank.tier(), sourceRank.level()) : targetRank,
                offer != null);
        drawStageBorder(context);
        if (revealed != 0) {
            drawResult(context, Text.translatable("inherit.ultirpg.finished"), EnhanceResult.SUCCESS.color, 40,
                    revealed);
        }
        drawInfo(context);
        drawButton(context, mouseX, mouseY, buttonKey(), ready(), state == State.CONFIRMING);
        drawInventory(context, mouseX, mouseY);
    }

    private String buttonKey() {
        if (state == State.RUNNING) {
            return "inherit.ultirpg.running";
        }
        if (state == State.CONFIRMING) {
            return "inherit.ultirpg.confirm";
        }
        return state == State.OFFERED && !offer.affordable() ? "enhance.ultirpg.poor" : "inherit.ultirpg.inherit";
    }

    private void drawInfo(DrawContext context) {
        if (offer == null) {
            drawHints(context);
            return;
        }
        drawHeading(context, targetItem.getName(), targetRank.level(), sourceRank.level());
        drawRow(context, 39, Text.translatable("inherit.ultirpg.tier"), Text.translatable("forge.ultirpg.tier",
                targetRank.tier()), COLOR_TEXT);
        drawRow(context, 51, Text.translatable("inherit.ultirpg.damage"),
                Text.literal("+" + percent(offer.damage()) + " → +" + percent(offer.nextDamage())), COLOR_GOLD);
        if (state != State.FINISHED) {
            context.drawText(textRenderer, offer.gems() == 0 ? Text.translatable("inherit.ultirpg.warning")
                            : Text.translatable("inherit.ultirpg.warning_gems", offer.gems()),
                    left + INFO_X, top + 65, COLOR_WARNING, true);
            drawCost(context, List.of(), offer.price(), offer.balance());
        }
    }

    private void drawHints(DrawContext context) {
        if (state == State.REFUSED) {
            drawHint(context, Text.translatable("inherit.ultirpg.refused"), 58, COLOR_WARNING);
        } else if (target != NOTHING) {
            drawHint(context, Text.translatable("enhance.ultirpg.checking"), 58, COLOR_FAINT);
        } else if (source != NOTHING) {
            drawHint(context, Text.translatable("inherit.ultirpg.choose_target"), 48, COLOR_TEXT);
            drawHint(context, Text.translatable("inherit.ultirpg.limit", sourceRank.tier(), sourceRank.level()), 63,
                    COLOR_FAINT);
        } else {
            if (state == State.CANCELLED) {
                drawHint(context, Text.translatable("forge.ultirpg.cancelled"), 33, COLOR_WARNING);
            }
            drawHint(context, Text.translatable("inherit.ultirpg.choose_source"), 48, COLOR_TEXT);
            drawHint(context, Text.translatable("inherit.ultirpg.source_hint"), 63, COLOR_FAINT);
        }
    }
}
