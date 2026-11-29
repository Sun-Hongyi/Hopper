package com.hopper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import org.junit.jupiter.api.Test;

class VecsReaderTest {

    private static final Path SIFT = Path.of("data/siftsmall");

    // ---------- tiny files we write ourselves: work without the dataset ----------

    @Test
    void readsFvecsWeWroteOurselves() throws IOException {
        Path file = Files.createTempFile("tiny", ".fvecs");
        ByteBuffer buf = ByteBuffer.allocate(2 * (4 + 3 * 4)).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(3).putFloat(1.5f).putFloat(2f).putFloat(-3f);   // vector 0
        buf.putInt(3).putFloat(4f).putFloat(5f).putFloat(6.25f);   // vector 1
        Files.write(file, buf.array());

        float[][] v = VecsReader.readFvecs(file);

        assertEquals(2, v.length);
        assertArrayEquals(new float[]{1.5f, 2f, -3f}, v[0]);
        assertArrayEquals(new float[]{4f, 5f, 6.25f}, v[1]);
    }

    @Test
    void readsIvecsWeWroteOurselves() throws IOException {
        Path file = Files.createTempFile("tiny", ".ivecs");
        ByteBuffer buf = ByteBuffer.allocate(2 * (4 + 2 * 4)).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(2).putInt(7).putInt(42);
        buf.putInt(2).putInt(0).putInt(999);
        Files.write(file, buf.array());

        int[][] v = VecsReader.readIvecs(file);

        assertArrayEquals(new int[]{7, 42}, v[0]);
        assertArrayEquals(new int[]{0, 999}, v[1]);
    }

    @Test
    void rejectsTruncatedFile() throws IOException {
        Path file = Files.createTempFile("broken", ".fvecs");
        ByteBuffer buf = ByteBuffer.allocate(4 + 2 * 4).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(3).putFloat(1f).putFloat(2f);   // says 3 values, only has 2
        Files.write(file, buf.array());

        assertThrows(IOException.class, () -> VecsReader.readFvecs(file));
    }

    // ---------- the real siftsmall dataset (skipped if data/ isn't downloaded) ----------

    @Test
    void siftsmallHasExpectedShape() throws IOException {
        assumeTrue(Files.exists(SIFT), "siftsmall not downloaded; skipping");

        float[][] base = VecsReader.readFvecs(SIFT.resolve("siftsmall_base.fvecs"));
        float[][] query = VecsReader.readFvecs(SIFT.resolve("siftsmall_query.fvecs"));
        int[][] truth = VecsReader.readIvecs(SIFT.resolve("siftsmall_groundtruth.ivecs"));

        assertEquals(10_000, base.length);
        assertEquals(128, base[0].length);
        assertEquals(100, query.length);
        assertEquals(100, truth.length);
        assertEquals(100, truth[0].length);   // 100 true neighbours per query
    }

    @Test
    void bruteForceMatchesSiftsmallGroundTruth() throws IOException {
        assumeTrue(Files.exists(SIFT), "siftsmall not downloaded; skipping");

        float[][] base = VecsReader.readFvecs(SIFT.resolve("siftsmall_base.fvecs"));
        float[][] query = VecsReader.readFvecs(SIFT.resolve("siftsmall_query.fvecs"));
        int[][] truth = VecsReader.readIvecs(SIFT.resolve("siftsmall_groundtruth.ivecs"));

        BruteForceIndex index = new BruteForceIndex(128);
        for (float[] v : base) {
            index.add(v);
        }

        int k = 10;
        for (int q = 0; q < query.length; q++) {
            List<SearchResult> results = index.search(query[q], k);
            for (int rank = 0; rank < k; rank++) {
                // compare distances, not ids: if two vectors are exactly equally far away,
                // they can legitimately appear in either order
                float expected = Distance.l2Squared(query[q], base[truth[q][rank]]);
                assertEquals(expected, results.get(rank).distance(), "query " + q + ", rank " + rank);
            }
        }
    }
}
