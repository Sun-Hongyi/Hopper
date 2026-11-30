package com.hopper;

public final class Distance {
    private Distance() {}

    //squared Euclidean distance between two vectors; no sqrt: same ordering, faster
    public static float l2Squared(float[] a, float[] b) {
        if (a.length != b.length) {
            throw new IllegalArgumentException("dimension mismatch: " + a.length + " vs " + b.length);
        }
        float sum = 0;
        for (int i = 0; i < a.length; i++) {
            float d = a[i] - b[i];
            sum += d * d;
        }
        return sum;
    }

    //squared L2 between `query` and the vector stored at `offset` inside a flat array
    static float l2Squared(float[] query, float[] data, int offset) {
        float sum = 0;
        for (int i = 0; i < query.length; i++) {
            float d = query[i] - data[offset + i];
            sum += d * d;
        }
        return sum;
    }

    //squared L2 between two vectors stored in the same flat array
    static float l2Squared(float[] data, int offsetA, int offsetB, int dimension) {
        float sum = 0;
        for (int i = 0; i < dimension; i++) {
            float d = data[offsetA + i] - data[offsetB + i];
            sum += d * d;
        }
        return sum;
    }
}
