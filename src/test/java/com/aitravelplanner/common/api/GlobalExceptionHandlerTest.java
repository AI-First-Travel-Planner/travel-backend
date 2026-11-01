package com.aitravelplanner.common.api;

import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.support.WebLayerTest;
import com.aitravelplanner.support.WhoAmITestController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-002 · FR-T002-1, FR-T002-2 · envelope lỗi cho mọi loại exception. */
@WebLayerTest
class GlobalExceptionHandlerTest {

    private static final String AUTH = "Bearer " + MockIdentityProvider.TOKEN_USER_A;

    @Autowired
    MockMvc mvc;

    @Test
    void malformedJson_returns400BadRequest() throws Exception {
        mvc.perform(post(WhoAmITestController.BASE + "/echo").header(HttpHeaders.AUTHORIZATION, AUTH)
                        .contentType(MediaType.APPLICATION_JSON).content("{ not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
    }

    @Test
    void beanValidationFailure_returns422WithFieldPaths() throws Exception {
        mvc.perform(post(WhoAmITestController.BASE + "/echo").header(HttpHeaders.AUTHORIZATION, AUTH)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"a\",\"inner\":{\"value\":\"\"}}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("inner.value"))
                .andExpect(jsonPath("$.error.details.correlationId").isNotEmpty());
    }

    @Test
    void validBody_isWrappedInSuccessEnvelope() throws Exception {
        mvc.perform(post(WhoAmITestController.BASE + "/echo").header(HttpHeaders.AUTHORIZATION, AUTH)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"a\",\"inner\":{\"value\":\"b\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.inner.value").value("b"))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    @Test
    void unexpectedException_returns500WithoutInternals() throws Exception {
        String body = mvc.perform(get(WhoAmITestController.BASE + "/boom").header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("COMMON_INTERNAL_ERROR"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body)
                .doesNotContain("secret-internal-detail")
                .doesNotContain("IllegalStateException")
                .doesNotContain("at com.");
    }

    @Test
    void unknownRouteWithValidToken_returns404Envelope() throws Exception {
        mvc.perform(get("/api/app/v1/does-not-exist").header(HttpHeaders.AUTHORIZATION, AUTH))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));
    }

    @Test
    void everyErrorCode_hasBothMessages() {
        for (ErrorCode code : ErrorCode.values()) {
            assertThat(code.messageVi()).as(code.name()).isNotBlank();
            assertThat(code.messageEn()).as(code.name()).isNotBlank();
        }
    }
}
