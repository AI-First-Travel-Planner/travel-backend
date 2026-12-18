package com.aitravelplanner.account.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Dựng request cho các test của {@code /account/me}. */
final class AccountApiTestSupport {

    static final String CONSENT_OK = "{\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}";

    /** Token email tạo tài khoản phải có tên ({@code account-api.md} v1.2 §2.2, TASK-067). */
    static final String CONSENT_WITH_NAME =
            "{\"displayName\":\"Người Thử\",\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}";

    private AccountApiTestSupport() {
    }

    static MockHttpServletRequestBuilder postMe(String token, String key, String body) {
        MockHttpServletRequestBuilder b = post(ApiPaths.ACCOUNT_ME)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        return key == null ? b : b.header(IdempotencyInterceptor.HEADER, key);
    }

    static MockHttpServletRequestBuilder postMe(String token, String body) {
        return postMe(token, UUID.randomUUID().toString(), body);
    }

    static MockHttpServletRequestBuilder getMe(String token) {
        return get(ApiPaths.ACCOUNT_ME).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }
}
