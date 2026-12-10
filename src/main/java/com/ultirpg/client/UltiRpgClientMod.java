package com.ultirpg.client;

import com.ultirpg.client.network.SkillKeyPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client entrypoint for UltiRPG custom skill keybindings (R, Z, X, C, V).
 */
public class UltiRpgClientMod implements ClientModInitializer {

    public static final String MOD_ID = "ultirpg-client";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final String CATEGORY_SKILLS = "category.ultirpg.skills";
    private static final int SLOT_COUNT = 5;
    private static final long DEBOUNCE_MS = 50L;

    private static final int[] DEFAULT_KEYS = {
            GLFW.GLFW_KEY_R,
            GLFW.GLFW_KEY_Z,
            GLFW.GLFW_KEY_X,
            GLFW.GLFW_KEY_C,
            GLFW.GLFW_KEY_V
    };

    private final KeyBinding[] skillKeyBindings = new KeyBinding[SLOT_COUNT];
    private final long[] lastSentTime = new long[SLOT_COUNT];

    @Override
    public void onInitializeClient() {
        PayloadTypeRegistry.playC2S().register(SkillKeyPayload.ID, SkillKeyPayload.CODEC);

        for (int i = 0; i < SLOT_COUNT; i++) {
            skillKeyBindings[i] = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                    "key.ultirpg.skill_" + (i + 1),
                    InputUtil.Type.KEYSYM,
                    DEFAULT_KEYS[i],
                    CATEGORY_SKILLS
            ));
        }

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.currentScreen != null) {
                return;
            }

            long now = System.currentTimeMillis();
            for (int i = 0; i < SLOT_COUNT; i++) {
                boolean pressed = false;
                while (skillKeyBindings[i].wasPressed()) {
                    pressed = true;
                }

                if (!pressed) {
                    continue;
                }

                if (now - lastSentTime[i] < DEBOUNCE_MS) {
                    continue;
                }

                if (ClientPlayNetworking.canSend(SkillKeyPayload.ID)) {
                    lastSentTime[i] = now;
                    ClientPlayNetworking.send(new SkillKeyPayload((byte) i, SkillKeyPayload.ACTION_PRESS));
                }
            }
        });

        LOGGER.info("UltiRPG Client initialized with {} skill keybindings.", SLOT_COUNT);
    }
}
