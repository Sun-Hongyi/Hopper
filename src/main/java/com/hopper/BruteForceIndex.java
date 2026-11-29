package com.hopper;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

public class BruteForceIndex {
    private final FlatVectors vectors;

    //FlatVectors store
    public BruteForceIndex(int dimension) {
        this.vectors = new FlatVectors(dimension, 1024);
    }

    //stores a vector, and returns ID
    public int add(float[] vector) {
        return vectors.add(vector);
    }

    //find the k closest vectors to the query by checking every vector
    public List<SearchResult> search(float[] query, int k) {
        if (query.length != vectors.getDimension()) {
            throw new IllegalArgumentException("Invalid query");
        }

        if (k <= 0) {
            throw new IllegalArgumentException("k must be positive: " + k);
        }

        //using a max heap, where the worst(biggest distance) of the current best k sits on the top
        PriorityQueue<SearchResult> heap = new PriorityQueue<>((a,b) -> Float.compare(b.distance(), a.distance()));

        for (int id = 0; id < vectors.getSize(); id++) {
            float d = Distance.l2Squared(query, vectors.get(id));
            if (heap.size() < k) {
                heap.add(new SearchResult(id, d));
            } else if (d < heap.peek().distance()) {
                heap.poll();
                heap.add(new SearchResult(id, d));
            }
        }

        List<SearchResult> results = new ArrayList<>(heap);
        results.sort((a,b) -> Float.compare(a.distance(), b.distance()));
        return results;
    }

    public int getSize() {
        return vectors.getSize();
    }

    public int getDimension() {
        return vectors.getDimension();
    }
}
