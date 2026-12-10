package com.alpha.musicvoice;

import de.maxhenkel.voicechat.api.mp3.Mp3Decoder;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;

public final class AudioLoader {

    private static final int TARGET_RATE = 48000;
    private static final float VOLUME = 0.55f;
    private static final int MAX_BYTES = 8 * 1024 * 1024;

    private AudioLoader() {
    }

    public static short[] load(String url) throws Exception {
        byte[] data = download(url);
        short[] pcm = tryDecode(data);
        if (pcm == null) {
            throw new IllegalStateException("формат не поддерживается (нужен mp3, m4a или wav)");
        }
        return pcm;
    }

    public static short[] loadBytes(byte[] data) {
        return tryDecode(data);
    }

    public static byte[] downloadBytes(String url) throws Exception {
        return download(url);
    }

    private static byte[] download(String url) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(15))
                .build();

        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .timeout(Duration.ofSeconds(90))
                .GET()
                .build();

        HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("сервер вернул код " + response.statusCode());
        }
        byte[] body = response.body();
        if (body == null || body.length == 0) {
            throw new IllegalStateException("файл пустой");
        }
        if (body.length > MAX_BYTES) {
            throw new IllegalStateException("файл слишком большой");
        }
        return body;
    }

    private static short[] tryDecode(byte[] data) {
        boolean looksMp3 = data.length > 3 && data[0] == 'I' && data[1] == 'D' && data[2] == '3';
        boolean looksWav = data.length > 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F';
        boolean looksMp4 = data.length > 12
                && data[4] == 'f' && data[5] == 't' && data[6] == 'y' && data[7] == 'p';

        if (looksWav || looksMp4) {
            short[] direct = decodeWav(data);
            if (direct != null) {
                return direct;
            }
        }
        if (looksMp3 || (!looksWav && !looksMp4)) {
            short[] mp3 = decodeMp3(data);
            if (mp3 != null) {
                return mp3;
            }
        }
        return decodeWav(data);
    }

    private static short[] decodeMp3(byte[] data) {
        var api = VoicechatImpl.API;
        if (api == null) {
            return null;
        }
        try {
            Mp3Decoder decoder = api.createMp3Decoder(new ByteArrayInputStream(data));
            if (decoder == null) {
                return null;
            }
            short[] samples = decoder.decode();
            AudioFormat format = decoder.getAudioFormat();
            if (samples == null || samples.length == 0 || format == null) {
                return null;
            }
            int channels = Math.max(1, format.getChannels());
            int rate = Math.round(format.getSampleRate());
            return toMono48(samples, channels, rate);
        } catch (Throwable t) {
            return null;
        }
    }

    private static short[] decodeWav(byte[] data) {
        AudioInputStream raw = openStream(data);
        if (raw == null) {
            return null;
        }
        try (AudioInputStream in = raw) {
            AudioFormat target = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, TARGET_RATE, 16, 1, 2, TARGET_RATE, false);
            try (AudioInputStream converted = AudioSystem.getAudioInputStream(target, in)) {
                byte[] bytes = converted.readAllBytes();
                short[] out = new short[bytes.length / 2];
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out);
                for (int i = 0; i < out.length; i++) {
                    out[i] = (short) (out[i] * VOLUME);
                }
                return out;
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private static AudioInputStream openStream(byte[] data) {
        try {
            return AudioSystem.getAudioInputStream(new ByteArrayInputStream(data));
        } catch (Throwable ignored) {
        }
        try {
            var reader = new net.sourceforge.jaad.spi.javasound.AACAudioFileReader();
            return reader.getAudioInputStream(new ByteArrayInputStream(data));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static short[] toMono48(short[] src, int channels, int rate) {
        int frames = src.length / channels;
        if (frames <= 0) {
            return new short[0];
        }
        double ratio = (double) rate / TARGET_RATE;
        int outLength = Math.max(0, (int) Math.floor(frames / ratio) - 1);
        short[] out = new short[outLength];
        for (int i = 0; i < outLength; i++) {
            double pos = i * ratio;
            int i0 = (int) pos;
            int i1 = Math.min(i0 + 1, frames - 1);
            double frac = pos - i0;
            float a = frameSample(src, i0, channels);
            float b = frameSample(src, i1, channels);
            float value = (float) (a + (b - a) * frac) * VOLUME;
            if (value > 32767f) {
                value = 32767f;
            } else if (value < -32768f) {
                value = -32768f;
            }
            out[i] = (short) value;
        }
        return out;
    }

    private static float frameSample(short[] src, int frame, int channels) {
        int base = frame * channels;
        if (channels == 1) {
            return src[base];
        }
        int sum = 0;
        for (int c = 0; c < channels; c++) {
            sum += src[base + c];
        }
        return (float) sum / channels;
    }
}
