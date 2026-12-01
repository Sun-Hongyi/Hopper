package com.hopper.server;

import java.io.IOException;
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

    //on startup: load every saved collection
    @PostConstruct
    public void loadAll() throws IOException {
        Files.createDirectories(dataDir);
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dataDir, "*" + EXTENSION)) {
            for (Path file : files) {
                String fileName = file.getFileName().toString();
                String name = fileName.substring(0, fileName.length() - EXTENSION.length());
                collections.put(name, Collection.load(name, file));
            }
        }
        log.info("Loaded {} collection(s) from {}", collections.size(), dataDir.toAbsolutePath());
    }

    //on shutdown: save every collection
    @PreDestroy
    public void saveAll() throws IOException {
        Files.createDirectories(dataDir);
        for (Collection collection : collections.values()) {
            collection.save(fileFor(collection.getName()));
        }
        log.info("Saved {} collection(s) to {}", collections.size(), dataDir.toAbsolutePath());
    }

    //creates a new collection; checks the input, fails if the name is taken
    public Collection create(String name, int dimension) {
        if (name == null || !VALID_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("name must be 1-64 letters, digits, _ or -");
        }
        if (dimension <= 0) {
            throw new IllegalArgumentException("dimension must be positive: " + dimension);
        }
        Collection collection = new Collection(name, dimension);
        Collection existing = collections.putIfAbsent(name, collection);
        if (existing != null) {
            throw new IllegalStateException("collection already exists: " + name);
        }
        return collection;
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

    private Path fileFor(String name) {
        return dataDir.resolve(name + EXTENSION);
    }
}
