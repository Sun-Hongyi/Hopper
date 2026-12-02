package com.hopper.server;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

//on a public server, only someone with the write token can change data; searching stays open
//no token configured (local development, tests) -> everything is open
@Component
public class WriteGuard implements HandlerInterceptor {
    private final byte[] token;

    public WriteGuard(@Value("${hopper.write-token:${HOPPER_WRITE_TOKEN:}}") String token) {
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }

    //runs before every controller method: true = carry on, false = blocked
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (token.length == 0 || !isWrite(request)) {
            return true;
        }
        String given = request.getHeader("X-Api-Key");
        //constant-time compare, so the response time doesn't leak how much of the key was right
        if (given != null && MessageDigest.isEqual(token, given.getBytes(StandardCharsets.UTF_8))) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"writes need a valid X-Api-Key header\"}");
        return false;
    }

    //anything that isn't a read is a write; search and query are POSTs but only read
    private static boolean isWrite(HttpServletRequest request) {
        String method = request.getMethod();
        if (method.equals("GET") || method.equals("HEAD") || method.equals("OPTIONS")) {
            return false;
        }
        String path = request.getRequestURI();
        return !(method.equals("POST") && (path.endsWith("/search") || path.endsWith("/query")));
    }
}
