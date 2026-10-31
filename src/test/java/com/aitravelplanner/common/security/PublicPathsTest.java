package com.aitravelplanner.common.security;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

    /** Controller {@code /legal} thuộc TASK-003; ở đây chỉ kiểm guard không chặn ⇒ 404 envelope, không 401. */
    @Test
    void getLegal_isPublic() throws Exception {
        mvc.perform(get(ApiPaths.ACCOUNT_LEGAL))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));
    }

    @Test
    void postLegal_isNotPublic() throws Exception {
        mvc.perform(post(ApiPaths.ACCOUNT_LEGAL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
    }
}
