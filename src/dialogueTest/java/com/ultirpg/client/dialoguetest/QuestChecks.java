package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import com.ultirpg.client.dialogue.DialogueScene;
import com.ultirpg.client.dialogue.DialogueScreen;
import com.ultirpg.client.dialoguetest.Pictures.Area;
import com.ultirpg.client.dialoguetest.Pictures.Match;
import com.ultirpg.client.dialoguetest.Pictures.Original;
import net.minecraft.client.gui.hud.BossBarHud;
import net.minecraft.client.gui.hud.ClientBossBar;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Plays the quest scenes that give items, each in four ways, with the server's resource pack so the usual HUD is
 * really there. records/14/run-quest.py resets the quest before a round and afterwards compares the server's own
 * action log and the player's items. The account must be a new character and an operator.
 */
class QuestChecks extends ServerChecks {

    /** @param giving part of the line that gives something; the window is closed there once */
    private record Quest(Vec3d position, String giving) {
    }

    private static final Map<String, Quest> QUESTS = Map.of(
            "sylvia", new Quest(new Vec3d(-569.80, 76, 462.29), "방금 땅이 울리는"),
            "kael", new Quest(new Vec3d(-1162.48, 107.5, 285.67), "밀랍으로 단단히"),
            "astrea", new Quest(new Vec3d(-87.61, 127, 231.66), "허공에 결정들을"),
            "overlap", new Quest(new Vec3d(-1637.13, 68, 208.18), ""));
    private static final Set<String> USUAL_HUDS = Set.of("bar_hud", "profile_hud");
    /** What the veil behind the choices does to an illustration. */
    private static final int VEIL = 0x303034;
    private static final double VEIL_SHARE = 0x99 / 255.0;
    private static final int LONGEST_DIALOGUE_MS = 40_000;

    final Path folder;
    private final Pictures pictures;
    private final String name;
    private final Quest quest;

    /** Runs every quest named in {@code ultirpg.dialogueQuests}, separated by commas. */
    static void runAll(Checks game, Path folder) {
        game.size(1920, 1080, 4);
        Pictures pictures = new Pictures();
        boolean first = true;
        for (String name : System.getProperty("ultirpg.dialogueQuests").split(",")) {
            QuestChecks quest = new QuestChecks(game, folder, pictures, name);
            quest.arrive();
            if (first) {
                quest.hudsAreVisible();
                first = false;
            }
            quest.run();
        }
    }

    private QuestChecks(Checks game, Path folder, Pictures pictures, String name) {
        this(game, folder, pictures, name, QUESTS.get(name));
    }

    QuestChecks(Checks game, Path folder, Pictures pictures, String name, Vec3d position) {
        this(game, folder, pictures, name, new Quest(position, ""));
    }

    private QuestChecks(Checks game, Path folder, Pictures pictures, String name, Quest quest) {
        super(game, quest.position);
        this.folder = folder;
        this.pictures = pictures;
        this.name = name;
        this.quest = quest;
    }

    @Override
    void run() {
        if (name.equals("overlap")) {
            read("overlap");
            return;
        }
        round("spam", this::spam);
        round("skip", this::skip);
        round("read", () -> read("read"));
        round("leave", this::leave);
    }

    // ---- profile and chapter title

    /** The coin of the profile, which nothing else on the screen covers in these scenes. */
    private boolean profileShown() {
        return game.on(() -> {
            try (NativeImage shot = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
                int gold = 0;
                for (int y = 140; y < 180; y++) {
                    for (int x = 118; x < 162; x++) {
                        int color = shot.getColor(x, y); // ABGR
                        gold += (color & 0xFF) > 200 && (color >> 8 & 0xFF) > 120 && (color >> 16 & 0xFF) < 110 ? 1 : 0;
                    }
                }
                return gold > 300;
            }
        });
    }

    private String chapterTitle() {
        return game.on(() -> {
            try {
                Field text = InGameHud.class.getDeclaredField("subtitle");
                Field ticks = InGameHud.class.getDeclaredField("titleRemainTicks");
                text.setAccessible(true);
                ticks.setAccessible(true);
                Text subtitle = (Text) text.get(client.inGameHud);
                return subtitle == null || ticks.getInt(client.inGameHud) <= 0 ? "" : subtitle.getString();
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        });
    }

    /** Call right after the window closed. */
    private void checkTitle(String way, Set<String> during) {
        game.check(name + " " + way + ": 대화 중에는 챕터 제목이 안 뜸", during.isEmpty(), during);
        Checks.pause(1500);
        String after = chapterTitle();
        game.check(name + " " + way + ": 대화창을 닫으면 챕터 제목이 뜸", after.startsWith("챕터"), after);
        game.check(name + " " + way + ": 대화창을 닫으면 프로필 HUD가 다시 보임", profileShown(), null);
        game.screenshot(name + "-" + way + "-닫은뒤");
    }

    private void round(String way, Runnable play) {
        ask("begin-" + name + "-" + way);
        play.run();
        Checks.pause(600);
        game.check(name + " " + way + ": 끝난 뒤 기존 대화 그림이 남지 않음", oldHuds().isEmpty(), oldHuds());
        ask("end-" + name + "-" + way);
    }

    // ---- HUD

    /** The server's HUD plugin writes its pictures into boss bar titles, one font for each HUD. */
    private Set<String> huds() {
        return game.on(() -> {
            try {
                Field field = BossBarHud.class.getDeclaredField("bossBars");
                field.setAccessible(true);
                Set<String> found = new TreeSet<>();
                for (Object bar : ((Map<?, ?>) field.get(client.inGameHud.getBossBarHud())).values()) {
                    ((ClientBossBar) bar).getName().visit((style, text) -> {
                        String font = style.getFont().getPath();
                        if (font.startsWith("hud_") && font.endsWith("_image")) {
                            found.add(font.substring(4, font.length() - 6));
                        }
                        return Optional.empty();
                    }, Style.EMPTY);
                }
                return found;
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        });
    }

    Set<String> oldHuds() {
        Set<String> found = new TreeSet<>(huds());
        found.removeAll(USUAL_HUDS);
        return found;
    }

    /** Without this, finding no old picture later would prove nothing. */
    void hudsAreVisible() {
        game.check("서버 리소스팩이 적용됨", () -> client.getResourcePackManager().getEnabledIds()
                .contains("file/server-pack.zip"));
        game.check("평소 HUD가 떠 있음", huds().containsAll(USUAL_HUDS) && profileShown(), huds());
        game.screenshot("평소HUD");
        String player = client.getSession().getUsername();
        command("hud hud add " + player + " kael_hud");
        Checks.pause(1200);
        game.check("기존 대화 그림을 일부러 켜면 검사가 찾아냄", oldHuds().equals(Set.of("kael_hud")), oldHuds());
        game.screenshot("기존그림-비교용");
        command("hud hud remove " + player + " kael_hud");
        Checks.pause(1200);
        game.check("끄면 사라짐", oldHuds().isEmpty(), oldHuds());
    }

    // ---- ways to play

    boolean isOpen() {
        return client.currentScreen instanceof DialogueScreen;
    }

    /** Does not wait for anything, like someone hammering both keys from the first moment. */
    private void spam() {
        clickNpc();
        game.waitFor(this::isOpen);
        long start = System.currentTimeMillis();
        int presses = 0;
        while (game.on(this::isOpen) && System.currentTimeMillis() - start < LONGEST_DIALOGUE_MS) {
            game.press(presses++ % 2 == 0 ? GLFW.GLFW_KEY_SPACE : GLFW.GLFW_KEY_1);
            Checks.pause(15);
        }
        game.check(name + " spam: Space와 1을 연타해 끝까지 감", game.on(() -> !isOpen()),
                presses + "번, " + (System.currentTimeMillis() - start) + "ms");
    }

    private void skip() {
        clickNpc();
        game.waitFor(this::isOpen);
        DialogueScreen screen = game.on(() -> (DialogueScreen) client.currentScreen);
        game.press(GLFW.GLFW_KEY_S);
        waitLong(() -> !isOpen() || screen.scene().choices().stream().allMatch(DialogueScene.Choice::ends));
        Checks.pause(500);
        game.check(name + " skip: 마지막 대사에서 멈추고 바로 다 보임",
                () -> isOpen() && !screen.isTyping() && screen.isStageStill());
        game.screenshot(name + "-스킵끝");
        finish(screen);
    }

    private void finish(DialogueScreen screen) {
        next(screen);
        game.check(name + " skip: 마지막 대사에서 닫힘", () -> !isOpen());
    }

    private void leave() {
        DialogueScreen screen = talk();
        while (!game.on(() -> screen.scene().text().contains(quest.giving))) {
            next(screen);
        }
        game.press(GLFW.GLFW_KEY_ESCAPE);
        game.check(name + " leave: 지급 대사에서 ESC로 닫힘", () -> client.currentScreen == null);
        DialogueScreen again = talk();
        while (game.on(this::isOpen)) {
            next(again);
        }
    }

    private void next(DialogueScreen screen) {
        DialogueScene before = game.on(screen::scene);
        game.settle(screen); // a key pressed while choices are still coming in only finishes that
        // An answer without a text has no button, only "continue".
        boolean button = before.choices().stream().anyMatch(choice -> !choice.blank());
        game.press(button ? GLFW.GLFW_KEY_1 : GLFW.GLFW_KEY_SPACE);
        waitLong(() -> !isOpen() || screen.scene() != before);
        if (game.on(() -> isOpen() && screen.scene() == before)) {
            throw new IllegalStateException("stuck at " + before.text());
        }
    }

    /** Looks at every line. The first lines are left to type themselves out. */
    private void read(String way) {
        List<String> shown = new ArrayList<>();
        List<String> wrong = new ArrayList<>();
        Set<String> old = new TreeSet<>();
        Set<String> titles = new TreeSet<>();
        List<Integer> profiles = new ArrayList<>();
        boolean titleRunning = !chapterTitle().isEmpty(); // from the round before; it has to wait for this one
        clickNpc();
        game.waitFor(this::isOpen);
        DialogueScreen screen = game.on(() -> (DialogueScreen) client.currentScreen);
        for (int number = 1; game.on(this::isOpen); number++) {
            if (number <= 2) {
                waitLong(() -> !screen.isTyping());
            }
            game.settle(screen);
            if (number == 1 && titleRunning) {
                Checks.pause(500);
                game.check(name + " " + way + ": 제목이 나오는 중에 말을 걸면 제목이 멈춤", chapterTitle().isEmpty(), chapterTitle());
            }
            DialogueScene scene = game.on(screen::scene);
            String seen = visible(screen, scene);
            shown.add(scene.text() + "\t" + scene.picture() + "\t" + scene.characters() + "\t" + seen);
            if (seen.contains("다름")) {
                wrong.add(number + "번째 " + seen);
            }
            old.addAll(oldHuds());
            if (scene.choices().isEmpty()) {
                Checks.pause(1200); // the server has already ended the dialogue, but the line is still being read
            }
            if (!chapterTitle().isEmpty()) {
                titles.add(number + " " + chapterTitle());
            }
            if (profileShown()) {
                profiles.add(number);
            }
            game.screenshot("%s-%s-%02d".formatted(name, way, number));
            next(screen);
        }
        game.check(name + " " + way + ": 모든 대사에서 그림이 원본 그대로 보이고 HUD에 가려지지 않음", wrong.isEmpty(),
                wrong.isEmpty() ? shown.size() + "대사" : wrong);
        game.check(name + " " + way + ": 대화 중에는 프로필 HUD가 숨음", profiles.isEmpty(), profiles);
        if (name.equals("kael") || name.equals("overlap")) {
            checkTitle(way, titles);
        }
        game.check(name + " " + way + ": 진행하는 동안 기존 대화 그림이 뜨지 않음", old.isEmpty(), old);
        try {
            Files.write(folder.resolve(name + "-대사.txt"), shown);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    /** Waits for the picture, which may still be on its way. */
    String visible(DialogueScreen screen, DialogueScene scene) {
        String result = "";
        for (int wait = 0; wait < 60; wait++) {
            result = game.on(() -> compare(screen, scene));
            if (!result.contains("다름")) {
                break;
            }
            Checks.pause(50);
        }
        return result;
    }

    private String compare(DialogueScreen screen, DialogueScene scene) {
        List<String> found = new ArrayList<>();
        if (!scene.picture().isEmpty()) {
            Original original = pictures.originals.get(scene.picture());
            Rect rect = screen.layout().picture(original.width(), original.height());
            found.add(describe(scene.picture(), pictures.match(screen, scene.picture(), Area.of(rect), List.of(),
                    QuestChecks::veiled)));
        }
        if (scene.speaking() == null) { // an emphasised line changes size and colour; StageChecks looks at those
            scene.characters().forEach((place, id) -> found.add(describe(id,
                    pictures.match(screen, place, id, List.of()))));
        }
        return String.join(" / ", found);
    }

    private static String describe(String id, Match match) {
        boolean same = match.spots() > 100 && match.solid() < 3;
        return "%s %s(%.1f, %d곳)".formatted(id, same ? "같음" : "다름", match.solid(), match.spots());
    }

    private static int veiled(int color) {
        int result = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            int veil = VEIL >> 16 - shift & 0xFF; // the picture is ABGR, the veil ARGB
            result |= (int) Math.round((color >> shift & 0xFF) * (1 - VEIL_SHARE) + veil * VEIL_SHARE) << shift;
        }
        return result;
    }

    void ask(String step) {
        try {
            Files.writeString(folder.resolve("ask-" + step), "");
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        for (int i = 0; i < 1200; i++) {
            if (Files.exists(folder.resolve("done-" + step))) {
                return;
            }
            Checks.pause(50);
        }
        game.check("검사 스크립트의 응답 " + step, false, null);
    }
}
