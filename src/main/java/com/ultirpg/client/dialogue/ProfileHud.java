package com.ultirpg.client.dialogue;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

import java.util.Optional;

/**
 * Leaves the profile (head, level, experience, money) out while a dialogue is open. The server puts its whole HUD
 * into one boss bar title, so the other parts, such as a dungeon timer, stay exactly where they were.
 */
public final class ProfileHud {

    /** Every font the server's HUD plugin makes for its {@code profile_hud} starts like this. */
    private static final String FONT_PREFIX = "hud_profile_hud_";
    private static final int FULL_LIGHT = 0xF000F0;

    private ProfileHud() {
    }

    public static boolean isHidden() {
        return MinecraftClient.getInstance().currentScreen instanceof DialogueScreen;
    }

    /** Draws like {@link DrawContext#drawTextWithShadow}, but only moves on where the profile would be. */
    public static void drawOthers(DrawContext context, TextRenderer font, Text title, int x, int y, int color) {
        float[] position = {x};
        title.visit((style, string) -> {
            Text part = Text.literal(string).setStyle(style);
            if (!style.getFont().getPath().startsWith(FONT_PREFIX)) {
                font.draw(part, position[0], y, color, true, context.getMatrices().peek().getPositionMatrix(),
                        context.getVertexConsumers(), TextRenderer.TextLayerType.NORMAL, 0, FULL_LIGHT);
            }
            position[0] += font.getTextHandler().getWidth(part);
            return Optional.empty();
        }, Style.EMPTY);
        context.draw();
    }
}
