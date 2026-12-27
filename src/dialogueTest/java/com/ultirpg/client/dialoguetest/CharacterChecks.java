package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueScene;
import com.ultirpg.client.dialogue.DialogueScene.Place;
import com.ultirpg.client.dialogue.DialogueScreen;
import com.ultirpg.client.dialoguetest.Pictures.Area;
import com.ultirpg.client.dialoguetest.Pictures.Match;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Plays records/13/자리시험.yml with the real pictures: three, two and one character, on the real test server.
 */
final class CharacterChecks extends ServerChecks {

    private record Expected(String name, String speaker, Map<Place, String> characters, Place speaking) {
    }

    private static final String MISSING = "test_nofile";

    private static final List<Expected> LINES = List.of(
            new Expected("세명", "실비아", Map.of(Place.LEFT, "kael_hud", Place.CENTER, "sylvia_normal",
                    Place.RIGHT, "lumiel_hud"), Place.CENTER),
            new Expected("두명-왼쪽말함", "카엘", Map.of(Place.LEFT, "kael_hud", Place.RIGHT, "sylvia_shy"), Place.LEFT),
            new Expected("두명-오른쪽말함", "실비아", Map.of(Place.LEFT, "kael_hud", Place.RIGHT, "sylvia_shock"),
                    Place.RIGHT),
            new Expected("두명-강조없음", "실비아", Map.of(Place.LEFT, "kael_hud", Place.RIGHT, "sylvia_happy"), null),
            new Expected("한명-오른쪽", "실비아", Map.of(Place.RIGHT, "sylvia_sigh"), null),
            new Expected("한명-가운데", "실비아", Map.of(Place.CENTER, "sylvia_normal"), null),
            new Expected("한명-왼쪽", "실비아", Map.of(Place.LEFT, "sylvia_normal"), null),
            new Expected("없는그림", "카엘", Map.of(Place.LEFT, "kael_hud", Place.RIGHT, MISSING), Place.LEFT),
            new Expected("큰원본", "엘리시아", Map.of(Place.RIGHT, "elysia_hud2"), null),
            new Expected("그림없음", "", Map.of(), null));

    /** The rest has other backgrounds and is only photographed. */
    private static final List<String> BACKGROUNDS = List.of("배경-none", "배경-dim", "배경-black");

    private static final int[][] SIZES = {{1920, 1080, 4}, {2560, 1440, 4}, {1280, 720, 4}};

    private final Pictures pictures = new Pictures();

    CharacterChecks(Checks game) {
        super(game);
    }

    @Override
    void run() {
        game.size(1920, 1080, 4);
        arrive();
        DialogueScreen screen = talk();
        for (Expected expected : LINES) {
            DialogueScene scene = game.on(screen::scene);
            game.check(expected.name + ": 서버가 보낸 자리, 그림, 이름, 강조할 자리",
                    scene.characters().equals(expected.characters) && scene.speaking() == expected.speaking
                            && scene.speaker().equals(expected.speaker), scene.characters() + " " + scene.speaking());
            for (int[] size : SIZES) {
                game.size(size[0], size[1], size[2]);
                game.settle(screen);
                inspect(screen, expected, size[1]);
                game.screenshot(expected.name + "-" + size[1] + "p");
            }
            next(screen);
        }
        game.size(1920, 1080, 4);
        for (String background : BACKGROUNDS) {
            Checks.pause(400);
            game.screenshot(background);
            next(screen);
        }
        game.waitFor(() -> client.currentScreen == null);
        game.check("마지막까지 진행됨", () -> client.currentScreen == null);
    }

    private void next(DialogueScreen screen) {
        DialogueScene before = game.on(screen::scene);
        game.press(GLFW.GLFW_KEY_1);
        game.waitFor(() -> client.currentScreen == null || screen.scene() != before);
        if (game.on(() -> client.currentScreen != null)) {
            game.settle(screen);
        }
    }

    private void inspect(DialogueScreen screen, Expected expected, int height) {
        List<String> found = new ArrayList<>();
        boolean good = true;
        Map<Place, String> drawn = new EnumMap<>(Place.class);
        expected.characters.forEach((place, id) -> {
            if (!id.equals(MISSING)) {
                drawn.put(place, id);
            }
        });
        for (Map.Entry<Place, String> entry : expected.characters.entrySet()) {
            if (entry.getValue().equals(MISSING)) {
                continue;
            }
            Place place = entry.getKey();
            Match match = null;
            for (int wait = 0; wait < 60; wait++) { // decoding takes a moment
                match = game.on(() -> pictures.match(screen, place, drawn, expected.speaking));
                if (match.good()) {
                    break;
                }
                Checks.pause(50);
            }
            Area area = game.on(() -> pictures.expected(screen, place, entry.getValue(), expected.speaking));
            // Only an emphasis moves the others, and only outwards.
            double step = expected.speaking == null || expected.speaking == place ? 0.5 : 0.03 * screen.width + 0.5;
            boolean inside = game.on(() -> area.y() >= 0 && area.x() >= -step && area.x() + area.w() <= screen.width + step);
            good &= match.good() && inside;
            found.add(place + " " + entry.getValue() + " " + match + (inside ? "" : " 화면 밖 " + area));
        }
        game.check(expected.name + " " + height + "p: 원본과 색·투명도가 같고 강조한 만큼만 바뀜", good, found);
    }
}
