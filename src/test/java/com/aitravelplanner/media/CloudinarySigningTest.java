package com.aitravelplanner.media;

import com.aitravelplanner.integrations.media.CloudinaryCredentials;
import com.aitravelplanner.integrations.media.CloudinarySigning;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TASK-070 TC-14 · ADR-E11 mục 2, 5, 8: ký tham số tải lên (SHA-256 hex, sắp xếp tên, nối {@code &}, thêm secret; bỏ
 * {@code file}, {@code cloud_name}, {@code resource_type}, {@code api_key}) và ký URL xem (SHA-256, base64 an toàn
 * URL, 32 ký tự, không ký phần phiên bản). Giá trị kỳ vọng tính độc lập bằng {@code hashlib} của Python.
 */
class CloudinarySigningTest {

    @Test
    void signsUploadParameters() {
        assertThat(CloudinarySigning.signParams(Map.of("timestamp", "1315060510"), "abcd"))
                .isEqualTo("5652e549a70bdc03f73a633a23b7d3f3b067d72fff26dd15b25997f46fdf6439");

        Map<String, String> params = new LinkedHashMap<>();
        params.put("type", "authenticated");
        params.put("timestamp", "1799845200");
        params.put("public_id", "afp-dev/u1/m1");
        params.put("overwrite", "false");
        params.put("transformation", "c_limit,f_jpg,fl_force_strip,h_2048,w_2048");
        params.put("allowed_formats", "jpg,png,webp,heic,heif");
        params.put("api_key", "000000000000000");
        params.put("file", "ignored");
        params.put("signature", "ignored");
        assertThat(CloudinarySigning.signParams(params, "abcd"))
                .isEqualTo("4283b5f4f3aabe72e8c3d345999fbce7c7671a19087d91d8d9be9b3c3e2c43a9");
    }

    @Test
    void signsDeliveryUrl() {
        assertThat(CloudinarySigning.deliveryUrl("demo", "abcd", "c_fill,h_320,w_320", "afp-dev/u1/m1"))
                .isEqualTo("https://res.cloudinary.com/demo/image/authenticated/s--ur__aIZUOj4_NVsb9oZgXGrxAbVmK626--"
                        + "/c_fill,h_320,w_320/v1/afp-dev/u1/m1.jpg");
        assertThat(CloudinarySigning.deliveryUrl("demo", "abcd", null, "afp-dev/u1/m1"))
                .isEqualTo("https://res.cloudinary.com/demo/image/authenticated/s--8QHumHDrLsAEWXmmTZ-UGRQQI8mneEY3--"
                        + "/v1/afp-dev/u1/m1.jpg");
    }

    @Test
    void parsesCloudinaryUrl() {
        CloudinaryCredentials c = CloudinaryCredentials.parse("cloudinary://123456789012345:s3cr-et_X@my-cloud");
        assertThat(c.apiKey()).isEqualTo("123456789012345");
        assertThat(c.apiSecret()).isEqualTo("s3cr-et_X");
        assertThat(c.cloudName()).isEqualTo("my-cloud");
        assertThat(c.toString()).doesNotContain("s3cr-et_X");

        for (String bad : new String[]{"", "https://a:b@c", "cloudinary://onlykey@cloud", "cloudinary://a:b@"}) {
            assertThatThrownBy(() -> CloudinaryCredentials.parse(bad))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageNotContaining("b@");
        }
        assertThatThrownBy(() -> CloudinaryCredentials.parse(null)).isInstanceOf(IllegalStateException.class);
    }
}
