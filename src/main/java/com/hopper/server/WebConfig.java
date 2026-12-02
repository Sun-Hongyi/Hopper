package com.hopper.server;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

//registers WriteGuard so it runs before every request
@Configuration
public class WebConfig implements WebMvcConfigurer {
    private final WriteGuard writeGuard;

    public WebConfig(WriteGuard writeGuard) {
        this.writeGuard = writeGuard;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(writeGuard);
    }
}
