package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueImageStore;
import com.ultirpg.client.dialogue.DialogueImageStore.Item;
import com.ultirpg.client.dialogue.DialogueImageStore.Listing;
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
 * Downloads and shows test images while records/12/run-images.py plays the web host. {@link #ask} hands over to that
 * script, which changes files or faults and counts the requests. The account must be an operator.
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

    private static final String HOST = "https://localhost:8443/";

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
        ask("faults");
        walk("404·다른 내용·끝없는 파일·무응답·500", null, null, null, null, null);
        ask("recover");
        walk("호스팅이 돌아온 뒤", CYAN, RED, GREEN, BLUE, YELLOW);
        textures();
    }

    private void restarted() {
        ask("restarted");
        walk("저장 파일 하나가 깨지고 하나가 지워진 뒤", CYAN, RED, GREEN, BLUE, YELLOW);
        ask("repaired");
        ask("down");
        reconnect();
        walk("호스팅이 꺼진 채 첫 그림이 바뀜", null, RED, GREEN, BLUE, YELLOW);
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
        long since = System.currentTimeMillis();
        limits(); // meanwhile no dialogue uses the pictures
        Checks.pause(Math.max(0, since + 33_000 - System.currentTimeMillis()));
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

    /** Lists the core plugin would never send. */
    private void limits() {
        ask("odd");
        List<Item> items = readItems();
        Path cache = folder.resolve("odd-cache");
        DialogueImageStore store = game.on(() -> new DialogueImageStore(cache));
        for (String address : List.of("http://localhost:8444/", "", "그림", "file:///C:/", HOST)) {
            game.run(() -> store.update(new Listing(address, items)));
            for (int i = 0; i < 20; i++) {
                game.run(() -> items.forEach(item -> store.find(item.id())));
                Checks.pause(100);
            }
            game.check("직접 준 목록 [" + address + "]에서 정상 그림만 보임", () -> items.stream()
                    .allMatch(item -> (store.find(item.id()) != null) == (address.equals(HOST) && item.id().equals("normal"))));
        }
        ask("odd-done");
    }

    /** Needs the web host but no game server. */
    void store() {
        ask("store");
        Item item = readItems().get(0);
        Path cache = folder.resolve("odd-cache");
        DialogueImageStore store = game.on(() -> new DialogueImageStore(cache));
        long since = System.currentTimeMillis();
        game.run(() -> store.update(new Listing(HOST, List.of(item))));
        boolean early = false;
        while (System.currentTimeMillis() - since < 55_000) {
            early |= game.on(() -> store.find(item.id()) != null);
            Checks.pause(100);
        }
        game.check("받지 못한 그림은 없음으로 처리", !early, null);
        ask("store-fixed");
        for (int i = 0; i < 150 && game.on(() -> store.find(item.id()) == null); i++) {
            Checks.pause(100);
        }
        long seconds = (System.currentTimeMillis() - since) / 1000;
        game.check("1분 뒤 대화에서 다시 찾으면 나타남", game.on(() -> store.find(item.id()) != null) && seconds >= 60,
                seconds + "초 뒤");
        ask("store-done");
    }

    // ---- helpers

    private List<Item> readItems() {
        try {
            return Files.readAllLines(folder.resolve("odd.txt")).stream().map(line -> line.split(" "))
                    .map(parts -> new Item(parts[0], parts[1], Integer.parseInt(parts[2]))).toList();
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
            game.waitFor(screen::choicesSettled);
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
        game.check("호스팅 역할의 응답 " + step, false, null);
    }
}
