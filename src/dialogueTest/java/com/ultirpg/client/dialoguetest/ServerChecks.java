package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueScreen;
import com.ultirpg.client.network.DialogueReplyPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.StringVisitable;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * Plays the test conversation (records/09/통신시험.yml) against the real test server. The account must be an operator.
 */
class ServerChecks {

    final Checks game;
    final MinecraftClient client;
    private final Vec3d npcPosition;

    ServerChecks(Checks game) {
        this(game, new Vec3d(-1637.13, 68, 208.18));
    }

    ServerChecks(Checks game, Vec3d npcPosition) {
        this.game = game;
        this.npcPosition = npcPosition;
        this.client = game.client;
    }

    void run() {
        game.size(1920, 1080, 4);
        arrive();
        opening();
        answering();
        closing();
        skipping();
        otherScreens();
        reconnecting();
        versions();
    }

    // ---- helpers

    void arrive() {
        waitLong(() -> client.player != null && client.world != null);
        Checks.pause(5000); // login effects and menus
        game.run(() -> {
            if (client.currentScreen instanceof HandledScreen<?>) {
                client.player.closeHandledScreen();
            }
            client.setScreen(null);
        });
        command("execute in minecraft:" + world() + " run minecraft:tp @s " + npcPosition.x + " " + npcPosition.y + " " + npcPosition.z);
        Checks.pause(3000);
        waitLong(() -> npc() != null);
    }

    /** The world the NPC is in. */
    String world() {
        return "rpg";
    }

    void waitLong(java.util.function.BooleanSupplier condition) {
        for (int i = 0; i < 60 && !game.on(condition::getAsBoolean); i++) {
            Checks.pause(500);
        }
        game.waitFor(condition);
    }

    void command(String command) {
        game.run(() -> client.player.networkHandler.sendCommand(command));
    }

    Entity npc() {
        return StreamSupport.stream(client.world.getEntities().spliterator(), false)
                .filter(entity -> entity != client.player && entity.getPos().distanceTo(npcPosition) < 1.2)
                .filter(entity -> !entity.getName().getString().startsWith("T4")) // other test players stand here too
                .min(Comparator.comparing(entity -> !(entity instanceof PlayerEntity))).orElse(null);
    }

    void clickNpc() {
        Checks.pause(700); // the server ignores faster clicks
        game.run(() -> client.interactionManager.interactEntity(client.player, npc(), Hand.MAIN_HAND));
    }

    DialogueScreen talk() {
        clickNpc();
        game.waitFor(() -> client.currentScreen instanceof DialogueScreen);
        DialogueScreen screen = game.on(() -> (DialogueScreen) client.currentScreen);
        game.settle(screen);
        return screen;
    }

    String line() {
        return client.currentScreen instanceof DialogueScreen screen ? screen.pageLines().stream()
                .map(StringVisitable::getString).collect(Collectors.joining()) : "";
    }

    void waitLine(String part) {
        game.waitFor(() -> Checks.letters(line()).contains(Checks.letters(part)));
    }

    static List<String> choices(DialogueScreen screen) {
        return screen.layout().choices().stream().map(choice -> choice.lines().stream()
                .map(StringVisitable::getString).collect(Collectors.joining())).toList();
    }

    boolean inChat(String part) {
        return game.chatMessages().stream().anyMatch(message -> message.contains(part));
    }

    private int dolls() {
        int count = 0;
        for (int i = 0; i < client.player.getInventory().size(); i++) {
            var stack = client.player.getInventory().getStack(i);
            var data = stack.get(DataComponentTypes.CUSTOM_DATA);
            if (data != null && data.copyNbt().getString("MMOITEMS_ITEM_ID").equals("BOSS1")) {
                count += stack.getCount();
            }
        }
        return count;
    }

    // ---- checks

    private void opening() {
        DialogueScreen screen = talk();
        game.check("NPC를 클릭하면 서버 대사로 대화창이 열림", () -> Checks.letters(line())
                .equals(Checks.letters(client.getSession().getUsername() + " 님, 서버에서 온 첫 대사입니다. 😀")));
        game.check("화자 이름의 색상 코드", () -> screen.getTitle().getString().equals("통신 시험"));
        game.check("조건이 맞는 선택지만 순서대로", () -> choices(screen)
                .equals(List.of("하나 주세요.", "스킵을 시험할게요.", "다음에 올게요.")));
        game.screenshot("서버-첫화면");
    }

    private void answering() {
        DialogueScreen screen = game.on(() -> (DialogueScreen) client.currentScreen);
        int before = game.on(this::dolls);
        for (int i = 0; i < 5; i++) {
            game.press(GLFW.GLFW_KEY_1);
        }
        waitLine("보상을 받은 뒤의");
        game.check("답변하면 같은 창에서 다음 대사로 바뀜", () -> client.currentScreen == screen);
        Checks.pause(500);
        game.check("숫자 키를 연타해도 지급 1개", () -> dolls() == before + 1);
        int pages = game.on(screen::pageCount);
        for (int i = 1; i < pages; i++) {
            game.reveal(screen);
            game.press(GLFW.GLFW_KEY_SPACE);
        }
        game.settle(screen);
        game.check("긴 대사가 여러 쪽이고 마지막까지 보임", pages > 1 && game.on(() -> Checks.letters(line()))
                .endsWith("여기가마지막문장입니다."), pages + "쪽");
        game.screenshot("서버-긴대사");
        game.click(game.on(() -> screen.layout().choices().get(0).rect()));
        waitLine("버튼 없이");
        game.settle(screen);
        game.screenshot("서버-배경black");
        game.press(GLFW.GLFW_KEY_SPACE);
        waitLine("마지막 대사입니다");
        game.reveal(screen);
        Checks.pause(500);
        game.check("종료가 와도 마지막 대사는 남아 있음", () -> client.currentScreen == screen);
        game.press(GLFW.GLFW_KEY_SPACE);
        game.check("마지막 대사는 Space로 닫힘", () -> client.currentScreen == null);
        game.check("대화가 채팅에 남지 않음", () -> !inChat("첫 대사") && !inChat("긴 대사") && !inChat("마지막 대사"));
    }

    private void closing() {
        talk();
        game.press(GLFW.GLFW_KEY_ESCAPE);
        game.check("ESC로 닫힘", () -> client.currentScreen == null);
        DialogueScreen again = talk();
        waitLine("첫 대사입니다");
        game.check("닫은 뒤 다시 말을 걸면 처음부터", () -> choices(again).size() == 3);
        game.press(GLFW.GLFW_KEY_3);
        game.waitFor(() -> client.currentScreen == null);
        game.check("다음 대사가 없는 답변이면 창이 닫힘", () -> client.currentScreen == null);
        talk();
        command("얼티 대화 종료 " + client.getSession().getUsername());
        game.waitFor(() -> client.currentScreen == null);
        game.check("서버가 끝내면 창이 닫힘", () -> client.currentScreen == null);
    }

    private void skipping() {
        DialogueScreen screen = talk();
        game.press(GLFW.GLFW_KEY_2);
        waitLine("첫 번째 대사");
        game.press(GLFW.GLFW_KEY_S);
        waitLine("멈춰야 하는");
        Checks.pause(500);
        game.check("스킵이 서버와 답변을 주고받으며 끝나는 답변 앞에서 멈춤",
                () -> client.currentScreen == screen && choices(screen).equals(List.of("이만 끝낼게요.")));
        game.press(GLFW.GLFW_KEY_L);
        game.screenshot("서버-로그");
        game.press(GLFW.GLFW_KEY_ESCAPE);
        game.press(GLFW.GLFW_KEY_1);
        game.waitFor(() -> client.currentScreen == null);
    }

    private void otherScreens() {
        command("bmenu");
        game.waitFor(() -> client.currentScreen instanceof HandledScreen<?>);
        talk();
        game.check("상자 창이 열려 있으면 제대로 닫고 대화를 엶",
                () -> client.player.currentScreenHandler == client.player.playerScreenHandler);
        game.run(() -> client.setScreen(new ChatScreen("")));
        Checks.pause(300);
        game.closeScreen();
        talk();
        game.check("다른 화면으로 바뀌어도 서버 대화가 끝나 다시 열림",
                () -> client.currentScreen instanceof DialogueScreen);
    }

    private void reconnecting() {
        game.run(() -> {
            client.world.disconnect();
            client.disconnect(new TitleScreen());
        });
        game.check("대화 중 접속을 끊어도 오류 없이 제목 화면으로", () -> client.currentScreen instanceof TitleScreen);
        Checks.pause(1500);
        game.run(() -> DialogueTestMod.joinServer(client));
        arrive();
        talk();
        game.check("다시 접속하면 새 대화가 처음부터 열림", () -> line().contains("첫 대사입니다"));
        game.press(GLFW.GLFW_KEY_ESCAPE);
    }

    private void versions() {
        game.run(() -> ClientPlayNetworking.send(DialogueReplyPayload.hello(99)));
        clickNpc();
        Checks.pause(2500);
        game.check("버전이 다르면 대화창 대신 기존 대화가 채팅에 나옴",
                () -> client.currentScreen == null && inChat("이걸 어쩐다"));
        game.screenshot("서버-버전다름");
    }
}
