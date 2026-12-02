package com.hopper.server;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.hopper.HnswIndex;
import com.hopper.SearchResult;

//a named HNSW index plus the text for each vector,
//backed by snapshot files + a write-ahead log; synchronized so concurrent requests can't corrupt it
public class Collection {
    private final String name;
    private final HnswIndex index;
    private final List<String> texts; //texts.get(id) = text of vector id, or null
    private final Path snapshotFile;
    private final Path textFile;
    private final WriteAheadLog wal;

    private Collection(String name, HnswIndex index, List<String> texts, Path dataDir) throws IOException {
        this.name = name;
        this.index = index;
        this.texts = texts;
        this.snapshotFile = dataDir.resolve(name + ".hnsw");
        this.textFile = dataDir.resolve(name + ".text");
        this.wal = new WriteAheadLog(dataDir.resolve(name + ".wal"), index.getDimension());
    }

    //brand-new empty collection; saved right away so it exists on disk
    public static Collection create(String name, int dimension, Path dataDir) throws IOException {
        Collection collection = new Collection(name, new HnswIndex(dimension, 16, 200), new ArrayList<>(), dataDir);
        collection.save();
        return collection;
    }

    //existing collection: load the snapshots, then replay the log on top
    public static Collection open(String name, Path dataDir) throws IOException {
        HnswIndex index = HnswIndex.load(dataDir.resolve(name + ".hnsw"));
        List<String> texts = TextStore.load(dataDir.resolve(name + ".text"));
        Path walFile = dataDir.resolve(name + ".wal");

        //the index and the texts are separate files, so each catches up on its own:
        //an entry is applied only to the parts that don't have it yet
        for (WriteAheadLog.Entry entry : WriteAheadLog.readAll(walFile, index.getDimension())) {
            for (int i = 0; i < entry.vectors().size(); i++) {
                int id = entry.startId() + i;
                if (id > index.getSize() || id > texts.size()) {
                    throw new IOException("write-ahead log has a gap in " + walFile);
                }
                if (id == index.getSize()) {
                    index.add(entry.vectors().get(i));
                }
                if (id == texts.size()) {
                    texts.add(entry.texts().get(i));
                }
            }
        }
        if (texts.size() != index.getSize()) {
            throw new IOException("index has " + index.getSize() + " vectors but " + texts.size() + " texts: " + name);
        }

        Collection collection = new Collection(name, index, texts, dataDir);
        collection.save(); //fold replayed vectors into the snapshots, empty the log
        return collection;
    }

    //snapshots to disk, then empty the log (everything in it is now saved)
    public synchronized void save() throws IOException {
        index.save(snapshotFile);
        TextStore.save(texts, textFile);
        wal.clear();
    }

    public synchronized void close() throws IOException {
        wal.close();
    }

    //adds vectors without text
    public synchronized int[] addAll(List<float[]> vectors) {
        return addAll(vectors, null);
    }

    //adds a batch of vectors with optional texts; checks all first so it's all-or-nothing
    public synchronized int[] addAll(List<float[]> vectors, List<String> texts) {
        if (vectors == null || vectors.isEmpty()) {
            throw new IllegalArgumentException("vectors is required");
        }
        for (float[] vector : vectors) {
            if (vector == null || vector.length != index.getDimension()) {
                throw new IllegalArgumentException(
                    "expected dimension " + index.getDimension() + " for every vector");
            }
        }
        if (texts == null) {
            texts = Collections.nCopies(vectors.size(), null);
        } else if (texts.size() != vectors.size()) {
            throw new IllegalArgumentException(
                "got " + vectors.size() + " vectors but " + texts.size() + " texts");
        }

        try {
            wal.append(index.getSize(), vectors, texts); //write-ahead: log first, then change memory
        } catch (IOException e) {
            throw new UncheckedIOException("could not write the log", e);
        }
        int[] ids = new int[vectors.size()];
        for (int i = 0; i < vectors.size(); i++) {
            ids[i] = index.add(vectors.get(i));
            this.texts.add(texts.get(i));
        }
        return ids;
    }

    //k nearest neighbours of query, with their texts
    public synchronized List<Hit> search(float[] query, int k, int ef) {
        if (query == null) {
            throw new IllegalArgumentException("vector is required");
        }
        List<Hit> hits = new ArrayList<>();
        for (SearchResult result : index.search(query, k, ef)) {
            hits.add(new Hit(result.id(), result.distance(), texts.get(result.id())));
        }
        return hits;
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
