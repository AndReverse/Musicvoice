package com.alpha.musicvoice.client;

import com.alpha.musicvoice.VoicechatImpl;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import de.maxhenkel.voicechat.api.opus.OpusEncoderMode;
import de.maxhenkel.voicechat.voice.client.ClientManager;
import de.maxhenkel.voicechat.voice.client.ClientVoicechatConnection;
import de.maxhenkel.voicechat.voice.common.MicPacket;
import de.maxhenkel.voicechat.voice.common.NetworkMessage;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MusicInjector {

    public static final int FRAME = 960;

    private static final Logger LOGGER = LoggerFactory.getLogger("musicvoice");

    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "musicvoice-loader");
        thread.setDaemon(true);
        return thread;
    });

    private static volatile short[] pcm;
    private static volatile boolean playing;
    private static volatile boolean loading;
    private static volatile long generation;
    private static volatile Thread sender;

    private MusicInjector() {
    }

    public static boolean isPlaying() {
        return playing;
    }

    public static void load(String url) {
        String link = url == null ? "" : url.trim();
        if (!link.startsWith("http://") && !link.startsWith("https://")) {
            chat("Нужна ссылка вида http:// или https://", Formatting.RED);
            return;
        }
        stop();
        long gen = generation;
        loading = true;
        chat("Загружаю трек...", Formatting.GRAY);

        LOADER.submit(() -> {
            try {
                short[] decoded = MusicSource.fetch(link);
                if (gen != generation) {
                    return;
                }
                if (decoded.length < FRAME) {
                    loading = false;
                    chat("Трек пустой или слишком короткий", Formatting.RED);
                    return;
                }
                pcm = decoded;
                loading = false;
                playing = true;
                startSender(decoded);
                int seconds = decoded.length / 96000;
                chat("Играет " + seconds / 60 + ":" + String.format("%02d", seconds % 60)
                        + ". F5 — стоп", Formatting.GREEN);
            } catch (Throwable t) {
                if (gen != generation) {
                    return;
                }
                loading = false;
                playing = false;
                String reason = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                chat("Ошибка: " + reason, Formatting.RED);
            }
        });
    }

    public static synchronized void stop() {
        generation++;
        boolean wasPlaying = playing || loading;
        playing = false;
        loading = false;
        pcm = null;
        Thread thread = sender;
        sender = null;
        if (thread != null) {
            thread.interrupt();
        }
        if (wasPlaying) {
            chat("Музыка остановлена", Formatting.YELLOW);
        }
    }

    private static void startSender(short[] data) {
        Thread thread = new Thread(() -> {
            OpusEncoder encoder = null;
            SourceDataLine line = null;
            try {
                VoicechatApi api = VoicechatImpl.API;
                if (api == null) {
                    chat("Голосовой чат не инициализирован", Formatting.RED);
                    playing = false;
                    return;
                }
                encoder = api.createEncoder(OpusEncoderMode.AUDIO);
                line = openLine();

                int total = data.length / FRAME;
                int index = 0;
                long sequence = 0L;
                boolean warned = false;
                boolean loggedSend = false;
                byte[] bytes = new byte[FRAME * 2];

                while (playing && index < total) {
                    ClientVoicechatConnection connection = connection();
                    if (connection == null) {
                        if (!warned) {
                            warned = true;
                            LOGGER.warn("voicechat connection not ready");
                        }
                        Thread.sleep(20L);
                        continue;
                    }
                    warned = false;

                    short[] frame = new short[FRAME];
                    System.arraycopy(data, index * FRAME, frame, 0, FRAME);

                    for (int i = 0; i < FRAME; i++) {
                        short sample = frame[i];
                        bytes[i * 2] = (byte) sample;
                        bytes[i * 2 + 1] = (byte) (sample >> 8);
                    }

                    if (line != null) {
                        line.write(bytes, 0, bytes.length);
                    } else {
                        Thread.sleep(20L);
                    }

                    byte[] opus = encoder.encode(frame);
                    connection.sendToServer(new NetworkMessage(new MicPacket(opus, false, sequence++)));
                    if (!loggedSend) {
                        loggedSend = true;
                        LOGGER.info("music stream started");
                    }
                    index++;
                }
            } catch (InterruptedException ignored) {
            } catch (Throwable t) {
                LOGGER.warn("sender failed", t);
            } finally {
                if (encoder != null) {
                    try {
                        encoder.close();
                    } catch (Throwable ignored) {
                    }
                }
                if (line != null) {
                    try {
                        line.stop();
                        line.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (playing) {
                stop();
            }
        }, "musicvoice-sender");
        thread.setDaemon(true);
        sender = thread;
        thread.start();
    }

    private static SourceDataLine openLine() {
        try {
            AudioFormat format = new AudioFormat(48000f, 16, 1, true, false);
            SourceDataLine line = AudioSystem.getSourceDataLine(format);
            line.open(format, FRAME * 2 * 10);
            line.start();
            LOGGER.info("local audio device: {}", line.getLineInfo());
            return line;
        } catch (Throwable t) {
            LOGGER.warn("local audio unavailable", t);
            return null;
        }
    }

    private static ClientVoicechatConnection connection() {
        try {
            var client = ClientManager.getClient();
            if (client == null) {
                return null;
            }
            var connection = client.getConnection();
            if (connection == null || !connection.isInitialized()) {
                return null;
            }
            return connection;
        } catch (Throwable t) {
            return null;
        }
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
