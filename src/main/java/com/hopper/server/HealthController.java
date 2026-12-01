package com.hopper.server;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

//checks if the server is alive
@RestController
public class HealthController {
    //GET /health -> {status: "ok"}
    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }
}
