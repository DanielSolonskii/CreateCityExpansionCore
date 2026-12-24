package com.example.examplemod.disc;

import java.io.IOException;
import java.nio.ByteBuffer;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.AudioStream;

/** Channel queues every non-null buffer into OpenAL and only handles IOException. */
public final class DiscStream implements AudioStream {
    private final AudioStream input;
    private boolean ended;

    public DiscStream(AudioStream input) {
        this.input = input;
    }

    @Override public AudioFormat getFormat() { return input.getFormat(); }

    @Override public ByteBuffer read(int bytes) throws IOException {
        if (ended) return null;
        try {
            ByteBuffer data = input.read(bytes);
            if (data != null && data.hasRemaining()) return data;
            ended = true;
            return null;
        } catch (IOException | RuntimeException error) {
            ended = true;
            throw new IOException("Cannot decode custom disc", error);
        }
    }

    @Override public void close() throws IOException {
        ended = true;
        try {
            input.close();
        } catch (RuntimeException error) {
            throw new IOException("Cannot close custom disc", error);
        }
    }
}
