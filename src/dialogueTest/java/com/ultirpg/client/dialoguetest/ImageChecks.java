package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueImageStore;
import com.ultirpg.client.dialogue.DialogueImageStore.Item;
import com.ultirpg.client.dialogue.DialogueScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Receives and shows test images. {@link #ask} hands over to records/13b/run-images.py, which changes files or the
 * speed on the server and looks at the stored files. The account must be an operator.
 */
final class ImageChecks extends ServerChecks {

    private static final int[] RED = {200, 40, 40};
    private static final int[] GREEN = {40, 200, 60};
    private static final int[] BLUE = {50, 80, 220};
    private static final int[] YELLOW = {220, 200, 40};
    private static final int[] PURPLE = {160, 60, 200};
    private static final int[] CYAN = {40, 190, 200};
    private static final List<int[]> COLORS = List.of(RED, GREEN, BLUE, YELLOW, PURPLE, CYAN);
    private static final int[] VEIL = {0x30, 0x30, 0x34};

    /** Lines of records/12/이미지시험.yml after the first five, which have pictures. */
    private static final int LINES_WITHOUT_FILE = 2;

    private final Path folder;

    ImageChecks(Checks game, Path folder) {
        super(game);
        this.folder = folder;
    }

    @Override
    void run() {
        game.size(1920, 1080, 4);
        arrive();
        if ("images-restart".equals(System.getProperty("ultirpg.dialoguePart"))) {
            restarted();
            return;
        }
        ask("joined");
        walk("처음 받은 그림", RED, BLUE, YELLOW, PURPLE, CYAN);
        reconnect();
        ask("reconnected");
        walk("재접속한 뒤 저장된 그림", RED, BLUE, YELLOW, PURPLE, CYAN);
        replaced();
        ask("slow");
        walk("그림이 아주 느리게 오는 동안", null, null, null, null, null);
        ask("faster");
        walk("속도를 되돌린 뒤", CYAN, RED, GREEN, BLUE, YELLOW);
        ask("changed");
        textures();
    }

    private void restarted() {
        ask("restarted");
        walk("저장 파일 하나가 깨지고 하나가 지워진 뒤", CYAN, RED, GREEN, BLUE, YELLOW);
        ask("repaired");
    }

    /** The changed picture is still on its way when the dialogue opens. */
    private void replaced() {
        ask("replace");
        DialogueScreen screen = talk();
        game.check("그림이 늦어도 대사와 선택지가 먼저 나옴",
                () -> !line().isEmpty() && choices(screen).size() == 1 && !shown(GREEN) && !shown(RED));
        waitLong(() -> shown(GREEN));
        game.check("열려 있는 대화에 도착한 그림이 나타남", () -> shown(GREEN) && client.currentScreen == screen);
        game.screenshot("그림-교체");
        game.press(GLFW.GLFW_KEY_ESCAPE);
        ask("replaced");
    }

    private void textures() {
        long before = game.on(this::loadedTextures);
        Checks.pause(33_000);
        long after = game.on(this::loadedTextures);
        game.check("30초 동안 쓰지 않은 그림은 메모리에서 내림", before >= 5 && after == 0, before + "장 → " + after + "장");
        walk("메모리에서 내린 뒤", CYAN, RED, GREEN, BLUE, YELLOW);
        ask("unloaded");
    }

    private long loadedTextures() {
        try (Stream<Path> files = Files.list(client.runDirectory.toPath().resolve("ultirpg-client/dialogue-images"))) {
            return files.map(file -> file.getFileName().toString().replace(".png", ""))
                    .filter(hash -> client.getTextureManager().getOrDefault(
                            Identifier.of("ultirpg-client", "dialogue/" + hash), null) != null).count();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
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

    /** Plays the whole conversation. A null colour expects the line without a picture. */
    private void walk(String label, int[]... pictures) {
        DialogueScreen screen = talk();
        long slowest = 0;
        List<Integer> wrong = new ArrayList<>();
        for (int i = 0; i < pictures.length + LINES_WITHOUT_FILE; i++) {
            int[] expected = i < pictures.length ? pictures[i] : null;
            if (expected != null) {
                for (int wait = 0; wait < 100 && !game.on(() -> shown(expected)); wait++) {
                    Checks.pause(50);
                }
            } else {
                Checks.pause(400);
            }
            if (expected == null ? game.on(() -> COLORS.stream().anyMatch(this::shown)) : !game.on(() -> shown(expected))) {
                wrong.add(i + 1);
            }
            if (i == 0) {
                game.screenshot("그림-" + label);
            }
            long asked = System.nanoTime();
            game.press(GLFW.GLFW_KEY_1);
            waitLine(i + 2 + "번째 대사");
            slowest = Math.max(slowest, (System.nanoTime() - asked) / 1_000_000);
            game.settle(screen);
        }
        game.check(label + ": 대사마다 맞는 그림", wrong.isEmpty(), wrong.isEmpty() ? null : "틀린 대사 " + wrong);
        game.check(label + ": 마지막 대사까지 진행", game.on(() -> client.currentScreen == screen
                && line().contains("8번째 대사")) && slowest < 1000, "가장 느린 대사 " + slowest + "ms");
        game.press(GLFW.GLFW_KEY_SPACE);
        game.check(label + ": 접속 유지", () -> client.currentScreen == null && client.world != null);
    }

    /** Test pictures have a plain upper half, seen through the veil while choices are up. */
    private boolean shown(int[] color) {
        try (NativeImage image = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            int pixel = image.getColor(image.getWidth() / 2, image.getHeight() / 10);
            for (int i = 0; i < 3; i++) {
                if (Math.abs((pixel >> 8 * i & 0xFF) - (color[i] * 0.4 + VEIL[i] * 0.6)) > 6) {
                    return false;
                }
            }
            return true;
        }
    }

    private void ask(String step) {
        try {
            Files.writeString(folder.resolve("ask-" + step), "");
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        for (int i = 0; i < 600; i++) {
            if (Files.exists(folder.resolve("done-" + step))) {
                return;
            }
            Checks.pause(100);
        }
        game.check("검사 스크립트의 응답 " + step, false, null);
    }
}
