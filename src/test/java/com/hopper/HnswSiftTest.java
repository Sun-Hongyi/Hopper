package com.hopper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import org.junit.jupiter.api.Test;

class HnswSiftTest {

    private static final Path SIFT = Path.of("data/siftsmall");

    @Test
    void hnswRecallOnSiftsmall() throws IOException {
        assumeTrue(Files.exists(SIFT), "siftsmall not downloaded; skipping");

        float[][] base = VecsReader.readFvecs(SIFT.resolve("siftsmall_base.fvecs"));
        float[][] query = VecsReader.readFvecs(SIFT.resolve("siftsmall_query.fvecs"));
        int[][] truth = VecsReader.readIvecs(SIFT.resolve("siftsmall_groundtruth.ivecs"));

        HnswIndex index = new HnswIndex(128, 16, 200);
        long buildStart = System.nanoTime();
        for (float[] v : base) {
            index.add(v);
        }
        long buildMs = (System.nanoTime() - buildStart) / 1_000_000;

        int k = 10;
        for (int ef : new int[]{10, 50, 100}) {
            double total = 0;
            long searchStart = System.nanoTime();
            for (int q = 0; q < query.length; q++) {
                total += Recall.atK(index.search(query[q], k, ef), truth[q], k);
            }
            long searchMs = (System.nanoTime() - searchStart) / 1_000_000;
            double recall = total / query.length;
            System.out.printf("siftsmall ef=%d: recall@10 = %.4f, %d queries in %d ms (build %d ms)%n",
                    ef, recall, query.length, searchMs, buildMs);
            if (ef == 100) {
                assertTrue(recall >= 0.95, "recall@10 at ef=100 was " + recall);
            }
        }
    }
}
