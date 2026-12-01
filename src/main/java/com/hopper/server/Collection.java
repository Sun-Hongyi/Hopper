package com.hopper.server;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;

import com.hopper.HnswIndex;
import com.hopper.SearchResult;

//a named HNSW index backed by a snapshot file + write-ahead log
//synchronized so concurrent requests can't corrupt it
public class Collection {
    private final String name;
    private final HnswIndex index;
    private final Path snapshotFile;
    private final WriteAheadLog wal;

    private Collection(String name, HnswIndex index, Path dataDir) throws IOException {
        this.name = name;
        this.index = index;
        this.snapshotFile = dataDir.resolve(name + ".hnsw");
        this.wal = new WriteAheadLog(dataDir.resolve(name + ".wal"), index.getDimension());
    }

    //brand-new empty collection; saved right away so it exists on disk
    public static Collection create(String name, int dimension, Path dataDir) throws IOException {
        Collection collection = new Collection(name, new HnswIndex(dimension, 16, 200), dataDir);
        collection.save();
        return collection;
    }

    //existing collection: load the snapshot, then replay the log on top
    public static Collection open(String name, Path dataDir) throws IOException {
        HnswIndex index = HnswIndex.load(dataDir.resolve(name + ".hnsw"));
        Path walFile = dataDir.resolve(name + ".wal");
        for (WriteAheadLog.Entry entry : WriteAheadLog.readAll(walFile, index.getDimension())) {
            if (entry.startId() < index.getSize()) {
                continue; //already in the snapshot
            }
            if (entry.startId() > index.getSize()) {
                throw new IOException("write-ahead log has a gap in " + walFile);
            }
            for (float[] vector : entry.vectors()) {
                index.add(vector);
            }
        }
        Collection collection = new Collection(name, index, dataDir);
        collection.save(); //fold replayed vectors into the snapshot, empty the log
        return collection;
    }

    //snapshot to disk, then empty the log (everything in it is now in the snapshot)
    public synchronized void save() throws IOException {
        index.save(snapshotFile);
        wal.clear();
    }

    public synchronized void close() throws IOException {
        wal.close();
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
        try {
            wal.append(index.getSize(), vectors); //write-ahead: log first, then change memory
        } catch (IOException e) {
            throw new UncheckedIOException("could not write the log", e);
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
