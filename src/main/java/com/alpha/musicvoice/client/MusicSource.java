package com.alpha.musicvoice.client;

import com.alpha.musicvoice.AudioLoader;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class MusicSource {

    private MusicSource() {
    }

    public static short[] fetch(String url) throws Exception {
        if (isDirectAudio(url)) {
            try {
                byte[] data = AudioLoader.downloadBytes(url);
                short[] pcm = AudioLoader.loadBytes(data);
                if (pcm != null && pcm.length > 0) {
                    return pcm;
                }
                short[] converted = convertWithFfmpeg(data);
                if (converted != null && converted.length > 0) {
                    return converted;
                }
            } catch (Exception ignored) {
            }
        }
        Tools.ensure();
        Path wav = downloadWithYtDlp(url);
        try {
            byte[] data = Files.readAllBytes(wav);
            short[] pcm = AudioLoader.loadBytes(data);
            if (pcm == null || pcm.length == 0) {
                throw new IllegalStateException("не удалось декодировать аудио");
            }
            return pcm;
        } finally {
            try {
                Files.deleteIfExists(wav);
            } catch (IOException ignored) {
            }
        }
    }

    private static short[] convertWithFfmpeg(byte[] data) {
        Path input = null;
        Path output = null;
        try {
            Path ffmpeg = Tools.ensureFfmpeg();
            input = Files.createTempFile("musicvoice-in", ".bin");
            output = Files.createTempFile("musicvoice-out", ".wav");
            Files.write(input, data);

            ProcessBuilder builder = new ProcessBuilder(
                    ffmpeg.toString(), "-hide_banner", "-loglevel", "error", "-y",
                    "-i", input.toString(), "-vn", "-ac", "1", "-ar", "48000", output.toString());
            builder.redirectErrorStream(true);
            Process process = builder.start();
            try (var stream = process.getInputStream()) {
                stream.readAllBytes();
            }
            if (!process.waitFor(180, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            if (process.exitValue() != 0) {
                return null;
            }
            return AudioLoader.loadBytes(Files.readAllBytes(output));
        } catch (Throwable t) {
            return null;
        } finally {
            try {
                if (input != null) {
                    Files.deleteIfExists(input);
                }
                if (output != null) {
                    Files.deleteIfExists(output);
                }
            } catch (IOException ignored) {
            }
        }
    }

    private static boolean isDirectAudio(String url) {
        String lower = url.toLowerCase();
        int q = lower.indexOf('?');
        if (q >= 0) {
            lower = lower.substring(0, q);
        }
        return lower.endsWith(".mp3") || lower.endsWith(".wav") || lower.endsWith(".m4a");
    }

    private static Path downloadWithYtDlp(String url) throws Exception {
        Path bin = Tools.binDir();
        String ffmpeg = Tools.ffmpeg().toString();
        Path output = Files.createTempDirectory("musicvoice");
        String template = output.resolve("%(id)s.%(ext)s").toString();

        List<String> command = List.of(
                Tools.ytdlp().toString(),
                "--no-playlist",
                "--no-warnings",
                "--no-cache-dir",
                "--socket-timeout", "20",
                "--ffmpeg-location", ffmpeg,
                "-x",
                "--audio-format", "wav",
                "--audio-quality", "0",
                "-o", template,
                url);

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().put("PYTHONIOENCODING", "utf-8");
        builder.environment().put("PYTHONUTF8", "1");
        builder.redirectErrorStream(true);
        Process process = builder.start();

        byte[] raw;
        try (var stream = process.getInputStream()) {
            raw = stream.readAllBytes();
        }
        String log = decodeOutput(raw);

        if (!process.waitFor(240, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("загрузка идёт слишком долго");
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException(shorten(log));
        }

        try (var files = Files.list(output)) {
            return files.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".wav"))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("аудио не скачалось"));
        }
    }

    private static String decodeOutput(byte[] raw) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw))
                    .toString();
            return stripAnsi(text);
        } catch (Exception ignored) {
        }
        return stripAnsi(new String(raw, Charset.forName("cp866")));
    }

    private static String stripAnsi(String text) {
        return text.replaceAll("\u001B\\[[;\\d]*[A-Za-z]", "");
    }

    private static String shorten(String log) {
        String clean = log == null ? "" : log.trim();
        if (clean.isEmpty()) {
            return "yt-dlp не смог скачать ссылку";
        }
        int lineStart = clean.lastIndexOf("ERROR:");
        if (lineStart >= 0) {
            clean = clean.substring(lineStart + 6).trim();
        }
        int newLine = clean.indexOf('\n');
        if (newLine >= 0) {
            clean = clean.substring(0, newLine).trim();
        }
        clean = clean.replaceAll("[\\p{Cntrl}\\p{Cn}]", " ").replaceAll("\\s+", " ").trim();
        if (clean.length() > 32) {
            clean = clean.substring(0, 32) + "...";
        }
        return clean;
    }
}
