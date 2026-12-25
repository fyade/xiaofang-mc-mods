package com.xiaofang404.danmakuportal;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import javax.net.ssl.HttpsURLConnection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.renderer.texture.TextureProvider2d;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

final class Avatars implements AutoCloseable {
    static final Identifier WHITE = Identifier.fromNamespaceAndPath(DanmakuPortal.MODID, "pixel");
    static final Identifier WING = Identifier.fromNamespaceAndPath(DanmakuPortal.MODID, "wing");
    private static final int SIZE = 128;
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int SLOTS = 64;
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), Thread.ofPlatform().daemon().name("danmaku-avatar-", 0).factory());
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(64, .75f, true);
    private boolean initialized;
    private final Face[] previews = new Face[PreviewProfiles.COUNT];

    record Face(Identifier texture, int color) {}
    private record Pixels(int[] data, int color) {}

    private static final class Entry {
        final Identifier id;
        final CompletableFuture<Pixels> pending;
        Face face;
        long retryAt;

        Entry(Identifier id, CompletableFuture<Pixels> pending) {
            this.id = id;
            this.pending = pending;
        }
    }

    // 只有客户端 tick 访问纹理管理器。复用固定的标识符，避免渲染类型缓存随观众数增长。
    private void initialize() {
        if (!initialized) {
            register(WHITE, 1, new int[]{0xffffffff});
            register(WING, 16, wingPixels());
            initialized = true;
        }
    }

    Face preview(int index) {
        initialize();
        if (previews[index] == null) {
            Identifier id = Identifier.fromNamespaceAndPath(DanmakuPortal.MODID, "preview_" + index);
            int color = PreviewProfiles.color(index);
            register(id, 16, PreviewProfiles.pixels(index, color));
            previews[index] = new Face(id, color);
        }
        return previews[index];
    }

    Face resolve(String url, int fallback) {
        Minecraft mc = Minecraft.getInstance();
        initialize();
        Face placeholder = new Face(WHITE, fallback);
        if (url.isBlank()) return placeholder;
        Entry entry = entries.get(url);
        if (entry == null || (entry.retryAt != 0 && System.nanoTime() >= entry.retryAt)) {
            if (workers.getQueue().remainingCapacity() == 0) return placeholder;
            Path dir = mc.gameDirectory.toPath().resolve("danmakuportal-cache");
            CompletableFuture<Pixels> pending;
            try {
                pending = CompletableFuture.supplyAsync(() -> {
                    try {
                        return load(dir, url);
                    } catch (IOException | RuntimeException e) {
                        return null;
                    }
                }, workers);
            } catch (RejectedExecutionException busy) {
                return placeholder;
            }
            Identifier id;
            if (entry != null) id = entry.id;
            else if (entries.size() == SLOTS) id = entries.pollFirstEntry().getValue().id;
            else id = Identifier.fromNamespaceAndPath(DanmakuPortal.MODID, "face_" + entries.size());
            entries.put(url, new Entry(id, pending));
            return placeholder;
        }
        if (entry.face != null) return entry.face;
        if (!entry.pending.isDone() || entry.retryAt != 0) return placeholder;
        Pixels pixels = entry.pending.getNow(null);
        if (pixels == null) {
            entry.retryAt = System.nanoTime() + TimeUnit.MINUTES.toNanos(1);
            return placeholder;
        }
        register(entry.id, SIZE, pixels.data());
        entry.face = new Face(entry.id, pixels.color());
        return entry.face;
    }

    // 左侧为翅根，另一侧在渲染时镜像。共用一张灰度纹理，随精灵颜色着色。
    private static int[] wingPixels() {
        String[] rows = {
                "............####",
                ".........###+++#",
                ".......##+++++:#",
                ".....##++++#::#.",
                "....#++++##:::#.",
                "...#+++##:::##..",
                "..#++##:::##....",
                ".#++#:::######..",
                "#+#:::##+++++#..",
                "##::##++++::#...",
                "#:##+++:::##....",
                "##++:::###......",
                "#::####++#......",
                "###++++:#.......",
                "..##::##........",
                "....##.........."
        };
        int[] pixels = new int[256];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = switch (rows[i / 16].charAt(i % 16)) {
                case '#' -> 0xfaffffff;
                case '+' -> 0xbfffffff;
                case ':' -> 0x88e1e5ff;
                default -> 0;
            };
        }
        return pixels;
    }

    private static void register(Identifier id, int size, int[] data) {
        Minecraft.getInstance().getTextureManager().registerProvider(id, new TextureProvider2d() {
            @Override
            public TextureContents prepareState(ResourceManager manager, Identifier name) {
                NativeImage image = new NativeImage(size, size, false);
                for (int i = 0; i < data.length; i++) image.setPixel(i % size, i / size, data[i]);
                return new TextureContents(image, null);
            }
        });
    }

    private static Pixels load(Path dir, String url) throws IOException {
        String hash;
        try {
            hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(url.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        Path file = dir.resolve(hash + ".png");
        BufferedImage image = null;
        try {
            if (Files.isRegularFile(file) && Files.size(file) <= MAX_BYTES &&
                    Files.getLastModifiedTime(file).toMillis() > System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)) {
                image = decode(Files.readAllBytes(file));
            }
        } catch (IOException ignored) {
            // 缓存损坏时重新获取。
        }
        if (image == null) {
            image = decode(download(url));
            cache(dir, file, image);
        }
        int[] pixels = image.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE);
        int r = 0, g = 0, b = 0;
        for (int pixel : pixels) {
            r += (pixel >> 16) & 255;
            g += (pixel >> 8) & 255;
            b += pixel & 255;
        }
        int n = pixels.length;
        int color = 0xff000000 | (48 + r * 4 / (5 * n)) << 16 | (48 + g * 4 / (5 * n)) << 8 | (48 + b * 4 / (5 * n));
        return new Pixels(pixels, color);
    }

    private static synchronized void cache(Path dir, Path file, BufferedImage image) {
        try {
            Files.createDirectories(dir);
            try (var files = Files.list(dir)) {
                var cached = files.filter(p -> p.getFileName().toString().matches("[a-f0-9]{64}\\.png"))
                        .sorted(java.util.Comparator.comparingLong(p -> p.toFile().lastModified())).toList();
                for (int i = 0; i <= cached.size() - 256; i++) Files.deleteIfExists(cached.get(i));
            }
            try (var out = Files.newOutputStream(file);
                 var stream = new MemoryCacheImageOutputStream(out)) {
                ImageIO.write(image, "png", stream);
            }
        } catch (IOException ignored) {
            // 缓存目录不可写仍可使用内存纹理。
        }
    }

    private static byte[] download(String url) throws IOException {
        URI uri = URI.create(url);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)) throw new IOException();
        for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
            byte[] ip = address.getAddress();
            if (address.isLoopbackAddress() || address.isAnyLocalAddress() || address.isSiteLocalAddress()
                    || address.isLinkLocalAddress() || address.isMulticastAddress()
                    || (ip.length == 16 && (ip[0] & 0xfe) == 0xfc)
                    || (ip.length == 4 && (ip[0] == 0 || (ip[0] == 100 && (ip[1] & 0xc0) == 64))))
                throw new IOException();
        }
        HttpsURLConnection connection = (HttpsURLConnection) uri.toURL().openConnection(Proxy.NO_PROXY);
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(4000);
        connection.setReadTimeout(4000);
        connection.setUseCaches(false);
        try {
            if (connection.getResponseCode() != 200 || connection.getContentLengthLong() > MAX_BYTES)
                throw new IOException();
            try (var input = connection.getInputStream(); var bytes = new java.io.ByteArrayOutputStream()) {
                long start = System.nanoTime();
                byte[] chunk = new byte[8192];
                for (int count; (count = input.read(chunk)) != -1; ) {
                    if (bytes.size() + count > MAX_BYTES || System.nanoTime() - start > TimeUnit.SECONDS.toNanos(8))
                        throw new IOException();
                    bytes.write(chunk, 0, count);
                }
                return bytes.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }

    private static BufferedImage decode(byte[] bytes) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException();
            var reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!format.equalsIgnoreCase("png") && !format.equalsIgnoreCase("jpeg")) throw new IOException();
                reader.setInput(input, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w < 1 || h < 1 || w > 2048 || h > 2048) throw new IOException();
                BufferedImage source = reader.read(0);
                BufferedImage target = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
                var g = target.createGraphics();
                try {
                    g.setColor(java.awt.Color.WHITE);
                    g.fillRect(0, 0, SIZE, SIZE);
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    int side = Math.min(w, h), x = (w - side) / 2, y = (h - side) / 2;
                    g.drawImage(source, 0, 0, SIZE, SIZE, x, y, x + side, y + side, null);
                } finally {
                    g.dispose();
                }
                return target;
            } finally {
                reader.dispose();
            }
        }
    }

    @Override
    public void close() {
        workers.shutdownNow();
        entries.clear();
    }
}
