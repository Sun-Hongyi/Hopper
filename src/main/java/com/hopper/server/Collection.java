package com.hopper.server;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import com.hopper.HnswIndex;
import com.hopper.SearchResult;

//a named HNSW index; synchronized so concurrent requests can't corrupt it
public class Collection {
    private final String name;
    private final HnswIndex index;

    public Collection(String name, int dimension) {
        this(name, new HnswIndex(dimension, 16, 200));
    }

    //used by load(): wraps an index that already exists
    private Collection(String name, HnswIndex index) {
        this.name = name;
        this.index = index;
    }

    //reads a collection from a snapshot file
    public static Collection load(String name, Path file) throws IOException {
        return new Collection(name, HnswIndex.load(file));
    }

    //writes a snapshot; synchronized so nobody adds mid-save
    public synchronized void save(Path file) throws IOException {
        index.save(file);
    }

    //adds a vector, returns its id
    public synchronized int add(float[] vector) {
        return index.add(vector);
    }

    //adds a batch of vectors; checks all first so it's all-or-nothing
    public synchronized int[] addAll(List<float[]> vectors) {
        if (vectors == null || vectors.isEmpty()) {
            throw new IllegalArgumentException("vectors is required");
        }
        for (float[] vector : vectors) {
            if (vector == null || vector.length != index.getDimension()) {
                throw new IllegalArgumentException(
                    "expected dimension " + index.getDimension() + " for every vector");
            }
        }
        int[] ids = new int[vectors.size()];
        for (int i = 0; i < vectors.size(); i++) {
            ids[i] = index.add(vectors.get(i));
        }
        return ids;
    }

    //k nearest neighbours of query
    public synchronized List<SearchResult> search(float[] query, int k, int ef) {
        if (query == null) {
            throw new IllegalArgumentException("vector is required");
        }
        return index.search(query, k, ef);
    }

    public String getName() {
        return name;
    }

    public int getDimension() {
        return index.getDimension();
    }

    public synchronized int getSize() {
        return index.getSize();
    }
}
