package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueImageStore;
import com.ultirpg.client.dialogue.DialogueImageStore.Item;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

/**
 * Plays the server itself, including one that sends wrong pieces or none, which the core plugin never does. Needs no
 * game server. records/13b/run-images.py puts the files into the "files" folder.
 */
final class ImageStoreChecks {

    private static final int PIECE = DialogueImageStore.PIECE_BYTES;

    private record Request(String hash, int offset, boolean urgent) {
    }

    /** One store with its own cache folder and server. Fields belong to the client thread. */
    private final class Server {
        private final Path cache;
        private final DialogueImageStore store;
        private final List<Request> asked = new ArrayList<>();
        private final List<Request> open = new ArrayList<>();
        private int mostOpen;

        Server(String name) {
            cache = folder.resolve("cache").resolve(name);
            store = game.on(() -> new DialogueImageStore(cache, (hash, offset, urgent) -> {
                Request request = new Request(hash, offset, urgent);
                asked.add(request);
                open.add(request);
                mostOpen = Math.max(mostOpen, open.size());
            }));
            ClientTickEvents.END_CLIENT_TICK.register(client -> store.tick());
        }

        void list(Item... items) {
            game.run(() -> store.update(List.of(items)));
        }

        /** Answers one request. */
        void answer() {
            game.run(() -> {
                Request request = open.remove(0);
                byte[] file = files.get(request.hash());
                store.receive(request.hash(), request.offset(),
                        Arrays.copyOfRange(file, request.offset(), Math.min(file.length, request.offset() + PIECE)));
            });
        }

        void answerAll() {
            while (waitUntil(() -> !open.isEmpty(), 1000)) {
                answer();
            }
        }

        boolean shows(Item item) {
            return waitUntil(() -> store.find(item.id()) != null, 3000);
        }

        List<String> stored() {
            try (Stream<Path> found = Files.list(cache)) {
                return found.map(file -> file.getFileName().toString()).sorted().toList();
            } catch (IOException error) {
                return List.of();
            }
        }

        void reset() {
            game.run(() -> {
                asked.clear();
                open.clear();
                mostOpen = 0;
            });
        }
    }

    private final Checks game;
    private final Path folder;
    private final Map<String, byte[]> files = new HashMap<>();

    ImageStoreChecks(Checks game, Path folder) {
        this.game = game;
        this.folder = folder;
    }

    void run() {
        Item a = item("a");
        Item b = item("b");
        Item c = item("c");
        long since = System.currentTimeMillis();
        Server silent = new Server("silent");
        silent.list(a);
        waitUntil(() -> !silent.open.isEmpty(), 3000);

        ordinary(a, b, c);
        interrupted(a, b, c);
        wrong(a, b);
        unusual(a);
        oldFiles(a);

        Checks.pause(Math.max(0, since + 32_000 - System.currentTimeMillis()));
        silent.reset();
        boolean early = false;
        while (System.currentTimeMillis() - since < 88_000) {
            early |= game.on(() -> silent.store.find(a.id()) != null || !silent.asked.isEmpty());
            Checks.pause(100);
        }
        game.check("30초 동안 답이 없으면 그만두고 1분 동안 다시 요청하지 않음", !early, null);
        boolean again = waitUntil(() -> silent.store.find(a.id()) == null && !silent.asked.isEmpty(), 8000);
        long seconds = (System.currentTimeMillis() - since) / 1000;
        silent.answerAll();
        game.check("그 뒤 대화에서 다시 찾으면 받아서 나타남", again && seconds >= 90 && silent.shows(a), seconds + "초 뒤");
    }

    private void ordinary(Item a, Item b, Item c) {
        Server server = new Server("ordinary");
        server.list(a, b, c);
        server.answerAll();
        game.check("목록 순서대로 조각을 한 번씩, 한 번에 2개까지만 요청", game.on(() -> server.asked.equals(
                Stream.of(a, b, c).flatMap(item -> pieces(item, false)).toList()) && server.mostOpen == 2),
                server.asked.size() + "조각, 동시에 " + server.mostOpen);
        game.check("받은 그림이 모두 나타남", server.shows(a) && server.shows(b) && server.shows(c), null);
        server.reset();
        game.run(server.store::disconnected);
        server.list(c, b, a);
        Checks.pause(500);
        game.check("다시 접속해도 요청 0건", game.on(() -> server.asked.isEmpty() && server.store.find(a.id()) != null), null);

        Server urgent = new Server("urgent");
        urgent.list(a, b, c);
        waitUntil(() -> urgent.open.size() == 2, 3000);
        for (int i = 0; i < 3; i++) { // the dialogue shows b, then moves on to c
            game.run(() -> urgent.store.find(b.id()));
            urgent.answer();
        }
        Checks.pause(600);
        while (waitUntil(() -> !urgent.open.isEmpty(), 1000)) {
            game.run(() -> urgent.store.find(c.id()));
            urgent.answer();
        }
        List<Request> expected = new ArrayList<>(pieces(a, false).limit(2).toList());
        pieces(b, true).limit(3).forEach(expected::add);
        pieces(c, true).forEach(expected::add);
        pieces(a, false).skip(2).forEach(expected::add);
        pieces(b, false).skip(3).forEach(expected::add);
        game.check("지금 대화에 나온 그림을 먼저 요청하고 받던 그림은 이어서 받음", game.on(() -> urgent.asked.equals(expected))
                && urgent.shows(a) && urgent.shows(b) && urgent.shows(c), null);
    }

    private void interrupted(Item a, Item b, Item c) {
        Server server = new Server("interrupted");
        server.list(a, b);
        waitUntil(() -> server.open.size() == 2, 3000);
        server.answer();
        Request late = game.on(() -> server.open.get(0));
        game.run(server.store::disconnected);
        game.run(() -> server.store.receive(late.hash(), late.offset(), new byte[PIECE]));
        server.reset();
        Checks.pause(300);
        boolean quiet = game.on(() -> server.asked.isEmpty());
        server.list(a, b);
        server.answerAll();
        game.check("받는 도중 접속이 끊기면 멈추고, 다시 접속하면 받아서 나타남",
                quiet && server.shows(a) && server.shows(b), null);

        Server changed = new Server("changed");
        changed.list(a, b);
        waitUntil(() -> changed.open.size() == 2, 3000);
        changed.answer();
        List<Request> stale = game.on(() -> List.copyOf(changed.open));
        changed.reset();
        Item replaced = new Item(a.id(), c.hash(), c.size());
        changed.list(replaced, b);
        game.run(() -> stale.forEach(request -> changed.store.receive(request.hash(), request.offset(), new byte[PIECE])));
        changed.answerAll();
        game.check("받는 도중 그림이 바뀌면 새 그림만 받음", game.on(() -> changed.asked.equals(
                Stream.of(b, c).flatMap(item -> pieces(item, false)).toList())) && changed.shows(replaced) && changed.shows(b)
                && changed.stored().equals(names(b, c)), null);
    }

    private void wrong(Item a, Item b) {
        for (String fault : List.of("다른 내용", "짧은 조각", "긴 조각", "빈 조각")) {
            Server server = new Server(fault);
            server.list(a, b);
            waitUntil(() -> server.open.size() == 2, 3000);
            game.run(() -> {
                Request request = server.open.remove(0);
                byte[] piece = Arrays.copyOf(files.get(a.hash()), PIECE);
                piece[100] ^= 1;
                int length = switch (fault) {
                    case "짧은 조각" -> PIECE - 1;
                    case "긴 조각" -> PIECE + 1;
                    case "빈 조각" -> 0;
                    default -> PIECE;
                };
                server.store.receive(request.hash(), request.offset(), Arrays.copyOf(piece, length));
            });
            server.answerAll();
            game.check(fault + "이 오면 그 그림만 버리고 다음 그림을 받음", server.shows(b)
                    && game.on(() -> server.store.find(a.id()) == null) && server.stored().equals(names(b)), null);
            server.reset();
            server.list(a, b);
            server.answerAll();
            game.check(fault + " 뒤 목록을 다시 받으면 그 그림만 다시 받음", server.shows(a)
                    && game.on(() -> server.asked.stream().allMatch(request -> request.hash().equals(a.hash()))), null);
        }
        Server server = new Server("unasked");
        server.list(a);
        waitUntil(() -> server.open.size() == 2, 3000);
        game.run(() -> {
            server.store.receive(b.hash(), 0, new byte[PIECE]);
            server.store.receive(a.hash(), PIECE * 5, new byte[PIECE]);
            server.store.receive(a.hash(), -1, new byte[PIECE]);
            server.store.receive("", 0, new byte[0]);
        });
        server.answerAll();
        game.check("요청하지 않은 조각은 무시", server.shows(a) && server.stored().equals(names(a)), null);
    }

    private void unusual(Item a) {
        Server server = new Server("unusual");
        List<Item> odd = Stream.of("bomb", "wide", "cut", "text").map(this::item).toList();
        List<Item> items = new ArrayList<>(odd);
        items.add(new Item("empty", "0".repeat(64), 0));
        items.add(new Item("big", "1".repeat(64), (8 << 20) + 1));
        items.add(new Item("negative", "2".repeat(64), -1));
        items.add(0, a);
        server.list(items.toArray(Item[]::new));
        server.answerAll();
        game.check("크기가 잘못된 항목은 요청하지 않음", game.on(() -> server.asked.stream().map(Request::hash).distinct().count() == 5), null);
        for (int i = 0; i < 20; i++) {
            game.run(() -> items.forEach(item -> server.store.find(item.id())));
            Checks.pause(50);
        }
        game.check("그림이 아니거나 너무 큰 파일은 보이지 않고 정상 그림만 보임", () -> items.stream()
                .allMatch(item -> (server.store.find(item.id()) != null) == item.id().equals("a")));
    }

    private void oldFiles(Item a) {
        Server server = new Server("old");
        try {
            Files.createDirectories(server.cache);
            for (int days : new int[]{29, 31}) {
                Path file = Files.writeString(server.cache.resolve(days + ".png"), "x");
                Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(Duration.ofDays(days))));
            }
            byte[] damaged = files.get(a.hash()).clone();
            damaged[damaged.length / 2] ^= 1;
            Files.write(server.cache.resolve(a.hash() + ".png"), damaged);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        server.list(a);
        Checks.pause(500);
        List<String> left = server.stored();
        game.check("목록에 없는 파일은 30일이 지난 것만 지움", left.contains("29.png") && !left.contains("31.png"), left.size() + "개 남음");
        waitUntil(() -> server.store.find(a.id()) == null && !server.asked.isEmpty(), 3000);
        server.answerAll();
        game.check("깨진 저장 파일은 다시 받아서 나타남", server.shows(a), null);
    }

    // ---- helpers

    private Item item(String name) {
        try {
            byte[] file = Files.readAllBytes(folder.resolve("files").resolve(name + ".png"));
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
            files.put(hash, file);
            return new Item(name, hash, file.length);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static Stream<Request> pieces(Item item, boolean urgent) {
        return Stream.iterate(0, offset -> offset < item.size(), offset -> offset + PIECE)
                .map(offset -> new Request(item.hash(), offset, urgent));
    }

    private static List<String> names(Item... items) {
        return Stream.of(items).map(item -> item.hash() + ".png").sorted().toList();
    }

    private boolean waitUntil(BooleanSupplier done, int millis) {
        long end = System.currentTimeMillis() + millis;
        while (!game.on(done::getAsBoolean)) {
            if (System.currentTimeMillis() > end) {
                return false;
            }
            Checks.pause(5);
        }
        return true;
    }
}
