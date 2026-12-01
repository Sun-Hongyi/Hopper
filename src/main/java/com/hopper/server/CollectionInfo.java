package com.hopper.server;

//JSON returned for a collection: {"name":"docs","dimension":3,"size":0}
public record CollectionInfo(String name, int dimension, int size) {

    static CollectionInfo of(Collection collection) {
        return new CollectionInfo(collection.getName(), collection.getDimension(), collection.getSize());
    }
}
