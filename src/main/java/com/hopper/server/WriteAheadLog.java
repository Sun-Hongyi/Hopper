package com.hopper.server;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

//append-only log of added vectors (and their texts), so a crash can't lose them
//record layout: startId, count, then per vector: dimension floats, text length (-1 = none), text bytes
public class WriteAheadLog implements AutoCloseable {
    private final FileChannel channel;
    private final int dimension;

    public WriteAheadLog(Path file, int dimension) throws IOException {
        this.channel = FileChannel.open(file,
            StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
        this.dimension = dimension;
    }

    //writes one batch and forces it to disk before returning
    public void append(int startId, List<float[]> vectors, List<String> texts) throws IOException {
        List<byte[]> encoded = new ArrayList<>();
        int size = 8;
        for (String text : texts) {
            byte[] bytes = text == null ? null : text.getBytes(StandardCharsets.UTF_8);
            encoded.add(bytes);
            size += dimension * 4 + 4 + (bytes == null ? 0 : bytes.length);
        }

        ByteBuffer buffer = ByteBuffer.allocate(size);
        buffer.putInt(startId);
        buffer.putInt(vectors.size());
        for (int i = 0; i < vectors.size(); i++) {
            for (float x : vectors.get(i)) {
                buffer.putFloat(x);
            }
            byte[] bytes = encoded.get(i);
            buffer.putInt(bytes == null ? -1 : bytes.length);
            if (bytes != null) {
                buffer.put(bytes);
            }
        }
        buffer.flip();
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
        channel.force(false);
    }

    //empties the log (called after a snapshot is saved)
    public void clear() throws IOException {
        channel.truncate(0);
        channel.force(false);
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }

    //one batch read back from the log
    public record Entry(int startId, List<float[]> vectors, List<String> texts) {}

    //reads every complete batch; a half-written batch at the end (crash mid-write) is ignored
    public static List<Entry> readAll(Path file, int dimension) throws IOException {
        List<Entry> entries = new ArrayList<>();
        if (!Files.exists(file)) {
            return entries;
        }
        ByteBuffer buffer = ByteBuffer.wrap(Files.readAllBytes(file));
        while (buffer.remaining() >= 8) {
            Entry entry = readEntry(buffer, dimension);
            if (entry == null) {
                break; //torn write at the end of the log
            }
            entries.add(entry);
        }
        return entries;
    }

    //reads one batch, or returns null if the bytes run out part-way through
    private static Entry readEntry(ByteBuffer buffer, int dimension) {
        int startId = buffer.getInt();
        int count = buffer.getInt();
        if (count <= 0 || startId < 0) {
            return null;
        }
        List<float[]> vectors = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            if (buffer.remaining() < dimension * 4 + 4) {
                return null;
            }
            float[] vector = new float[dimension];
            for (int j = 0; j < dimension; j++) {
                vector[j] = buffer.getFloat();
            }
            int length = buffer.getInt();
            if (length < -1 || length > buffer.remaining()) {
                return null;
            }
            String text = null;
            if (length >= 0) {
                byte[] bytes = new byte[length];
                buffer.get(bytes);
                text = new String(bytes, StandardCharsets.UTF_8);
            }
            vectors.add(vector);
            texts.add(text);
        }
        return new Entry(startId, vectors, texts);
    }
}
