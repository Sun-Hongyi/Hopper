package com.hopper;

public class Distance {
    private Distance() {
        //we never create distance as an object, the purpose of this class is to find the distance between two vectors
    }

    //find the euclidean distance squared
    //we do not need to square root, squared also tells us the relative distance just at a different scale
    //use floats to better fit SIFT1M
    public static float l2Squared(float[] a, float[] b) {
        //ensure vectors are the same dimensions
        if (a.length != b.length) {
            throw new IllegalArgumentException("dimension mismatch: " + a.length + " vs " + b.length);
        }
        float sum = 0;
        for (int i = 0; i < a.length; i++) {
            float d = a[i] - b[i];
            sum += d*d;
        }
        return sum;
    }
}
