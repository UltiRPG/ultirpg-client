package com.ultirpg.client.enhance;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.ultirpg.client.UltiRpgClientMod;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

/**
 * What the stage shows after the last hit: light for a success, smoke for a failure, cracks for a critical failure.
 * Ages are milliseconds since that hit. The player can already go on while the effect fades.
 */
final class EnhanceEffect {

    static final int LENGTH = 1700;

    private static final Identifier RAYS = texture("rays");
    private static final Identifier SMOKE = texture("smoke");
    private static final Identifier CRACKS = texture("cracks");
    private static final int RAYS_SIZE = 160;
    private static final int SMOKE_SIZE = 32;
    private static final int CRACKS_SIZE = 80;
    private static final int CRACK_STAGES = 4;
    private static final int CRACK_STAGE_MS = 60;

    private static final int CENTER_X = EnhanceStage.WIDTH / 2;
    private static final int CENTER_Y = EnhanceStage.SLOT_Y + EnhanceStage.SLOT_SIZE / 2;

    private static final int PUFFS = 10;
    private static final int PUFF_INTERVAL_MS = 55;
    private static final int PUFF_MS = 1000;

    private EnhanceEffect() {
    }

    private static Identifier texture(String name) {
        return Identifier.of(UltiRpgClientMod.MOD_ID, "textures/gui/enhance/" + name + ".png");
    }

    /** 1 at the hit, falling to 0 after the given time. */
    private static float fade(int age, int length) {
        return MathHelper.clamp(1 - age / (float) length, 0, 1);
    }

    /** How far a critical failure throws the whole window around. */
    static float windowShake(EnhanceResult result, int age) {
        return result == EnhanceResult.CRITICAL_FAILURE ? 6 * fade(age, 520) : 0;
    }

    /** Light and shade between the slot and the item. */
    static void drawBehindItem(DrawContext context, EnhanceResult result, int age) {
        if (result == EnhanceResult.SUCCESS) {
            float strength = Math.min(1, age / 90f) * fade(age, LENGTH);
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE);
            drawRays(context, age * 0.045f, strength);
            drawRays(context, 15 - age * 0.03f, strength * 0.6f);
            context.setShaderColor(1, 1, 1, 1);
            RenderSystem.defaultBlendFunc();
        } else {
            float strength = Math.min(1, age / 120f) * fade(age - 700, LENGTH - 700);
            int color = result == EnhanceResult.FAILURE ? 0x0A0A10 : 0x1C0306;
            context.fill(0, 0, EnhanceStage.WIDTH, EnhanceStage.HEIGHT, Math.round(150 * strength) << 24 | color);
        }
    }

    private static void drawRays(DrawContext context, float angle, float strength) {
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.translate(CENTER_X, CENTER_Y, 0);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(angle));
        context.setShaderColor(1, 0.78f, 0.34f, strength);
        context.drawTexture(RAYS, -RAYS_SIZE / 2, -RAYS_SIZE / 2, RAYS_SIZE, RAYS_SIZE, 0, 0, 80, 80, 80, 80);
        matrices.pop();
    }

    /** Moves and tints the item, which is drawn right after this. */
    static void applyToItem(DrawContext context, EnhanceResult result, int age) {
        MatrixStack matrices = context.getMatrices();
        switch (result) {
            case SUCCESS -> {
                float jump = MathHelper.sin(MathHelper.PI * MathHelper.clamp((age - 120) / 520f, 0, 1));
                matrices.translate(0, -7 * jump, 0);
                matrices.scale(1 + 0.22f * jump, 1 + 0.22f * jump, 1);
            }
            case FAILURE -> {
                matrices.translate(Math.sin(age * 0.05) * 1.5 * fade(age, 300), 0, 0);
                float light = 1 - 0.5f * fade(age - 600, LENGTH - 600);
                context.setShaderColor(light, light, light, 1);
            }
            case CRITICAL_FAILURE -> {
                matrices.translate(Math.sin(age * 0.07) * 3 * fade(age, 500), 0, 0);
                float light = 1 - 0.3f * fade(age - 700, LENGTH - 700);
                context.setShaderColor(1, light, light, 1);
            }
        }
    }

    /** Everything in front of the item. */
    static void drawInFront(DrawContext context, EnhanceResult result, int age) {
        RenderSystem.enableBlend();
        if (result == EnhanceResult.FAILURE) {
            drawSmoke(context, age);
        } else if (result == EnhanceResult.CRITICAL_FAILURE) {
            int stage = Math.min(CRACK_STAGES - 1, age / CRACK_STAGE_MS);
            context.setShaderColor(1, 1, 1, fade(age - 1000, LENGTH - 1000));
            context.drawTexture(CRACKS, CENTER_X - CRACKS_SIZE / 2, CENTER_Y - CRACKS_SIZE / 2, CRACKS_SIZE,
                    CRACKS_SIZE, stage * 40, 0, 40, 40, 160, 40);
            context.fill(0, 0, EnhanceStage.WIDTH, EnhanceStage.HEIGHT,
                    Math.round(90 * fade(age, 320)) << 24 | 0xC02018);
        }
        context.setShaderColor(1, 1, 1, 1);
    }

    private static void drawSmoke(DrawContext context, int age) {
        MatrixStack matrices = context.getMatrices();
        for (int i = 0; i < PUFFS; i++) {
            float progress = (age - i * PUFF_INTERVAL_MS) / (float) PUFF_MS;
            if (progress <= 0 || progress >= 1) {
                continue;
            }
            float spread = (i * 7 % PUFFS - (PUFFS - 1) / 2f) / PUFFS; // -0.45 to 0.45, out of order
            float rise = 1 - (1 - progress) * (1 - progress);
            matrices.push();
            matrices.translate(CENTER_X + spread * (26 + 46 * rise) - SMOKE_SIZE / 2f,
                    CENTER_Y + 6 - (52 + i * 5 % 18) * rise - SMOKE_SIZE / 2f, 0);
            float light = 0.62f - 0.03f * (i % 4);
            context.setShaderColor(light, light, light * 1.06f, 0.85f * Math.min(1, 2 * (1 - progress)));
            context.drawTexture(SMOKE, 0, 0, SMOKE_SIZE, SMOKE_SIZE, Math.min(2, (int) (progress * 3)) * 16, 0,
                    16, 16, 48, 16);
            matrices.pop();
        }
    }
}
