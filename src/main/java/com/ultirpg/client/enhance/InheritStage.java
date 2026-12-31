package com.ultirpg.client.enhance;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.texture.SpriteContents;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The left half of the inheritance window: the source turns into light that the item on the anvil takes in. */
final class InheritStage {

    static final int SOURCE_Y = 18;
    static final int TARGET_Y = EnhanceStage.SLOT_Y;

    private static final int WIDTH = EnhanceStage.WIDTH;
    private static final int SLOT_X = EnhanceStage.SLOT_X;
    private static final int SLOT_SIZE = EnhanceStage.SLOT_SIZE;
    /** An item has this many pixels on each side; every one becomes a shard. */
    private static final int PIXELS = 16;

    /** Milliseconds after the start. Without an answer the source keeps glowing at BREAK. */
    private static final int BREAK = 640;
    private static final int LAND = BREAK + 760;
    private static final int END = LAND + 700;
    /** The longest a shard waits before it leaves. */
    private static final int SHARD_DELAY = 260;

    private static final int COLOR_EMPTY = 0xFF8A7046;

    /** One pixel of the source on its curved way down. The middle point bends the way outwards. */
    private record Shard(int delay, float x, float y, float bendX, float bendY, float endX, float endY) {
    }

    private final ForgeSparks sparks = new ForgeSparks();
    private final List<Shard> shards = new ArrayList<>();
    private final Random random = new Random();
    private long start;
    private boolean running;
    private boolean released;
    private boolean broken;
    private boolean landed;

    void run(ItemStack source) {
        clear();
        start = Util.getMeasuringTimeMs();
        running = true;
        readPixels(source);
        EnhanceStage.play(SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, 1.2f, 1, 0);
    }

    void release() {
        released = true;
    }

    /** Stops the motion and removes what is left of the previous one. */
    void clear() {
        running = false;
        released = false;
        broken = false;
        landed = false;
        shards.clear();
        sparks.clear();
    }

    boolean isRunning() {
        return running;
    }

    boolean hasLanded() {
        return landed;
    }

    void update() {
        if (!running) {
            return;
        }
        int time = time();
        if (!released && time > BREAK - 1) {
            start += time - (BREAK - 1);
            time = BREAK - 1;
        }
        if (!broken && time >= BREAK) {
            broken = true;
            EnhanceStage.play(SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, 1, 1, 0);
            EnhanceStage.play(SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1, 4);
        }
        if (!landed && time >= LAND) {
            landed = true;
            sparks.celebrate(LAND, random);
            EnhanceStage.playChime();
        }
        running = time < END;
    }

    private int time() {
        return (int) (Util.getMeasuringTimeMs() - start);
    }

    /** Finds the visible pixels, so the light has the shape of the item. */
    private void readPixels(ItemStack source) {
        BakedModel model = MinecraftClient.getInstance().getItemRenderer().getModel(source, null, null, 0);
        // The texture of a solid model is not its shape, so such an item becomes a round light.
        SpriteContents flat = model.hasDepth() || model.isBuiltin() ? null : model.getParticleSprite().getContents();
        float middle = (PIXELS - 1) / 2f;
        for (int x = 0; x < PIXELS; x++) {
            for (int y = 0; y < PIXELS; y++) {
                float outX = x - middle;
                float outY = y - middle;
                if (flat != null ? flat.isPixelTransparent(0, x * flat.getWidth() / PIXELS,
                        y * flat.getHeight() / PIXELS) : outX * outX + outY * outY > 36) {
                    continue;
                }
                float left = SLOT_X + 2 + x * 2;
                float top = SOURCE_Y + 2 + y * 2;
                shards.add(new Shard(random.nextInt(SHARD_DELAY), left, top,
                        left + outX * 5 + random.nextFloat(-10, 10), top - 6 + random.nextFloat(-14, 14),
                        WIDTH / 2f + random.nextFloat(-7, 7), TARGET_Y + SLOT_SIZE / 2f + random.nextFloat(-7, 7)));
            }
        }
    }

    // ---- drawing

    /** @param ready both items are chosen, so the arrows point the way */
    void render(DrawContext context, TextRenderer font, int left, int top, ItemStack source, ForgeRank sourceRank,
                ItemStack target, ForgeRank targetRank, boolean ready) {
        int time = time();
        MatrixStack matrices = context.getMatrices();
        context.enableScissor(left, top, left + WIDTH, top + EnhanceStage.HEIGHT);
        matrices.push();
        matrices.translate(left, top, 0);
        EnhanceStage.drawBackground(context);
        EnhanceStage.drawAnvil(context);
        if (!landed) {
            drawSource(context, font, time, source, sourceRank);
            drawArrows(context, ready);
        }
        drawTarget(context, font, time, target, targetRank);
        matrices.translate(0, 0, 400); // in front of the items
        if (running && !landed) {
            drawLight(context, time);
        }
        sparks.draw(context, time);
        matrices.pop();
        context.disableScissor();
    }

    private void drawSource(DrawContext context, TextRenderer font, int time, ItemStack item, ForgeRank rank) {
        boolean shown = !item.isEmpty() && !broken;
        drawSlot(context, font, SOURCE_Y, "inherit.ultirpg.source", shown ? ForgeScreen.COLOR_WARNING : COLOR_EMPTY);
        if (!shown) {
            return;
        }
        float shake = running ? 1.6f * time / BREAK : 0;
        drawItem(context, item, WIDTH / 2f + shake * MathHelper.sin(time * 0.11f),
                SOURCE_Y + SLOT_SIZE - 2 + shake * MathHelper.cos(time * 0.13f));
        drawLevel(context, font, SOURCE_Y, rank, ForgeScreen.COLOR_WARNING);
        Text vanishes = Text.translatable("inherit.ultirpg.vanishes");
        context.drawText(font, vanishes, SLOT_X - 5 - font.getWidth(vanishes), SOURCE_Y + 14,
                ForgeScreen.COLOR_WARNING, true);
    }

    private void drawTarget(DrawContext context, TextRenderer font, int time, ItemStack item, ForgeRank rank) {
        drawSlot(context, font, TARGET_Y, landed ? null : "inherit.ultirpg.target",
                item.isEmpty() ? COLOR_EMPTY : ForgeScreen.COLOR_GOLD);
        int age = landed && time - LAND < EnhanceEffect.LENGTH ? time - LAND : -1;
        if (age >= 0) {
            EnhanceEffect.drawBehindItem(context, EnhanceResult.SUCCESS, age);
        }
        if (item.isEmpty()) {
            return;
        }
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.translate(WIDTH / 2f, TARGET_Y + SLOT_SIZE - 2, 0);
        if (age >= 0) {
            EnhanceEffect.applyToItem(context, EnhanceResult.SUCCESS, age);
        }
        drawItem(context, item, 0, 0);
        matrices.pop();
        drawLevel(context, font, TARGET_Y, rank, ForgeScreen.COLOR_GOLD);
    }

    private static void drawSlot(DrawContext context, TextRenderer font, int y, String label, int border) {
        if (label != null) {
            context.drawCenteredTextWithShadow(font, Text.translatable(label), WIDTH / 2, y - 11,
                    ForgeScreen.COLOR_TEXT);
        }
        context.fill(SLOT_X, y, SLOT_X + SLOT_SIZE, y + SLOT_SIZE, 0xC0100C13);
        context.drawBorder(SLOT_X, y, SLOT_SIZE, SLOT_SIZE, border);
    }

    /** Draws the item twice as large, standing on this point. */
    private static void drawItem(DrawContext context, ItemStack item, float x, float y) {
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.translate(x, y, 0);
        matrices.scale(2, 2, 2);
        context.drawItem(item, -8, -16);
        matrices.pop();
    }

    private static void drawLevel(DrawContext context, TextRenderer font, int y, ForgeRank rank, int color) {
        context.drawText(font, "+" + rank.level(), SLOT_X + SLOT_SIZE + 5, y + 14, color, true);
    }

    /** Three chevrons that light up one after another, towards the item that receives the level. */
    private static void drawArrows(DrawContext context, boolean ready) {
        int lit = (int) (Util.getMeasuringTimeMs() / 220 % 4);
        int middle = WIDTH / 2;
        for (int i = 0; i < 3; i++) {
            int color = !ready ? 0xFF5A4C3C : i == lit ? 0xFFFFF3B0 : 0xFFDBA94A;
            for (int row = 0; row < 4; row++) {
                int y = SOURCE_Y + SLOT_SIZE + 5 + i * 6 + row;
                context.fill(middle - 8 + row * 2, y, middle - 4 + row * 2, y + 1, color);
                context.fill(middle + 4 - row * 2, y, middle + 8 - row * 2, y + 1, color);
            }
        }
    }

    /** First the glow that covers the source, then its shards on their way. */
    private void drawLight(DrawContext context, int time) {
        MatrixStack matrices = context.getMatrices();
        for (Shard shard : shards) {
            float progress = MathHelper.clamp(
                    (time - BREAK - shard.delay) / (float) (LAND - BREAK - SHARD_DELAY), 0, 1);
            if (progress >= 1) {
                continue;
            }
            float way = progress * progress * (1.6f - 0.6f * progress); // slow at first, then pulled in
            float glow = broken ? 1 : (float) Math.pow(time / (float) BREAK, 2);
            for (int tail = progress > 0 ? 2 : 0; tail >= 0; tail--) {
                float at = Math.max(0, way - tail * 0.045f);
                float x = (1 - at) * (1 - at) * shard.x + 2 * at * (1 - at) * shard.bendX + at * at * shard.endX;
                float y = (1 - at) * (1 - at) * shard.y + 2 * at * (1 - at) * shard.bendY + at * at * shard.endY;
                int alpha = Math.round(255 * glow / (1 + tail * 1.6f));
                int color = 0xFF0000 | MathHelper.lerp(way, 0xF8, 0xCF) << 8
                        | MathHelper.lerp(way, 0xDC, 0x55);
                matrices.push();
                matrices.translate(x, y, 0);
                context.fill(0, 0, 2, 2, alpha << 24 | color);
                matrices.pop();
            }
        }
    }
}
