package com.example.platform.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * JacksonConfig — Cấu hình ObjectMapper cho JSON serialization toàn ứng dụng.
 *
 * <p>Tại sao cần custom ObjectMapper:
 * <ul>
 *   <li>JavaTimeModule: hỗ trợ Java 8+ date/time (OffsetDateTime → ISO-8601 string)</li>
 *   <li>Tắt WRITE_DATES_AS_TIMESTAMPS: "2024-01-01T00:00:00Z" thay vì [2024,1,1,0,0,0]</li>
 *   <li>Consistency: cùng 1 ObjectMapper dùng cho REST response + Redis serialization</li>
 * </ul>
 *
 * <p>Design: @Primary đảm bảo ObjectMapper này được inject ở mọi nơi cần,
 * kể cả Spring MVC message converters.
 */
@Configuration
public class JacksonConfig {

    @Bean
    @Primary
    public ObjectMapper objectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        // Đăng ký JavaTimeModule để serialize/deserialize OffsetDateTime, LocalDate, etc.
        mapper.registerModule(new JavaTimeModule());
        // ISO-8601 string thay vì numeric timestamp — dễ đọc, cross-language compatible
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return mapper;
    }
}
