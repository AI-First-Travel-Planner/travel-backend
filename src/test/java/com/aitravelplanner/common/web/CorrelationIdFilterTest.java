package com.aitravelplanner.common.web;

import com.aitravelplanner.support.WebLayerTest;
import com.aitravelplanner.support.WhoAmITestController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/** TASK-002 · FR-T002-3. */
@WebLayerTest
class CorrelationIdFilterTest {

    private static final String WHOAMI = WhoAmITestController.BASE + "/whoami";

    @Autowired
    MockMvc mvc;

    @Test
    void validIncomingId_isEchoedInHeaderAndErrorBody() throws Exception {
        mvc.perform(get(WHOAMI).header(CorrelationIdFilter.HEADER, "c-test-123"))
                .andExpect(header().string(CorrelationIdFilter.HEADER, "c-test-123"))
                .andExpect(jsonPath("$.error.details.correlationId").value("c-test-123"));
    }

    @Test
    void missingId_isGenerated() throws Exception {
        String id = mvc.perform(get(WHOAMI)).andReturn().getResponse().getHeader(CorrelationIdFilter.HEADER);
        assertThat(id).matches("c-[0-9a-f-]{36}");
    }

    @Test
    void tooLongOrUnsafeId_isReplaced() throws Exception {
        String tooLong = "x".repeat(200);
        String id = mvc.perform(get(WHOAMI).header(CorrelationIdFilter.HEADER, tooLong))
                .andReturn().getResponse().getHeader(CorrelationIdFilter.HEADER);
        assertThat(id).isNotEqualTo(tooLong).startsWith("c-");

        String unsafe = mvc.perform(get(WHOAMI).header(CorrelationIdFilter.HEADER, "a b\nc"))
                .andReturn().getResponse().getHeader(CorrelationIdFilter.HEADER);
        assertThat(unsafe).startsWith("c-");
    }

    @Test
    void resolve_acceptsSafeIdsOnly() {
        assertThat(CorrelationIdFilter.resolve("abc-DEF_1.2:3")).isEqualTo("abc-DEF_1.2:3");
        assertThat(CorrelationIdFilter.resolve(null)).startsWith("c-");
        assertThat(CorrelationIdFilter.resolve("")).startsWith("c-");
        assertThat(CorrelationIdFilter.resolve("<script>")).startsWith("c-");
    }
}
