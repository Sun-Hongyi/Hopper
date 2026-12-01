package com.hopper.server;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

//holds every collection by name; loads them on startup, saves them on shutdown
@Service
public class CollectionManager {
    private static final Logger log = LoggerFactory.getLogger(CollectionManager.class);
    //names become filenames, so only allow safe characters (no "../")
    private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final String EXTENSION = ".hnsw";

    private final Map<String, Collection> collections = new ConcurrentHashMap<>();
    private final Path dataDir;

    //Spring passes in the hopper.data-dir setting (default data/collections)
    public CollectionManager(@Value("${hopper.data-dir:data/collections}") String dataDir) {
        this.dataDir = Path.of(dataDir);
    }

    //on startup: open every saved collection (snapshot + log replay)
    @PostConstruct
    public void loadAll() throws IOException {
        Files.createDirectories(dataDir);
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dataDir, "*" + EXTENSION)) {
            for (Path file : files) {
                String fileName = file.getFileName().toString();
                String name = fileName.substring(0, fileName.length() - EXTENSION.length());
                collections.put(name, Collection.open(name, dataDir));
            }
        }
        log.info("Loaded {} collection(s) from {}", collections.size(), dataDir.toAbsolutePath());
    }

    //on shutdown: snapshot every collection and close its log
    @PreDestroy
    public void saveAll() throws IOException {
        for (Collection collection : collections.values()) {
            collection.save();
            collection.close();
        }
        log.info("Saved {} collection(s) to {}", collections.size(), dataDir.toAbsolutePath());
    }

    //creates a new collection; synchronized so two creates can't race on the same files
    public synchronized Collection create(String name, int dimension) {
        if (name == null || !VALID_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("name must be 1-64 letters, digits, _ or -");
        }
        if (dimension <= 0) {
            throw new IllegalArgumentException("dimension must be positive: " + dimension);
        }
        if (collections.containsKey(name)) {
            throw new IllegalStateException("collection already exists: " + name);
        }
        try {
            Collection collection = Collection.create(name, dimension, dataDir);
            collections.put(name, collection);
            return collection;
        } catch (IOException e) {
            throw new UncheckedIOException("could not create collection files", e);
        }
    }

    //finds a collection, fails if it doesn't exist
    public Collection get(String name) {
        Collection collection = collections.get(name);
        if (collection == null) {
            throw new NoSuchElementException("no collection named: " + name);
        }
        return collection;
    }

    //all collections
    public List<Collection> list() {
        return List.copyOf(collections.values());
    }
}
