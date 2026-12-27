package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueHandler;
import com.ultirpg.client.dialogue.DialogueImages;
import com.ultirpg.client.dialogue.DialogueScene;
import com.ultirpg.client.dialogue.DialogueScene.Choice;
import com.ultirpg.client.dialogue.DialogueScene.Place;
import com.ultirpg.client.dialogue.DialogueScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Made-up lines and generated pictures. None of this is real game text or art.
 */
final class Samples {

    static final String LONG = "시험용 긴 대사입니다. 이 문장은 대화창의 줄바꿈과 쪽 넘김을 확인하려고 만들었습니다. "
            + ("&b파란 글자&f가 섞인 문장과 쉼표, 마침표, (괄호) 그리고 숫자 1234567890이 이어집니다. "
            + "띄어쓰기없이길게이어지는낱말도화면밖으로나가지않고다음줄로넘어가야합니다. ").repeat(9)
            + "여기가 마지막 문장입니다.";

    static final List<Choice> FIVE = List.of(
            new Choice("&f[전사] &b첫 번째 길&f을 고르겠습니다.", false),
            new Choice("&f[마법사] &b두 번째 길&f을 고르겠습니다.", false),
            new Choice("&f[궁수] &b세 번째 길&f을 고르겠습니다.", false),
            new Choice("&f[도적] &b네 번째 길&f을 고르겠습니다.", false),
            new Choice("&f[성기사] &b다섯 번째 길&f을 고르겠습니다.", false));

    /** A scene plus the scene each choice leads to; a missing target ends the dialogue. */
    record Step(DialogueScene scene, List<String> next) {
    }

    static final Map<String, Step> STEPS = new LinkedHashMap<>();

    static {
        add("긴대사", "그림", "none", LONG, List.of(new Choice("다 읽었습니다.", false)), "선택지5");
        add("그림없음", null, "none", "그림이 없는 장면입니다. 오른쪽에 아무것도 나오지 않아야 합니다.",
                List.of(new Choice("다음으로", false)), "선택지5");
        add("선택지5", "그림", "none", "다섯 가지 중에서 하나를 고르세요. 숫자 키와 마우스를 모두 쓸 수 있습니다.",
                FIVE, "빈답변", "빈답변", "빈답변", "빈답변", "빈답변");
        add("빈답변", "그림", "none", "버튼이 없는 대사입니다. 클릭이나 Space로 넘어갑니다.",
                List.of(new Choice("&f   ", false)), "마지막");
        add("마지막", "그림", "none", "선택지가 없는 마지막 화면입니다. 한 번 더 누르면 닫힙니다.", List.of());
        add("긴선택지", "그림", "dim", "선택지 문구가 길면 두 줄로 나뉩니다.", FIVE.stream().map(choice ->
                new Choice(choice.text() + " 문구가 길어서 한 줄에 들어가지 않으면 다음 줄로 넘어갑니다.", true)).toList());
        for (int i = 1; i <= 4; i++) {
            add("스킵" + i, "그림", "none", "스킵으로 넘어가는 " + i + "번째 대사입니다.",
                    List.of(new Choice("답변 " + i, false)), i == 4 ? "선택지5" : "스킵" + (i + 1));
        }
        add("끝나는답변", "그림", "none", "답변하면 대화가 끝나는 대사입니다.",
                List.of(new Choice("안녕히 계세요.", true)));
        add("반복", null, "none", "같은 대사로 계속 돌아옵니다.", List.of(new Choice("다시", false)), "반복");
        for (String background : List.of("dim", "black", "배경", "없는배경")) {
            add("배경-" + background, "그림", background, "배경 값은 " + background + "입니다.", FIVE);
        }
    }

    private static void add(String id, String image, String background, String text, List<Choice> choices,
                            String... next) {
        STEPS.put(id, new Step(new DialogueScene("시험용 인물", text, choices, background, false, "",
                image == null ? Map.of() : Map.of(Place.RIGHT, image), null), List.of(next)));
    }

    /** Plays the samples locally, answering the way the server will. */
    static final class Player implements DialogueHandler {
        final List<Integer> answers = new ArrayList<>();
        int closed;
        /** Keeps the answer pending, as a slow server would. */
        boolean hold;
        DialogueScreen screen;
        /** Replaces the normal answer of the owner. */
        Runnable reply;
        private Step step;

        static Player open(DialogueScene scene, List<String> next) {
            return open(scene, next, Samples::image);
        }

        static Player open(DialogueScene scene, List<String> next, DialogueImages images) {
            Player player = new Player();
            player.step = new Step(scene, next);
            player.screen = new DialogueScreen(scene, player, images);
            MinecraftClient.getInstance().setScreen(player.screen);
            return player;
        }

        static Player open(String id) {
            Step step = STEPS.get(id);
            return open(step.scene, step.next);
        }

        @Override
        public void choose(int index) {
            answers.add(index);
            if (reply != null) {
                reply.run();
                return;
            }
            if (!hold) {
                reply();
            }
        }

        void reply() {
            int index = answers.get(answers.size() - 1);
            if (index >= step.next.size()) {
                screen.end();
                return;
            }
            step = STEPS.get(step.next.get(index));
            screen.show(step.scene);
            if (step.scene.choices().isEmpty()) {
                screen.end(); // the server is already done when it sends the last screen
            }
        }

        @Override
        public void closed() {
            closed++;
        }
    }

    private static final Map<String, DialogueImages.Image> IMAGES = new HashMap<>();

    static DialogueImages.Image image(String id) {
        return switch (id) {
            case "그림" -> IMAGES.computeIfAbsent(id, key -> paint("character", 600, 1000, Samples::character));
            case "배경" -> IMAGES.computeIfAbsent(id, key -> paint("background", 1600, 900, Samples::background));
            default -> null;
        };
    }

    private interface Painter {
        int argb(int x, int y);
    }

    private static DialogueImages.Image paint(String name, int width, int height, Painter painter) {
        NativeImage pixels = new NativeImage(width, height, false);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int argb = painter.argb(x, y);
                // NativeImage stores ABGR
                pixels.setColor(x, y, argb & 0xFF00FF00 | argb >> 16 & 0xFF | (argb & 0xFF) << 16);
            }
        }
        Identifier texture = Identifier.of("ultirpg-client-dialogue-test", name);
        MinecraftClient.getInstance().getTextureManager()
                .registerTexture(texture, new NativeImageBackedTexture(pixels));
        return new DialogueImages.Image(texture, width, height);
    }

    /** Head and shoulders on a transparent canvas, with a red line on the canvas border. */
    private static int character(int x, int y) {
        if (x < 4 || y < 4 || x >= 596 || y >= 996) {
            return 0xFFFF4040;
        }
        double head = Math.hypot(x - 300, (y - 210) * 0.85);
        double body = Math.hypot((x - 300) / 230.0, (y - 1000) / 620.0);
        if (head < 130) {
            return 0xFFE8C9A8;
        }
        return body < 1 ? 0xFF5B6FA8 : 0;
    }

    /** Grid with a transparent circle in the middle, where the game must show through. */
    private static int background(int x, int y) {
        if (Math.hypot(x - 800, y - 300) < 160) {
            return 0;
        }
        return x % 100 < 4 || y % 100 < 4 ? 0xFFFFFFFF : 0xFF000000 | x * 200 / 1600 << 16 | 0x5000 | y * 200 / 900;
    }

    private Samples() {
    }
}
