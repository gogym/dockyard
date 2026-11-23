package com.dockyard.server.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Long serialization boundary tests: snowflake IDs get quoted, small values within the safe range
 * stay numbers, string IDs deserialize back to Long
 */
class JacksonConfigTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        Jackson2ObjectMapperBuilder builder = new Jackson2ObjectMapperBuilder();
        new JacksonConfig().safeLongCustomizer().customize(builder);
        objectMapper = builder.build();
    }

    @Test
    void snowflakeIdShouldSerializeAsString() throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", 1987654321012345678L);

        assertEquals("{\"id\":\"1987654321012345678\"}", objectMapper.writeValueAsString(payload),
                "a Long beyond the JS safe-integer range must be quoted, or the browser's JSON.parse will drop the trailing digits");
    }

    @Test
    void safeRangeValuesShouldStayNumbers() throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("total", 12L);
        payload.put("costMs", 9007199254740991L);
        payload.put("over", 9007199254740992L);

        assertEquals("{\"total\":12,\"costMs\":9007199254740991,\"over\":\"9007199254740992\"}",
                objectMapper.writeValueAsString(payload), "the boundary value 2^53-1 still counts as safe; only one larger becomes a string");
    }

    @Test
    void arrayElementShouldNotBeMissed() throws Exception {
        // The old front-end regex only matched "key":number and would miss IDs inside arrays;
        // quoting on the serialize side has no such blind spot
        Map<String, Object> payload = Map.of("ids", List.of(1987654321012345678L, 42L));

        String json = objectMapper.writeValueAsString(payload);
        assertEquals("[\"1987654321012345678\",42]", json.substring(json.indexOf('['), json.indexOf(']') + 1));
    }

    @Test
    void quotedIdShouldDeserializeBackToLong() throws Exception {
        Payload parsed = objectMapper.readValue("{\"id\":\"1987654321012345678\"}", Payload.class);

        assertEquals(Long.valueOf(1987654321012345678L), parsed.id, "a string ID echoed back by the front end must read back into a Long");
    }

    /** Minimal form of a request body carrying an ID (public field, avoiding the parameter-names module) */
    static class Payload {
        public Long id;
    }
}
