package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueScene;
import com.ultirpg.client.dialogue.DialogueScreen;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Plays the situations records/15/run-bundle.py lists in steps.txt: id, x, y, z, which button to press on each line
 * and the world. That script prepares the player before each one and compares what was seen, written to seen.txt, with the
 * quest files. The account must be a new character and an operator.
 */
final class BundleChecks extends QuestChecks {

    private final String world;

    private BundleChecks(Checks game, Path folder, Pictures pictures, Vec3d position, String world) {
        super(game, folder, pictures, "bundle", position);
        this.world = world;
    }

    @Override
    String world() {
        return world;
    }

    static void runAll(Checks game, Path folder) {
        game.size(1920, 1080, 4);
        Pictures pictures = new Pictures();
        List<String> seen = new ArrayList<>();
        BundleChecks at = null;
        Vec3d last = null;
        for (String step : lines(folder.resolve("steps.txt"))) {
            String[] part = step.split("\t", -1);
            Vec3d position = new Vec3d(Double.parseDouble(part[1]), Double.parseDouble(part[2]), Double.parseDouble(part[3]));
            if (!position.equals(last)) {
                boolean first = at == null;
                at = new BundleChecks(game, folder, pictures, position, part[5]);
                if (first) {
                    at.arrive();
                    at.hudsAreVisible();
                }
                last = position;
            }
            at.ask("begin-" + part[0]); // also brings the player to the NPC
            BundleChecks here = at;
            at.waitLong(() -> here.npc() != null);
            Checks.pause(500);
            at.play(part[0], part[4].isEmpty() ? new String[0] : part[4].split(","), seen);
            at.ask("end-" + part[0]);
        }
        try {
            Files.write(folder.resolve("seen.txt"), seen);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static List<String> lines(Path file) {
        try {
            return Files.readAllLines(file);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private void play(String id, String[] buttons, List<String> seen) {
        Set<String> old = new TreeSet<>();
        DialogueScreen screen = talk();
        for (int number = 0; game.on(this::isOpen) && number < 60; number++) {
            game.settle(screen);
            DialogueScene scene = game.on(screen::scene);
            seen.add(String.join("\t", id, scene.text().replaceAll("\\s", ""), scene.picture(),
                    scene.characters().values().toString(), visible(screen, scene)));
            old.addAll(oldHuds());
            game.screenshot("%s-%02d".formatted(id, number + 1));
            boolean button = scene.choices().stream().anyMatch(choice -> !choice.blank());
            int pick = number < buttons.length ? Integer.parseInt(buttons[number]) : 0;
            game.press(button ? GLFW.GLFW_KEY_1 + pick : GLFW.GLFW_KEY_SPACE);
            waitLong(() -> !isOpen() || screen.scene() != scene);
        }
        Checks.pause(500);
        old.addAll(oldHuds());
        game.check(id + ": 대화 중에도 끝난 뒤에도 기존 대화 그림이 없음", old.isEmpty(), old);
    }
}
