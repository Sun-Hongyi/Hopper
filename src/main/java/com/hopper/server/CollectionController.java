package com.hopper.server;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

//HTTP endpoints for creating and listing collections
@RestController
public class CollectionController {
    private final CollectionManager manager;

    //Spring passes in the shared CollectionManager
    public CollectionController(CollectionManager manager) {
        this.manager = manager;
    }

    //JSON body for creating a collection
    public record CreateCollectionRequest(String name, int dimension) {}

    //POST /collections {"name":"docs","dimension":3} -> 201 Created
    @PostMapping("/collections")
    @ResponseStatus(HttpStatus.CREATED)
    public CollectionInfo create(@RequestBody CreateCollectionRequest request) {
        Collection collection = manager.create(request.name(), request.dimension());
        return CollectionInfo.of(collection);
    }

    //GET /collections -> list of all collections
    @GetMapping("/collections")
    public List<CollectionInfo> list() {
        return manager.list().stream().map(CollectionInfo::of).toList();
    }

    //JSON body for adding vectors: {"vectors":[[1,2,3],[4,5,6]], "texts":["a","b"]} ("texts" optional)
    public record AddVectorsRequest(List<float[]> vectors, List<String> texts) {}

    //JSON response: {"ids":[0,1]}
    public record AddVectorsResponse(int[] ids) {}

    //GET /collections/docs -> info about one collection
    @GetMapping("/collections/{name}")
    public CollectionInfo get(@PathVariable String name) {
        return CollectionInfo.of(manager.get(name));
    }

    //POST /collections/docs/vectors -> adds vectors (and optional texts), returns their ids
    @PostMapping("/collections/{name}/vectors")
    @ResponseStatus(HttpStatus.CREATED)
    public AddVectorsResponse addVectors(@PathVariable String name, @RequestBody AddVectorsRequest request) {
        int[] ids = manager.get(name).addAll(request.vectors(), request.texts());
        return new AddVectorsResponse(ids);
    }

    //JSON body for search: {"vector":[1,0,0],"k":2} ("ef" optional)
    public record SearchRequest(float[] vector, int k, Integer ef) {}

    //JSON response: {"results":[{"id":0,"distance":0.0,"text":"..."}, ...]}
    public record SearchResponse(List<Hit> results) {}

    //POST /collections/docs/search -> the k nearest vectors, with their texts
    @PostMapping("/collections/{name}/search")
    public SearchResponse search(@PathVariable String name, @RequestBody SearchRequest request) {
        int ef = request.ef() != null ? request.ef() : Math.max(request.k(), 50);
        List<Hit> results = manager.get(name).search(request.vector(), request.k(), ef);
        return new SearchResponse(results);
    }
}
