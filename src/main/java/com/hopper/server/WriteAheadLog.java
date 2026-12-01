package com.hopper.server;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

//append-only log of added vectors, so a crash can't lose them
//record layout: startId, count, then count * dimension floats
public class WriteAheadLog implements AutoCloseable {
    private final FileChannel channel;
    private final int dimension;

    public WriteAheadLog(Path file, int dimension) throws IOException {
        this.channel = FileChannel.open(file,
            StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
        this.dimension = dimension;
    }

    //writes one batch and forces it to disk before returning
    public void append(int startId, List<float[]> vectors) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(8 + vectors.size() * dimension * 4);
        buffer.putInt(startId);
        buffer.putInt(vectors.size());
        for (float[] vector : vectors) {
            for (float x : vector) {
                buffer.putFloat(x);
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
    public record Entry(int startId, List<float[]> vectors) {}

    //reads every complete batch; a half-written batch at the end (crash mid-write) is ignored
    public static List<Entry> readAll(Path file, int dimension) throws IOException {
        List<Entry> entries = new ArrayList<>();
        if (!Files.exists(file)) {
            return entries;
        }
        ByteBuffer buffer = ByteBuffer.wrap(Files.readAllBytes(file));
        while (buffer.remaining() >= 8) {
            int startId = buffer.getInt();
            int count = buffer.getInt();
            long bytes = (long) count * dimension * 4;
            if (count <= 0 || startId < 0 || bytes > buffer.remaining()) {
                break; //torn write at the end of the log
            }
            List<float[]> vectors = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                float[] vector = new float[dimension];
                for (int j = 0; j < dimension; j++) {
                    vector[j] = buffer.getFloat();
                }
                vectors.add(vector);
            }
            entries.add(new Entry(startId, vectors));
        }
        return entries;
    }
}
