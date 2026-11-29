package com.hopper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

// reads the .fvecs / .ivecs files used by SIFT and other ANN benchmark datasets
// format of every vector: [4-byte int: dimension][dimension values, 4 bytes each], little-endian
public final class VecsReader {
    private VecsReader() {}   // utility class: only static methods, never created

    // read every vector in an .fvecs file (float values)
    public static float[][] readFvecs(Path file) throws IOException {
        ByteBuffer buf = load(file);
        int dim = buf.getInt(0);                 // peek at the first dimension
        int count = countVectors(buf, dim, file);

        float[][] vectors = new float[count][];
        for (int i = 0; i < count; i++) {
            checkDimension(buf.getInt(), dim, i, file);   // read this vector's dimension marker
            float[] v = new float[dim];
            for (int j = 0; j < dim; j++) {
                v[j] = buf.getFloat();           // read 4 bytes as a float, move forward 4
            }
            vectors[i] = v;
        }
        return vectors;
    }

    // read every vector in an .ivecs file
    public static int[][] readIvecs(Path file) throws IOException {
        ByteBuffer buf = load(file);
        int dim = buf.getInt(0);
        int count = countVectors(buf, dim, file);

        int[][] vectors = new int[count][];
        for (int i = 0; i < count; i++) {
            checkDimension(buf.getInt(), dim, i, file);
            int[] v = new int[dim];
            for (int j = 0; j < dim; j++) {
                v[j] = buf.getInt();             // read 4 bytes as an int, move forward 4
            }
            vectors[i] = v;
        }
        return vectors;
    }

    // load the whole file into memory and set little-endian byte order
    private static ByteBuffer load(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        if (bytes.length < 4) {
            throw new IOException("file too small to be a vecs file: " + file);
        }
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    // each vector takes 4 bytes (dimension) + dim * 4 bytes (values)
    private static int countVectors(ByteBuffer buf, int dim, Path file) throws IOException {
        if (dim <= 0) {
            throw new IOException("invalid dimension " + dim + " in " + file);
        }
        int bytesPerVector = 4 + dim * 4;
        if (buf.capacity() % bytesPerVector != 0) {
            throw new IOException("file size " + buf.capacity() + " is not a multiple of "
                    + bytesPerVector + " bytes: " + file);
        }
        return buf.capacity() / bytesPerVector;
    }

    private static void checkDimension(int found, int expected, int index, Path file) throws IOException {
        if (found != expected) {
            throw new IOException("vector " + index + " has dimension " + found
                    + " but expected " + expected + " in " + file);
        }
    }
}
