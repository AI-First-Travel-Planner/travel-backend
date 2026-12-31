package com.aitravelplanner.collab;

import com.aitravelplanner.collab.api.JoinLinkPageController;
import com.aitravelplanner.common.api.ErrorResponseWriter;
import com.aitravelplanner.common.api.GlobalExceptionHandler;
import com.aitravelplanner.common.security.ApiAuthenticationEntryPoint;
import com.aitravelplanner.common.security.SecurityConfig;
import com.aitravelplanner.common.web.CorrelationIdFilter;
import com.aitravelplanner.community.application.ShareLinkPage;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-212 TC-10 · trang của link mời đi cùng, qua Spring Security thật, không cần CSDL. */
@WebMvcTest(JoinLinkPageController.class)
@ContextConfiguration(classes = {JoinLinkPageController.class, ShareLinkPage.class, SecurityConfig.class,
        ApiAuthenticationEntryPoint.class, ErrorResponseWriter.class, GlobalExceptionHandler.class,
        CorrelationIdFilter.class})
@TestPropertySource(properties = {
        "app.community.android-package=vn.travelconnect.app.staging",
        "app.community.app-download-url=https://example.com/tai-app"
})
@ExtendWith(OutputCaptureExtension.class)
class JoinLinkPageControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    IdentityProvider identityProvider;

    @Test
    void opensWithoutSignIn_showsCode_andDoesNotLogIt(CapturedOutput output) throws Exception {
        String html = body("/j/K7M2QX");
        assertThat(html).contains("intent://j/K7M2QX#Intent;scheme=travelconnect;package=vn.travelconnect.app.staging;",
                "Có người mời bạn đi cùng một chuyến.", "<b>K7M2QX</b>", "Tải ứng dụng").doesNotContain("{{", "<script");
        assertThat(body("/j/k7m2qx?fbclid=abc")).isEqualTo(html);
        assertThat(output.getAll()).doesNotContain("K7M2QX", "k7m2qx");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/j", "/j/", "/j/K7M2Q0", "/j/a/b", "/j/%22%3E%3Cscript%3E"})
    void malformedCode_onlyOpensApp(String path) throws Exception {
        assertThat(body(path)).contains("href=\"intent://j#Intent;").doesNotContain("<script", "Mã tham gia");
    }

    private String body(String path) throws Exception {
        return mvc.perform(get(URI.create(path))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
