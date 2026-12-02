package com.hopper.server;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

//starts the real server on a random port and calls it over HTTP, like curl
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HopperApiTest {
    //fresh empty folder so tests never touch data/collections
    private static final Path DATA_DIR = createTempDir();

    @DynamicPropertySource
    static void useTempDataDir(DynamicPropertyRegistry registry) {
        registry.add("hopper.data-dir", DATA_DIR::toString);
    }

    @Value("${local.server.port}")
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    // ── tests ───────────────────────────────────────────────────────

    @Test
    void healthIsOk() throws Exception {
        HttpResponse<String> response = get("/health");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"status\":\"ok\""));
    }

    @Test
    void createAddAndSearch() throws Exception {
        assertEquals(201, post("/collections", "{\"name\":\"search_test\",\"dimension\":3}").statusCode());

        HttpResponse<String> added = post("/collections/search_test/vectors",
            "{\"vectors\":[[1,0,0],[0,1,0],[0,0,1],[1,1,0]]}");
        assertEquals(201, added.statusCode());
        assertTrue(added.body().contains("[0,1,2,3]"));

        HttpResponse<String> found = post("/collections/search_test/search", "{\"vector\":[1,0.1,0],\"k\":2}");
        assertEquals(200, found.statusCode());
        //nearest is id 0, then id 3
        assertTrue(found.body().indexOf("\"id\":0") < found.body().indexOf("\"id\":3"));

        assertTrue(get("/collections/search_test").body().contains("\"size\":4"));
    }

    @Test
    void unknownCollectionIs404() throws Exception {
        assertEquals(404, get("/collections/does_not_exist").statusCode());
    }

    @Test
    void duplicateNameIs409() throws Exception {
        assertEquals(201, post("/collections", "{\"name\":\"dup_test\",\"dimension\":3}").statusCode());
        assertEquals(409, post("/collections", "{\"name\":\"dup_test\",\"dimension\":3}").statusCode());
    }

    @Test
    void wrongDimensionIs400AndAddsNothing() throws Exception {
        post("/collections", "{\"name\":\"dim_test\",\"dimension\":3}");
        //second vector is too short, so the whole batch must be rejected
        assertEquals(400, post("/collections/dim_test/vectors", "{\"vectors\":[[1,2,3],[1,2]]}").statusCode());
        assertTrue(get("/collections/dim_test").body().contains("\"size\":0"));
    }

    @Test
    void badSearchIs400() throws Exception {
        post("/collections", "{\"name\":\"k_test\",\"dimension\":3}");
        assertEquals(400, post("/collections/k_test/search", "{\"vector\":[1,0,0],\"k\":0}").statusCode());
        assertEquals(400, post("/collections/k_test/search", "{\"k\":2}").statusCode());
    }

    @Test
    void unsafeNameIs400() throws Exception {
        assertEquals(400, post("/collections", "{\"name\":\"../hack\",\"dimension\":3}").statusCode());
        assertEquals(400, post("/collections", "{\"name\":\"ok_name\",\"dimension\":0}").statusCode());
    }

    @Test
    void textNeedsA384DimensionCollection() throws Exception {
        post("/collections", "{\"name\":\"small_text\",\"dimension\":3}");
        assertEquals(400, post("/collections/small_text/documents", "{\"texts\":[\"hello\"]}").statusCode());
    }

    @Test
    void addsTextAndFindsItByMeaning() throws Exception {
        assumeTrue(Files.exists(Path.of("models/all-MiniLM-L6-v2/model.onnx")), "model not downloaded");
        post("/collections", "{\"name\":\"text_test\",\"dimension\":384}");

        HttpResponse<String> added = post("/collections/text_test/documents",
            "{\"texts\":[\"How to bake sourdough bread at home\","
                + "\"The stock market fell sharply today\","
                + "\"Tips for training a new puppy\"]}");
        assertEquals(201, added.statusCode());

        //no shared words with the bread text, only shared meaning
        HttpResponse<String> found = post("/collections/text_test/query", "{\"text\":\"homemade loaf recipe\",\"k\":1}");
        assertEquals(200, found.statusCode());
        assertTrue(found.body().contains("sourdough"), found.body());
    }

    // ── helpers: curl, but in Java ──────────────────────────────────

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(url(path)).GET().build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(url(path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json))
            .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI url(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static Path createTempDir() {
        try {
            return Files.createTempDirectory("hopper-test");
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
}
