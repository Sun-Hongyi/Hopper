package com.hopper;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class HnswPersistenceTest {

    private static float[] randomVector(Random rnd, int dim) {
        float[] v = new float[dim];
        for (int i = 0; i < dim; i++) {
            v[i] = rnd.nextFloat();
        }
        return v;
    }

    private static Path tempFile() throws IOException {
        Path file = Files.createTempFile("hopper", ".hnsw");
        file.toFile().deleteOnExit();
        return file;
    }

    // same graph: size, dimension, top layer and every node's links on every layer
    private static void assertSameGraph(HnswIndex expected, HnswIndex actual) {
        assertEquals(expected.getSize(), actual.getSize());
        assertEquals(expected.getDimension(), actual.getDimension());
        assertEquals(expected.getMaxLevel(), actual.getMaxLevel());
        for (int id = 0; id < expected.getSize(); id++) {
            for (int layer = 0; layer <= expected.getMaxLevel(); layer++) {
                int[] a = levelOrEmpty(expected, id, layer);
                int[] b = levelOrEmpty(actual, id, layer);
                assertArrayEquals(a, b, "node " + id + " layer " + layer);
            }
        }
    }

    private static int[] levelOrEmpty(HnswIndex index, int id, int layer) {
        try {
            return index.neighbours(id, layer);
        } catch (ArrayIndexOutOfBoundsException notOnThisLayer) {
            return new int[0];
        }
    }

    @Test
    void savedThenLoadedIndexGivesIdenticalResults() throws IOException {
        Random rnd = new Random(1);
        HnswIndex original = new HnswIndex(16, 16, 100);
        for (int i = 0; i < 2000; i++) {
            original.add(randomVector(rnd, 16));
        }
        Path file = tempFile();
        original.save(file);
        HnswIndex loaded = HnswIndex.load(file);

        assertSameGraph(original, loaded);
        for (int q = 0; q < 50; q++) {
            float[] query = randomVector(rnd, 16);
            for (int ef : new int[]{10, 50, 200}) {
                assertEquals(original.search(query, 10, ef), loaded.search(query, 10, ef), "query " + q + ", ef " + ef);
            }
        }
    }

    @Test
    void addingAfterLoadMatchesNeverHavingSaved() throws IOException {
        // A: build all 2000 in one go. B: build 1000, save, load, add the other 1000.
        // Because the random level generator is replayed on load, both graphs must be identical.
        Random rnd = new Random(2);
        float[][] data = new float[2000][];
        for (int i = 0; i < data.length; i++) {
            data[i] = randomVector(rnd, 8);
        }

        HnswIndex a = new HnswIndex(8, 8, 50);
        for (float[] v : data) {
            a.add(v);
        }

        HnswIndex half = new HnswIndex(8, 8, 50);
        for (int i = 0; i < 1000; i++) {
            half.add(data[i]);
        }
        Path file = tempFile();
        half.save(file);
        HnswIndex b = HnswIndex.load(file);
        for (int i = 1000; i < data.length; i++) {
            b.add(data[i]);
        }

        assertSameGraph(a, b);
    }

    @Test
    void emptyIndexRoundTrips() throws IOException {
        HnswIndex empty = new HnswIndex(4, 8, 50);
        Path file = tempFile();
        empty.save(file);
        HnswIndex loaded = HnswIndex.load(file);

        assertEquals(0, loaded.getSize());
        assertEquals(4, loaded.getDimension());
        assertTrue(loaded.search(new float[]{1, 2, 3, 4}, 5, 10).isEmpty());
        loaded.add(new float[]{1, 2, 3, 4});   // still usable after loading
        assertEquals(List.of(new SearchResult(0, 0f)), loaded.search(new float[]{1, 2, 3, 4}, 1, 10));
    }

    @Test
    void saveReplacesExistingFile() throws IOException {
        Path file = tempFile();
        HnswIndex small = new HnswIndex(2, 4, 20);
        small.add(new float[]{1, 1});
        small.save(file);

        HnswIndex bigger = new HnswIndex(2, 4, 20);
        for (int i = 0; i < 50; i++) {
            bigger.add(new float[]{i, i});
        }
        bigger.save(file);   // overwrite

        assertEquals(50, HnswIndex.load(file).getSize());
        assertFalse(Files.exists(file.resolveSibling(file.getFileName() + ".tmp")), "temp file left behind");
    }

    @Test
    void rejectsFileThatIsNotAnIndex() throws IOException {
        Path file = tempFile();
        Files.writeString(file, "definitely not an index");
        IOException e = assertThrows(IOException.class, () -> HnswIndex.load(file));
        assertTrue(e.getMessage().contains("not a Hopper index"), e.getMessage());
    }

    @Test
    void rejectsTruncatedFile() throws IOException {
        Random rnd = new Random(3);
        HnswIndex index = new HnswIndex(8, 8, 50);
        for (int i = 0; i < 200; i++) {
            index.add(randomVector(rnd, 8));
        }
        Path file = tempFile();
        index.save(file);
        byte[] bytes = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(bytes, bytes.length / 2));   // cut it in half

        assertThrows(IOException.class, () -> HnswIndex.load(file));
    }

    @Test
    void rejectsLinkPointingOutsideTheIndex() throws IOException {
        // hand-write a tiny file: 1 vector, whose layer-0 link points to id 7 (doesn't exist)
        Path file = tempFile();
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file))) {
            out.writeInt(0x484E5357);   // magic
            out.writeInt(1);            // version
            out.writeInt(2);            // dimension
            out.writeInt(4);            // m
            out.writeInt(20);           // efConstruction
            out.writeLong(42);          // seed
            out.writeInt(1);            // size
            out.writeInt(0);            // entry point
            out.writeInt(0);            // max level
            out.writeFloat(1f);
            out.writeFloat(2f);         // the vector
            out.writeInt(0);            // node 0: level 0
            out.writeInt(1);            // 1 link on layer 0
            out.writeInt(7);            // → id 7: invalid
        }
        IOException e = assertThrows(IOException.class, () -> HnswIndex.load(file));
        assertTrue(e.getMessage().contains("bad link"), e.getMessage());
    }
}
