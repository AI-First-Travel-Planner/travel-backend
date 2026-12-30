package com.aitravelplanner.common.security;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-002 · đường dẫn công khai không bị guard chặn. */
@WebLayerTest
class PublicPathsTest {

    @Autowired
    MockMvc mvc;

    @Test
    void healthz_isPublic() throws Exception {
        int status = mvc.perform(get(ApiPaths.HEALTH)).andReturn().getResponse().getStatus();
        assertThat(status).isNotEqualTo(401);
    }

    @Test
    void openApiDocs_isPublic() throws Exception {
        int status = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getStatus();
        assertThat(status).isNotEqualTo(401);
    }

    /**
     * TASK-002 §10 chỉ yêu cầu "không phải 401" (lúc đó chưa có controller nên ra 404).
     * TASK-003 thêm controller ⇒ kiểm đúng điều TASK-002 yêu cầu, nội dung 200 do LegalControllerIT kiểm.
     */
    @Test
    void getLegal_isPublic() throws Exception {
        int status = mvc.perform(get(ApiPaths.ACCOUNT_LEGAL)).andReturn().getResponse().getStatus();
        assertThat(status).isNotEqualTo(401);
    }

    @Test
    void postLegal_isNotPublic() throws Exception {
        mvc.perform(post(ApiPaths.ACCOUNT_LEGAL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
    }

    /** Trang điều khoản và chính sách mở được trên trình duyệt, không cần token. */
    @Test
    void legalTermsPage_isPublicHtml() throws Exception {
        String body = mvc.perform(get(ApiPaths.LEGAL_PAGES + "/terms.html"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).contains("Điều khoản sử dụng");
    }

    @Test
    void legalPrivacyPage_isPublicHtml() throws Exception {
        String body = mvc.perform(get(ApiPaths.LEGAL_PAGES + "/privacy.html"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).contains("Chính sách quyền riêng tư");
    }

    /** TASK-207 TC-03 · trang chờ của link chia sẻ mở được khi chạy cả ứng dụng. */
    @Test
    void shareLinkPage_isPublicHtml() throws Exception {
        String body = mvc.perform(get("/s/abcDEF_-123"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).contains("intent://s/abcDEF_-123#Intent;scheme=travelconnect;");
    }
}
