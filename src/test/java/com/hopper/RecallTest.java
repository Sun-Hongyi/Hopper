package com.hopper;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class RecallTest {

    // helper: build a results list from ids (distance doesn't matter for recall)
    private static List<SearchResult> results(int... ids) {
        return Arrays.stream(ids).mapToObj(id -> new SearchResult(id, 0f)).toList();
    }

    @Test
    void allFoundIsOne() {
        assertEquals(1.0, Recall.atK(results(5, 12, 40), new int[]{5, 12, 40}, 3));
    }

    @Test
    void noneFoundIsZero() {
        assertEquals(0.0, Recall.atK(results(1, 2, 3), new int[]{5, 12, 40}, 3));
    }

    @Test
    void partialMatch() {
        // found 5 and 12 out of the true {5, 12, 40, 41}
        assertEquals(0.5, Recall.atK(results(5, 99, 12, 77), new int[]{5, 12, 40, 41}, 4));
    }

    @Test
    void orderDoesNotMatter() {
        assertEquals(1.0, Recall.atK(results(40, 5, 12), new int[]{5, 12, 40}, 3));
    }

    @Test
    void onlyFirstKTrueNeighboursCount() {
        // 99 is a true neighbour, but at rank 4, outside the true top 3
        assertEquals(2.0 / 3, Recall.atK(results(5, 12, 99), new int[]{5, 12, 40, 99}, 3), 1e-9);
    }

    @Test
    void onlyFirstKResultsCount() {
        // 40 is in the results, but at position 4, beyond k = 3
        assertEquals(2.0 / 3, Recall.atK(results(5, 12, 77, 40), new int[]{5, 12, 40}, 3), 1e-9);
    }

    @Test
    void fewerResultsThanK() {
        // only 2 results returned, both correct, but k = 10, so 2/10
        assertEquals(0.2, Recall.atK(results(5, 12), new int[]{5, 12, 40, 41, 42, 43, 44, 45, 46, 47}, 10), 1e-9);
    }

    @Test
    void rejectsBadK() {
        assertThrows(IllegalArgumentException.class, () -> Recall.atK(results(1), new int[]{1}, 0));   // k = 0
        assertThrows(IllegalArgumentException.class, () -> Recall.atK(results(1), new int[]{1}, 5));   // k > truth size
    }
}
