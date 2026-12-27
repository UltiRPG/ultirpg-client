package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueImageStore;
import com.ultirpg.client.dialogue.DialogueImageStore.Item;
import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import com.ultirpg.client.dialogue.DialogueScene;
import com.ultirpg.client.dialogue.DialogueScene.Choice;
import com.ultirpg.client.dialogue.DialogueScene.Place;
import com.ultirpg.client.dialogue.DialogueScreen;
import com.ultirpg.client.dialoguetest.Pictures.Area;
import com.ultirpg.client.dialoguetest.Pictures.Match;
import com.ultirpg.client.dialoguetest.Pictures.Original;
import com.ultirpg.client.dialoguetest.Pictures.Spot;
import com.ultirpg.client.dialoguetest.Samples.Player;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.util.TimeSupplier;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * Typing, changing expressions, hiding pictures and emphasising the speaker, with the real pictures but no server.
 * The clock is stopped to look at single moments of a movement.
 */
final class StageChecks {

    private static final int BLACK = 0xFF000000;
    private static final List<Choice> ONE = List.of(new Choice("다음", false));
    private static final List<Choice> END = List.of(new Choice("끝", true));
    private static final Map<Place, String> TWO = Map.of(Place.LEFT, "kael_hud", Place.RIGHT, "sylvia_shy");

    private final Checks game;
    private final MinecraftClient client;
    private final Pictures pictures = new Pictures();
    private final Map<String, byte[]> files = new HashMap<>();
    private final TimeSupplier.Nanoseconds realClock = Util.nanoTimeSupplier;
    private final AtomicLong clock = new AtomicLong();
    private DialogueImageStore store;

    StageChecks(Checks game) {
        this.game = game;
        this.client = game.client;
    }

    void run() {
        loadPictures();
        game.size(1920, 1080, 4);
        switch (System.getProperty("ultirpg.dialoguePart")) {
            case "stage-typing" -> {
                typing();
                skipping();
            }
            case "stage-speaker" -> {
                for (int[] size : new int[][]{{1920, 1080}, {2560, 1440}, {1280, 720}}) {
                    game.size(size[0], size[1], 4);
                    emphasis(size[1] + "p");
                    illustrations(size[1] + "p");
                }
            }
            case "stage-changes" -> {
                speakerChanges();
                expressions();
                hiding();
                missingIllustration();
            }
            default -> throw new IllegalArgumentException("unknown part");
        }
    }

    /** Uses the real store, with the files standing in for the server. */
    private void loadPictures() {
        List<Item> items = new ArrayList<>();
        try (Stream<Path> found = Files.walk(Path.of(System.getProperty("ultirpg.dialogueImages")))) {
            for (Path file : found.filter(path -> path.toString().endsWith(".png")).toList()) {
                byte[] png = Files.readAllBytes(file);
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(png));
                files.put(hash, png);
                items.add(new Item(file.getFileName().toString().replace(".png", ""), hash, png.length));
            }
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
        store = new DialogueImageStore(client.runDirectory.toPath().resolve("stage-images"), (hash, offset, urgent) ->
                client.send(() -> store.receive(hash, offset, Arrays.copyOfRange(files.get(hash), offset,
                        Math.min(files.get(hash).length, offset + DialogueImageStore.PIECE_BYTES)))));
        game.run(() -> store.update(items));
        for (int i = 0; i < 200 && !game.on(() -> items.stream().allMatch(item -> store.find(item.id()) != null)); i++) {
            Checks.pause(50);
        }
        game.check("시험할 그림을 모두 읽음", () -> items.stream().allMatch(item -> store.find(item.id()) != null));
    }

    // ---- helpers

    static DialogueScene scene(String text, List<Choice> choices, String background, Map<Place, String> characters,
                               Place speaking) {
        return new DialogueScene("시험", text, choices, background, false, "", characters, speaking);
    }

    private static DialogueScene picture(String text, String background, String picture) {
        return new DialogueScene("시험", text, ONE, background, false, picture, Map.of(), null);
    }

    private static DialogueScene two(Place speaking) {
        return scene("두 명이 나오는 시험 대사입니다.", ONE, "black", TWO, speaking);
    }

    private Player open(DialogueScene scene) {
        Player player = game.on(() -> Player.open(scene, List.of(), store));
        game.run(() -> player.hold = true);
        return player;
    }

    private void show(Player player, DialogueScene scene) {
        game.run(() -> player.screen.show(scene));
    }

    private void stopClock() {
        clock.set(realClock.getAsLong());
        Util.nanoTimeSupplier = clock::get;
        Checks.pause(80);
    }

    /** Moves the stopped clock and lets the game draw that moment. */
    private void advance(int millis) {
        for (int left = millis; left > 0; left -= 20) {
            clock.addAndGet(Math.min(left, 20) * 1_000_000L);
            Checks.pause(45);
        }
    }

    private void startClock() {
        Util.nanoTimeSupplier = realClock;
    }

    private void checkCast(String name, DialogueScreen screen, Map<Place, String> characters, Place speaking) {
        List<String> found = new ArrayList<>();
        boolean good = true;
        for (Place place : characters.keySet()) {
            Match match = game.on(() -> pictures.match(screen, place, characters, speaking));
            good &= match.good();
            found.add(place + " " + match);
        }
        game.check(name, good, found);
    }

    private NativeImage shot() {
        return game.on(() -> ScreenshotRecorder.takeScreenshot(client.getFramebuffer()));
    }

    /** Largest colour difference above the dialogue box, without the middle, where choices come and go. */
    private int difference(DialogueScreen screen, NativeImage a, NativeImage b) {
        int most = 0;
        int bottom = (int) (screen.layout().name().y() * client.getWindow().getScaleFactor()) - 2;
        for (int y = 0; y < bottom; y += 3) {
            for (int x = 0; x < a.getWidth(); x += 3) {
                if (x == (int) (screen.layout().choices().stream().mapToInt(c -> c.rect().x()).min().orElse(0)
                        * client.getWindow().getScaleFactor()) / 3 * 3) {
                    x = a.getWidth() - x;
                    x -= x % 3;
                }
                most = Math.max(most, difference(a.getColor(x, y), b.getColor(x, y)));
            }
        }
        return most;
    }

    private static int difference(int a, int b) {
        int most = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            most = Math.max(most, Math.abs((a >> shift & 0xFF) - (b >> shift & 0xFF)));
        }
        return most;
    }

    // ---- checks

    private void typing() {
        game.size(1920, 1080, 4);
        stopClock();
        try {
            Player player = open(scene("&b파란 글자&f와 흰 글자가 한 자씩 나오는 시험 대사입니다.", ONE, "black", Map.of(), null));
            DialogueScreen screen = player.screen;
            Checks.pause(60);
            int none = brightLetters(screen);
            advance(500);
            int some = brightLetters(screen);
            game.check("0.5초 뒤에는 아직 글자가 나오는 중이고 선택지가 없음",
                    () -> screen.isTyping() && !screen.choicesSettled());
            game.press(GLFW.GLFW_KEY_1);
            game.click(game.on(() -> screen.layout().logButton()));
            game.check("글자가 나오는 중에도 로그가 열림", () -> screen.isLogOpen() && player.answers.isEmpty());
            game.press(GLFW.GLFW_KEY_ESCAPE);
            advance(600);
            game.check("글자가 다 나오면 저절로 선택지가 나옴", () -> !screen.isTyping());
            int all = brightLetters(screen);
            advance(500);
            game.check("선택지가 다 내려옴", screen::choicesSettled);
            game.check("글자가 처음부터 차례로 늘어남", none == 0 && some > 0 && all > some * 3 / 2,
                    none + " → " + some + " → " + all);
            game.closeScreen();
            Player fast = open(scene("Space로 한 번에 보여 주는 시험 대사입니다.", ONE, "black", Map.of(), null));
            game.press(GLFW.GLFW_KEY_SPACE);
            game.check("Space를 누르면 바로 다 보임", () -> !fast.screen.isTyping() && fast.answers.isEmpty());
            game.press(GLFW.GLFW_KEY_SPACE);
            game.press(GLFW.GLFW_KEY_SPACE);
            game.check("Space를 더 눌러도 답변은 나가지 않음", () -> fast.answers.isEmpty());
            game.closeScreen();
        } finally {
            startClock();
        }
    }

    /** Lit pixels in the text area. */
    private int brightLetters(DialogueScreen screen) {
        Rect text = game.on(() -> screen.layout().text());
        int scale = (int) client.getWindow().getScaleFactor();
        int count = 0;
        try (NativeImage image = shot()) {
            for (int y = text.y() * scale; y < text.bottom() * scale; y++) {
                for (int x = text.x() * scale; x < text.right() * scale; x++) {
                    count += (image.getColor(x, y) >> 8 & 0xFF) > 200 ? 1 : 0;
                }
            }
        }
        return count;
    }

    private void emphasis(String size) {
        Map<Place, String> three = Map.of(Place.LEFT, "kael_hud", Place.CENTER, "sylvia_normal", Place.RIGHT, "lumiel_hud");
        for (Map<Place, String> cast : List.of(TWO, three)) {
            Player player = open(scene("강조 없음", ONE, "black", cast, null));
            for (Place speaking : new Place[]{null, Place.LEFT, Place.RIGHT, Place.CENTER, null}) {
                if (speaking != null && !cast.containsKey(speaking)) {
                    continue;
                }
                show(player, scene("강조 " + speaking, ONE, "black", cast, speaking));
                game.settle(player.screen);
                Checks.pause(60);
                String name = (cast.size() == 2 ? "두 명 " : "세 명 ") + (speaking == null ? "강조 없음" : speaking + " 강조");
                checkCast(name + " " + size + ": 말하는 사람은 원래 색으로 크게, 나머지는 회색으로 바깥쪽에", player.screen,
                        cast, speaking);
                game.screenshot("강조-" + cast.size() + "명-" + speaking + "-" + size);
            }
            game.closeScreen();
        }
        Player lone = open(scene("한 명 강조", ONE, "black", Map.of(Place.RIGHT, "iris_hud"), Place.RIGHT));
        game.settle(lone.screen);
        Checks.pause(60);
        checkCast("한 명을 강조해도 머리가 화면 안에 있음 " + size, lone.screen, Map.of(Place.RIGHT, "iris_hud"), Place.RIGHT);
        game.check("커진 그림의 위쪽이 화면 안 " + size,
                () -> pictures.expected(lone.screen, Place.RIGHT, "iris_hud", Place.RIGHT).y() >= 0);
        game.closeScreen();
    }

    /** Looks at every 40 ms of three changes. Nothing may jump, and each one has to end in the right place. */
    private void speakerChanges() {
        Player player = open(two(Place.LEFT));
        game.settle(player.screen);
        stopClock();
        try {
            Place before = Place.LEFT;
            for (Place next : new Place[]{Place.RIGHT, null, Place.LEFT, null}) {
                String name = "말하는 사람 " + before + " → " + next;
                NativeImage start = shot();
                show(player, two(next));
                Checks.pause(60);
                List<NativeImage> frames = new ArrayList<>(List.of(start, shot()));
                for (int i = 0; i < 7; i++) {
                    advance(40);
                    frames.add(shot());
                }
                game.check(name + ": 바뀌는 순간 튀지 않음", difference(player.screen, frames.get(0), frames.get(1)) <= 3,
                        difference(player.screen, frames.get(0), frames.get(1)));
                List<Integer> middle = new ArrayList<>();
                for (int i = 2; i < 6; i++) {
                    middle.add(difference(player.screen, frames.get(i), frames.get(i + 1)));
                }
                game.check(name + ": 중간 모습을 거쳐 0.22초 뒤 멈춤", middle.stream().allMatch(change -> change > 0)
                        && difference(player.screen, frames.get(7), frames.get(8)) == 0
                        && game.on(player.screen::isStageStill), middle);
                advance(40);
                checkCast(name + ": 끝난 모습", player.screen, TWO, next);
                sheet(name.replace(" ", "") .replace("→", "-"), frames);
                frames.forEach(NativeImage::close);
                before = next;
            }
            // Changes its mind halfway.
            show(player, two(Place.LEFT));
            advance(100);
            NativeImage half = shot();
            show(player, two(Place.RIGHT));
            Checks.pause(60);
            NativeImage turned = shot();
            game.check("움직이는 도중에 말하는 사람이 바뀌어도 튀지 않음", difference(player.screen, half, turned) <= 3,
                    difference(player.screen, half, turned));
            half.close();
            turned.close();
            advance(300);
            checkCast("도중에 바뀐 뒤의 끝난 모습", player.screen, TWO, Place.RIGHT);
        } finally {
            startClock();
            game.closeScreen();
        }
    }

    /** Several moments in one picture, a quarter of the size. */
    private void sheet(String name, List<NativeImage> frames) {
        int w = frames.get(0).getWidth() / 4;
        int h = frames.get(0).getHeight() / 4;
        try (NativeImage sheet = new NativeImage(w * 3, h * ((frames.size() + 2) / 3), true)) {
            for (int i = 0; i < frames.size(); i++) {
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        sheet.setColor(i % 3 * w + x, i / 3 * h + y, frames.get(i).getColor(x * 4, y * 4) | BLACK);
                    }
                }
            }
            sheet.writeTo(Path.of(DialogueTestMod.CHECK_FOLDER).resolve("움직임-" + name + ".png"));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    /** All of Sylvia's expressions share the body, so it may not flicker while the face changes. */
    private void expressions() {
        String background = "black";
        Player player = open(scene("표정 하나", ONE, background, Map.of(Place.RIGHT, "sylvia_normal"), null));
        game.settle(player.screen);
        stopClock();
        try {
            NativeImage before = shot();
            show(player, scene("표정 둘", ONE, background, Map.of(Place.RIGHT, "sylvia_shock"), null));
            List<NativeImage> frames = new ArrayList<>(List.of(before));
            for (int i = 0; i < 8; i++) {
                advance(40);
                frames.add(shot());
            }
            // Flat, opaque spots of both pictures. Soft hair edges are a little stronger while two pictures overlap.
            Map<Long, Integer> shock = new HashMap<>();
            pictures.originals.get("sylvia_shock").solid().forEach(spot -> shock.put(spot.key(), spot.color()));
            List<Spot> spots = pictures.originals.get("sylvia_normal").solid().stream()
                    .filter(spot -> shock.containsKey(spot.key())).toList();
            int same = 0;
            int changed = 0;
            int wrong = 0;
            DialogueScreen screen = player.screen; // its layout does not change here
            for (Spot spot : spots) {
                int other = shock.get(spot.key());
                boolean face = difference(spot.color(), other) > 20;
                boolean good = true;
                boolean visible = true;
                for (NativeImage frame : frames) {
                    Integer color = pictures.at(screen, Place.RIGHT, "sylvia_normal", spot, frame);
                    visible &= color != null;
                    for (int shift = 0; shift < 24 && color != null; shift += 8) {
                        int one = spot.color() >> shift & 0xFF;
                        int two = other >> shift & 0xFF;
                        int value = color >> shift & 0xFF;
                        good &= value >= Math.min(one, two) - 8 && value <= Math.max(one, two) + 8;
                    }
                }
                if (visible) {
                    same += face ? 0 : 1;
                    changed += face ? 1 : 0;
                    wrong += good ? 0 : 1;
                }
            }
            game.check("표정이 바뀌는 동안 몸은 그대로이고 얼굴은 두 표정 사이의 색만 나옴 (뒤가 비치지 않음)",
                    same > 200 && changed > 3 && wrong == 0,
                    "몸 " + same + "곳, 얼굴 " + changed + "곳, 틀린 곳 " + wrong);
            sheet("표정", frames);
            frames.forEach(NativeImage::close);
        } finally {
            startClock();
        }
        checkIdentified("표정이 바뀐 뒤", player.screen, "sylvia_shock");
        for (String quick : List.of("sylvia_shy", "sylvia_sigh", "sylvia_happy", "sylvia_sigh")) {
            show(player, scene("빠르게 " + quick, ONE, background, Map.of(Place.RIGHT, quick), null));
            Checks.pause(40);
        }
        game.settle(player.screen);
        checkIdentified("표정을 0.04초마다 네 번 바꾼 뒤 마지막 표정만", player.screen, "sylvia_sigh");
        show(player, scene("없는 그림", ONE, background, Map.of(Place.RIGHT, "없는그림"), null));
        game.settle(player.screen);
        NativeImage missing = shot();
        show(player, scene("그림 없음", ONE, background, Map.of(), null));
        game.settle(player.screen);
        NativeImage empty = shot();
        game.check("다음 그림이 없으면 앞 그림이 사라짐", difference(player.screen, missing, empty) == 0,
                difference(player.screen, missing, empty));
        missing.close();
        empty.close();
        game.closeScreen();
    }

    private void checkIdentified(String name, DialogueScreen screen, String id) {
        List<String> sylvia = pictures.originals.keySet().stream().filter(each -> each.startsWith("sylvia_")).toList();
        String found = game.on(() -> pictures.identify(screen, Place.RIGHT, sylvia));
        game.check(name + " 보임", id.equals(found), found);
    }

    /** A character leaves, an illustration takes over, and the character comes back. */
    private void hiding() {
        Player player = open(scene("그림이 없는 대사입니다.", ONE, "none", Map.of(), null));
        game.settle(player.screen);
        game.run(() -> {
            client.options.hudHidden = true;
            client.options.getCloudRenderMode().setValue(CloudRenderMode.OFF); // the only thing that moves
        });
        Checks.pause(100);
        NativeImage empty = shot();
        DialogueScene kael = scene("카엘이 말하는 대사입니다.", ONE, "none", Map.of(Place.RIGHT, "kael_hud"), null);
        DialogueScene story = picture("삽화가 나오는 대사입니다.", "none", "story_hud");
        show(player, kael);
        game.settle(player.screen);
        Checks.pause(60);
        game.screenshot("그림숨김-1-카엘");
        NativeImage first = shot();
        show(player, story);
        stopClock();
        List<NativeImage> frames = new ArrayList<>(List.of(first));
        try {
            for (int i = 0; i < 5; i++) {
                advance(40);
                frames.add(shot());
            }
        } finally {
            startClock();
        }
        sheet("삽화로", frames);
        frames.forEach(NativeImage::close);
        game.settle(player.screen);
        Checks.pause(60);
        game.screenshot("그림숨김-2-삽화");
        NativeImage withStory = shot();
        show(player, picture("삽화만 다시", "none", "story_hud"));
        game.settle(player.screen);
        Checks.pause(60);
        NativeImage again = shot();
        game.check("같은 삽화가 이어지는 대사에서는 그대로임", difference(player.screen, withStory, again) <= 1,
                difference(player.screen, withStory, again));
        show(player, kael);
        game.settle(player.screen);
        show(player, scene("그림이 없는 대사입니다.", ONE, "none", Map.of(), null));
        game.settle(player.screen);
        Checks.pause(60);
        NativeImage last = shot();
        game.check("그림을 숨기면 아무것도 남지 않음", difference(player.screen, empty, last) <= 1,
                difference(player.screen, empty, last));
        List.of(empty, withStory, again, last).forEach(NativeImage::close);
        game.run(() -> client.options.hudHidden = false);
        game.closeScreen();
    }

    private void skipping() {
        // Answers arrive at once here. The server checks cover slow ones.
        DialogueScene[] scenes = {two(Place.LEFT), two(Place.RIGHT), two(null), two(Place.LEFT),
                scene("스킵이 멈추는 대사입니다.", END, "black", TWO, Place.RIGHT)};
        for (int stop = 1; stop < scenes.length; stop++) {
            int last = stop;
            DialogueScene end = scenes[stop];
            Player player = open(scenes[0]);
            int[] at = {0};
            game.run(() -> player.reply = () -> {
                at[0]++;
                player.screen.show(at[0] < last ? scenes[at[0]]
                        : scene(end.text(), END, "black", end.characters(), end.speaking()));
            });
            Checks.pause(90); // in the middle of the first typing and fading
            stopClock();
            try {
                game.press(GLFW.GLFW_KEY_S);
                Checks.pause(60);
                game.check("스킵 " + stop + "번: 답변을 한 번씩만 보내고 글자와 선택지가 바로 다 보임",
                        () -> player.answers.size() == last && !player.screen.isTyping() && player.screen.choicesSettled()
                                && player.screen.isStageStill());
                checkCast("스킵 " + stop + "번: 움직임 없이 마지막 모습", player.screen, TWO, end.speaking());
            } finally {
                startClock();
            }
            game.closeScreen();
        }
    }

    /** All of the illustration shows above the box, at every size. The game never shows beside it. */
    private void illustrations(String size) {
        for (String id : List.of("story_hud", "piece_hud")) {
            Player player = open(scene("그림이 없는 대사입니다.", ONE, "dim", Map.of(), null));
            game.settle(player.screen);
            // Long enough to stay without choices, which would bring the veil.
            show(player, picture("삽화를 보며 읽는 대사입니다. ".repeat(12), "dim", id));
            game.waitFor(player.screen::isStageStill);
            Checks.pause(60);
            Original original = pictures.originals.get(id);
            Rect rect = game.on(() -> player.screen.layout().picture(original.width(), original.height()));
            Match match = game.on(() -> pictures.match(player.screen, id, Area.of(rect), List.of(), color -> color));
            game.check(id + " " + size + ": 자르거나 늘이지 않고 대화창 위에 전체가 보임", match.good() && rect.x() >= 0 && rect.y() >= 0
                    && game.on(() -> rect.right() <= player.screen.width && rect.bottom() <= player.screen.layout().box().y())
                    && Math.abs(rect.w() / (double) rect.h() - original.width() / (double) original.height()) < 0.01, match + " " + rect);
            game.screenshot("삽화-" + id + "-" + size);
            game.closeScreen();
        }
    }

    private void missingIllustration() {
        Player player = open(scene("회색 배경", ONE, "dim", Map.of(), null));
        game.settle(player.screen);
        game.run(() -> {
            client.options.hudHidden = true;
            client.options.getCloudRenderMode().setValue(CloudRenderMode.OFF);
        });
        Checks.pause(100);
        NativeImage before = shot();
        show(player, picture("없는 삽화", "dim", "없는그림"));
        game.settle(player.screen);
        NativeImage after = shot();
        game.check("삽화 파일이 없으면 그 대사의 배경이 그대로 나옴", difference(player.screen, before, after) <= 1,
                difference(player.screen, before, after));
        before.close();
        after.close();
        game.run(() -> client.options.hudHidden = false);
        game.closeScreen();
    }
}
