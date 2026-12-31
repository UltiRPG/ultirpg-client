package com.ultirpg.client.dialoguetest;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import com.ultirpg.client.enhance.EnhanceResult;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.tutorial.TutorialStep;
import net.minecraft.command.CommandSource;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Opens a flat test world. {@code /대화시험 <장면>} shows a sample and {@code /강화시험 [결과]} the enhancement window,
 * {@code /계승시험} its inheritance tab;
 * with a check folder every check runs instead.
 * With a server address it joins that server and checks the real connection.
 */
public final class DialogueTestMod implements ClientModInitializer {

    static final String CHECK_FOLDER = System.getProperty("ultirpg.dialogueCheck");
    static final String SERVER = System.getProperty("ultirpg.dialogueServer");
    /** Optional file that appears once the server is up, so the game can start loading before that. */
    private static final String SERVER_READY = System.getProperty("ultirpg.dialogueServerReady");

    private boolean worldRequested;
    private boolean checksStarted;
    private int waited;

    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommandManager.literal("대화시험").then(ClientCommandManager
                        .argument("장면", StringArgumentType.greedyString())
                        .suggests((context, builder) -> CommandSource.suggestMatching(Samples.STEPS.keySet(), builder))
                        .executes(context -> {
                            String id = StringArgumentType.getString(context, "장면");
                            if (!Samples.STEPS.containsKey(id)) {
                                return 0;
                            }
                            // The chat screen closes after the command, so open on the next task.
                            MinecraftClient client = context.getSource().getClient();
                            client.send(() -> Samples.Player.open(id));
                            return 1;
                        }))));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommandManager.literal("강화시험").executes(context -> openEnhance(context.getSource().getClient(), null))
                        .then(ClientCommandManager.argument("결과", StringArgumentType.greedyString())
                                .suggests((context, builder) ->
                                        CommandSource.suggestMatching(EnhanceSample.RESULTS.keySet(), builder))
                                .executes(context -> openEnhance(context.getSource().getClient(),
                                        EnhanceSample.RESULTS.get(StringArgumentType.getString(context, "결과")))))));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommandManager.literal("계승시험").executes(context -> {
                    context.getSource().getClient().send(EnhanceSample::openInherit);
                    return 1;
                })));
        if (CHECK_FOLDER != null) {
            // Checks drive input and size themselves, so the window stays out of the way.
            ClientLifecycleEvents.CLIENT_STARTED.register(client ->
                    GLFW.glfwHideWindow(client.getWindow().getHandle()));
        }
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private static int openEnhance(MinecraftClient client, EnhanceResult forced) {
        client.send(() -> EnhanceSample.open(forced));
        return 1;
    }

    private void tick(MinecraftClient client) {
        if (client.getOverlay() != null || !worldRequested && SERVER_READY != null
                && !Files.exists(Path.of(SERVER_READY))) {
            return;
        }
        if (!client.options.language.equals("ko_kr")) {
            client.options.language = "ko_kr";
            client.getLanguageManager().setLanguage("ko_kr");
            client.reloadResources();
            return;
        }
        if (!worldRequested && (client.currentScreen instanceof TitleScreen
                || client.currentScreen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            if (SERVER == null) {
                openWorld(client);
            } else {
                joinServer(client);
            }
        } else if (CHECK_FOLDER != null && !checksStarted && client.player != null
                && (SERVER != null || client.currentScreen == null)) {
            checksStarted = true;
            new Checks(client).start();
        } else if (!worldRequested && ++waited % 100 == 0) {
            LogUtils.getLogger().warn("Still waiting for the title screen: {}", client.currentScreen);
        }
    }

    static void joinServer(MinecraftClient client) {
        prepare(client);
        ServerInfo server = new ServerInfo("dialogue-test", SERVER, ServerInfo.ServerType.OTHER);
        server.setResourcePackPolicy(ServerInfo.ResourcePackPolicy.DISABLED);
        ConnectScreen.connect(new TitleScreen(), client, ServerAddress.parse(SERVER), server, false, null);
    }

    private static void prepare(MinecraftClient client) {
        client.options.onboardAccessibility = false;
        client.options.pauseOnLostFocus = false;
        client.getTutorialManager().setStep(TutorialStep.NONE);
        client.options.getGuiScale().setValue(4);
    }

    private static void openWorld(MinecraftClient client) {
        prepare(client);
        GameRules rules = new GameRules();
        rules.get(GameRules.DO_MOB_SPAWNING).set(false, null);
        rules.get(GameRules.DO_DAYLIGHT_CYCLE).set(false, null);
        rules.get(GameRules.DO_WEATHER_CYCLE).set(false, null);
        LevelInfo info = new LevelInfo("dialogue-test", GameMode.SURVIVAL, false, Difficulty.PEACEFUL, true, rules,
                DataConfiguration.SAFE_MODE);
        client.createIntegratedServerLoader().createAndStart("dialogue-test-" + System.currentTimeMillis(), info,
                new GeneratorOptions(1, false, false), registries -> registries.get(RegistryKeys.WORLD_PRESET)
                        .entryOf(WorldPresets.FLAT).value().createDimensionsRegistryHolder(), client.currentScreen);
    }
}
