package com.example.platform.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * OpenApiConfig — Swagger UI + OpenAPI 3.0 configuration.
 *
 * <p>Truy cập Swagger UI: http://localhost:8080/swagger-ui.html
 * <p>OpenAPI JSON: http://localhost:8080/v3/api-docs
 *
 * <p>Dùng cho:
 * <ul>
 *   <li>Giảng viên: test interactive từng endpoint</li>
 *   <li>Developer: API documentation tự động từ code</li>
 * </ul>
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Read-Heavy Content Delivery Platform API")
                        .version("1.0.0")
                        .description("""
                                Capstone Project: Thiết kế và Hiện thực một Read-Heavy Content Delivery Platform.
                                
                                ## Features
                                - **Content API**: CRUD + cache-aside + hot key protection
                                - **User API**: Profile CRUD + versioned cache
                                - **Feed API**: Cursor-based pagination + materialized view
                                - **CDN**: Signed URL + Cache-Control headers
                                
                                ## Cache Layers
                                - Redis cache-aside (task 3.1)
                                - TTL per data type (task 3.2)
                                - Hot key coalescing + fanout (task 4.1, 4.2)
                                - Stampede guard PER (task 4.3)
                                - Cache versioning (task 4.4)
                                
                                ## Response Headers
                                - `X-Cache: HIT | MISS` — Redis cache status
                                - `Cache-Control` — CDN/browser caching directives
                                - `ETag` — Conditional GET support
                                """)
                        .contact(new Contact()
                                .name("Capstone Student")
                                .email("student@example.com")))
                .servers(List.of(
                        new Server().url("http://localhost:8080").description("Local Docker")
                ));
    }
}
