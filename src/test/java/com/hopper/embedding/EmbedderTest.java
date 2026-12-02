package com.hopper.embedding;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

//skipped automatically if the model hasn't been downloaded (e.g. in CI)
class EmbedderTest {
    private static final Path MODEL_DIR = Path.of("models/all-MiniLM-L6-v2");
    private static Embedder embedder;

    @BeforeAll
    static void loadModel() throws Exception {
        assumeTrue(Files.exists(MODEL_DIR.resolve("model.onnx")), "model not downloaded");
        embedder = new Embedder(MODEL_DIR);
    }

    @AfterAll
    static void closeModel() throws Exception {
        if (embedder != null) {
            embedder.close();
        }
    }

    @Test
    void producesUnitLengthVectorsOf384() throws Exception {
        float[] vector = embedder.embed("Hello world");
        assertEquals(Embedder.DIMENSION, vector.length);
        double sumOfSquares = 0;
        for (float x : vector) {
            sumOfSquares += x * x;
        }
        assertEquals(1.0, sumOfSquares, 1e-4);
    }

    @Test
    void similarMeaningsAreCloser() throws Exception {
        float[] bread = embedder.embed("How do I bake bread?");
        float[] recipe = embedder.embed("Recipe for homemade bread");
        float[] stocks = embedder.embed("The stock market fell today");
        assertTrue(cosine(bread, recipe) > cosine(bread, stocks) + 0.2,
            "bread/recipe=" + cosine(bread, recipe) + " bread/stocks=" + cosine(bread, stocks));
    }

    @Test
    void sameTextGivesSameVector() throws Exception {
        assertArrayEquals(embedder.embed("vector databases"), embedder.embed("vector databases"));
    }

    private static double cosine(float[] a, float[] b) {
        double dot = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
        }
        return dot; //vectors are unit length, so the dot product is the cosine
    }
}
