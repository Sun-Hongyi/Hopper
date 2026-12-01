package com.hopper.server;

//starts the Hopper HTTP server

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class HopperServerApplication {
    public static void main(String[] args) {
        SpringApplication.run(HopperServerApplication.class, args);
    }
}
