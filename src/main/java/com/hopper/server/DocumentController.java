package com.hopper.server;

import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.hopper.embedding.Embedder;
import com.hopper.server.CollectionController.AddVectorsResponse;
import com.hopper.server.CollectionController.SearchResponse;

//text endpoints: send plain text, Hopper embeds it and stores or searches it
@RestController
public class DocumentController {
    private final CollectionManager manager;
    private final EmbeddingService embeddings;

    //Spring passes in both shared services
    public DocumentController(CollectionManager manager, EmbeddingService embeddings) {
        this.manager = manager;
        this.embeddings = embeddings;
    }

    //JSON body: {"texts":["How to bake bread","Stock market news"]}
    public record AddDocumentsRequest(List<String> texts) {}

    //POST /collections/docs/documents -> embeds each text, stores vector + text
    @PostMapping("/collections/{name}/documents")
    @ResponseStatus(HttpStatus.CREATED)
    public AddVectorsResponse addDocuments(@PathVariable String name, @RequestBody AddDocumentsRequest request) {
        Collection collection = textCollection(name);
        if (request.texts() == null || request.texts().isEmpty()) {
            throw new IllegalArgumentException("texts is required");
        }
        //embed first (slow part), outside the collection's lock
        List<float[]> vectors = new ArrayList<>();
        for (String text : request.texts()) {
            if (text == null || text.isBlank()) {
                throw new IllegalArgumentException("texts must not be blank");
            }
            vectors.add(embeddings.embed(text));
        }
        return new AddVectorsResponse(collection.addAll(vectors, request.texts()));
    }

    //JSON body: {"text":"homemade bread recipe","k":3} ("ef" optional)
    public record QueryRequest(String text, int k, Integer ef) {}

    //POST /collections/docs/query -> the k stored texts closest in meaning
    @PostMapping("/collections/{name}/query")
    public SearchResponse query(@PathVariable String name, @RequestBody QueryRequest request) {
        Collection collection = textCollection(name);
        if (request.text() == null || request.text().isBlank()) {
            throw new IllegalArgumentException("text is required");
        }
        if (request.k() <= 0) {
            throw new IllegalArgumentException("k must be positive: " + request.k());
        }
        int ef = request.ef() != null ? request.ef() : Math.max(request.k(), 50);
        return new SearchResponse(collection.search(embeddings.embed(request.text()), request.k(), ef));
    }

    //text only makes sense in a collection with the model's dimension (384)
    private Collection textCollection(String name) {
        Collection collection = manager.get(name);
        if (collection.getDimension() != Embedder.DIMENSION) {
            throw new IllegalArgumentException("collection " + name + " has dimension " + collection.getDimension()
                + ", but text needs dimension " + Embedder.DIMENSION);
        }
        return collection;
    }
}
