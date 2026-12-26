package com.aitravelplanner.integrations.media;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** TASK-115 · ADR-E11 mục 2, 10 — Backend tải ảnh địa điểm lên kho bằng tham số đã ký. */
class CloudinaryUploadTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final CloudinaryMediaStorage storage = new CloudinaryMediaStorage(builder.build(),
            CloudinaryCredentials.parse("cloudinary://123:abcd@demo"),
            Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC));

    @Test
    void sendsSignedMultipart_returnsStoredSize() {
        server.expect(requestTo("https://api.cloudinary.com/v1_1/demo/image/upload"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.MULTIPART_FORM_DATA))
                .andExpect(content().string(allOf(containsString("name=\"signature\""),
                        containsString("name=\"api_key\""), containsString("afp-dev/places/x"),
                        containsString("name=\"file\"; filename="), containsString("BYTES"),
                        not(containsString("moderation")), not(containsString("abcd")))))
                .andRespond(withSuccess("""
                        {"public_id":"afp-dev/places/x","format":"jpg","bytes":5,"width":1920,"height":1280,
                         "created_at":"2026-12-26T00:00:00Z"}""", MediaType.APPLICATION_JSON));

        StoredImage image = storage.upload("afp-dev/places/x", "BYTES".getBytes(StandardCharsets.UTF_8));

        assertThat(image.width()).isEqualTo(1920);
        assertThat(image.height()).isEqualTo(1280);
        server.verify();
    }

    @Test
    void storeError_unavailable_withoutSecret() {
        server.expect(requestTo("https://api.cloudinary.com/v1_1/demo/image/upload"))
                .andRespond(withStatus(org.springframework.http.HttpStatus.UNAUTHORIZED));
        assertThatThrownBy(() -> storage.upload("afp-dev/places/x", new byte[]{1}))
                .isInstanceOf(MediaStoreUnavailableException.class).hasMessageContaining("401")
                .hasMessageNotContaining("abcd");
    }
}
