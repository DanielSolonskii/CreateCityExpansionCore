package com.example.examplemod.disc;

import com.motvard.customdiscs.client.audio.PcmAudioStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;

public final class DiscStreamCheck {
    public static void main(String[] args) throws IOException {
        var format = new AudioFormat(44100, 16, 2, true, false);
        for (int length : new int[]{0, 1, 3, 4, 8, 77, 400}) {
            var raw = new ByteArrayInputStream(new byte[length]);
            var pcm = new AudioInputStream(raw, format, length / 4);
            try (var sound = new DiscStream(new PcmAudioStream(pcm))) {
                int bytes = 0;
                for (var buffer = sound.read(16); buffer != null; buffer = sound.read(16)) {
                    if (!buffer.isDirect() || !buffer.hasRemaining()) throw new AssertionError("Invalid OpenAL buffer");
                    bytes += buffer.remaining();
                }
                if (bytes != length / 4 * 2 || sound.read(16) != null) throw new AssertionError("Unexpected EOF");
            }
        }

        var broken = new AudioInputStream(InputStream.nullInputStream(), format, 1) {
            @Override public int read(byte[] out, int offset, int size) {
                throw new IllegalArgumentException("Invalid frame");
            }
        };
        try (var sound = new DiscStream(new PcmAudioStream(broken))) {
            try {
                sound.read(16);
                throw new AssertionError("Expected decoding failure");
            } catch (IOException expected) {
                if (!(expected.getCause() instanceof IllegalArgumentException)) throw expected;
            }
            if (sound.read(16) != null) throw new AssertionError("Retried failed stream");
        }
    }
}
