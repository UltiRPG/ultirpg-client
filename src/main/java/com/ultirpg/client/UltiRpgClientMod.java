package com.ultirpg.client;

import com.ultirpg.client.dialogue.DialogueClient;
import com.ultirpg.client.enhance.ForgeClient;
import com.ultirpg.client.hud.SkillHudRenderer;
import com.ultirpg.client.hud.SkillHudState;
import com.ultirpg.client.network.MenuKeyPayload;
import com.ultirpg.client.network.SkillHudPayload;
import com.ultirpg.client.network.SkillKeyPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.network.packet.CustomPayload;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

/**
 * Client entrypoint for UltiRPG custom skill (R, Z, X, C, V) and RPG menu (K, I, P, J, H) keybindings.
 */
public class UltiRpgClientMod implements ClientModInitializer {

    public static final String MOD_ID = "ultirpg-client";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final String CATEGORY_SKILLS = "category.ultirpg.skills";
    private static final String CATEGORY_MENUS = "category.ultirpg.menus";

    private static final int SLOT_COUNT = 5;
    private static final int MENU_COUNT = 5;

    private static final long SKILL_DEBOUNCE_NS = TimeUnit.MILLISECONDS.toNanos(50L);
    private static final long MENU_DEBOUNCE_NS = TimeUnit.MILLISECONDS.toNanos(150L);

    private static final int[] DEFAULT_SKILL_KEYS = {
            GLFW.GLFW_KEY_R,
            GLFW.GLFW_KEY_Z,
            GLFW.GLFW_KEY_X,
            GLFW.GLFW_KEY_C,
            GLFW.GLFW_KEY_V
    };

    private static final String[] MENU_TRANSLATION_KEYS = {
            "key.ultirpg.menu_skills",
            "key.ultirpg.menu_profile",
            "key.ultirpg.menu_party",
            "key.ultirpg.menu_quests",
            "key.ultirpg.menu_main"
    };

    private static final int[] DEFAULT_MENU_KEYS = {
            GLFW.GLFW_KEY_K,
            GLFW.GLFW_KEY_I,
            GLFW.GLFW_KEY_P,
            GLFW.GLFW_KEY_J,
            GLFW.GLFW_KEY_H
    };

    private final KeyBinding[] skillKeyBindings = new KeyBinding[SLOT_COUNT];
    private final long[] lastSentSkillNanos = new long[SLOT_COUNT];
    private final boolean[] hasSentSkill = new boolean[SLOT_COUNT];

    private final KeyBinding[] menuKeyBindings = new KeyBinding[MENU_COUNT];
    private final long[] lastSentMenuNanos = new long[MENU_COUNT];
    private final boolean[] hasSentMenu = new boolean[MENU_COUNT];

    private final SkillHudState skillHudState = new SkillHudState();

    @Override
    public void onInitializeClient() {
        PayloadTypeRegistry.playC2S().register(SkillKeyPayload.ID, SkillKeyPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(MenuKeyPayload.ID, MenuKeyPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SkillHudPayload.ID, SkillHudPayload.CODEC);

        for (int i = 0; i < SLOT_COUNT; i++) {
            skillKeyBindings[i] = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                    "key.ultirpg.skill_" + (i + 1),
                    InputUtil.Type.KEYSYM,
                    DEFAULT_SKILL_KEYS[i],
                    CATEGORY_SKILLS
            ));
        }

        for (int i = 0; i < MENU_COUNT; i++) {
            menuKeyBindings[i] = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                    MENU_TRANSLATION_KEYS[i],
                    InputUtil.Type.KEYSYM,
                    DEFAULT_MENU_KEYS[i],
                    CATEGORY_MENUS
            ));
        }

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.currentScreen != null) {
                drainKeyBindings(skillKeyBindings);
                drainKeyBindings(menuKeyBindings);
                return;
            }

            long now = System.nanoTime();
            processKeyBindings(
                    skillKeyBindings,
                    lastSentSkillNanos,
                    hasSentSkill,
                    SKILL_DEBOUNCE_NS,
                    now,
                    SkillKeyPayload.ID,
                    index -> new SkillKeyPayload((byte) index, SkillKeyPayload.ACTION_PRESS)
            );
            processKeyBindings(
                    menuKeyBindings,
                    lastSentMenuNanos,
                    hasSentMenu,
                    MENU_DEBOUNCE_NS,
                    now,
                    MenuKeyPayload.ID,
                    index -> new MenuKeyPayload((byte) index)
            );
        });

        ClientPlayNetworking.registerGlobalReceiver(SkillHudPayload.ID, (payload, context) ->
                context.client().execute(() -> skillHudState.update(payload)));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> skillHudState.clear());
        HudRenderCallback.EVENT.register(new SkillHudRenderer(skillHudState, skillKeyBindings));
        DialogueClient.register();
        ForgeClient.register();

        LOGGER.info("UltiRPG Client initialized with {} skill, {} menu keybindings, and 6-slot skill HUD.",
                SLOT_COUNT, MENU_COUNT);
    }

    private static void drainKeyBindings(KeyBinding[] bindings) {
        for (KeyBinding key : bindings) {
            while (key.wasPressed()) {
                // Drain buffered presses while a screen is open or player is absent.
            }
        }
    }

    private static <T extends CustomPayload> void processKeyBindings(
            KeyBinding[] bindings,
            long[] lastSentNanos,
            boolean[] hasSent,
            long debounceNs,
            long now,
            CustomPayload.Id<T> payloadId,
            IntFunction<T> payloadFactory
    ) {
        for (int i = 0; i < bindings.length; i++) {
            boolean pressed = false;
            while (bindings[i].wasPressed()) {
                pressed = true;
            }

            if (!pressed) {
                continue;
            }

            if (hasSent[i] && now - lastSentNanos[i] < debounceNs) {
                continue;
            }

            if (ClientPlayNetworking.canSend(payloadId)) {
                hasSent[i] = true;
                lastSentNanos[i] = now;
                ClientPlayNetworking.send(payloadFactory.apply(i));
            }
        }
    }
}
