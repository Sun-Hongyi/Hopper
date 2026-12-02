package com.hopper.demo;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class LoadNewsTest {
    @Test
    void parsesQuotedFieldsWithCommasAndQuotes() {
        assertEquals(List.of("4", "Hello, world", "She said \"hi\""),
            LoadNews.parseCsvLine("\"4\",\"Hello, world\",\"She said \"\"hi\"\"\""));
    }

    @Test
    void cleansDatasetLeftovers() {
        assertEquals("Wall Street's dwindling band paid $5",
            LoadNews.clean("Wall Street#39;s dwindling\\band paid #36;5"));
    }

    @Test
    void escapesJson() {
        assertEquals("[\"a \\\"b\\\"\",\"c\\\\d\",\"e\\u000af\"]",
            LoadNews.toJsonArray(List.of("a \"b\"", "c\\d", "e\nf")));
    }
}
