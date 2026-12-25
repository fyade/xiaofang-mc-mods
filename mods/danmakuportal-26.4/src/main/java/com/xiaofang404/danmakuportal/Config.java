package com.xiaofang404.danmakuportal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Properties;

record Config(boolean enabled, int port, boolean localOnly, boolean requireToken, String token) {
    Config {
        if (port < 1 || port > 65535) throw new IllegalArgumentException("端口应在 1 到 65535 之间");
        if (!token.matches("[A-Za-z0-9_-]{32,128}")) throw new IllegalArgumentException("令牌格式无效");
        requireToken |= !localOnly;
    }

    static String newToken() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static Config defaults() {
        return new Config(true, 18080, true, true, newToken());
    }

    static Config load(Path path) throws IOException {
        if (Files.notExists(path)) {
            Config config = defaults();
            config.save(path);
            return config;
        }
        Properties p = new Properties();
        try (var reader = Files.newBufferedReader(path)) {
            p.load(reader);
        }
        return new Config(flag(p, "enabled"), Integer.parseInt(p.getProperty("port")),
                flag(p, "localOnly"), flag(p, "requireToken"), p.getProperty("token", ""));
    }

    private static boolean flag(Properties p, String name) {
        return switch (p.getProperty(name, "")) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException(name);
        };
    }

    void save(Path path) throws IOException {
        Properties p = new Properties();
        p.setProperty("enabled", Boolean.toString(enabled));
        p.setProperty("port", Integer.toString(port));
        p.setProperty("localOnly", Boolean.toString(localOnly));
        p.setProperty("requireToken", Boolean.toString(requireToken));
        p.setProperty("token", token);
        Files.createDirectories(path.getParent());
        Path temp = Files.createTempFile(path.getParent(), "danmakuportal-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temp)) {
                p.store(writer, "Danmaku Portal - private client settings");
            }
            Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
