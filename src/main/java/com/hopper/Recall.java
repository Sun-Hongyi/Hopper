package com.hopper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class Recall {
    private Recall() {} //utility class

    //fraction of the true top-k neighbours that appear in the results (0.0 to 1.0)
    public static double atK(List<SearchResult> results, int[] trueNeighbours, int k) {
        if (k <= 0 || trueNeighbours.length < k) {
            throw new IllegalArgumentException("k must be between 1 and " + trueNeighbours.length + ", got " + k);
        }

        Set<Integer> truth = new HashSet<>();
        for (int i = 0; i < k; i++) {
            truth.add(trueNeighbours[i]);
        }

        int found = 0;
        for (int i = 0; i < Math.min(k, results.size()); i++) {
            if (truth.contains(results.get(i).id())) {
                found++;
            }
        }
        return (double) found / k;
    }
}
