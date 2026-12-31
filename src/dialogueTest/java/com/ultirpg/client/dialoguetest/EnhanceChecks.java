package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import com.ultirpg.client.enhance.EnhanceResult;
import com.ultirpg.client.enhance.EnhanceScreen;
import com.ultirpg.client.enhance.ForgeScreen;
import com.ultirpg.client.enhance.ForgeTab;
import com.ultirpg.client.enhance.InheritScreen;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Pictures of the enhancement and inheritance windows and the frames of their motions. */
final class EnhanceChecks {

    private record Frame(long time, NativeImage image) {
    }

    private final Checks game;
    private final Path folder;

    EnhanceChecks(Checks game, Path folder) {
        this.game = game;
        this.folder = folder;
    }

    void run() throws Exception {
        game.size(854, 480, 4);
        open(EnhanceResult.SUCCESS);
        game.screenshot("강화-작은창");
        game.size(1280, 720, 3);
        EnhanceScreen screen = open(EnhanceResult.SUCCESS);
        game.screenshot("강화-빈칸");
        click(screen, screen.slot(8));
        Checks.pause(100);
        game.screenshot("강화-불가");
        click(screen, screen.slot(0));
        Checks.pause(100);
        game.screenshot("강화-확률");
        record(screen, "성공");
        for (String name : List.of("실패", "대실패")) {
            screen = open(EnhanceSample.RESULTS.get(name));
            click(screen, screen.slot(0));
            record(screen, name);
        }
    }

    void inherit() throws Exception {
        game.size(854, 480, 4);
        InheritScreen screen = openInherit();
        game.screenshot("계승-작은창");
        game.size(1280, 720, 3);
        screen = openInherit();
        game.screenshot("계승-1-빈칸");
        click(screen, screen.slot(8)); // bread cannot be chosen
        click(screen, screen.slot(1));
        click(screen, screen.slot(10)); // another tier
        game.screenshot("계승-2-재료");
        click(screen, screen.slot(0));
        game.screenshot("계승-3-결과");
        click(screen, screen.button());
        game.screenshot("계승-4-확인");
        record(screen, "계승");
        game.screenshot("계승-5-완료");
        var inventory = game.client.player.getInventory();
        game.check("재료 장비가 사라짐", () -> inventory.getStack(1).isEmpty());
        game.check("받는 장비가 +9", () -> inventory.getStack(0).getName().getString().equals("+9 시험용 검"));
        click(screen, screen.tab(ForgeTab.ENHANCE));
        game.check("강화 탭으로 이동", () -> game.client.currentScreen instanceof EnhanceScreen);
    }

    private InheritScreen openInherit() {
        InheritScreen screen = game.on(EnhanceSample::openInherit);
        Checks.pause(300);
        game.run(() -> game.client.getToastManager().clear());
        return screen;
    }

    private EnhanceScreen open(EnhanceResult result) {
        EnhanceScreen screen = game.on(() -> EnhanceSample.open(result));
        Checks.pause(300);
        game.run(() -> game.client.getToastManager().clear()); // the sample items unlock recipes
        return screen;
    }

    private void click(ForgeScreen screen, Rect rect) {
        game.run(() -> screen.mouseClicked(rect.x() + rect.w() / 2.0, rect.y() + rect.h() / 2.0, 0));
    }

    /** Keeps frames in memory while the hammer moves, because writing them would slow the game down. */
    private void record(ForgeScreen screen, String name) throws Exception {
        List<Frame> frames = new ArrayList<>();
        click(screen, screen.button());
        long start = System.nanoTime();
        long time = 0;
        while (time < 4000) {
            frames.add(game.on(() -> new Frame((System.nanoTime() - start) / 1_000_000,
                    ScreenshotRecorder.takeScreenshot(game.client.getFramebuffer()))));
            Checks.pause(22);
            time = (System.nanoTime() - start) / 1_000_000;
        }
        Path target = Files.createDirectories(folder.resolve("frames-" + name));
        frames.parallelStream().forEach(frame -> {
            try (NativeImage image = frame.image) {
                image.writeTo(target.resolve("%05d.png".formatted(frame.time)));
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        });
        game.check("동작이 끝남 " + name, !game.on(screen::isStriking), null);
        game.check("영상 " + name, frames.size() > 40, frames.size() + "장");
    }
}
