package com.hopper.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.hopper.embedding.Embedder;

import ai.onnxruntime.OrtException;
import jakarta.annotation.PreDestroy;

//shares one embedding model across the server; loads it on first use
//so the server (and CI) still runs when the model hasn't been downloaded
@Service
public class EmbeddingService {
    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);

    private final Path modelDir;
    private Embedder embedder; //null until first use

    public EmbeddingService(@Value("${hopper.model-dir:models/all-MiniLM-L6-v2}") String modelDir) {
        this.modelDir = Path.of(modelDir);
    }

    //text -> 384-number unit vector
    public float[] embed(String text) {
        try {
            return loadedEmbedder().embed(text);
        } catch (OrtException e) {
            throw new RuntimeException("embedding failed", e);
        }
    }

    //loads the model the first time; synchronized so two requests can't load it twice
    private synchronized Embedder loadedEmbedder() {
        if (embedder == null) {
            if (!Files.exists(modelDir.resolve("model.onnx")) || !Files.exists(modelDir.resolve("tokenizer.json"))) {
                throw new ModelUnavailableException("embedding model not found in " + modelDir.toAbsolutePath());
            }
            try {
                embedder = new Embedder(modelDir);
                log.info("Loaded embedding model from {}", modelDir.toAbsolutePath());
            } catch (IOException | OrtException e) {
                throw new ModelUnavailableException("could not load embedding model: " + e.getMessage());
            }
        }
        return embedder;
    }

    @PreDestroy
    public synchronized void close() throws OrtException {
        if (embedder != null) {
            embedder.close();
        }
    }

    //the model isn't available -> 503
    public static class ModelUnavailableException extends RuntimeException {
        public ModelUnavailableException(String message) {
            super(message);
        }
    }
}
