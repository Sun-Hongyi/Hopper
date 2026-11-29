package com.hopper;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class BruteForceIndexTest {

    @Test
    void findsTheClosestVectors() {
        BruteForceIndex index = new BruteForceIndex(2);
        index.add(new float[]{6, 2});   // id 0, distance to [9,9] = 9 + 49 = 58
        index.add(new float[]{1, 1});   // id 1, distance 64 + 64 = 128
        index.add(new float[]{9, 8});   // id 2, distance 0 + 1 = 1
        index.add(new float[]{8, 7});   // id 3, distance 1 + 4 = 5

        List<SearchResult> results = index.search(new float[]{9, 9}, 2);

        assertEquals(List.of(new SearchResult(2, 1f), new SearchResult(3, 5f)), results);
    }

    @Test
    void resultsAreSortedClosestFirst() {
        BruteForceIndex index = new BruteForceIndex(1);
        index.add(new float[]{10});   // id 0
        index.add(new float[]{3});    // id 1
        index.add(new float[]{7});    // id 2
        index.add(new float[]{1});    // id 3

        List<SearchResult> results = index.search(new float[]{0}, 4);

        for (int i = 1; i < results.size(); i++) {
            assertTrue(results.get(i - 1).distance() <= results.get(i).distance());
        }
        assertEquals(3, results.get(0).id());   // [1] is closest to [0]
    }

    @Test
    void returnsEverythingWhenKIsBiggerThanSize() {
        BruteForceIndex index = new BruteForceIndex(2);
        index.add(new float[]{1, 1});
        index.add(new float[]{2, 2});

        assertEquals(2, index.search(new float[]{0, 0}, 10).size());
    }

    @Test
    void emptyIndexReturnsNothing() {
        BruteForceIndex index = new BruteForceIndex(2);
        assertTrue(index.search(new float[]{0, 0}, 5).isEmpty());
    }

    @Test
    void rejectsBadQueries() {
        BruteForceIndex index = new BruteForceIndex(3);
        index.add(new float[]{1, 2, 3});
        assertThrows(IllegalArgumentException.class, () -> index.search(new float[]{1, 2}, 1));     // wrong dimension
        assertThrows(IllegalArgumentException.class, () -> index.search(new float[]{1, 2, 3}, 0));  // k = 0
    }

    @Test
    void matchesSortingEverythingOnRandomData() {
        // compare the heap search with the slow-but-obvious way: compute every distance and sort them all
        Random rnd = new Random(42);
        int dim = 8, n = 500, k = 10;
        BruteForceIndex index = new BruteForceIndex(dim);
        float[][] all = new float[n][];
        for (int i = 0; i < n; i++) {
            all[i] = randomVector(rnd, dim);
            index.add(all[i]);
        }

        for (int q = 0; q < 20; q++) {
            float[] query = randomVector(rnd, dim);
            List<SearchResult> results = index.search(query, k);

            float[] sorted = new float[n];
            for (int i = 0; i < n; i++) {
                sorted[i] = Distance.l2Squared(query, all[i]);
            }
            Arrays.sort(sorted);

            assertEquals(k, results.size());
            for (int i = 0; i < k; i++) {
                assertEquals(sorted[i], results.get(i).distance(), "query " + q + ", rank " + i);
            }
        }
    }

    private static float[] randomVector(Random rnd, int dim) {
        float[] v = new float[dim];
        for (int i = 0; i < dim; i++) {
            v[i] = rnd.nextFloat();
        }
        return v;
    }
}
