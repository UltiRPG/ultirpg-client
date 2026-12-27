package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueScene;
import com.ultirpg.client.dialogue.DialogueScene.Place;
import com.ultirpg.client.dialogue.DialogueScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Plays all of Sylvia's lines and writes which original each one really shows to 실비아-그림.txt, which
 * records/13b/run-sylvia.py compares with the quest files. Then that script replaces one picture while the game runs.
 * The account must be a new character and an operator.
 */
final class SylviaImageChecks extends ServerChecks {

    private static final Vec3d SYLVIA = new Vec3d(-569.80, 76, 462.29);
    /** Each tag leads to the next part of the quest without the hunting in between. */
    private static final List<String> TAGS =
            List.of("Q5ing", "", "Q6clear", "", "Q7clear", "", "Q8clear", "", "Q9clear", "", "Q16ing");

    private final Path folder;
    private final Pictures pictures = new Pictures();
    private final List<String> sylvia = pictures.originals.keySet().stream().filter(id -> id.startsWith("sylvia_")).toList();
    private final List<String> shown = new ArrayList<>();
    private final Set<String> photographed = new HashSet<>();

    SylviaImageChecks(Checks game, Path folder) {
        super(game, SYLVIA);
        this.folder = folder;
    }

    @Override
    void run() {
        game.size(1920, 1080, 4);
        arrive();
        ask("joined");
        for (String tag : TAGS) {
            if (!tag.isEmpty()) {
                command("bq tag " + client.getSession().getUsername() + " add main>" + tag);
                Checks.pause(500);
            }
            readAll(talk());
        }
        try {
            Files.write(folder.resolve("실비아-그림.txt"), shown);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        reconnect();
        ask("reconnected");
        replace();
    }

    private void readAll(DialogueScreen screen) {
        while (true) {
            game.settle(screen);
            DialogueScene scene = game.on(screen::scene);
            String image = visible(screen);
            shown.add(Checks.letters(game.on(this::line)) + "\t" + scene.characters() + "\t" + image);
            if (photographed.add(String.valueOf(image))) {
                game.screenshot("실비아-" + image);
            }
            game.press(scene.choices().isEmpty() ? GLFW.GLFW_KEY_SPACE : GLFW.GLFW_KEY_1);
            game.waitFor(() -> client.currentScreen == null || screen.scene() != scene);
            if (game.on(() -> client.currentScreen == null)) {
                return;
            }
        }
    }

    /** Waits for the picture, which may still be decoding. Several expressions share the body, so the best fit counts. */
    private String visible(DialogueScreen screen) {
        String image = null;
        for (int wait = 0; wait < 40 && image == null; wait++) {
            image = game.on(() -> pictures.identify(screen, Place.RIGHT, sylvia));
            if (image == null) {
                Checks.pause(50);
            }
        }
        return image;
    }

    /** Only the first line's picture changes on the server. The mod keeps running. */
    private void replace() {
        command("bq tag " + client.getSession().getUsername() + " del main>Q16ing");
        Checks.pause(500);
        for (String step : List.of("replace", "restore")) {
            ask(step);
            DialogueScreen screen = talk();
            String expected = step.equals("replace") ? "replaced" : game.on(() -> screen.scene().characters().get(Place.RIGHT));
            for (int wait = 0; wait < 100 && !expected.equals(game.on(() -> best(screen))); wait++) {
                Checks.pause(50);
            }
            game.check(step.equals("replace") ? "바꾼 그림이 게임을 끄지 않고 나타남" : "되돌린 그림이 다시 나타남",
                    () -> expected.equals(best(screen)));
            game.screenshot("교체-" + step);
            game.press(GLFW.GLFW_KEY_ESCAPE);
            ask(step + "d");
        }
    }

    private String best(DialogueScreen screen) {
        List<String> all = new ArrayList<>(sylvia);
        all.add("replaced");
        return pictures.identify(screen, Place.RIGHT, all);
    }

    private void reconnect() {
        game.run(() -> {
            client.world.disconnect();
            client.disconnect(new TitleScreen());
        });
        Checks.pause(1500);
        game.run(() -> DialogueTestMod.joinServer(client));
        arrive();
    }

    private void ask(String step) {
        try {
            Files.writeString(folder.resolve("ask-" + step), "");
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        for (int i = 0; i < 900; i++) {
            if (Files.exists(folder.resolve("done-" + step))) {
                return;
            }
            Checks.pause(100);
        }
        game.check("검사 스크립트의 응답 " + step, false, null);
    }
}
