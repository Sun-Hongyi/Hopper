package com.hopper.server;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

//holds every collection by name; Spring creates one shared instance
@Service
public class CollectionManager {
    private final Map<String, Collection> collections = new ConcurrentHashMap<>();

    //creates a new collection; checks the input, fails if the name is taken
    public Collection create(String name, int dimension) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name is required");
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
}
