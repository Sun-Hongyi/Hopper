package com.hopper;

import java.util.Arrays;

public class FlatVectors {
    //dimension of vectors stored in this
    private final int dimension;
    //the vectors stored in this
    private float[] data;
    //the amount of vectors stored in this
    private int size;

    //constructor
    public FlatVectors(int dimension, int initialCapacity) {
        if (dimension <= 0 || initialCapacity <= 0) {
            throw new IllegalArgumentException("Invalid dimension or initial capacity");
        }
        this.dimension = dimension;
        this.data = new float[dimension * initialCapacity];
        //size will automatically start at 0
    }

    //rebuild a store from raw data read off disk (used by HnswIndex.load); takes ownership of `data`, no copy
    static FlatVectors fromRaw(int dimension, float[] data, int size) {
        FlatVectors v = new FlatVectors(dimension, 1);
        v.data = data.length >= dimension ? data : new float[dimension]; //never zero-length, so doubling still works
        v.size = size;
        return v;
    }

    //add a vector
    public int add(float[] vector) {
        if (vector.length != dimension) {
            throw new IllegalArgumentException("Invalid vector dimension to be added");
        }
        //if the data array is max
        if ((size + 1) * dimension > data.length) {
            data = Arrays.copyOf(data, data.length * 2);
        }
        //write the vector into the array
        System.arraycopy(vector, 0, data, size * dimension, dimension);
        //return the new vector's id, then increase size
        return size++;
    }

    //get vector from a given id
    public float[] get(int id) {
        if (id < 0 || id >= size) {
            throw new IndexOutOfBoundsException("Invalid id: " + id + " (size " + size + ")");
        }
        //finds the first component of the vector of id required
        int start = id * dimension;
        //gives the vector with the id required
        return Arrays.copyOfRange(data, start, start + dimension);
    }

    public int getSize() {
        return size;
    }

    public int getDimension() {
        return dimension;
    }

    //the internal array itself, for fast no-copy reads inside the package (never modify it outside FlatVectors)
    float[] rawData() {
        return data;
    }
}
