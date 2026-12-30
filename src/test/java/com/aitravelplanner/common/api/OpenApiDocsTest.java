package com.aitravelplanner.common.api;

import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Swagger UI thử được API cần đăng nhập: có Bearer scheme, không lộ tham số {@code @CurrentAccount}. */
@WebLayerTest
class OpenApiDocsTest {

    @Autowired
    MockMvc mvc;

    @Test
    void apiDocs_declareBearerScheme() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.security[0].bearerAuth").exists());
    }

    @Test
    void apiDocs_hideCurrentAccountParameter() throws Exception {
        String body = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("\"name\":\"account\"").doesNotContain("AccountRef");
    }

    /** Hai DTO trùng tên lớp bị gộp thành một schema, làm tài liệu của chặng liên tỉnh thành chặng lịch trình. */
    @Test
    void apiDocs_destinationLegHasItsOwnSchema() throws Exception {
        String schemas = "$.components.schemas.";
        mvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath(schemas + "DestinationOrderResponse.properties.inputLegs.items.$ref")
                        .value("#/components/schemas/DestinationLeg"))
                .andExpect(jsonPath(schemas + "DestinationOrderResponse.properties.suggestedLegs.items.$ref")
                        .value("#/components/schemas/DestinationLeg"))
                .andExpect(jsonPath(schemas + "DestinationLeg.properties.travelMinutes").exists());
    }
}
