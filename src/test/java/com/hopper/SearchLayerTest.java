package com.hopper;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class SearchLayerTest {
    private static HnswIndex chain() {
        HnswIndex index = new HnswIndex(1, 2, 10);
        for (int i = 0; i < 8; i++) index.addNode(new float[]{i}, 0);
        for (int i = 0; i < 7; i++) index.connect(i, i + 1, 0);
        return index;
    }
    @Test void walksAlongTheChainToTheClosestNode() {
        List<SearchResult> r = chain().searchLayer(new float[]{6.2f}, 0, 1, 0);
        assertEquals(1, r.size()); assertEquals(6, r.get(0).id());
    }
    @Test void returnsTheEfClosestSortedClosestFirst() {
        List<SearchResult> r = chain().searchLayer(new float[]{6.2f}, 0, 3, 0);
        assertEquals(List.of(6, 7, 5), r.stream().map(SearchResult::id).toList());
    }
    @Test void startingAtTheAnswerStillWorks() {
        List<SearchResult> r = chain().searchLayer(new float[]{3f}, 3, 1, 0);
        assertEquals(3, r.get(0).id()); assertEquals(0f, r.get(0).distance());
    }
    @Test void neverReturnsMoreThanEf() {
        List<SearchResult> r = chain().searchLayer(new float[]{4f}, 0, 3, 0);
        assertTrue(r.size() <= 3);
    }
    @Test void fullyConnectedGraphMatchesBruteForceExactly() {
        Random rnd = new Random(7); int n = 20, dim = 4;
        HnswIndex index = new HnswIndex(dim, 10, 10); BruteForceIndex brute = new BruteForceIndex(dim);
        for (int i = 0; i < n; i++) { float[] v = new float[dim]; for (int j = 0; j < dim; j++) v[j] = rnd.nextFloat(); index.addNode(v, 0); brute.add(v); }
        for (int a = 0; a < n; a++) for (int b = a + 1; b < n; b++) index.connect(a, b, 0);
        for (int q = 0; q < 10; q++) {
            float[] query = new float[dim]; for (int j = 0; j < dim; j++) query[j] = rnd.nextFloat();
            assertEquals(brute.search(query, 5).stream().map(SearchResult::distance).toList(),
                         index.searchLayer(query, 0, 5, 0).stream().map(SearchResult::distance).toList(), "query " + q);
        }
    }
}
