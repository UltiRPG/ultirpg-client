package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueLayout;
import com.ultirpg.client.dialogue.DialogueLayout.ChoiceBox;
import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import com.ultirpg.client.dialogue.DialogueScene;
import com.ultirpg.client.dialogue.DialogueScene.Choice;
import com.ultirpg.client.dialogue.DialogueScene.Place;
import com.ultirpg.client.dialogue.DialogueScreen;
import com.ultirpg.client.dialogue.DialogueText;
import com.ultirpg.client.dialoguetest.Samples.Player;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import net.minecraft.client.font.TextHandler;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.gui.hud.ChatHudLine;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.StringVisitable;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Runs in the real client: input goes through the game's own keyboard and mouse handlers, text through its fonts.
 * The framebuffer is resized directly, so sizes larger than the monitor work too.
 */
final class Checks extends Thread {

    /** Physical width, height and GUI setting. The game lowers the setting when the screen is too small. */
    private static final int[][] SIZES = {
            {2560, 1440, 4}, {2560, 1369, 4}, {1920, 1080, 4}, {1600, 900, 4}, {1366, 768, 4}, {1280, 720, 4},
            {3840, 2160, 4}, {2560, 1440, 3}, {2560, 1440, 2}, {2560, 1440, 1}, {1920, 1080, 3}, {1920, 1080, 2},
            {1280, 720, 2}, {1280, 720, 1}, {2560, 1440, 0}, {854, 480, 4}};

    final MinecraftClient client;
    private final Path folder = Path.of(DialogueTestMod.CHECK_FOLDER);
    private final List<String> report = new ArrayList<>();
    private int failures;

    Checks(MinecraftClient client) {
        super("dialogue-checks");
        this.client = client;
    }

    // ---- plumbing

    <T> T on(Supplier<T> task) {
        return client.submit(task).join();
    }

    void run(Runnable task) {
        client.submit(task).join();
    }

    void check(String name, boolean passed, Object detail) {
        if (!passed) {
            failures++;
        }
        report.add((passed ? "통과 " : "실패 ") + name + (detail == null ? "" : " · " + detail));
    }

    void check(String name, BooleanSupplier condition) {
        check(name, on(condition::getAsBoolean), null);
    }

    static void pause(long millis) {
        try {
            sleep(millis);
        } catch (InterruptedException error) {
            throw new IllegalStateException(error);
        }
    }

    void waitFor(BooleanSupplier condition) {
        for (int i = 0; i < 100; i++) {
            if (on(condition::getAsBoolean)) {
                return;
            }
            pause(20);
        }
        check("기다리던 상태가 됨", false, new Throwable().getStackTrace()[1]);
    }

    void size(int width, int height, int scale) {
        run(() -> {
            client.getWindow().setFramebufferWidth(width);
            client.getWindow().setFramebufferHeight(height);
            client.options.getGuiScale().setValue(scale); // rejected when it exceeds the maximum for the current size
            client.onResolutionChanged();
        });
        int most = Math.max(1, Math.min(width / 320, height / 240));
        int expected = scale == 0 ? most : Math.min(scale, most);
        double actual = on(() -> client.getWindow().getScaleFactor());
        if (actual != expected) {
            check("GUI 크기 적용 " + width + "x" + height + " " + scale, false, actual + ", 기대 " + expected);
        }
    }

    private void key(int key, int action) {
        run(() -> client.keyboard.onKey(client.getWindow().getHandle(), key, GLFW.glfwGetKeyScancode(key), action, 0));
    }

    void press(int key) {
        key(key, GLFW.GLFW_PRESS);
        key(key, GLFW.GLFW_RELEASE);
    }

    /** Puts the cursor at a GUI position. Moves and clicks go through the game's Mouse class. */
    private void moveMouse(double x, double y) {
        run(() -> placeMouse(x, y));
    }

    private void placeMouse(double x, double y) {
        try {
            Field fieldX = Mouse.class.getDeclaredField("x");
            Field fieldY = Mouse.class.getDeclaredField("y");
            fieldX.setAccessible(true);
            fieldY.setAccessible(true);
            fieldX.setDouble(client.mouse, x * client.getWindow().getWidth() / client.getWindow().getScaledWidth());
            fieldY.setDouble(client.mouse, y * client.getWindow().getHeight() / client.getWindow().getScaledHeight());
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    void clickSkip() {
        click(on(() -> ((DialogueScreen) client.currentScreen).layout().skipButton()));
    }

    void clickLog() {
        click(on(() -> ((DialogueScreen) client.currentScreen).layout().logButton()));
    }

    void click(Rect rect) {
        run(() -> {
            placeMouse(rect.x() + rect.w() / 2.0, rect.y() + rect.h() / 2.0);
            mouse("onMouseButton", new Class<?>[]{long.class, int.class, int.class, int.class}, 0, 1, 0);
            mouse("onMouseButton", new Class<?>[]{long.class, int.class, int.class, int.class}, 0, 0, 0);
        });
    }

    private void wheel(double amount) {
        run(() -> mouse("onMouseScroll", new Class<?>[]{long.class, double.class, double.class}, 0.0, amount));
    }

    private void mouse(String name, Class<?>[] types, Object... arguments) {
        try {
            Method method = Mouse.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            Object[] all = new Object[arguments.length + 1];
            all[0] = client.getWindow().getHandle();
            System.arraycopy(arguments, 0, all, 1, arguments.length);
            method.invoke(client.mouse, all);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    void screenshot(String name) {
        pause(120); // let a frame with the new state finish
        NativeImage image = on(() -> ScreenshotRecorder.takeScreenshot(client.getFramebuffer()));
        try (image) {
            image.writeTo(folder.resolve(name + ".png"));
        } catch (java.io.IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    private Player open(String id) {
        return on(() -> Player.open(id));
    }

    private void settle(Player player) {
        settle(player.screen);
    }

    /** Shows the whole page at once, then waits until nothing on the screen moves any more. */
    void settle(DialogueScreen screen) {
        reveal(screen);
        waitFor(() -> screen.choicesSettled() && screen.isStageStill());
    }

    void reveal(DialogueScreen screen) {
        if (on(screen::isTyping)) {
            press(GLFW.GLFW_KEY_SPACE);
        }
    }

    private void lastPage(Player player) {
        while (on(() -> player.screen.page() < player.screen.pageCount() - 1)) {
            press(GLFW.GLFW_KEY_SPACE);
        }
        reveal(player.screen);
    }

    void closeScreen() {
        run(() -> client.setScreen(null));
    }

    private int chatCount() {
        return on(() -> chatMessages().size());
    }

    /** Call on the game thread. */
    List<String> chatMessages() {
        try {
            Field messages = ChatHud.class.getDeclaredField("messages");
            messages.setAccessible(true);
            return ((List<?>) messages.get(client.inGameHud.getChatHud())).stream()
                    .map(message -> ((ChatHudLine) message).content().getString()).toList();
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    // ---- run

    @Override
    public void run() {
        try {
            Files.createDirectories(folder);
            run(() -> {
                client.options.getSoundVolumeOption(SoundCategory.MASTER).setValue(0.0);
                client.onWindowFocusChanged(true); // the hidden window never gets focus by itself
            });
            if (DialogueTestMod.SERVER != null) {
                if ("bundle".equals(System.getProperty("ultirpg.dialoguePart"))) {
                    BundleChecks.runAll(this, folder);
                    return;
                }
                if ("quest".equals(System.getProperty("ultirpg.dialoguePart"))) {
                    QuestChecks.runAll(this, folder);
                    return;
                }
                if ("forge-damage".equals(System.getProperty("ultirpg.dialoguePart"))) {
                    new ForgeServerChecks(this).damage();
                    return;
                }
                (switch (System.getProperty("ultirpg.dialoguePart", "")) {
                    case "sylvia" -> new SylviaChecks(this, folder);
                    case "images", "images-restart" -> new ImageChecks(this, folder);
                    case "characters" -> new CharacterChecks(this);
                    case "forge" -> new ForgeServerChecks(this);
                    case "sylvia-images" -> new SylviaImageChecks(this, folder);
                    default -> new ServerChecks(this);
                }).run();
                return;
            }
            if ("images-store".equals(System.getProperty("ultirpg.dialoguePart"))) {
                new ImageStoreChecks(this, folder).run();
                return;
            }
            if (System.getProperty("ultirpg.dialoguePart", "").startsWith("stage")) {
                new StageChecks(this).run();
                return;
            }
            waitFor(() -> client.player.isOnGround());
            run(() -> client.player.setPitch(5));
            pause(1500); // first chunks
            if ("enhance".equals(System.getProperty("ultirpg.dialoguePart"))) {
                new EnhanceChecks(this, folder).run();
                return;
            }
            if ("inherit".equals(System.getProperty("ultirpg.dialoguePart"))) {
                new EnhanceChecks(this, folder).inherit();
                return;
            }
            if ("look".equals(System.getProperty("ultirpg.dialoguePart"))) {
                look();
                return;
            }
            if (part("layout")) {
                layouts("기본 글꼴");
            }
            if (System.getProperty("ultirpg.dialogueFont") != null) {
                useServerFont(Path.of(System.getProperty("ultirpg.dialogueFont")));
                if (part("layout-font")) {
                    layouts("서버 글꼴");
                }
            }
            if (part("input")) {
                colorCodes();
                paging();
                choosing();
                closing();
                control();
                skippingAndLog();
                chat();
                pictures();
            }
        } catch (Throwable error) {
            client.execute(error::printStackTrace);
            check("검사가 끝까지 실행됨", false, error);
        } finally {
            finish();
        }
    }

    private void finish() {
        report.add(failures == 0 ? "전체 통과" : "실패 " + failures + "건");
        try {
            Files.write(folder.resolve("result.txt"), report);
        } catch (java.io.IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
        client.execute(client::scheduleStop);
    }

    /** Uses the same font definition as the server resource pack. The font file is copied to the run folder only. */
    private void useServerFont(Path font) throws java.io.IOException {
        Path pack = client.getResourcePackDir().resolve("server-font");
        Path fonts = Files.createDirectories(pack.resolve("assets/minecraft/font"));
        Files.writeString(pack.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":34,\"description\":\"test\"}}");
        Files.write(fonts.resolve("font.ttf"), Files.readAllBytes(font));
        Files.writeString(fonts.resolve("default.json"), "{\"providers\":[{\"type\":\"ttf\",\"file\":"
                + "\"minecraft:font.ttf\",\"shift\":[0,1],\"size\":9.0,\"oversample\":4}]}");
        on(() -> {
            client.getResourcePackManager().scanPacks();
            List<String> packs = new ArrayList<>(client.getResourcePackManager().getEnabledIds());
            packs.add("file/server-font");
            client.getResourcePackManager().setEnabledProfiles(packs);
            return client.reloadResources();
        }).join();
        waitFor(() -> client.getOverlay() == null);
        check("서버 글꼴 적용", () -> client.getResourcePackManager().getEnabledIds().contains("file/server-font"));
    }

    /** Parts do not depend on each other, so separate clients can run them at the same time. */
    private static boolean part(String name) {
        return name.equals(System.getProperty("ultirpg.dialoguePart", name));
    }

    // ---- checks

    static String letters(String text) {
        return text.replaceAll("\\s", "");
    }

    /** Checks nothing. Only takes pictures for a quick look at a small change. */
    private void look() throws java.io.IOException {
        if (System.getProperty("ultirpg.dialogueFont") != null) {
            useServerFont(Path.of(System.getProperty("ultirpg.dialogueFont")));
        }
        size(1920, 1080, 4);
        Player player = open("긴대사");
        reveal(player.screen);
        while (System.nanoTime() / 1_000_000 / 500 % 2 != 0) {
            pause(10); // the arrow blinks
        }
        screenshot("쪽수");
        closeScreen();
    }

    private void layouts(String font) throws java.io.IOException {
        for (int[] size : SIZES) {
            size(size[0], size[1], size[2]);
            String label = font + " " + size[0] + "x" + size[1] + " GUI " + size[2] + "→"
                    + on(() -> (int) client.getWindow().getScaleFactor() + " (" + client.getWindow().getScaledWidth()
                    + "x" + client.getWindow().getScaledHeight() + ")");
            List<String> problems = new ArrayList<>();
            int pages = 0;
            for (String id : List.of("긴대사", "그림없음", "선택지5", "긴선택지")) {
                Player player = open(id);
                StringBuilder shown = new StringBuilder();
                int count = on(() -> player.screen.pageCount());
                for (int page = 0; page < count; page++) {
                    if (page > 0) {
                        reveal(player.screen);
                        press(GLFW.GLFW_KEY_SPACE);
                    }
                    shown.append(on(() -> inspectPage(player.screen, problems)));
                }
                String source = letters(DialogueText.parse(Samples.STEPS.get(id).scene().text()).getString());
                if (!letters(shown.toString()).equals(source)) {
                    problems.add(id + ": 빠지거나 겹친 글자");
                }
                pages = Math.max(pages, count);
                run(() -> inspectChoices(player.screen, id, problems));
                closeScreen();
            }
            check("배치 " + label, problems.isEmpty(), "긴 대사 " + pages + "쪽" + (problems.isEmpty() ? "" : " " + problems));
        }
        realLines(font);
        for (int[] size : new int[][]{{2560, 1440, 4}, {1920, 1080, 4}, {1280, 720, 4}}) {
            size(size[0], size[1], size[2]);
            for (String id : List.of("긴대사", "그림없음", "선택지5", "긴선택지")) {
                Player player = open(id);
                reveal(player.screen);
                if (!id.equals("긴대사")) {
                    settle(player);
                }
                screenshot(font.replace(" ", "") + "-" + size[1] + "p-" + id);
                closeScreen();
            }
        }
    }

    private String inspectPage(DialogueScreen screen, List<String> problems) {
        TextHandler font = client.textRenderer.getTextHandler();
        Rect text = screen.layout().text();
        List<StringVisitable> lines = screen.pageLines();
        if (lines.size() > DialogueLayout.LINES_PER_PAGE) {
            problems.add("한 쪽 줄 수 " + lines.size());
        }
        for (StringVisitable line : lines) {
            if (font.getWidth(line) > text.w()) {
                problems.add("폭 넘침 " + line.getString());
            }
        }
        if (text.y() + DialogueLayout.LINES_PER_PAGE * DialogueLayout.LINE_HEIGHT > screen.layout().hintY()) {
            problems.add("대사와 버튼 겹침");
        }
        return lines.stream().map(StringVisitable::getString).collect(Collectors.joining());
    }

    private void inspectChoices(DialogueScreen screen, String id, List<String> problems) {
        inspectChoices(screen.layout(), id, problems);
    }

    private void inspectChoices(DialogueLayout layout, String id, List<String> problems) {
        int previous = 0;
        for (ChoiceBox choice : layout.choices()) {
            Rect rect = choice.rect();
            if (rect.x() < 0 || rect.right() > client.getWindow().getScaledWidth() || rect.y() < previous
                    || rect.bottom() > layout.name().y()) {
                problems.add(id + ": 선택지 위치 " + rect);
            }
            for (StringVisitable line : choice.lines()) {
                if (client.textRenderer.getTextHandler().getWidth(line) > layout.choiceTextWidth()) {
                    problems.add(id + ": 선택지 폭 넘침");
                }
            }
            previous = rect.bottom();
        }
    }

    /** Optional: a local file with "line TAB choice TAB choice..." per row, read from outside the repository. */
    private void realLines(String font) throws java.io.IOException {
        String file = System.getProperty("ultirpg.dialogueLines");
        if (file == null) {
            return;
        }
        List<String> rows = Files.readAllLines(Path.of(file));
        for (int[] size : new int[][]{{2560, 1440, 4}, {1920, 1080, 4}, {1600, 900, 4}, {1366, 768, 4}, {1280, 720, 4}}) {
            size(size[0], size[1], size[2]);
            run(() -> {
                TextHandler handler = client.textRenderer.getTextHandler();
                int most = 0;
                int morePages = 0;
                List<String> problems = new ArrayList<>();
                for (String row : rows) {
                    String[] parts = row.split("\t");
                    List<Text> choices = new ArrayList<>();
                    for (int i = 1; i < parts.length; i++) {
                        choices.add(DialogueText.parse(parts[i]));
                    }
                    DialogueLayout layout = DialogueLayout.compute(client.getWindow().getScaledWidth(),
                            client.getWindow().getScaledHeight(), handler, Text.literal("이름"), choices);
                    int lines = DialogueLayout.wrap(handler, DialogueText.parse(parts[0]), layout.text().w()).size();
                    most = Math.max(most, lines);
                    morePages += lines > DialogueLayout.LINES_PER_PAGE ? 1 : 0;
                    inspectChoices(layout, parts[0], problems);
                }
                check("실제 대사 " + rows.size() + "개 " + font + " " + size[0] + "x" + size[1], problems.isEmpty(),
                        "최대 " + most + "줄, 2쪽 이상 " + morePages + "개, 선택지 문제 " + problems.size() + "건"
                                + (problems.isEmpty() ? "" : " " + problems.get(0)));
            });
        }
    }

    private void colorCodes() {
        check("색상 코드", () -> {
            Text text = DialogueText.parse("앞&b파랑&f흰색 & 기호 &z §c빨강&l굵게&r끝");
            List<Text> parts = text.getSiblings();
            return text.getString().equals("앞파랑흰색 & 기호 &z 빨강굵게끝")
                    && parts.get(1).getStyle().getColor().getRgb() == Formatting.AQUA.getColorValue()
                    && parts.get(4).getStyle().isBold() && parts.get(5).getStyle().isEmpty();
        });
    }

    private void paging() {
        size(1920, 1080, 4);
        Player player = open("긴대사");
        int count = on(() -> player.screen.pageCount());
        check("긴 대사가 여러 쪽", count > 2, count + "쪽");
        press(GLFW.GLFW_KEY_1);
        check("마지막 쪽 전에는 숫자 키로 답할 수 없음", () -> player.answers.isEmpty() && player.screen.page() == 0);
        press(GLFW.GLFW_KEY_SPACE);
        check("글자가 나오는 중에 Space를 누르면 그 쪽만 다 보여 줌",
                () -> player.screen.page() == 0 && !player.screen.isTyping());
        press(GLFW.GLFW_KEY_SPACE);
        check("Space로 한 쪽 넘김", () -> player.screen.page() == 1 && player.screen.isTyping());
        click(on(() -> player.screen.layout().text()));
        check("글자가 나오는 중에 클릭해도 그 쪽만 다 보여 줌",
                () -> player.screen.page() == 1 && !player.screen.isTyping());
        click(on(() -> player.screen.layout().text()));
        check("클릭으로 한 쪽 넘김", () -> player.screen.page() == 2);
        String first = on(() -> letters(player.screen.pageLines().get(0).getString()));
        size(1280, 720, 4);
        check("GUI 크기를 바꿔도 읽던 자리 유지", () -> letters(player.screen.pageLines().stream()
                .map(StringVisitable::getString).collect(Collectors.joining())).contains(first.substring(0, 8)));
        check("GUI 크기를 바꾸면 그 쪽을 다 보여 줌", () -> !player.screen.isTyping());
        size(1920, 1080, 4);
        check("원래 크기로 돌아오면 같은 쪽", () -> player.screen.page() == 2);
        key(GLFW.GLFW_KEY_SPACE, GLFW.GLFW_PRESS);
        for (int i = 0; i < 20; i++) {
            key(GLFW.GLFW_KEY_SPACE, GLFW.GLFW_REPEAT);
        }
        key(GLFW.GLFW_KEY_SPACE, GLFW.GLFW_RELEASE);
        check("Space를 누르고 있어도 한 쪽만 넘어감", () -> player.screen.page() == 3 && player.screen.isTyping());
        lastPage(player);
        size(2560, 1440, 2);
        size(1280, 720, 4);
        check("마지막 쪽이면 크기를 바꿔도 마지막 쪽", () -> player.screen.page() == player.screen.pageCount() - 1);
        check("쪽만 넘겨서는 답변이 나가지 않음", () -> player.answers.isEmpty());
        settle(player);
        press(GLFW.GLFW_KEY_SPACE);
        check("선택지가 있으면 Space로 답하지 않음", () -> player.answers.isEmpty());
        closeScreen();
    }

    private void choosing() {
        for (int[] size : new int[][]{{2560, 1440, 4}, {1920, 1080, 4}, {1280, 720, 4}, {1920, 1080, 2}}) {
            size(size[0], size[1], size[2]);
            List<String> wrong = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                for (int way = 0; way < 3; way++) {
                    int index = i;
                    Player player = open("선택지5");
                    reveal(player.screen);
                    press(GLFW.GLFW_KEY_SPACE); // ends the entry animation
                    switch (way) {
                        case 0 -> press(GLFW.GLFW_KEY_1 + i);
                        case 1 -> press(GLFW.GLFW_KEY_KP_1 + i);
                        default -> click(on(() -> player.screen.layout().choices().get(index).rect()));
                    }
                    if (!on(() -> player.answers.equals(List.of(index)))) {
                        wrong.add(i + "/" + way + " → " + player.answers);
                    }
                    closeScreen();
                }
            }
            check("선택지 5개를 숫자 키·숫자판·클릭으로 선택 " + size[0] + "x" + size[1] + " GUI " + size[2],
                    wrong.isEmpty(), wrong.isEmpty() ? "15회" : wrong);
        }
        size(1920, 1080, 4);
        Player early = open("선택지5");
        press(GLFW.GLFW_KEY_3);
        check("글자가 나오는 중에는 숫자 키를 무시함", () -> early.answers.isEmpty() && early.screen.isTyping());
        reveal(early.screen);
        press(GLFW.GLFW_KEY_3);
        check("선택지가 내려오는 중에는 바로 다 보여 주기만 함",
                () -> early.answers.isEmpty() && early.screen.choicesSettled());
        press(GLFW.GLFW_KEY_6);
        check("없는 번호는 무시", () -> early.answers.isEmpty());
        run(() -> early.hold = true);
        press(GLFW.GLFW_KEY_3);
        press(GLFW.GLFW_KEY_3);
        press(GLFW.GLFW_KEY_1);
        press(GLFW.GLFW_KEY_SPACE);
        clickSkip();
        click(on(() -> early.screen.layout().choices().get(4).rect()));
        check("응답을 기다리는 동안 연타해도 답변 1회", () -> early.answers.equals(List.of(2)));
        screenshot("선택-응답대기");
        run(() -> {
            early.hold = false;
            early.reply();
        });
        reveal(early.screen);
        press(GLFW.GLFW_KEY_1);
        check("버튼 없는 답변은 숫자 키로 넘어가지 않음", () -> early.answers.size() == 1);
        press(GLFW.GLFW_KEY_SPACE);
        check("버튼 없는 답변은 Space로 넘김", () -> early.answers.equals(List.of(2, 0)));
        reveal(early.screen);
        check("마지막 화면은 서버가 끝내도 남아 있음", () -> client.currentScreen == early.screen);
        screenshot("마지막화면");
        press(GLFW.GLFW_KEY_SPACE);
        check("마지막 화면은 Space로 닫히고 그때 종료 알림 1회",
                () -> client.currentScreen == null && early.closed == 1);
        check("Space로 닫아도 점프 키가 눌리지 않음", () -> !client.options.jumpKey.isPressed());

        Player repeat = open("스킵1");
        settle(repeat);
        key(GLFW.GLFW_KEY_1, GLFW.GLFW_PRESS);
        for (int i = 0; i < 40; i++) {
            key(GLFW.GLFW_KEY_1, GLFW.GLFW_REPEAT);
            pause(15);
        }
        key(GLFW.GLFW_KEY_1, GLFW.GLFW_RELEASE);
        check("숫자 키를 누르고 있어도 답변 1회", () -> repeat.answers.size() == 1);
        closeScreen();
    }

    private void closing() {
        run(() -> client.setScreen(new ChatScreen("/대화시험 선택지5")));
        press(GLFW.GLFW_KEY_ENTER);
        waitFor(() -> client.currentScreen instanceof DialogueScreen);
        press(GLFW.GLFW_KEY_ESCAPE);
        check("/대화시험 명령으로 열고 ESC로 닫음", () -> client.currentScreen == null);
        Player escape = open("긴대사");
        press(GLFW.GLFW_KEY_ESCAPE);
        check("ESC로 닫으면 종료 알림 1회, 답변 0회",
                () -> client.currentScreen == null && escape.closed == 1 && escape.answers.isEmpty());
        Player replaced = open("긴대사");
        run(() -> client.setScreen(new ChatScreen("")));
        check("다른 화면이 열려도 종료 알림 1회", () -> replaced.closed == 1);
        closeScreen();
        Player ended = open("긴대사");
        run(() -> ended.screen.end());
        check("서버가 끝내면 바로 닫히고 종료 알림을 보내지 않음",
                () -> client.currentScreen == null && ended.closed == 0);
        Player last = open("끝나는답변");
        settle(last);
        press(GLFW.GLFW_KEY_1);
        check("끝나는 답변을 고르면 닫힘",
                () -> client.currentScreen == null && last.closed == 0 && last.answers.equals(List.of(0)));
    }

    private double walked(int millis) {
        double x = on(() -> client.player.getX());
        double z = on(() -> client.player.getZ());
        pause(millis);
        return on(() -> Math.hypot(client.player.getX() - x, client.player.getZ() - z));
    }

    private void control() {
        run(() -> client.player.getInventory().selectedSlot = 0);
        key(GLFW.GLFW_KEY_W, GLFW.GLFW_PRESS);
        check("대화 전에는 걸어감", walked(500) > 0.5, null);
        Player player = open("선택지5");
        pause(400); // momentum
        check("대화를 열면 멈춤", walked(400) < 0.05, null);
        check("대화 중 커서가 풀림", () -> !client.mouse.isCursorLocked());
        key(GLFW.GLFW_KEY_W, GLFW.GLFW_RELEASE);
        key(GLFW.GLFW_KEY_W, GLFW.GLFW_PRESS);
        check("대화 중 이동 키가 먹지 않음", walked(400) < 0.05, null);
        key(GLFW.GLFW_KEY_W, GLFW.GLFW_RELEASE);
        settle(player);
        press(GLFW.GLFW_KEY_3);
        press(GLFW.GLFW_KEY_ESCAPE);
        pause(150);
        check("닫으면 커서가 다시 잠김", () -> client.mouse.isCursorLocked());
        check("대화에서 누른 숫자 키가 핫바를 바꾸지 않음", () -> client.player.getInventory().selectedSlot == 0);
        check("닫은 뒤 저절로 움직이지 않음", walked(400) < 0.05, null);
        key(GLFW.GLFW_KEY_W, GLFW.GLFW_PRESS);
        check("닫은 뒤 다시 걸어감", walked(500) > 0.5, null);
        key(GLFW.GLFW_KEY_W, GLFW.GLFW_RELEASE);
        press(GLFW.GLFW_KEY_3);
        pause(150);
        check("닫은 뒤 핫바 키가 동작", () -> client.player.getInventory().selectedSlot == 2);
        float yaw = on(() -> client.player.getYaw());
        run(() -> client.player.changeLookDirection(100, 0));
        check("닫은 뒤 시점이 돌아감", () -> client.player.getYaw() != yaw);
        run(() -> client.player.setYaw(yaw));
        press(GLFW.GLFW_KEY_ESCAPE);
        check("닫은 뒤 ESC는 게임 메뉴를 엶", () -> client.currentScreen != null);
        closeScreen();
    }

    private void skippingAndLog() {
        size(1920, 1080, 4);
        Player player = open("스킵1");
        press(GLFW.GLFW_KEY_S);
        press(GLFW.GLFW_KEY_L);
        check("S와 L 키는 아무 일도 하지 않음", () -> player.answers.isEmpty() && !player.screen.isLogOpen());
        clickSkip();
        check("스킵은 답변마다 1회씩 보내고 선택지 5개에서 멈춤",
                () -> player.answers.equals(List.of(0, 0, 0, 0)) && player.screen.choicesSettled());
        clickLog();
        check("버튼으로 로그 열기", () -> player.screen.isLogOpen());
        press(GLFW.GLFW_KEY_1);
        press(GLFW.GLFW_KEY_SPACE);
        check("로그가 열려 있으면 선택이 막힘", () -> player.answers.size() == 4);
        screenshot("로그-최근");
        check("로그 창 뒤의 글자가 비치지 않음", logMargin(player), null);
        wheel(20);
        screenshot("로그-처음");
        press(GLFW.GLFW_KEY_ESCAPE);
        check("ESC는 로그만 닫음", () -> !player.screen.isLogOpen() && client.currentScreen == player.screen);
        click(on(() -> player.screen.layout().logButton()));
        check("로그 버튼", () -> player.screen.isLogOpen());
        closeScreen();

        Player slow = open("스킵1");
        run(() -> slow.hold = true);
        click(on(() -> slow.screen.layout().skipButton()));
        for (int i = 1; i <= 4; i++) {
            int sent = i;
            check("응답이 늦어도 스킵이 하나씩 이어짐 " + i, () -> slow.answers.size() == sent);
            run(slow::reply);
        }
        check("늦은 응답에서도 선택지 5개에서 멈춤", () -> slow.answers.size() == 4);
        closeScreen();

        Player end = open("끝나는답변");
        clickSkip();
        check("스킵은 끝나는 답변에서 멈춤", () -> end.answers.isEmpty() && client.currentScreen == end.screen);
        closeScreen();
        Player endless = open("반복");
        clickSkip();
        check("제자리로 돌아오는 대화에서도 스킵이 멈춤", () -> endless.answers.size() == 200);
        closeScreen();
    }

    /** The dialogue line below reaches into the panel's empty left margin, which must stay one flat color. */
    private boolean logMargin(Player player) {
        return on(() -> {
            int scale = (int) client.getWindow().getScaleFactor();
            Rect text = player.screen.layout().text();
            Rect panel = player.screen.layout().log();
            try (NativeImage image = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
                int expected = image.getColor((panel.x() + 4) * scale, (panel.y() + 60) * scale);
                for (int y = text.y() * scale; y < (text.y() + DialogueLayout.LINE_HEIGHT) * scale; y++) {
                    for (int x = (panel.x() + 2) * scale; x < (panel.x() + 7) * scale; x++) {
                        if (image.getColor(x, y) != expected) {
                            return false;
                        }
                    }
                }
                return true;
            }
        });
    }

    private void chat() {
        size(2560, 1440, 4);
        run(() -> client.inGameHud.getChatHud().clear(false));
        for (int i = 1; i <= 9; i++) {
            int number = i;
            run(() -> client.inGameHud.getChatHud().addMessage(
                    Text.literal("[시험 채팅] 대화창 뒤에 보이는 " + number + "번째 메시지입니다. 겹쳐도 대사가 읽혀야 합니다.")));
        }
        int before = chatCount();
        Player player = open("긴대사");
        reveal(player.screen);
        screenshot("채팅-투명도-1440p");
        run(() -> client.inGameHud.getChatHud().addMessage(Text.literal("[시험 채팅] 대화 중에 온 메시지")));
        lastPage(player);
        settle(player);
        press(GLFW.GLFW_KEY_1);
        settle(player);
        screenshot("채팅-선택지-1440p");
        press(GLFW.GLFW_KEY_2);
        for (int i = 0; i < 2; i++) {
            reveal(player.screen);
            press(GLFW.GLFW_KEY_SPACE);
        }
        check("대화를 끝까지 진행함", () -> client.currentScreen == null && player.answers.equals(List.of(0, 1, 0)));
        check("대화는 채팅에 남지 않고 온 메시지만 기록됨", chatCount() == before + 1,
                before + " → " + chatCount());
        size(1280, 720, 4);
        reveal(open("긴대사").screen);
        screenshot("채팅-투명도-720p");
        closeScreen();
        run(() -> client.inGameHud.getChatHud().clear(false));
    }

    private void pictures() {
        size(1920, 1080, 4);
        for (String background : List.of("dim", "black", "배경", "없는배경")) {
            DialogueScene base = Samples.STEPS.get("배경-" + background).scene();
            for (boolean dimCharacter : new boolean[]{false, true}) {
                Player player = on(() -> Player.open(new DialogueScene(base.speaker(), base.text(), base.choices(),
                        base.background(), dimCharacter, "", base.characters(), null), List.of()));
                settle(player);
                pause(250);
                Rect box = on(() -> player.screen.layout().choices().get(1).rect());
                moveMouse(box.x() + 20, box.y() + 8);
                screenshot("배경-" + background + (dimCharacter ? "-캐릭터가림" : ""));
                press(GLFW.GLFW_KEY_2);
                check("배경 " + background + (dimCharacter ? " 캐릭터 가림" : "") + "에서도 선택됨",
                        () -> player.answers.equals(List.of(1)));
                closeScreen();
            }
        }
        Player missing = on(() -> Player.open(new DialogueScene("시험용 인물", "그림 파일이 없는 장면입니다.",
                Samples.FIVE, null, false, "", Map.of(Place.RIGHT, "없는그림"), null), List.of()));
        settle(missing);
        screenshot("그림파일-없음");
        press(GLFW.GLFW_KEY_1);
        check("그림 파일이 없어도 계속 진행됨", () -> missing.answers.size() == 1);
        closeScreen();
    }
}
