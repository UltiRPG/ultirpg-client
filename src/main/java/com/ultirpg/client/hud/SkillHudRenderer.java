package com.ultirpg.client.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.ultirpg.client.UltiRpgClientMod;
import com.ultirpg.client.hud.SkillHudState.SlotEntry;
import com.ultirpg.client.network.SkillHudPayload;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.Locale;

/**
 * Renders the 6-slot skill bar to the right of the vanilla hotbar:
 * - Bottom row: Z, X, C, V
 * - Top right (above V): R
 * - Top left (separated above X): Basic Left-Click
 */
public class SkillHudRenderer implements HudRenderCallback {

    private static final Identifier SLOT_TEXTURE = Identifier.of(UltiRpgClientMod.MOD_ID, "textures/gui/skill_slot.png");
    private static final Identifier BASIC_SLOT_TEXTURE = Identifier.of(UltiRpgClientMod.MOD_ID, "textures/gui/skill_slot_basic.png");

    private static final int SLOT_SIZE = 22;
    private static final int INNER_OFFSET = 3;
    private static final int INNER_SIZE = 16;
    private static final int BASE_X_OFFSET = 98;

    private static final int[] SLOT_X_OFFSETS = {
            60, // 0: R (above V)
            0,  // 1: Z
            20, // 2: X
            40, // 3: C
            60, // 4: V
            20  // 5: Basic attack (above X, separated)
    };

    private static final int[] SLOT_Y_OFFSETS = {
            -42, // 0: R (flush above V)
            -22, // 1: Z
            -22, // 2: X
            -22, // 3: C
            -22, // 4: V
            -48  // 5: Basic attack (4px gap above X)
    };

    private static final int COLOR_OUT_OF_MANA = 0x551848A0;
    private static final int COLOR_COOLDOWN_FILL = 0xAA000000;
    private static final int COLOR_COOLDOWN_LINE = 0xCCFFFFFF;
    private static final int COLOR_COOLDOWN_TEXT = 0xFFFFFFFF;
    private static final int COLOR_KEY_NORMAL = 0xFFE8E8E8;
    private static final int COLOR_KEY_BASIC = 0xFFFFD866;

    private final SkillHudState state;
    private final KeyBinding[] skillKeyBindings;

    public SkillHudRenderer(SkillHudState state, KeyBinding[] skillKeyBindings) {
        this.state = state;
        this.skillKeyBindings = skillKeyBindings;
    }

    @Override
    public void onHudRender(DrawContext drawContext, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options.hudHidden || client.player.isSpectator()) {
            return;
        }
        if (!state.isVisible()) {
            return;
        }

        int centerX = drawContext.getScaledWindowWidth() / 2;
        int bottomY = drawContext.getScaledWindowHeight();
        int baseX = centerX + BASE_X_OFFSET;
        long nowNanos = System.nanoTime();
        TextRenderer textRenderer = client.textRenderer;

        for (int i = 0; i < SkillHudPayload.SLOT_COUNT; i++) {
            int x = baseX + SLOT_X_OFFSETS[i];
            int y = bottomY + SLOT_Y_OFFSETS[i];
            boolean isBasic = (i == 5);
            SlotEntry entry = state.getSlot(i);

            RenderSystem.enableBlend();
            drawContext.drawTexture(
                    isBasic ? BASIC_SLOT_TEXTURE : SLOT_TEXTURE,
                    x, y, 0.0f, 0.0f,
                    SLOT_SIZE, SLOT_SIZE,
                    SLOT_SIZE, SLOT_SIZE
            );

            if (entry.data().bound() && !entry.stack().isEmpty()) {
                drawContext.drawItem(entry.stack(), x + INNER_OFFSET, y + INNER_OFFSET);
            }

            long remMs = state.getRemainingCooldownMs(i, nowNanos);

            MatrixStack matrices = drawContext.getMatrices();
            matrices.push();
            matrices.translate(0.0f, 0.0f, 200.0f);

            if (entry.data().bound()) {
                int ix1 = x + INNER_OFFSET;
                int iy1 = y + INNER_OFFSET;
                int ix2 = ix1 + INNER_SIZE;
                int iy2 = iy1 + INNER_SIZE;

                if (entry.data().outOfMana() && remMs == 0L) {
                    drawContext.fill(ix1, iy1, ix2, iy2, COLOR_OUT_OF_MANA);
                }

                if (remMs > 0L) {
                    float ratio = state.getCooldownProgress(i, nowNanos);
                    int overlayH = Math.max(1, Math.min(INNER_SIZE, Math.round(INNER_SIZE * ratio)));
                    int topY = iy1 + (INNER_SIZE - overlayH);
                    drawContext.fill(ix1, topY, ix2, iy2, COLOR_COOLDOWN_FILL);
                    drawContext.fill(ix1, topY, ix2, topY + 1, COLOR_COOLDOWN_LINE);

                    String cdText = formatCooldownText(remMs);
                    float cdScale = 0.75f;
                    int tw = textRenderer.getWidth(cdText);
                    float tx = x + 11.0f - (tw * cdScale) / 2.0f;
                    float ty = y + 11.0f - (textRenderer.fontHeight * cdScale) / 2.0f + 1.0f;
                    matrices.push();
                    matrices.translate(tx, ty, 0.0f);
                    matrices.scale(cdScale, cdScale, 1.0f);
                    drawContext.drawText(textRenderer, cdText, 0, 0, COLOR_COOLDOWN_TEXT, true);
                    matrices.pop();
                }
            }

            Text keyLabel = resolveKeyLabel(i);
            float keyScale = 0.6f;
            matrices.push();
            matrices.translate(x + 2.0f, y + 2.0f, 0.0f);
            matrices.scale(keyScale, keyScale, 1.0f);
            drawContext.drawText(
                    textRenderer,
                    keyLabel,
                    0,
                    0,
                    isBasic ? COLOR_KEY_BASIC : COLOR_KEY_NORMAL,
                    true
            );
            matrices.pop();

            matrices.pop();
        }
    }

    private Text resolveKeyLabel(int slotIndex) {
        if (slotIndex == 5 || slotIndex < 0 || slotIndex >= skillKeyBindings.length) {
            return Text.translatable("hud.ultirpg.basic_key");
        }
        String raw = skillKeyBindings[slotIndex].getBoundKeyLocalizedText().getString().trim();
        if (raw.isEmpty()) {
            return Text.literal("?");
        }
        String upper = raw.toUpperCase(Locale.ROOT);
        if (upper.length() <= 3) {
            return Text.literal(upper);
        }
        return Text.literal(upper.substring(0, 2));
    }

    private static String formatCooldownText(long remainingMs) {
        if (remainingMs >= 10_000L) {
            long seconds = (remainingMs + 999L) / 1000L;
            return Long.toString(seconds);
        }
        double tenths = Math.ceil(remainingMs / 100.0) / 10.0;
        return String.format(Locale.ROOT, "%.1f", tenths);
    }
}
