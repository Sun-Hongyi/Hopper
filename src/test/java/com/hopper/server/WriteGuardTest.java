package com.hopper.server;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

//a server started with a write token: reads are open, writes need the X-Api-Key header
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "hopper.write-token=test-secret")
class WriteGuardTest {
    private static final Path DATA_DIR = createTempDir();

    @DynamicPropertySource
    static void useTempDataDir(DynamicPropertyRegistry registry) {
        registry.add("hopper.data-dir", DATA_DIR::toString);
    }

    @Value("${local.server.port}")
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void writeWithoutKeyIs401() throws Exception {
        assertEquals(401, post("/collections", "{\"name\":\"no_key\",\"dimension\":3}", null).statusCode());
    }

    @Test
    void writeWithWrongKeyIs401() throws Exception {
        assertEquals(401, post("/collections", "{\"name\":\"bad_key\",\"dimension\":3}", "guess").statusCode());
    }

    @Test
    void writeWithKeyWorksAndReadsStayOpen() throws Exception {
        assertEquals(201, post("/collections", "{\"name\":\"guarded\",\"dimension\":3}", "test-secret").statusCode());
        assertEquals(201, post("/collections/guarded/vectors", "{\"vectors\":[[1,0,0]]}", "test-secret").statusCode());

        //no key needed to read or search
        HttpRequest list = HttpRequest.newBuilder(url("/collections")).GET().build();
        assertEquals(200, http.send(list, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, post("/collections/guarded/search", "{\"vector\":[1,0,0],\"k\":1}", null).statusCode());
    }

    private HttpResponse<String> post(String path, String json, String key) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(url(path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json));
        if (key != null) {
            request.header("X-Api-Key", key);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI url(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static Path createTempDir() {
        try {
            return Files.createTempDirectory("hopper-guard-test");
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
}
