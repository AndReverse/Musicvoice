package com.alpha.musicvoice.client;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class Tools {

    private static final String YTDLP_URL = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp.exe";
    private static final String FFMPEG_URL = "https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip";

    private static volatile Path ytdlpPath;
    private static volatile Path ffmpegPath;
    private static volatile boolean ready;

    private Tools() {
    }

    public static Path binDir() {
        return FabricLoader.getInstance().getGameDir().resolve("config").resolve("musicvoice").resolve("bin");
    }

    public static synchronized void ensure() throws Exception {
        if (ready) {
            return;
        }
        Path bin = binDir();
        Files.createDirectories(bin);

        Path ytdlp = bin.resolve("yt-dlp.exe");
        if (!isUsable(ytdlp, 1_000_000L)) {
            Path found = findInPath("yt-dlp.exe");
            if (found != null) {
                ytdlp = found;
            } else {
                chat("Качаю yt-dlp (~24 МБ)...", Formatting.GRAY);
                download(YTDLP_URL, ytdlp, 40L * 1024 * 1024);
            }
        }
        ytdlpPath = ytdlp;

        Path ffmpeg = ensureFfmpeg();
        ffmpegPath = ffmpeg;
    }

    public static synchronized Path ensureFfmpeg() throws Exception {
        if (ffmpegPath != null) {
            return ffmpegPath;
        }
        Path found = findFfmpeg();
        if (found == null) {
            Path bin = binDir();
            Files.createDirectories(bin);
            Path local = bin.resolve("ffmpeg.exe");
            if (!isUsable(local, 5_000_000L)) {
                chat("ffmpeg не найден, качаю (~120 МБ)...", Formatting.GRAY);
                downloadFfmpeg(local);
            }
            found = local;
        }
        ffmpegPath = found;
        return found;
    }

    public static Path ytdlp() {
        return ytdlpPath;
    }

    public static Path ffmpeg() {
        return ffmpegPath;
    }

    public static void resetReady() {
        ready = false;
    }

    private static boolean isUsable(Path file, long minSize) {
        try {
            return Files.isRegularFile(file) && Files.size(file) >= minSize;
        } catch (Exception e) {
            return false;
        }
    }

    private static Path findInPath(String exe) {
        try {
            Process process = new ProcessBuilder("cmd", "/c", "where", exe)
                    .redirectErrorStream(true).start();
            String out;
            try (var stream = process.getInputStream()) {
                out = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
            process.waitFor(5, TimeUnit.SECONDS);
            for (String line : out.split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.toLowerCase().endsWith(".exe")) {
                    Path path = Path.of(trimmed);
                    if (Files.isRegularFile(path)) {
                        return path;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Path findFfmpeg() {
        Path onPath = findInPath("ffmpeg.exe");
        if (onPath != null) {
            return onPath;
        }
        for (String python : new String[]{"python", "python3", "py"}) {
            Path path = askPython(python);
            if (path != null) {
                return path;
            }
        }
        return scanForFfmpeg();
    }

    private static Path askPython(String python) {
        String code = "import imageio_ffmpeg;print(imageio_ffmpeg.get_ffmpeg_exe())";
        try {
            Process process = new ProcessBuilder(python, "-c", code)
                    .redirectErrorStream(true).start();
            String out;
            try (var stream = process.getInputStream()) {
                out = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
            if (!process.waitFor(30, TimeUnit.SECONDS) || process.exitValue() != 0) {
                return null;
            }
            for (String line : out.split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.toLowerCase().endsWith(".exe")) {
                    Path path = Path.of(trimmed);
                    if (Files.isRegularFile(path)) {
                        return path;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Path scanForFfmpeg() {
        List<Path> roots = new ArrayList<>();
        String local = System.getenv("LOCALAPPDATA");
        String roaming = System.getenv("APPDATA");
        if (local != null) {
            roots.add(Path.of(local, "Python"));
            roots.add(Path.of(local, "Programs", "Python"));
        }
        if (roaming != null) {
            roots.add(Path.of(roaming, "Python"));
        }
        roots.add(Path.of("C:/Program Files/ffmpeg"));
        roots.add(Path.of("C:/ffmpeg"));

        for (Path root : roots) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try (Stream<Path> stream = Files.walk(root, 8)) {
                Path found = stream
                        .filter(Files::isRegularFile)
                        .filter(p -> {
                            String name = p.getFileName().toString().toLowerCase();
                            return name.startsWith("ffmpeg") && name.endsWith(".exe");
                        })
                        .findFirst()
                        .orElse(null);
                if (found != null) {
                    return found;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static void download(String url, Path target, long maxBytes) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20))
                .build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", "musicvoice-mod")
                .build();

        Path temp = target.resolveSibling(target.getFileName() + ".part");
        HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("не удалось скачать (код " + response.statusCode() + ")");
        }
        long total = 0L;
        try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(temp)) {
            byte[] buffer = new byte[128 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                total += read;
                if (total > maxBytes) {
                    throw new IllegalStateException("слишком большой файл");
                }
            }
        }
        if (total < 100_000L) {
            throw new IllegalStateException("скачался пустой файл");
        }
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void downloadFfmpeg(Path target) throws Exception {
        Path bin = target.getParent();
        Path zipPath = bin.resolve("ffmpeg.zip");
        download(FFMPEG_URL, zipPath, 400L * 1024 * 1024);
        Path tempExe = bin.resolve("ffmpeg.tmp.exe");
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            ZipEntry entry = zip.stream()
                    .filter(e -> !e.isDirectory() && e.getName().replace('\\', '/').endsWith("/bin/ffmpeg.exe"))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("в архиве нет ffmpeg.exe"));
            try (InputStream in = zip.getInputStream(entry); OutputStream out = Files.newOutputStream(tempExe)) {
                in.transferTo(out);
            }
        }
        Files.move(tempExe, target, StandardCopyOption.REPLACE_EXISTING);
        Files.deleteIfExists(zipPath);
    }

    private static void chat(String message, Formatting color) {
        MinecraftClient client = MinecraftClient.getInstance();
        client.execute(() -> {
            if (client.inGameHud != null) {
                client.inGameHud.getChatHud().addMessage(Text.literal("[Музыка] " + message).formatted(color));
            }
        });
    }
}
