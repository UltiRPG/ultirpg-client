package com.ultirpg.client.dialogue;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.ultirpg.client.UltiRpgClientMod;
import com.ultirpg.client.dialogue.DialogueImages.Image;
import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import com.ultirpg.client.dialogue.DialogueScene.Place;
import net.fabricmc.fabric.api.client.rendering.v1.CoreShaderRegistrationCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Everything behind the dialogue box: background, veil and characters, and how they change from line to line.
 * Every value moves towards what the current scene asks for, so a change halfway through another one never jumps.
 */
final class DialogueStage {

    private static final int APPEAR_MS = 160;
    private static final int LEAVE_MS = 120;
    private static final int MOVE_MS = 220;
    private static final int VEIL_MS = 200;
    /** How long the previous picture stays when the next one is not ready. */
    private static final int WAIT_MS = 400;
    private static final int LONGEST_FRAME_MS = 100;

    private static final int VEIL_COLOR = 0x303034;
    private static final int VEIL_ALPHA = 0x99;

    /** How much the speaker grows. */
    private static final float GROWTH = 0.06f;
    /** The height that stays in place while growing, about the face. Keeps the hair on the screen. */
    private static final float GROWTH_CENTER = 0.25f;
    /** How far the others step back, as a share of the screen width. */
    private static final float STEP_BACK = 0.03f;

    /** Brightness of the enlarged copy that fills the screen beside an illustration. */
    private static final float BEHIND_PICTURE = 0.3f;

    private static ShaderProgram shader;

    private final DialogueImages images;
    private final Stack background = new Stack();
    private final Map<Place, Figure> figures = new EnumMap<>(Place.class);
    private float veil;
    private int veilColor;
    private long lastFrame = -1;
    private boolean snap;
    private boolean still;

    DialogueStage(DialogueImages images) {
        this.images = images;
        for (Place place : Place.values()) {
            figures.put(place, new Figure());
        }
    }

    static void registerShader() {
        CoreShaderRegistrationCallback.EVENT.register(context -> context.register(
                Identifier.of(UltiRpgClientMod.MOD_ID, "dialogue_picture"), VertexFormats.POSITION_TEXTURE,
                program -> shader = program));
    }

    /** Finishes every running change with the next frame. */
    void snap() {
        snap = true;
    }

    /** True once nothing on the stage is changing any more. */
    boolean isStill() {
        return still && !snap;
    }

    // ---- pictures in one spot

    private static final class Layer {
        private final String id;
        /** An illustration instead of a character or a background. */
        private final boolean whole;
        private float opacity;

        Layer(String id, boolean whole) {
            this.id = id;
            this.whole = whole;
        }
    }

    /**
     * The next picture fades in over the previous one, which leaves only after it is covered. Fading both at once
     * would let the game shine through the parts they share.
     */
    private static final class Stack {
        /** Oldest first. */
        final List<Layer> layers = new ArrayList<>();
        private float waited;

        /** @return true when nothing changes any more */
        boolean update(String wanted, boolean whole, Predicate<String> ready, float ms) {
            boolean hold = false;
            Layer top = null;
            if (wanted != null) {
                top = layers.stream().filter(layer -> layer.id.equals(wanted) && layer.whole == whole)
                        .findFirst().orElse(null);
                if (top == null) {
                    top = new Layer(wanted, whole);
                    waited = 0;
                }
                layers.remove(top);
                layers.add(top);
                if (ready.test(wanted)) {
                    top.opacity = approach(top.opacity, 1, ms / APPEAR_MS);
                    hold = top.opacity < 1;
                } else {
                    top.opacity = 0;
                    waited += ms;
                    hold = waited < WAIT_MS;
                }
            }
            for (Layer layer : List.copyOf(layers)) {
                if (layer != top) {
                    layer.opacity = hold ? layer.opacity : approach(layer.opacity, 0, ms / LEAVE_MS);
                    if (layer.opacity == 0 || !ready.test(layer.id)) {
                        layers.remove(layer);
                    }
                }
            }
            return layers.size() == (top == null ? 0 : 1) && !hold;
        }
    }

    // ---- characters

    private static final class Figure {
        final Stack pictures = new Stack();
        private float growth;
        private float gray;
        /** -1 is a full step to the left, 1 to the right. */
        private float step;

        boolean update(Place place, DialogueScene scene, Predicate<String> ready, float ms) {
            String wanted = scene.characters().get(place);
            Place speaking = scene.speaking();
            boolean other = speaking != null && speaking != place;
            // Someone who just walks in takes the right pose at once; someone who leaves keeps the last one.
            float amount = pictures.layers.isEmpty() ? 1 : wanted == null ? 0 : ms / MOVE_MS;
            float stepTo = !other ? 0 : place == Place.CENTER ? (speaking == Place.LEFT ? 1 : -1)
                    : place == Place.LEFT ? -1 : 1;
            growth = approach(growth, speaking == place ? 1 : 0, amount);
            gray = approach(gray, other ? 1 : 0, amount);
            step = approach(step, stepTo, amount);
            boolean posed = wanted == null || growth == (speaking == place ? 1 : 0) && gray == (other ? 1 : 0)
                    && step == stepTo;
            return pictures.update(wanted, false, ready, ms) && posed;
        }
    }

    private static float approach(float value, float target, float amount) {
        return value < target ? Math.min(target, value + amount) : Math.max(target, value - amount);
    }

    private static float ease(float value) {
        float size = Math.abs(value);
        return value * size * (3 - 2 * size);
    }

    // ---- drawing

    void render(DrawContext context, DialogueScene scene, DialogueLayout layout, int width, int height,
                boolean choicesShown) {
        long now = Util.getMeasuringTimeMs();
        float ms = snap ? 1_000_000 : lastFrame < 0 ? 0 : Math.min(now - lastFrame, LONGEST_FRAME_MS);
        lastFrame = now;
        snap = false;

        boolean black = scene.background().equals(DialogueScene.BACKGROUND_BLACK);
        boolean dim = scene.background().equals(DialogueScene.BACKGROUND_DIM);
        // Until the illustration is ready, the line keeps its normal background.
        boolean whole = !scene.picture().isEmpty() && images.find(scene.picture()) != null;
        black &= !whole;
        dim &= !whole;
        boolean plain = !whole && (dim || scene.background().equals(DialogueScene.BACKGROUND_NONE));
        still = background.update(plain ? null : whole ? scene.picture() : scene.background(), whole,
                id -> id.equals(DialogueScene.BACKGROUND_BLACK) || images.find(id) != null, ms);
        boolean choices = choicesShown && !layout.choices().isEmpty();
        boolean picture = whole || !plain && !black && images.find(scene.background()) != null;
        float veilTo = dim || choices && (black || picture) ? 1 : 0;
        if (veilTo > 0) {
            veilColor = black ? 0 : VEIL_COLOR;
        }
        veil = approach(veil, veilTo, ms / VEIL_MS);
        still &= veil == veilTo;
        for (Place place : Place.values()) {
            still &= figures.get(place).update(place, scene, id -> images.find(id) != null, ms);
        }

        drawBackground(context, layout, width, height);
        if (!scene.dimCharacter()) {
            drawVeil(context, width, height);
        }
        for (Place place : Place.values()) {
            if (place != scene.speaking()) {
                drawCharacter(context, layout, place, width);
            }
        }
        if (scene.speaking() != null) {
            drawCharacter(context, layout, scene.speaking(), width);
        }
        if (scene.dimCharacter()) {
            drawVeil(context, width, height);
        }
    }

    private void drawBackground(DrawContext context, DialogueLayout layout, int width, int height) {
        for (Layer layer : background.layers) {
            if (layer.id.equals(DialogueScene.BACKGROUND_BLACK)) {
                context.fill(0, 0, width, height, Math.round(255 * layer.opacity) << 24);
                continue;
            }
            Image image = images.find(layer.id);
            if (image == null) {
                continue;
            }
            // Cover the screen, keep the ratio and cut the edges that stick out.
            float scale = Math.max(width / (float) image.width(), height / (float) image.height());
            float cutX = (1 - width / (image.width() * scale)) / 2;
            float cutY = (1 - height / (image.height() * scale)) / 2;
            drawImage(context, image, 0, 0, width, height, cutX, cutY, 1 - cutX, 1 - cutY, layer.opacity,
                    0, layer.whole ? BEHIND_PICTURE : 1);
            if (layer.whole) {
                Rect area = layout.picture(image.width(), image.height());
                drawImage(context, image, area.x(), area.y(), area.w(), area.h(), 0, 0, 1, 1, layer.opacity, 0, 1);
            }
        }
    }

    /** Drawn at most once per frame: always for dim, only behind choices for black and pictures. */
    private void drawVeil(DrawContext context, int width, int height) {
        if (veil > 0) {
            context.fill(0, 0, width, height, veilColor | Math.round(VEIL_ALPHA * veil) << 24);
        }
    }

    private void drawCharacter(DrawContext context, DialogueLayout layout, Place place, int width) {
        Figure figure = figures.get(place);
        for (Layer layer : figure.pictures.layers) {
            Image image = images.find(layer.id);
            if (image == null || layer.opacity == 0) {
                continue;
            }
            Rect whole = layout.character(place, image.width(), image.height());
            float growth = GROWTH * ease(figure.growth);
            float w = whole.w() * (1 + growth);
            float h = whole.h() * (1 + growth);
            // Grows towards the middle of the screen, so nothing leaves it.
            float x = whole.x() - switch (place) {
                case LEFT -> 0;
                case CENTER -> (w - whole.w()) / 2;
                case RIGHT -> w - whole.w();
            };
            x += STEP_BACK * width * ease(figure.step);
            float y = whole.y() - whole.h() * growth * GROWTH_CENTER;
            float visible = layout.box().y() - y;
            drawImage(context, image, x, y, w, visible, 0, 0, 1, visible / h, layer.opacity, ease(figure.gray),
                    1);
        }
    }

    /** Like DrawContext.drawTexture, but between whole GUI pixels as well, which slow movements need. */
    private void drawImage(DrawContext context, Image image, float x, float y, float w, float h,
                           float u1, float v1, float u2, float v2, float opacity, float gray, float light) {
        MinecraftClient.getInstance().getTextureManager().getTexture(image.texture()).setFilter(true, false);
        RenderSystem.setShaderTexture(0, image.texture());
        RenderSystem.setShader(() -> shader);
        shader.getUniformOrDefault("Gray").set(gray);
        RenderSystem.setShaderColor(opacity * light, opacity * light, opacity * light, opacity);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SrcFactor.ONE, GlStateManager.DstFactor.ONE_MINUS_SRC_ALPHA);
        Matrix4f matrix = context.getMatrices().peek().getPositionMatrix();
        BufferBuilder buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS,
                VertexFormats.POSITION_TEXTURE);
        buffer.vertex(matrix, x, y, 0).texture(u1, v1);
        buffer.vertex(matrix, x, y + h, 0).texture(u1, v2);
        buffer.vertex(matrix, x + w, y + h, 0).texture(u2, v2);
        buffer.vertex(matrix, x + w, y, 0).texture(u2, v1);
        BufferRenderer.drawWithGlobalProgram(buffer.end());
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }
}
