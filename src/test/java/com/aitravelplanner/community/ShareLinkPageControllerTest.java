package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ErrorResponseWriter;
import com.aitravelplanner.common.api.GlobalExceptionHandler;
import com.aitravelplanner.common.security.ApiAuthenticationEntryPoint;
import com.aitravelplanner.common.security.SecurityConfig;
import com.aitravelplanner.common.web.CorrelationIdFilter;
import com.aitravelplanner.community.api.ShareLinkPageController;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-207 TC-02 · trang chờ qua Spring Security thật, không cần CSDL. */
@WebMvcTest(ShareLinkPageController.class)
@ContextConfiguration(classes = {ShareLinkPageController.class, ShareLinkPage.class, SecurityConfig.class,
        ApiAuthenticationEntryPoint.class, ErrorResponseWriter.class, GlobalExceptionHandler.class,
        CorrelationIdFilter.class})
@TestPropertySource(properties = {
        "app.community.android-package=vn.travelconnect.app.staging",
        "app.community.app-download-url=https://example.com/tai-app"
})
@ExtendWith(OutputCaptureExtension.class)
class ShareLinkPageControllerTest {

    private static final String TOKEN = "Zk3_tokenBiMat-9";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    IdentityProvider identityProvider;

    @Test
    void opensWithoutSignIn_withPrivacyHeaders() throws Exception {
        String html = mvc.perform(get("/s/" + TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().encoding(StandardCharsets.UTF_8))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("X-Robots-Tag", "noindex"))
                .andExpect(header().string("Content-Security-Policy",
                        org.hamcrest.Matchers.startsWith("default-src 'none';")))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("intent://s/" + TOKEN + "#Intent;", "Có người chia sẻ một chuyến đi với bạn.");
    }

    @Test
    void ignoresQueryAddedByChatApps() throws Exception {
        assertThat(body("/s/" + TOKEN + "?utm_source=zalo&fbclid=abc")).isEqualTo(body("/s/" + TOKEN));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/s", "/s/", "/s/a/b", "/s/" + TOKEN + "/", "/s/%22%3E%3Cscript%3E", "/s/a%20b"})
    void malformedToken_getsSamePageThatOnlyOpensApp(String path) throws Exception {
        assertThat(body(path)).isEqualTo(body("/s/!"))
                .contains("href=\"intent://s#Intent;").doesNotContain(TOKEN, "<script");
    }

    @Test
    void headWorks_postIsRejected() throws Exception {
        mvc.perform(head("/s/" + TOKEN)).andExpect(status().isOk());
        mvc.perform(post("/s/" + TOKEN)).andExpect(status().isBadRequest());
    }

    @Test
    void tokenIsNotLogged(CapturedOutput output) throws Exception {
        body("/s/" + TOKEN);
        body("/s/" + TOKEN + "/");
        mvc.perform(post("/s/" + TOKEN));
        assertThat(output.getAll()).doesNotContain(TOKEN);
    }

    @Test
    void otherPathsStillNeedSignIn() throws Exception {
        mvc.perform(get("/share/" + TOKEN)).andExpect(status().isUnauthorized());
    }

    private String body(String path) throws Exception {
        return mvc.perform(get(URI.create(path))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
