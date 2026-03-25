package com.example.platform.config;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

/**
 * RedisConfig — Cấu hình RedisTemplate cho application-level cache.
 *
 * <p>Tại sao cần custom config thay vì dùng auto-configured RedisTemplate:
 * <ul>
 *   <li>Default RedisTemplate dùng JDK serialization → binary, không human-readable,
 *       khó debug khi inspect Redis data bằng redis-cli</li>
 *   <li>JSON serialization (Jackson) → readable, cross-language compatible,
 *       dễ debug: redis-cli GET content:123 → thấy JSON</li>
 *   <li>StringRedisSerializer cho key → key trong Redis là plain string, không có prefix lạ</li>
 * </ul>
 *
 * <p>Best practice: Key = String (readable), Value = JSON (debuggable).
 * Tránh dùng JDK serialization trong production — coupling với Java class version,
 * thay đổi class → cache data cũ không deserialize được → cache poisoning.
 */
@Configuration
public class RedisConfig {

    /**
     * Custom RedisTemplate với JSON serialization.
     *
     * <p>Key serializer: StringRedisSerializer — key luôn là plain string
     * <p>Value serializer: GenericJackson2JsonRedisSerializer — value là JSON
     * <p>Hash key/value: cùng strategy cho consistency
     *
     * @param connectionFactory Spring auto-configured từ application.yml
     * @return RedisTemplate sẵn sàng dùng trong CacheService (task 3.1)
     */
    @Bean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory connectionFactory) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);

        // Key serializer: plain string → redis-cli thấy "content:123" thay vì binary
        StringRedisSerializer stringSerializer = new StringRedisSerializer();
        template.setKeySerializer(stringSerializer);
        template.setHashKeySerializer(stringSerializer);

        // Value serializer: JSON → human-readable, cross-language compatible
        // ObjectMapper cấu hình hỗ trợ Java 8 date/time (OffsetDateTime, etc.)
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        objectMapper.setVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.ANY);
        objectMapper.activateDefaultTyping(
                objectMapper.getPolymorphicTypeValidator(),
                ObjectMapper.DefaultTyping.NON_FINAL
        );

        GenericJackson2JsonRedisSerializer jsonSerializer =
                new GenericJackson2JsonRedisSerializer(objectMapper);
        template.setValueSerializer(jsonSerializer);
        template.setHashValueSerializer(jsonSerializer);

        template.afterPropertiesSet();
        return template;
    }
}
