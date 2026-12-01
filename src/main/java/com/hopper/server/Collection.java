package com.hopper.server;

import java.util.List;

import com.hopper.HnswIndex;
import com.hopper.SearchResult;

//a named HNSW index; synchronized so concurrent requests can't corrupt it
public class Collection {
    private final String name;
    private final HnswIndex index;

    public Collection(String name, int dimension) {
        this.name = name;
        this.index = new HnswIndex(dimension, 16, 200);
    }

    //adds a vector, returns its id
    public synchronized int add(float[] vector) {
        return index.add(vector);
    }

    //k nearest neighbours of query
    public synchronized List<SearchResult> search(float[] query, int k, int ef) {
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
