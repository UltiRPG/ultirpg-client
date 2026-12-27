package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueLayout.ChoiceBox;
import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import com.ultirpg.client.dialogue.DialogueScene.Place;
import com.ultirpg.client.dialogue.DialogueScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntUnaryOperator;
import java.util.stream.Stream;

/**
 * Compares what the window really shows with the original files. {@code ultirpg.dialogueImages} is their folder.
 * Works on flat spots only, where scaling does not change the colour.
 */
final class Pictures {

    private static final int STEP = 12;
    private static final int FLAT = 12;

    /** Where a picture should be, in GUI pixels. */
    record Area(double x, double y, double w, double h) {
        static Area of(Rect rect) {
            return new Area(rect.x(), rect.y(), rect.w(), rect.h());
        }
    }

    /** A flat spot of an original. */
    record Spot(int x, int y, int color) {
        long key() {
            return (long) x << 32 | y;
        }
    }

    record Original(int width, int height, List<Spot> solid, List<Spot> clear) {
    }

    /**
     * @param solid  average colour error on opaque spots, 0 to 255
     * @param clear  share of transparent spots that show the black background
     * @param spots  how many spots were visible
     */
    record Match(double solid, double clear, int spots) {
        boolean good() {
            return spots > 200 && solid < 3 && clear > 0.99;
        }

        @Override
        public String toString() {
            return "색 차이 %.1f, 투명 %.0f%%, %d곳".formatted(solid, clear * 100, spots);
        }
    }

    final Map<String, Original> originals = new TreeMap<>();

    Pictures() {
        try (Stream<Path> files = Files.walk(Path.of(System.getProperty("ultirpg.dialogueImages")))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".png")).toList()) {
                try (InputStream in = Files.newInputStream(file); NativeImage image = NativeImage.read(in)) {
                    originals.put(file.getFileName().toString().replace(".png", ""), read(image));
                }
            }
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static Original read(NativeImage image) {
        List<Spot> solid = new ArrayList<>();
        List<Spot> clear = new ArrayList<>();
        for (int y = STEP; y < image.getHeight() - STEP; y += STEP) {
            for (int x = STEP; x < image.getWidth() - STEP; x += STEP) {
                int color = image.getColor(x, y);
                boolean flat = true;
                for (int i = 0; i < 25 && flat; i++) {
                    flat = difference(color, image.getColor(x + i % 5 * 2 - 4, y + i / 5 * 2 - 4)) <= FLAT;
                }
                if (flat && color >>> 24 == 255) {
                    solid.add(new Spot(x, y, color));
                } else if (flat && color >>> 24 == 0) {
                    clear.add(new Spot(x, y, color));
                }
            }
        }
        return new Original(image.getWidth(), image.getHeight(), solid, clear);
    }

    private static int difference(int a, int b) {
        if (a >>> 24 != b >>> 24) {
            return 255;
        }
        if (a >>> 24 == 0) {
            return 0;
        }
        int most = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            most = Math.max(most, Math.abs((a >> shift & 0xFF) - (b >> shift & 0xFF)));
        }
        return most;
    }

    /**
     * Call on the game thread, with choices settled.
     *
     * @param hidden parts of the screen where another character may cover this one
     */
    Match match(DialogueScreen screen, Place place, String id, List<Rect> hidden) {
        Original original = originals.get(id);
        return match(screen, id, Area.of(screen.layout().character(place, original.width, original.height)), hidden,
                color -> color);
    }

    /** @param shade what the scene does to the colours of the original, as ABGR */
    Match match(DialogueScreen screen, String id, Area whole, List<Rect> hidden, IntUnaryOperator shade) {
        Original original = originals.get(id);
        MinecraftClient client = MinecraftClient.getInstance();
        double scale = client.getWindow().getScaleFactor();
        List<Rect> covered = new ArrayList<>(hidden);
        covered.addAll(List.of(screen.layout().name(), screen.layout().logButton(), screen.layout().skipButton()));
        screen.layout().choices().stream().map(ChoiceBox::rect).forEach(covered::add);
        try (NativeImage shot = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            double error = 0;
            int solid = 0;
            int clear = 0;
            int black = 0;
            for (List<Spot> spots : List.of(original.solid, original.clear)) {
                for (Spot spot : spots) {
                    double x = whole.x() + (spot.x + 0.5) * whole.w() / original.width;
                    double y = whole.y() + (spot.y + 0.5) * whole.h() / original.height;
                    int px = (int) (x * scale);
                    int py = (int) (y * scale);
                    if (y >= screen.layout().box().y() - 1 || px < 0 || px >= shot.getWidth()
                            || covered.stream().anyMatch(rect -> rect.contains(x, y))) {
                        continue;
                    }
                    int color = shot.getColor(px, py) | 0xFF000000;
                    if (spots == original.solid) {
                        solid++;
                        error += difference(color, shade.applyAsInt(spot.color) | 0xFF000000);
                    } else {
                        clear++;
                        black += difference(color, 0xFF000000) <= 2 ? 1 : 0;
                    }
                }
            }
            return new Match(solid == 0 ? 255 : error / solid, clear == 0 ? 1 : black / (double) clear, solid);
        }
    }

    /** Where the design puts a character: the speaker 6% larger, the others 3% of the screen further out. */
    Area expected(DialogueScreen screen, Place place, String id, Place speaking) {
        Original original = originals.get(id);
        Rect rect = screen.layout().character(place, original.width(), original.height());
        double x = rect.x();
        double y = rect.y();
        double w = rect.w();
        double h = rect.h();
        if (speaking == place) {
            x -= place == Place.LEFT ? 0 : place == Place.RIGHT ? w * 0.06 : w * 0.03;
            y -= h * 0.06 * 0.25;
            w *= 1.06;
            h *= 1.06;
        } else if (speaking != null) {
            boolean left = place == Place.LEFT || place == Place.CENTER && speaking == Place.RIGHT;
            x += (left ? -0.03 : 0.03) * screen.width;
        }
        return new Area(x, y, w, h);
    }

    private static int gray(int color) {
        int r = color & 0xFF;
        int g = color >> 8 & 0xFF;
        int b = color >> 16 & 0xFF;
        double light = 0.299 * r + 0.587 * g + 0.114 * b;
        return 0xFF000000 | shade(b, light) << 16 | shade(g, light) << 8 | shade(r, light);
    }

    private static int shade(int channel, double light) {
        return (int) Math.round((channel * 0.25 + light * 0.75) * 0.6);
    }

    /** The same for one of several characters, wherever the emphasis puts it. */
    Match match(DialogueScreen screen, Place place, Map<Place, String> characters, Place speaking) {
        List<Rect> others = new ArrayList<>();
        characters.forEach((other, id) -> {
            if (other != place) {
                Area area = expected(screen, other, id, speaking);
                others.add(new Rect((int) area.x(), (int) area.y(), (int) area.w() + 1, (int) area.h() + 1));
            }
        });
        String id = characters.get(place);
        IntUnaryOperator shade = speaking == null || speaking == place ? color -> color : Pictures::gray;
        return match(screen, id, expected(screen, place, id, speaking), others, shade);
    }

    /** @return what a screenshot shows at a spot of a picture, or null where the box or the choices cover it */
    Integer at(DialogueScreen screen, Place place, String id, Spot spot, NativeImage shot) {
        Original original = originals.get(id);
        Rect whole = screen.layout().character(place, original.width, original.height);
        double x = whole.x() + (spot.x + 0.5) * whole.w() / original.width;
        double y = whole.y() + (spot.y + 0.5) * whole.h() / original.height;
        double scale = MinecraftClient.getInstance().getWindow().getScaleFactor();
        boolean covered = y >= screen.layout().box().y() - 1 || screen.layout().name().contains(x, y)
                || screen.layout().logButton().contains(x, y) || screen.layout().skipButton().contains(x, y)
                || screen.layout().choices().stream().anyMatch(choice -> choice.rect().contains(x, y));
        return covered ? null : shot.getColor((int) (x * scale), (int) (y * scale));
    }

    /** @return the original that fits best at this place, or null when none does */
    String identify(DialogueScreen screen, Place place, List<String> candidates) {
        String best = null;
        double least = 3;
        for (String id : candidates) {
            double error = match(screen, place, id, List.of()).solid;
            if (error < least) {
                least = error;
                best = id;
            }
        }
        return best;
    }
}
