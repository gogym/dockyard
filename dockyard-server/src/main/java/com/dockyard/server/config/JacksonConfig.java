package com.dockyard.server.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;

/**
 * JSON serialization config: handles exactly one thing - the boundary between Long values
 * and JavaScript number precision.
 * <p>
 * Business primary keys are snowflake IDs ({@code IdType.ASSIGN_ID}, 19 digits) while JS
 * Numbers only carry 53 bits of safe integer precision: {@code JSON.parse} turns
 * 1987654321012345678 into 1987654321012345600, and querying with that value back becomes
 * "task not found". This config quotes such values on the serialization side, replacing a
 * regex-based patch on the frontend (which missed array elements and mangled bodies like
 * "detail:1987654321012345678" into invalid JSON).
 * <p>
 * Only values outside the safe integer range get quoted, so small numeric fields
 * (durations, counters, auto-increment IDs) stay numbers and frontend arithmetic and
 * pagination semantics are untouched.
 * <p>
 * Deserialization needs no special handling: Jackson coerces numeric strings such as
 * "1987654321012345678" into Long for both request bodies and {@code @RequestParam}s.
 */
@Configuration
public class JacksonConfig {

    /**
     * Uses a customizer instead of overriding the ObjectMapper bean: Boot's default
     * JavaTimeModule and {@code spring.jackson.*} switches stay intact, we only append a module
     */
    @Bean
    public Jackson2ObjectMapperBuilderCustomizer safeLongCustomizer() {
        return builder -> {
            SimpleModule module = new SimpleModule("dockyard-safe-long");
            module.addSerializer(Long.class, SafeLongSerializer.INSTANCE);
            module.addSerializer(Long.TYPE, SafeLongSerializer.INSTANCE);
            builder.modulesToInstall(module);
        };
    }

    /** Serializes Long values beyond JS Number.MAX_SAFE_INTEGER as strings */
    static class SafeLongSerializer extends JsonSerializer<Object> {

        static final SafeLongSerializer INSTANCE = new SafeLongSerializer();

        /** 2^53-1: the largest integer JavaScript can represent exactly */
        private static final long MAX_SAFE_INTEGER = 9007199254740991L;

        @Override
        public void serialize(Object value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
            long raw = ((Number) value).longValue();
            if (raw >= -MAX_SAFE_INTEGER && raw <= MAX_SAFE_INTEGER) {
                gen.writeNumber(raw);
            } else {
                gen.writeString(Long.toString(raw));
            }
        }
    }
}
