package com.ultirpg.client.dialogue;

import com.mojang.blaze3d.platform.TextureUtil;
import com.ultirpg.client.UltiRpgClientMod;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.PngMetadata;
import net.minecraft.util.Util;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Keeps the server's dialogue images on disk, named by content hash, so only new or changed ones are transferred.
 * They arrive over the game connection in small pieces. Only a few pieces are asked for at a time, so on a slow
 * connection the pictures wait instead of the game.
 * A missing image never holds up a dialogue: {@link #find} returns null until the picture is ready.
 * Public methods belong to the client thread. The limits match DialogueAssets in the core plugin.
 */
public final class DialogueImageStore implements DialogueImages {

    /**
     * @param hash SHA-256 of the file as lowercase hex
     */
    public record Item(String id, String hash, int size) {
    }

    /** Asks the server for the piece of a file that starts at the offset. */
    @FunctionalInterface
    public interface Source {
        /**
         * @param urgent a dialogue is showing the image right now
         */
        void request(String hash, int offset, boolean urgent);
    }

    /** Same as DialogueImageSender.PIECE_BYTES in the core plugin. */
    public static final int PIECE_BYTES = 32 << 10;

    private static final int MAX_BYTES = 8 << 20;
    private static final int MAX_SIDE = 4096;
    private static final long MAX_TOTAL_BYTES = 256L << 20;

    private static final int PIECES_AT_ONCE = 2;
    private static final int SILENCE_MS = 30_000;
    private static final int RETRY_MS = 60_000;
    /** An open dialogue looks for its images every frame. */
    private static final int WANTED_MS = 500;
    private static final int UNUSED_TEXTURE_MS = 30_000;
    private static final Duration UNLISTED_FILE_AGE = Duration.ofDays(30);

    private enum State {
        /** Being looked up on, or written to, the disk. */
        ON_DISK_THREAD,
        /** In {@link #fetching}. */
        FETCHING,
        STORED,
        /** Tried again after a pause, but only when a dialogue asks for the image. */
        FAILED,
        /** The right file, but not a picture the game can show. */
        UNUSABLE
    }

    private static final class Entry {
        private final Item item;
        private State state;
        private long retryAt;
        /** When a dialogue last looked for the image. */
        private long wantedAt = -WANTED_MS;
        private boolean reloaded;
        /** Null until the first piece is asked for. */
        private byte[] body;
        private int asked;
        private int received;

        Entry(Item item) {
            this.item = item;
        }

        void restart() {
            body = null;
            asked = 0;
            received = 0;
        }
    }

    private record Piece(String hash, int offset) {
    }

    private static final class Texture {
        private Image image;
        private long lastUsed;
    }

    private final Path folder;
    private final Source source;
    private Map<String, Entry> entries = Map.of();
    /** Loaded or loading, by hash. */
    private final Map<String, Texture> textures = new HashMap<>();

    private boolean connected;
    /** Incomplete images in the order of the list. */
    private final List<Entry> fetching = new ArrayList<>();
    /** Asked for but not here yet. */
    private final Set<Piece> pending = new HashSet<>();
    private long lastPieceAt;

    private final ThreadPoolExecutor disk;
    private int unfinished;
    private int cached;
    private int downloaded;
    private int failed;

    public DialogueImageStore(Path folder, Source source) {
        this.folder = folder;
        this.source = source;
        disk = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
            Thread thread = new Thread(task, "ultirpg-dialogue-images");
            thread.setDaemon(true);
            return thread;
        });
        disk.allowCoreThreadTimeOut(true);
    }

    // ---- client thread

    /** Takes over the server's list and starts fetching whatever is not on disk yet, in the order of the list. */
    public void update(List<Item> items) {
        Map<String, Entry> known = new HashMap<>();
        entries.values().forEach(entry -> known.put(entry.item.hash(), entry));
        Map<String, Entry> next = new HashMap<>();
        long total = 0;
        connected = true;
        for (Item item : items) {
            total += item.size();
            if (item.size() <= 0 || item.size() > MAX_BYTES || total > MAX_TOTAL_BYTES) {
                UltiRpgClientMod.LOGGER.warn("Dialogue image {} is over the size limit", item.id());
                total -= item.size();
                continue;
            }
            Entry entry = known.get(item.hash());
            if (entry == null || entry.state == State.FAILED) {
                entry = new Entry(item);
                known.put(item.hash(), entry);
                lookUp(entry);
            }
            next.put(item.id(), entry);
        }
        entries = next;
        // The server no longer has these, so it would not answer.
        fetching.removeIf(entry -> {
            boolean dropped = !next.containsValue(entry);
            if (dropped) {
                forgetPending(entry);
                unfinished--;
            }
            return dropped;
        });
        requestPieces();
    }

    /** Half an image is not kept. The rest continues with the next list. */
    public void disconnected() {
        connected = false;
        pending.clear();
        fetching.forEach(Entry::restart);
    }

    @Override
    public Image find(String id) {
        Entry entry = entries.get(id);
        if (entry == null) {
            return null;
        }
        entry.wantedAt = Util.getMeasuringTimeMs();
        switch (entry.state) {
            case STORED -> {
                return texture(entry);
            }
            case FAILED -> {
                if (entry.wantedAt >= entry.retryAt) {
                    lookUp(entry);
                }
            }
            case ON_DISK_THREAD, FETCHING, UNUSABLE -> { }
        }
        return null;
    }

    public void receive(String hash, int offset, byte[] piece) {
        if (!pending.remove(new Piece(hash, offset))) {
            return; // of an image that has been replaced, or too late
        }
        lastPieceAt = Util.getMeasuringTimeMs();
        Entry entry = fetching.stream().filter(candidate -> candidate.item.hash().equals(hash)).findFirst().orElseThrow();
        if (piece.length != Math.min(PIECE_BYTES, entry.item.size() - offset)) {
            stopFetching(entry, "wrong piece of " + piece.length + " bytes");
        } else {
            System.arraycopy(piece, 0, entry.body, offset, piece.length);
            entry.received += piece.length;
            if (entry.received == entry.item.size()) {
                byte[] body = entry.body;
                fetching.remove(entry);
                entry.restart();
                entry.state = State.ON_DISK_THREAD;
                disk.execute(() -> store(entry, body));
            }
        }
        requestPieces();
    }

    /** What an open dialogue shows comes first, then the order of the list. */
    private void requestPieces() {
        long now = Util.getMeasuringTimeMs();
        for (boolean urgent : new boolean[]{true, false}) {
            for (Entry entry : fetching) {
                if (now - entry.wantedAt < WANTED_MS == urgent) {
                    requestPieces(entry, urgent, now);
                }
            }
        }
    }

    private void requestPieces(Entry entry, boolean urgent, long now) {
        while (connected && pending.size() < PIECES_AT_ONCE && entry.asked < entry.item.size()) {
            if (pending.isEmpty()) {
                lastPieceAt = now;
            }
            if (entry.body == null) {
                entry.body = new byte[entry.item.size()];
            }
            pending.add(new Piece(entry.item.hash(), entry.asked));
            source.request(entry.item.hash(), entry.asked, urgent);
            entry.asked += PIECE_BYTES;
        }
    }

    private void forgetPending(Entry entry) {
        pending.removeIf(piece -> piece.hash().equals(entry.item.hash()));
    }

    private void stopFetching(Entry entry, String reason) {
        fetching.remove(entry);
        forgetPending(entry);
        entry.restart();
        fail(entry, reason);
    }

    private void fail(Entry entry, String reason) {
        UltiRpgClientMod.LOGGER.warn("Cannot get dialogue image {}: {}", entry.item.id(), reason);
        entry.retryAt = Util.getMeasuringTimeMs() + RETRY_MS;
        entry.state = State.FAILED;
        failed++;
        finished();
    }

    private void finished() {
        if (--unfinished == 0) {
            UltiRpgClientMod.LOGGER.info("Dialogue images: {} cached, {} downloaded, {} failed", cached, downloaded, failed);
            cached = 0;
            downloaded = 0;
            failed = 0;
            disk.execute(this::removeUnlisted);
        }
    }

    private void lookUp(Entry entry) {
        entry.state = State.ON_DISK_THREAD;
        unfinished++;
        disk.execute(() -> {
            boolean stored = isStored(entry);
            MinecraftClient.getInstance().execute(() -> {
                if (stored) {
                    entry.state = State.STORED;
                    cached++;
                    finished();
                } else if (entries.containsValue(entry)) {
                    entry.state = State.FETCHING;
                    fetching.add(entry);
                    requestPieces();
                } else {
                    unfinished--; // replaced meanwhile
                }
            });
        });
    }

    /** Gives up on a silent server and frees textures no dialogue has shown for a while. */
    public void tick() {
        long now = Util.getMeasuringTimeMs();
        if (!pending.isEmpty() && now - lastPieceAt > SILENCE_MS) {
            Set<String> silent = new HashSet<>();
            pending.forEach(piece -> silent.add(piece.hash()));
            fetching.stream().filter(entry -> silent.contains(entry.item.hash())).toList()
                    .forEach(entry -> stopFetching(entry, "no answer"));
        }
        requestPieces();
        textures.values().removeIf(texture -> {
            boolean unused = texture.image != null && now - texture.lastUsed > UNUSED_TEXTURE_MS;
            if (unused) {
                MinecraftClient.getInstance().getTextureManager().destroyTexture(texture.image.texture());
            }
            return unused;
        });
    }

    private Image texture(Entry entry) {
        Texture texture = textures.get(entry.item.hash());
        if (texture == null) {
            texture = new Texture();
            textures.put(entry.item.hash(), texture);
            Util.getIoWorkerExecutor().execute(() -> load(entry));
        }
        texture.lastUsed = Util.getMeasuringTimeMs();
        return texture.image;
    }

    private void register(Entry entry, NativeImage pixels) {
        Identifier id = Identifier.of(UltiRpgClientMod.MOD_ID, "dialogue/" + entry.item.hash());
        int width = pixels.getWidth();
        int height = pixels.getHeight();
        MinecraftClient.getInstance().getTextureManager().registerTexture(id, new Picture(pixels));
        textures.get(entry.item.hash()).image = new Image(id, width, height);
    }

    // ---- background threads

    /** Decodes a stored file. Also notices files that were damaged or deleted since they were downloaded. */
    private void load(Entry entry) {
        MinecraftClient client = MinecraftClient.getInstance();
        Path file = file(entry);
        try {
            byte[] png = Files.readAllBytes(file);
            if (!matches(png, entry.item)) {
                Files.delete(file);
                throw new IOException("The cached file is damaged");
            }
            try {
                NativeImage pixels = decode(png);
                client.execute(() -> register(entry, pixels));
            } catch (IOException | RuntimeException error) {
                UltiRpgClientMod.LOGGER.warn("Cannot show dialogue image {}: {}", entry.item.id(), error.toString());
                client.execute(() -> {
                    textures.remove(entry.item.hash());
                    entry.state = State.UNUSABLE;
                });
            }
        } catch (IOException error) {
            UltiRpgClientMod.LOGGER.warn("Fetching dialogue image {} again: {}", entry.item.id(), error.toString());
            client.execute(() -> {
                textures.remove(entry.item.hash());
                entry.retryAt = Util.getMeasuringTimeMs() + (entry.reloaded ? RETRY_MS : 0);
                entry.reloaded = true;
                entry.state = State.FAILED;
            });
        }
    }

    private static NativeImage decode(byte[] png) throws IOException {
        PngMetadata size = PngMetadata.fromBytes(png); // before decoding, which needs four bytes per pixel
        if (size.width() <= 0 || size.height() <= 0 || size.width() > MAX_SIDE || size.height() > MAX_SIDE) {
            throw new IOException(size.width() + "x" + size.height() + " pixels");
        }
        NativeImage pixels = NativeImage.read(new ByteArrayInputStream(png));
        pixels.apply(DialogueImageStore::premultiply);
        return pixels;
    }

    private static int premultiply(int color) {
        int alpha = color >>> 24;
        int result = alpha << 24;
        for (int shift = 0; shift < 24; shift += 8) {
            result |= ((color >> shift & 0xFF) * alpha + 127) / 255 << shift;
        }
        return result;
    }

    private Path file(Entry entry) {
        return folder.resolve(entry.item.hash() + ".png");
    }

    /** Checks only the size, so joining stays cheap. {@link #load} compares the content before showing it. */
    private boolean isStored(Entry entry) {
        try {
            if (Files.size(file(entry)) != entry.item.size()) {
                return false;
            }
        } catch (IOException missing) {
            return false;
        }
        try {
            Files.setLastModifiedTime(file(entry), FileTime.from(Instant.now())); // still in use
        } catch (IOException ignored) {
            // at worst the file is downloaded again one day
        }
        return true;
    }

    private static boolean matches(byte[] file, Item item) {
        try {
            return file.length == item.size() && HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(file)).equals(item.hash());
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error); // every Java ships it
        }
    }

    private void store(Entry entry, byte[] png) {
        String problem = null;
        try {
            if (matches(png, entry.item)) {
                write(entry, png);
            } else {
                problem = "the file differs from the server's list";
            }
        } catch (IOException error) {
            problem = error.toString();
        }
        String reason = problem;
        MinecraftClient.getInstance().execute(() -> {
            if (reason == null) {
                entry.state = State.STORED;
                downloaded++;
                finished();
            } else {
                fail(entry, reason);
            }
        });
    }

    private void write(Entry entry, byte[] png) throws IOException {
        Files.createDirectories(folder);
        Path part = Files.createTempFile(folder, "", ".tmp");
        try {
            Files.write(part, png);
            Files.move(part, file(entry), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    /** Files of replaced images. Kept for a while, so a temporary mistake in the list costs no downloads. */
    private void removeUnlisted() {
        FileTime oldest = FileTime.from(Instant.now().minus(UNLISTED_FILE_AGE));
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.toList()) {
                if (Files.getLastModifiedTime(file).compareTo(oldest) < 0) {
                    Files.deleteIfExists(file);
                }
            }
        } catch (IOException error) {
            UltiRpgClientMod.LOGGER.debug("Cannot clean up dialogue images", error);
        }
    }

    /** Uploads once and drops the pixels, which would otherwise stay in memory next to the texture. */
    private static final class Picture extends AbstractTexture {

        Picture(NativeImage pixels) {
            TextureUtil.prepareImage(getGlId(), pixels.getWidth(), pixels.getHeight());
            // Smooth, and without the opposite edge bleeding in. Also closes the pixels.
            pixels.upload(0, 0, 0, 0, 0, pixels.getWidth(), pixels.getHeight(), true, true, false, true);
        }

        @Override
        public void load(ResourceManager manager) {
            // not a resource
        }
    }
}
