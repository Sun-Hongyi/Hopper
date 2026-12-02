package com.hopper.demo;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

//loads the AG News test set (7,600 news articles) into a running Hopper server through the REST API
//usage: ./gradlew loadDemo   (the server must be running)
public class LoadNews {
    private static final String COLLECTION = "news";
    private static final int BATCH_SIZE = 64;

    //on a protected server, export HOPPER_WRITE_TOKEN before running loadDemo
    private static final String TOKEN = System.getenv("HOPPER_WRITE_TOKEN");

    public static void main(String[] args) throws Exception {
        Path file = Path.of(args.length > 0 ? args[0] : "data/ag_news_test.csv");
        String server = args.length > 1 ? args[1] : "http://localhost:8080";

        List<String> texts = readNews(file);
        System.out.printf("Read %,d articles from %s%n", texts.size(), file);

        HttpClient http = HttpClient.newHttpClient();
        HttpResponse<String> created = post(http, server + "/collections",
            "{\"name\":\"" + COLLECTION + "\",\"dimension\":384}");
        if (created.statusCode() == 409) {
            System.out.println("Collection '" + COLLECTION + "' already exists, so nothing was loaded.");
            System.out.println("To reload: stop the server, delete data/collections/" + COLLECTION + ".*, start it again.");
            return;
        }
        expect(created, 201);

        long start = System.nanoTime();
        for (int i = 0; i < texts.size(); i += BATCH_SIZE) {
            List<String> batch = texts.subList(i, Math.min(i + BATCH_SIZE, texts.size()));
            expect(post(http, server + "/collections/" + COLLECTION + "/documents",
                "{\"texts\":" + toJsonArray(batch) + "}"), 201);
            int done = i + batch.size();
            if ((i / BATCH_SIZE) % 16 == 15 || done == texts.size()) {
                System.out.printf("  %,d / %,d%n", done, texts.size());
            }
        }
        double seconds = (System.nanoTime() - start) / 1e9;
        System.out.printf("Loaded %,d articles in %.1f s (%.0f per second)%n",
            texts.size(), seconds, texts.size() / seconds);
    }

    //each line: "class","title","description" -> "title. description"
    static List<String> readNews(Path file) throws Exception {
        List<String> texts = new ArrayList<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.isBlank()) {
                continue;
            }
            List<String> fields = parseCsvLine(line);
            if (fields.size() < 3) {
                throw new IllegalArgumentException("bad line: " + line);
            }
            texts.add(clean(fields.get(1)) + ". " + clean(fields.get(2)));
        }
        return texts;
    }

    //splits one CSV line; handles "quoted, fields" and "" inside quotes
    static List<String> parseCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuotes) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    field.append('"'); //"" inside quotes is one "
                    i++;
                } else if (c == '"') {
                    inQuotes = false;
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == ',') {
                fields.add(field.toString());
                field.setLength(0);
            } else {
                field.append(c);
            }
        }
        fields.add(field.toString());
        return fields;
    }

    //fixes leftovers in the dataset: \ for line breaks, #39; for ', #36; for $, quot; for "
    static String clean(String text) {
        return text.replace("\\", " ")
            .replace("#39;", "'")
            .replace("#36;", "$")
            .replace("quot;", "\"")
            .replaceAll("\\s+", " ")
            .trim();
    }

    //["a","b"] with quotes, backslashes and control characters escaped
    static String toJsonArray(List<String> texts) {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < texts.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append('"');
            for (char c : texts.get(i).toCharArray()) {
                if (c == '"' || c == '\\') {
                    json.append('\\').append(c);
                } else if (c < 0x20) {
                    json.append(String.format("\\u%04x", (int) c));
                } else {
                    json.append(c);
                }
            }
            json.append('"');
        }
        return json.append(']').toString();
    }

    private static HttpResponse<String> post(HttpClient http, String url, String json) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json));
        if (TOKEN != null && !TOKEN.isEmpty()) {
            request.header("X-Api-Key", TOKEN);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void expect(HttpResponse<String> response, int status) {
        if (response.statusCode() != status) {
            throw new IllegalStateException("server returned " + response.statusCode() + ": " + response.body());
        }
    }
}
