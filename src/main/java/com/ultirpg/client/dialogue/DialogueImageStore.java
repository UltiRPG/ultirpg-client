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
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Keeps the server's dialogue images on disk, named by content hash, so only new or changed ones are downloaded.
 * A missing image never holds up a dialogue: {@link #find} returns null until the picture is ready.
 * Public methods belong to the client thread. The limits match DialogueAssets in the core plugin.
 */
public final class DialogueImageStore implements DialogueImages {

    /**
     * @param address HTTPS folder ending in a slash. Each image is at {@code <hash>.png} below it
     */
    public record Listing(String address, List<Item> items) {
    }

    /**
     * @param hash SHA-256 of the file as lowercase hex
     */
    public record Item(String id, String hash, int size) {
    }

    private static final int MAX_BYTES = 8 << 20;
    private static final int MAX_SIDE = 4096;
    private static final long MAX_TOTAL_BYTES = 512L << 20;

    private static final int WORKERS = 3;
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;
    private static final int RETRY_MS = 60_000;
    private static final int UNUSED_TEXTURE_MS = 30_000;
    private static final Duration UNLISTED_FILE_AGE = Duration.ofDays(30);

    private enum State {
        /** Waiting for, or being handled by, a worker. */
        QUEUED,
        /** On disk. */
        STORED,
        /** Tried again after a pause, but only when a dialogue asks for the image. */
        FAILED,
        /** The right file, but not a picture the game can show. */
        UNUSABLE
    }

    private static final class Entry {
        private final Item item;
        private final URI source;
        private volatile State state = State.QUEUED;
        private volatile long retryAt;
        private boolean wanted;
        private boolean reloaded;

        Entry(Item item, URI source) {
            this.item = item;
            this.source = source;
        }
    }

    private static final class Texture {
        private Image image;
        private long lastUsed;
    }

    private final Path folder;
    private Map<String, Entry> entries = Map.of();
    /** Loaded or loading, by hash. */
    private final Map<String, Texture> textures = new HashMap<>();

    private final BlockingDeque<Entry> queue = new LinkedBlockingDeque<>();
    private final ThreadPoolExecutor workers;
    private final AtomicInteger unfinished = new AtomicInteger();
    private final AtomicInteger cached = new AtomicInteger();
    private final AtomicInteger downloaded = new AtomicInteger();
    private final AtomicInteger failed = new AtomicInteger();

    public DialogueImageStore(Path folder) {
        this.folder = folder;
        workers = new ThreadPoolExecutor(WORKERS, WORKERS, 10, TimeUnit.SECONDS, new LinkedBlockingDeque<>(), task -> {
            Thread thread = new Thread(task, "ultirpg-dialogue-images");
            thread.setDaemon(true);
            return thread;
        });
        workers.allowCoreThreadTimeOut(true);
    }

    // ---- client thread

    /** Takes over the server's list and starts fetching whatever is not on disk yet. */
    public void update(Listing listing) {
        URI address = httpsFolder(listing.address());
        Map<String, Entry> known = new HashMap<>();
        entries.values().forEach(entry -> known.put(entry.item.hash(), entry));
        Map<String, Entry> next = new HashMap<>();
        long total = 0;
        for (Item item : address == null ? List.<Item>of() : listing.items()) {
            total += item.size();
            if (item.size() <= 0 || item.size() > MAX_BYTES || total > MAX_TOTAL_BYTES) {
                UltiRpgClientMod.LOGGER.warn("Dialogue image {} is over the size limit", item.id());
                total -= item.size();
                continue;
            }
            URI source = address.resolve(item.hash() + ".png");
            Entry entry = known.get(item.hash());
            if (entry == null || entry.state == State.FAILED || !entry.source.equals(source)) {
                entry = new Entry(item, source);
                known.put(item.hash(), entry);
                enqueue(entry, false);
            }
            next.put(item.id(), entry);
        }
        entries = next;
    }

    private static URI httpsFolder(String address) {
        if (address.isEmpty()) {
            return null;
        }
        try {
            URI uri = URI.create(address);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null) {
                return uri;
            }
        } catch (IllegalArgumentException ignored) {
            // reported below
        }
        UltiRpgClientMod.LOGGER.warn("Ignoring dialogue images: not an HTTPS address");
        return null;
    }

    @Override
    public Image find(String id) {
        Entry entry = entries.get(id);
        if (entry == null) {
            return null;
        }
        switch (entry.state) {
            case STORED -> {
                return texture(entry);
            }
            case QUEUED -> {
                if (!entry.wanted) {
                    entry.wanted = true;
                    if (queue.remove(entry)) {
                        queue.addFirst(entry);
                        workers.execute(this::work); // the one meant for it may have found the queue empty just now
                    }
                }
            }
            case FAILED -> {
                if (Util.getMeasuringTimeMs() >= entry.retryAt) {
                    enqueue(entry, true);
                }
            }
            case UNUSABLE -> { }
        }
        return null;
    }

    /** Frees textures no dialogue has shown for a while. */
    public void tick() {
        long now = Util.getMeasuringTimeMs();
        textures.values().removeIf(texture -> {
            boolean unused = texture.image != null && now - texture.lastUsed > UNUSED_TEXTURE_MS;
            if (unused) {
                MinecraftClient.getInstance().getTextureManager().destroyTexture(texture.image.texture());
            }
            return unused;
        });
    }

    private void enqueue(Entry entry, boolean first) {
        entry.state = State.QUEUED;
        unfinished.incrementAndGet();
        if (first) {
            queue.addFirst(entry);
        } else {
            queue.addLast(entry);
        }
        workers.execute(this::work);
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
                entry.state = State.UNUSABLE;
                client.execute(() -> textures.remove(entry.item.hash()));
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
        return NativeImage.read(new ByteArrayInputStream(png));
    }

    private void work() {
        Entry entry = queue.pollFirst();
        if (entry == null) {
            return;
        }
        try {
            if (isStored(entry)) {
                cached.incrementAndGet();
            } else {
                store(entry, download(entry));
                downloaded.incrementAndGet();
            }
            entry.state = State.STORED;
        } catch (IOException | RuntimeException error) {
            UltiRpgClientMod.LOGGER.warn("Cannot get dialogue image {}: {}", entry.item.id(), error.toString());
            failed.incrementAndGet();
            entry.retryAt = Util.getMeasuringTimeMs() + RETRY_MS;
            entry.state = State.FAILED;
        }
        if (unfinished.decrementAndGet() == 0) {
            UltiRpgClientMod.LOGGER.info("Dialogue images: {} cached, {} downloaded, {} failed",
                    cached.getAndSet(0), downloaded.getAndSet(0), failed.getAndSet(0));
            removeUnlisted();
        }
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

    private static byte[] download(Entry entry) throws IOException {
        // Follows redirects, but never from HTTPS to HTTP.
        HttpURLConnection connection = (HttpURLConnection) entry.source.toURL().openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setUseCaches(false);
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + connection.getResponseCode());
            }
            byte[] body;
            try (InputStream in = connection.getInputStream()) {
                body = in.readNBytes(entry.item.size() + 1);
                if (body.length > entry.item.size()) {
                    connection.disconnect(); // closing alone may read on to reuse the connection
                }
            }
            if (!matches(body, entry.item)) {
                throw new IOException("The file differs from the server's list");
            }
            return body;
        } catch (IOException error) {
            connection.disconnect();
            throw error;
        }
    }

    private static boolean matches(byte[] file, Item item) {
        try {
            return file.length == item.size() && HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(file)).equals(item.hash());
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error); // every Java ships it
        }
    }

    private void store(Entry entry, byte[] png) throws IOException {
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
