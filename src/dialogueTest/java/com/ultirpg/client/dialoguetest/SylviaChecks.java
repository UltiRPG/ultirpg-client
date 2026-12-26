package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueScreen;
import com.ultirpg.client.network.DialogueReplyPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeWin32;
import org.lwjgl.system.windows.User32;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Plays Sylvia's real quest dialogue. What the window showed is written to 실비아-진행.txt, which records/10/run-client.py
 * compares with the BetonQuest original. The account must be a new character and an operator.
 */
final class SylviaChecks extends ServerChecks {

    private static final int SCAN_S = 0x1F;
    private static final int SCAN_SPACE = 0x39;

    private static final Vec3d SYLVIA = new Vec3d(-569.80, 76, 462.29);

    private final Path folder;
    private final List<String> shown = new ArrayList<>();

    SylviaChecks(Checks game, Path folder) {
        super(game, SYLVIA);
        this.folder = folder;
    }

    @Override
    void run() {
        game.size(1920, 1080, 4);
        arrive();
        firstMeeting();
        reminder();
        leavingAndSkipping();
        heldWhileOpening();
        protection();
        versions();
        try {
            Files.write(folder.resolve("실비아-진행.txt"), shown);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private String name() {
        return client.getSession().getUsername();
    }

    private void tag(String tag) {
        command("bq tag " + name() + " add main>" + tag);
        Checks.pause(500);
    }

    private boolean isOpen() {
        return client.currentScreen instanceof DialogueScreen;
    }

    private void note(String part, DialogueScreen screen) {
        shown.add(part + "\t" + game.on(this::line) + "\t" + String.join("|", game.on(() -> choices(screen))));
    }

    /** Answers with the first choice until the window closes, like a player who reads everything. */
    private int readAll(String part, DialogueScreen screen) {
        for (int count = 1; ; count++) {
            game.waitFor(screen::choicesSettled);
            note(part, screen);
            String before = game.on(this::line);
            game.press(game.on(() -> choices(screen)).isEmpty() ? GLFW.GLFW_KEY_SPACE : GLFW.GLFW_KEY_1);
            game.waitFor(() -> !isOpen() || !line().equals(before));
            if (!game.on(this::isOpen) || count >= 60) {
                return count;
            }
        }
    }

    /**
     * Sends a key to this game's own window through Windows, so GLFW really considers it held. {@link Checks#press}
     * skips that part. Windows repeats a held key, so this does too.
     */
    private void hold(int scanCode, int millis, Runnable meanwhile) {
        long window = game.on(() -> GLFWNativeWin32.glfwGetWin32Window(client.getWindow().getHandle()));
        long position = 1L | (long) scanCode << 16;
        User32.PostMessage(window, User32.WM_KEYDOWN, 0, position);
        Checks.pause(80);
        meanwhile.run();
        for (int waited = 0; waited < millis; waited += 40) {
            User32.PostMessage(window, User32.WM_KEYDOWN, 0, position | 1L << 30);
            Checks.pause(40);
        }
        User32.PostMessage(window, User32.WM_KEYUP, 0, position | 3L << 30);
        Checks.pause(80);
    }

    private boolean isHeld(int key) {
        return GLFW.glfwGetKey(client.getWindow().getHandle(), key) == GLFW.GLFW_PRESS;
    }

    /** Uses the reminder that can be read again and again: two lines, the second one ending the dialogue. */
    private void heldWhileOpening() {
        hold(SCAN_S, 600, () -> {
            game.check("시험 키가 실제로 눌린 상태임", () -> isHeld(GLFW.GLFW_KEY_S) && client.options.backKey.isPressed());
            talk();
        });
        game.check("S를 누른 채 대화를 열어도 스킵되지 않음", () -> isOpen() && line().startsWith("[루미엘 선배]"));
        hold(SCAN_S, 0, () -> { });
        Checks.pause(1200);
        game.check("뗐다가 다시 누르면 스킵됨", () -> isOpen() && line().startsWith("꼭 부탁드려요"));
        game.press(GLFW.GLFW_KEY_ESCAPE);
        command("execute in minecraft:rpg run minecraft:tp @s " + SYLVIA.x + " " + SYLVIA.y + " " + SYLVIA.z);
        Checks.pause(1200);
    }

    private void firstMeeting() {
        tag("Q5ing");
        DialogueScreen screen = talk();
        game.check("실비아를 클릭하면 새 대화창으로 첫 대사가 나옴",
                () -> screen.getTitle().getString().equals("실비아") && line().startsWith("아 진짜"));
        game.screenshot("실비아-첫대사");
        command("tellraw @s \"채팅시험\"");
        Checks.pause(400);
        game.check("대화 중에 온 채팅을 바로 한 번 받음", () -> chats("채팅시험") == 1);
        int count = readAll("첫만남", screen);
        game.check("첫 만남을 끝까지 읽음", count == 11, count + "화면");
        Checks.pause(800);
        game.check("끝난 뒤 채팅이 다시 나오지 않고 대사도 채팅에 없음",
                () -> chats("채팅시험") == 1 && chats("아 진짜") == 0 && chats("30마리") == 0);
    }

    private long chats(String part) {
        return game.chatMessages().stream().filter(message -> message.contains(part)).count();
    }

    private void reminder() {
        DialogueScreen screen = talk();
        Checks.pause(500);
        game.check("선택지 없는 안내 대사는 서버 대화가 끝나도 남아 있음", () -> client.currentScreen == screen);
        note("안내", screen);
        double ground = game.on(() -> client.player.getY());
        double[] highest = {ground};
        hold(SCAN_SPACE, 0, () -> {
            game.check("안내 대사는 Space로 닫힘", () -> client.currentScreen == null && isHeld(GLFW.GLFW_KEY_SPACE));
            for (int i = 0; i < 25; i++) {
                highest[0] = Math.max(highest[0], game.on(() -> client.player.getY()));
                Checks.pause(20);
            }
        });
        game.check("Space를 누른 채 닫혀도 점프하지 않음", highest[0] - ground < 0.01, highest[0] - ground);
        hold(SCAN_SPACE, 0, () -> {
            for (int i = 0; i < 25; i++) {
                highest[0] = Math.max(highest[0], game.on(() -> client.player.getY()));
                Checks.pause(20);
            }
        });
        game.check("다시 누르면 점프함", highest[0] - ground > 0.5, highest[0] - ground);
        Checks.pause(500);
    }

    private void leavingAndSkipping() {
        tag("Q9clear");
        DialogueScreen screen = talk();
        note("보상-중단", screen);
        game.press(GLFW.GLFW_KEY_ESCAPE);
        game.check("보상 대사에서 ESC로 닫힘", () -> client.currentScreen == null);
        DialogueScreen again = talk();
        note("보상-재진입", again);
        game.screenshot("실비아-보상");
        game.press(GLFW.GLFW_KEY_S);
        Checks.pause(1500);
        game.check("스킵이 끝나는 답변 앞에서 멈춤", () -> client.currentScreen == again && choices(again).size() == 1);
        note("보상-스킵끝", again);
        game.press(GLFW.GLFW_KEY_L);
        game.screenshot("실비아-스킵로그");
        game.press(GLFW.GLFW_KEY_ESCAPE);
        game.press(GLFW.GLFW_KEY_1);
        game.waitFor(() -> client.currentScreen == null);
        game.check("마지막 답변으로 창이 닫힘", () -> client.currentScreen == null);
    }

    private void protection() {
        // Walking keys do nothing while the window is open, so only the server can move the player away.
        talk();
        command("spawn");
        Checks.pause(800);
        game.check("대화 중 /spawn이 막히고 대화가 이어짐",
                () -> isOpen() && client.player.getPos().distanceTo(SYLVIA) < 1 && chats("대화 중에는 해당 명령어") == 1);
        command("minecraft:tp @s ~4.5 ~ ~");
        Checks.pause(700);
        game.check("5.3블록 안이면 창이 그대로임", this::isOpen);
        command("minecraft:tp @s ~2 ~ ~");
        game.waitFor(() -> client.currentScreen == null);
        game.check("멀어지면 창이 닫힘", () -> client.currentScreen == null);
        command("execute in minecraft:rpg run minecraft:tp @s " + SYLVIA.x + " " + SYLVIA.y + " " + SYLVIA.z);
        Checks.pause(1500);
    }

    private void versions() {
        game.run(() -> ClientPlayNetworking.send(DialogueReplyPayload.hello(99)));
        clickNpc();
        Checks.pause(2000);
        game.check("버전이 다르면 대화창 대신 기존 대화가 채팅에 나옴", () -> client.currentScreen == null && inChat("»"));
        game.screenshot("실비아-버전다름");
    }
}
