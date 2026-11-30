package com.hopper;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class HnswIndexTest {

    private static float[] randomVector(Random rnd, int dim) {
        float[] v = new float[dim];
        for (int i = 0; i < dim; i++) {
            v[i] = rnd.nextFloat();
        }
        return v;
    }

    // average recall@k of HNSW against brute force over `queries` random queries
    private static double averageRecall(int n, int dim, int m, int efConstruction, int ef, int k, int queries) {
        Random rnd = new Random(1);
        HnswIndex hnsw = new HnswIndex(dim, m, efConstruction);
        BruteForceIndex brute = new BruteForceIndex(dim);
        for (int i = 0; i < n; i++) {
            float[] v = randomVector(rnd, dim);
            hnsw.add(v);
            brute.add(v);
        }
        double total = 0;
        for (int q = 0; q < queries; q++) {
            float[] query = randomVector(rnd, dim);
            int[] truth = brute.search(query, k).stream().mapToInt(SearchResult::id).toArray();
            total += Recall.atK(hnsw.search(query, k, ef), truth, k);
        }
        return total / queries;
    }

    @Test
    void emptyIndexReturnsNothing() {
        HnswIndex index = new HnswIndex(3, 8, 50);
        assertTrue(index.search(new float[]{1, 2, 3}, 5, 10).isEmpty());
    }

    @Test
    void singleVectorIsFound() {
        HnswIndex index = new HnswIndex(2, 8, 50);
        index.add(new float[]{1, 1});
        List<SearchResult> r = index.search(new float[]{0, 0}, 1, 10);
        assertEquals(List.of(new SearchResult(0, 2f)), r);
    }

    @Test
    void idsAreAssignedInOrder() {
        HnswIndex index = new HnswIndex(2, 8, 50);
        assertEquals(0, index.add(new float[]{0, 0}));
        assertEquals(1, index.add(new float[]{1, 1}));
        assertEquals(2, index.add(new float[]{2, 2}));
        assertEquals(3, index.getSize());
    }

    @Test
    void returnsAtMostKResultsSortedClosestFirst() {
        Random rnd = new Random(3);
        HnswIndex index = new HnswIndex(8, 8, 50);
        for (int i = 0; i < 300; i++) {
            index.add(randomVector(rnd, 8));
        }
        List<SearchResult> r = index.search(randomVector(rnd, 8), 10, 50);
        assertEquals(10, r.size());
        for (int i = 1; i < r.size(); i++) {
            assertTrue(r.get(i - 1).distance() <= r.get(i).distance());
        }
    }

    @Test
    void findsStoredVectorsExactly() {
        // searching for a vector that's in the index should return that vector first
        Random rnd = new Random(5);
        HnswIndex index = new HnswIndex(16, 16, 100);
        float[][] stored = new float[2000][];
        for (int i = 0; i < stored.length; i++) {
            stored[i] = randomVector(rnd, 16);
            index.add(stored[i]);
        }
        int found = 0;
        for (int i = 0; i < stored.length; i += 20) {   // 100 checks
            List<SearchResult> r = index.search(stored[i], 1, 50);
            if (r.get(0).id() == i) found++;
        }
        assertTrue(found >= 99, "found " + found + " of 100 stored vectors");
    }

    @Test
    void highRecallAgainstBruteForce() {
        double recall = averageRecall(5000, 16, 16, 100, 100, 10, 200);
        System.out.println("HNSW recall@10 (5000 x 16d, ef=100): " + recall);
        assertTrue(recall >= 0.95, "recall was " + recall);
    }

    @Test
    void biggerEfGivesBetterOrEqualRecall() {
        double low = averageRecall(5000, 16, 16, 100, 10, 10, 200);
        double high = averageRecall(5000, 16, 16, 100, 200, 10, 200);
        System.out.println("recall@10 ef=10: " + low + ", ef=200: " + high);
        assertTrue(high >= low, "ef=10 gave " + low + " but ef=200 gave " + high);
        assertTrue(high >= 0.98, "ef=200 recall was " + high);
    }

    @Test
    void buildsMultipleLayers() {
        Random rnd = new Random(9);
        HnswIndex index = new HnswIndex(4, 8, 50);
        for (int i = 0; i < 2000; i++) {
            index.add(randomVector(rnd, 4));
        }
        // with m = 8, about 1 in 8 nodes reach layer 1, so 2000 nodes should give several layers
        assertTrue(index.getMaxLevel() >= 2, "max level was " + index.getMaxLevel());
    }

    @Test
    void rejectsBadQueries() {
        HnswIndex index = new HnswIndex(3, 8, 50);
        index.add(new float[]{1, 2, 3});
        assertThrows(IllegalArgumentException.class, () -> index.search(new float[]{1, 2}, 1, 10));
        assertThrows(IllegalArgumentException.class, () -> index.search(new float[]{1, 2, 3}, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> new HnswIndex(3, 1, 50));
    }
}
