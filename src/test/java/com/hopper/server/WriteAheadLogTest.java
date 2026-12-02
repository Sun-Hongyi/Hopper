package com.hopper.server;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

//simulates crashes by reopening a collection without calling save() or close()
class WriteAheadLogTest {
    @TempDir
    Path dir;

    @Test
    void recoversVectorsAddedSinceTheLastSnapshot() throws Exception {
        List<float[]> vectors = randomVectors(200, 8, 1);
        Collection crashed = Collection.create("docs", 8, dir);
        crashed.addAll(vectors.subList(0, 120));
        crashed.addAll(vectors.subList(120, 200));
        //crash: no save(), no close()

        Collection recovered = Collection.open("docs", dir);
        assertEquals(200, recovered.getSize());

        //replaying the log must rebuild exactly the same graph as never crashing
        Path otherDir = Files.createDirectory(dir.resolve("never-crashed"));
        Collection neverCrashed = Collection.create("docs", 8, otherDir);
        neverCrashed.addAll(vectors.subList(0, 120));
        neverCrashed.addAll(vectors.subList(120, 200));
        for (float[] query : randomVectors(20, 8, 2)) {
            List<Hit> expected = neverCrashed.search(query, 10, 50);
            assertEquals(expected, recovered.search(query, 10, 50));
        }
    }

    @Test
    void ignoresAHalfWrittenEntryAtTheEnd() throws Exception {
        Collection crashed = Collection.create("docs", 3, dir);
        crashed.addAll(List.of(new float[] {1, 0, 0}, new float[] {0, 1, 0}));
        //crash in the middle of writing the next entry: header says 1 vector, but the floats are cut off
        Files.write(dir.resolve("docs.wal"), new byte[] {0, 0, 0, 2, 0, 0, 0, 1, 63, -128},
            StandardOpenOption.APPEND);

        Collection recovered = Collection.open("docs", dir);
        assertEquals(2, recovered.getSize());
        //still usable: the next id carries on from 2
        assertEquals(2, recovered.addAll(List.of(new float[] {0, 0, 1}))[0]);
    }

    @Test
    void doesNotAddVectorsTwiceAfterACrashMidSave() throws Exception {
        Collection crashed = Collection.create("docs", 3, dir);
        crashed.addAll(List.of(new float[] {1, 0, 0}, new float[] {0, 1, 0}, new float[] {0, 0, 1}));
        byte[] logBeforeSave = Files.readAllBytes(dir.resolve("docs.wal"));
        crashed.save();
        //crash after the snapshot was written but before the log was emptied
        Files.write(dir.resolve("docs.wal"), logBeforeSave);

        Collection recovered = Collection.open("docs", dir);
        assertEquals(3, recovered.getSize());
    }

    @Test
    void rejectedBatchIsNotLogged() throws Exception {
        Collection crashed = Collection.create("docs", 3, dir);
        crashed.addAll(List.of(new float[] {1, 0, 0}));
        assertThrows(IllegalArgumentException.class,
            () -> crashed.addAll(List.of(new float[] {1, 2, 3}, new float[] {1, 2})));

        Collection recovered = Collection.open("docs", dir);
        assertEquals(1, recovered.getSize());
    }

    @Test
    void textsComeBackAfterACrash() throws Exception {
        Collection crashed = Collection.create("docs", 3, dir);
        crashed.addAll(List.of(new float[] {1, 0, 0}, new float[] {0, 1, 0}), List.of("bread recipe", "café ☕"));
        crashed.addAll(List.of(new float[] {0, 0, 1})); //no text

        Collection recovered = Collection.open("docs", dir);
        List<Hit> hits = recovered.search(new float[] {0, 1, 0}, 3, 50);
        assertEquals(new Hit(1, 0f, "café ☕"), hits.get(0));
        assertEquals(3, recovered.getSize());
        assertEquals(null, recovered.search(new float[] {0, 0, 1}, 1, 50).get(0).text());
    }

    @Test
    void textsCatchUpIfTheCrashHitBetweenTheTwoSnapshots() throws Exception {
        Collection crashed = Collection.create("docs", 3, dir);
        byte[] textsBefore = Files.readAllBytes(dir.resolve("docs.text"));
        crashed.addAll(List.of(new float[] {1, 0, 0}, new float[] {0, 1, 0}), List.of("first", "second"));
        byte[] logBefore = Files.readAllBytes(dir.resolve("docs.wal"));
        crashed.save();
        //crash after the index snapshot but before the text snapshot and the log clear
        Files.write(dir.resolve("docs.text"), textsBefore);
        Files.write(dir.resolve("docs.wal"), logBefore);

        Collection recovered = Collection.open("docs", dir);
        assertEquals(2, recovered.getSize());
        assertEquals("second", recovered.search(new float[] {0, 1, 0}, 1, 50).get(0).text());
    }

    @Test
    void rejectsWrongNumberOfTexts() throws Exception {
        Collection collection = Collection.create("docs", 3, dir);
        assertThrows(IllegalArgumentException.class,
            () -> collection.addAll(List.of(new float[] {1, 0, 0}), List.of("a", "b")));
        assertEquals(0, collection.getSize());
    }

    private static List<float[]> randomVectors(int count, int dimension, long seed) {
        Random random = new Random(seed);
        List<float[]> vectors = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            float[] vector = new float[dimension];
            for (int j = 0; j < dimension; j++) {
                vector[j] = random.nextFloat();
            }
            vectors.add(vector);
        }
        return vectors;
    }
}
