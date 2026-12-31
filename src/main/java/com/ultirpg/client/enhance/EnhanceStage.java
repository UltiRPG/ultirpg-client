package com.ultirpg.client.enhance;

import com.mojang.blaze3d.systems.RenderSystem;
import com.ultirpg.client.UltiRpgClientMod;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The left half of the window: the item slot on an anvil and the hammer that strikes it. */
final class EnhanceStage {

    static final int WIDTH = 134;
    static final int HEIGHT = 188;
    static final int SLOT_SIZE = 36;
    static final int SLOT_X = (WIDTH - SLOT_SIZE) / 2;
    static final int SLOT_Y = 92;

    private static final Identifier BACKGROUND = texture("stage");
    private static final Identifier ANVIL = texture("anvil");
    private static final Identifier HAMMER = texture("hammer");
    private static final int ANVIL_WIDTH = 80;
    private static final int ANVIL_HEIGHT = 48;
    private static final int ANVIL_Y = SLOT_Y + SLOT_SIZE + 2;
    private static final int HAMMER_WIDTH = 64;
    private static final int HAMMER_HEIGHT = 32;
    /** The end of the grip, which the hammer turns around, inside its texture. */
    private static final int GRIP_X = 60;
    private static final int GRIP_Y = 15;
    /** Middle of the hammer head inside its texture. */
    private static final int HEAD_X = 7;

    /** Milliseconds after the start at which the hammer lands. */
    private static final int[] HITS = {500, 1050, 1980};
    /** Without a result the hammer stays raised here. */
    private static final int HOLD = 1880;
    private static final int LAST_WINDUP = 1500;
    private static final int END = 2700;

    /** Pitches of the rising major chord after a success. */
    private static final float[] CHIME = {1, 1.26f, 1.5f, 2};
    private static final int CHIME_TICKS = 2;

    /** The hammer at one moment: height above its landing position and degrees its head is raised. */
    private record Pose(int time, float lift, float angle, Ease ease) {
    }

    private enum Ease {
        IN, OUT, BOTH;

        float apply(float t) {
            return switch (this) {
                case IN -> t * t * t;
                case OUT -> 1 - (1 - t) * (1 - t);
                case BOTH -> t * t * (3 - 2 * t);
            };
        }
    }

    private static final Pose REST = new Pose(0, 26, 10, Ease.BOTH);
    private static final Pose[] MOTION = {
            REST,
            new Pose(380, 12, 62, Ease.OUT), new Pose(HITS[0], 0, 0, Ease.IN),
            new Pose(610, 6, 14, Ease.OUT), new Pose(920, 12, 64, Ease.BOTH), new Pose(HITS[1], 0, 0, Ease.IN),
            new Pose(1170, 6, 14, Ease.OUT), new Pose(LAST_WINDUP, 12, 72, Ease.BOTH),
            new Pose(HOLD, 13, 78, Ease.OUT), new Pose(HITS[2], 0, 0, Ease.IN),
            new Pose(2060, 0, 0, Ease.BOTH),
            new Pose(END, REST.lift, REST.angle, Ease.BOTH)};

    /** Colors of a spark from its birth to its end. */
    private static final int[] FIRE = {0xFFF6D0, 0xFFD05A, 0xF58A2A, 0xB8401C};
    private static final int[] GOLD = {0xFFFFFF, 0xFFF3B0, 0xFFD76A, 0xDBA94A};
    private static final int[] SHARDS = {0xFFB08A, 0xE0523F, 0x8E2A22, 0x4A1A1C};

    private record Spark(int born, float x, float y, float speedX, float speedY, float gravity, int life, int size,
                         int[] colors) {
    }

    private final List<Spark> sparks = new ArrayList<>();
    private final Random random = new Random();
    private long start;
    private boolean striking;
    /** Null until the owner reported it. */
    private EnhanceResult result;
    private int hits;

    private static Identifier texture(String name) {
        return Identifier.of(UltiRpgClientMod.MOD_ID, "textures/gui/enhance/" + name + ".png");
    }

    void strike() {
        start = Util.getMeasuringTimeMs();
        striking = true;
        clear();
    }

    /** Removes what is left of the previous attempt. */
    void clear() {
        result = null;
        hits = 0;
        sparks.clear();
    }

    /** Lets the last hit fall and end like this. */
    void release(EnhanceResult result) {
        this.result = result;
    }

    boolean isStriking() {
        return striking;
    }

    /** True from the moment the last hit lands. */
    boolean hasLanded() {
        return hits == HITS.length;
    }

    /** Moves time forward and lands every hit that is due. */
    void update() {
        if (!striking) {
            return;
        }
        int time = time();
        if (result == null && time > HOLD) {
            start += time - HOLD;
            time = HOLD;
        }
        while (hits < HITS.length && time >= HITS[hits]) {
            land(hits++);
        }
        striking = time < END;
    }

    private int time() {
        return (int) (Util.getMeasuringTimeMs() - start);
    }

    /** Milliseconds since the last hit, or -1 when no effect is running. */
    private int effectAge() {
        int age = time() - HITS[HITS.length - 1];
        return hasLanded() && result != null && age < EnhanceEffect.LENGTH ? age : -1;
    }

    /** How far the window should move to the side and down. */
    float windowShake() {
        int age = effectAge();
        return age < 0 ? 0 : EnhanceEffect.windowShake(result, age);
    }

    private static void play(SoundEvent sound, float pitch, float volume, int delayTicks) {
        MinecraftClient.getInstance().getSoundManager().play(
                PositionedSoundInstance.master(sound, pitch, volume), delayTicks);
    }

    private void playResult() {
        switch (result) {
            case SUCCESS -> {
                play(SoundEvents.BLOCK_ANVIL_LAND, 1.6f, 0.5f, 0);
                for (int i = 0; i < CHIME.length; i++) {
                    play(SoundEvents.BLOCK_NOTE_BLOCK_BELL.value(), CHIME[i], 0.8f, 1 + i * CHIME_TICKS);
                }
            }
            case FAILURE -> {
                play(SoundEvents.BLOCK_ANVIL_LAND, 0.8f, 0.8f, 0);
                play(SoundEvents.BLOCK_FIRE_EXTINGUISH, 0.8f, 0.4f, 2);
            }
            case CRITICAL_FAILURE -> {
                // No anvil here: that is the sound of a plain failure.
                play(SoundEvents.ENTITY_GENERIC_EXPLODE.value(), 1.3f, 0.5f, 0);
                play(SoundEvents.BLOCK_GLASS_BREAK, 0.8f, 1, 0);
                play(SoundEvents.ENTITY_ITEM_BREAK, 0.8f, 0.8f, 2);
            }
        }
    }

    /** Sparks that belong to one result, on top of those of every last hit. */
    private void burst() {
        int born = HITS[HITS.length - 1];
        float middle = SLOT_Y + SLOT_SIZE / 2f;
        if (result == EnhanceResult.SUCCESS) {
            for (int i = 0; i < 36; i++) { // a ring that opens evenly
                double direction = Math.PI * 2 * i / 36;
                sparks.add(new Spark(born, WIDTH / 2f, middle, (float) Math.cos(direction) * 130,
                        (float) Math.sin(direction) * 130, 0, 480, 2, GOLD));
            }
            for (int i = 0; i < 34; i++) { // glitter that keeps rising
                sparks.add(new Spark(born + random.nextInt(100, 900), WIDTH / 2f + random.nextFloat(-42, 42),
                        middle + random.nextFloat(-6, 34), random.nextFloat(-6, 6), random.nextFloat(-62, -26), 0,
                        random.nextInt(500, 800), 2, GOLD));
            }
        } else if (result == EnhanceResult.CRITICAL_FAILURE) {
            for (int i = 0; i < 40; i++) {
                double direction = random.nextDouble(Math.PI * 2);
                double speed = random.nextDouble(60, 220);
                sparks.add(new Spark(born, WIDTH / 2f, middle, (float) (Math.cos(direction) * speed),
                        (float) (Math.sin(direction) * speed) - 50, 230, random.nextInt(500, 1100),
                        random.nextInt(2, 5), SHARDS));
            }
        }
    }

    private void land(int hit) {
        boolean last = hit == HITS.length - 1;
        if (last) {
            playResult();
            burst();
        } else {
            play(SoundEvents.BLOCK_ANVIL_LAND, 1.25f + 0.1f * hit, 0.45f, 0);
        }
        int count = last ? 46 : 18;
        for (int i = 0; i < count; i++) {
            double direction = Math.toRadians(random.nextDouble(200, 340)); // upwards, to both sides
            double speed = random.nextDouble(50, last ? 230 : 150);
            sparks.add(new Spark(HITS[hit], WIDTH / 2f + random.nextFloat(-12, 12),
                    SLOT_Y + random.nextFloat(12, 18),
                    (float) (Math.cos(direction) * speed), (float) (Math.sin(direction) * speed), 210,
                    random.nextInt(250, last ? 700 : 450), 2, FIRE));
        }
    }

    /** 1 at the moment of the latest hit, falling to 0. */
    private float impact(int time, int length) {
        return !striking || hits == 0 ? 0 : MathHelper.clamp(1 - (time - HITS[hits - 1]) / (float) length, 0, 1);
    }

    // ---- drawing

    void render(DrawContext context, int left, int top, ItemStack item) {
        int time = time();
        float strength = hasLanded() ? 4 : 1.5f;
        float shake = impact(time, hasLanded() ? 320 : 160) * strength;
        MatrixStack matrices = context.getMatrices();
        context.enableScissor(left, top, left + WIDTH, top + HEIGHT);
        matrices.push();
        matrices.translate(left, top, 0);
        context.drawTexture(BACKGROUND, 0, 0, WIDTH, HEIGHT, 0, 0, 67, 94, 67, 94);
        matrices.translate(Math.sin(time * 0.11) * shake * 0.6, Math.cos(time * 0.09) * shake, 0);

        RenderSystem.enableBlend();
        context.drawTexture(ANVIL, (WIDTH - ANVIL_WIDTH) / 2, ANVIL_Y, ANVIL_WIDTH, ANVIL_HEIGHT, 0, 0, 40, 24, 40, 24);
        drawSlot(context, time, item);
        matrices.translate(0, 0, 400); // in front of the item
        int age = effectAge();
        if (age >= 0) {
            EnhanceEffect.drawInFront(context, result, age);
        }
        drawHammer(context, time);
        drawSparks(context, time);
        matrices.pop();
        context.disableScissor();
    }

    private void drawSlot(DrawContext context, int time, ItemStack item) {
        context.fill(SLOT_X, SLOT_Y, SLOT_X + SLOT_SIZE, SLOT_Y + SLOT_SIZE, 0xC0100C13);
        float heat = striking ? Math.max(hits / (float) HITS.length * 0.6f, impact(time, 260)) : 0;
        int border = MathHelper.lerp(heat, 0x8A, 0xFF) << 16 | MathHelper.lerp(heat, 0x70, 0xD7) << 8
                | MathHelper.lerp(heat, 0x46, 0x6A);
        context.drawBorder(SLOT_X, SLOT_Y, SLOT_SIZE, SLOT_SIZE, 0xFF000000 | border);
        int age = effectAge();
        if (age >= 0) {
            EnhanceEffect.drawBehindItem(context, result, age);
        }
        if (!item.isEmpty()) {
            float squash = 0.25f * impact(time, 140);
            MatrixStack matrices = context.getMatrices();
            matrices.push();
            matrices.translate(WIDTH / 2f, SLOT_Y + SLOT_SIZE - 2, 0);
            if (age >= 0) {
                EnhanceEffect.applyToItem(context, result, age);
            }
            matrices.scale(2 + squash, 2 - 2 * squash, 2);
            context.drawItem(item, -8, -16);
            context.setShaderColor(1, 1, 1, 1);
            matrices.pop();
        }
        int flash = Math.round(90 * impact(time, 110));
        if (flash > 0) {
            context.fill(SLOT_X + 1, SLOT_Y + 1, SLOT_X + SLOT_SIZE - 1, SLOT_Y + SLOT_SIZE - 1, 390,
                    flash << 24 | 0xFFE9B0);
        }
    }

    private void drawHammer(DrawContext context, int time) {
        float lift = REST.lift + (float) Math.sin(Util.getMeasuringTimeMs() / 600.0) * 1.5f;
        float angle = REST.angle;
        if (striking) {
            int next = 1;
            while (next < MOTION.length - 1 && time >= MOTION[next].time) {
                next++;
            }
            Pose from = MOTION[next - 1];
            Pose to = MOTION[next];
            float progress = to.ease.apply(MathHelper.clamp(
                    (time - from.time) / (float) (to.time - from.time), 0, 1));
            // The idle sway fades out and in at both ends so the hammer never jumps.
            float sway = MathHelper.clamp(Math.max(1 - time / 380f, (time - END + 400) / 400f), 0, 1);
            lift = MathHelper.lerp(progress, from.lift, to.lift) + (lift - REST.lift) * sway;
            angle = MathHelper.lerp(progress, from.angle, to.angle);
            if (time > LAST_WINDUP && time <= HOLD) {
                angle += (float) Math.sin(Util.getMeasuringTimeMs() / 14.0) * 1.2f;
            }
        }
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.translate(WIDTH / 2f + GRIP_X - HEAD_X, SLOT_Y + 1 - lift, 0);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(angle));
        RenderSystem.enableBlend();
        context.drawTexture(HAMMER, -GRIP_X, -GRIP_Y, HAMMER_WIDTH, HAMMER_HEIGHT, 0, 0, 32, 16, 32, 16);
        matrices.pop();
    }

    private void drawSparks(DrawContext context, int time) {
        MatrixStack matrices = context.getMatrices();
        for (Spark spark : sparks) {
            float age = (time - spark.born) / (float) spark.life;
            if (age < 0 || age >= 1) {
                continue;
            }
            float seconds = (time - spark.born) / 1000f;
            int rgb = spark.colors[(int) (age * spark.colors.length)];
            int alpha = Math.round(255 * Math.min(1, 2 * (1 - age)));
            matrices.push();
            matrices.translate(spark.x + spark.speedX * seconds,
                    spark.y + spark.speedY * seconds + spark.gravity * seconds * seconds, 0);
            context.fill(-1, -1, spark.size - 1, spark.size - 1, alpha << 24 | rgb);
            matrices.pop();
        }
    }
}
