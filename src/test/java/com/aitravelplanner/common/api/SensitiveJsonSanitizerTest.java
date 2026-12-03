package com.aitravelplanner.common.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** API-21: request/response trả cho client không lộ prompt, token, email, mật khẩu, toạ độ. */
class SensitiveJsonSanitizerTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void dropsSensitiveKeys_atAnyDepth_keepsTheRest() throws Exception {
        JsonNode in = mapper.readTree("""
                {"destinationId":"d1","interests":["BEACH"],"prompt":"system...","access_token":"t",
                 "user":{"Email":"a@b.c","displayName":"A","password":"x"},
                 "location":{"latitude":16.0,"longitude":108.2},
                 "items":[{"placeId":"p1","lat":1.0,"lng":2.0,"apiKey":"k"}]}
                """);
        JsonNode out = SensitiveJsonSanitizer.sanitize(in);
        assertThat(out.toString()).isEqualTo(
                "{\"destinationId\":\"d1\",\"interests\":[\"BEACH\"],\"user\":{\"displayName\":\"A\"},"
                        + "\"items\":[{\"placeId\":\"p1\"}]}");
        assertThat(in.has("prompt")).as("không sửa node gốc").isTrue();
    }

    @Test
    void nullAndScalars_passThrough() throws Exception {
        assertThat(SensitiveJsonSanitizer.sanitize(null)).isNull();
        assertThat(SensitiveJsonSanitizer.sanitize(mapper.readTree("[1,2]")).toString()).isEqualTo("[1,2]");
    }
}
