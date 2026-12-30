package com.aitravelplanner.community;

import com.aitravelplanner.community.application.LinkTokens;
import com.aitravelplanner.community.application.ShareLinkPage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-207 TC-01 · nội dung trang chờ và liên kết mở app ({@code community-api.md} §3.12). */
class ShareLinkPageTest {

    private static final String PACKAGE = "vn.travelconnect.app.staging";
    private static final String DOWNLOAD = "https://example.com/tai app?a=1&b=2".replace(" ", "%20");
    private static final String TAIL = "#Intent;scheme=travelconnect;package=vn.travelconnect.app.staging;"
            + "S.browser_fallback_url=https%3A%2F%2Fexample.com%2Ftai%2520app%3Fa%3D1%26b%3D2;end";

    private final ShareLinkPage page = new ShareLinkPage(PACKAGE, DOWNLOAD);

    @Test
    void openAppLink_keepsTokenAndNamesPackage() {
        assertThat(page.html("Ab_-09xYz")).contains("href=\"intent://s/Ab_-09xYz" + TAIL + "\"");
    }

    @Test
    void acceptsGeneratedTokensAndLongestToken() {
        String generated = LinkTokens.next();
        assertThat(page.html(generated)).contains("intent://s/" + generated + "#Intent;");
        String longest = "a".repeat(128);
        assertThat(page.html(longest)).contains("intent://s/" + longest + "#Intent;");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "abc/", "a/b", "a b", "\"><script>alert(1)</script>", "abc\n", "chuyến",
            "x#Intent;package=evil;end"})
    void malformedToken_isNotEchoed_andOnlyOpensApp(String token) {
        assertThat(page.html(token)).isEqualTo(page.html("?"))
                .contains("href=\"intent://s" + TAIL + "\"");
    }

    @Test
    void tokenLongerThan128_isMalformed() {
        assertThat(page.html("a".repeat(129))).isEqualTo(page.html("?"));
    }

    @Test
    void pagesDifferOnlyByToken() {
        assertThat(page.html("tokenA").replace("tokenA", "T")).isEqualTo(page.html("tokenB").replace("tokenB", "T"));
    }

    @Test
    void showsProductNameAndTwoButtons_withoutScriptOrTripContent() {
        String html = page.html("tokenA");
        assertThat(html).contains("Travel Connect", "Có người chia sẻ một chuyến đi với bạn.", "Mở app",
                        "Tải ứng dụng", "Không mở được? Hãy mở trang này bằng Chrome. Ứng dụng hiện chỉ có trên Android.",
                        "<meta property=\"og:title\" content=\"Travel Connect\">",
                        "href=\"https://example.com/tai%20app?a=1&amp;b=2\"")
                .doesNotContain("<script", "http-equiv", "{{");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void withoutDownloadUrl_hidesDownloadButtonAndFallback(String blank) {
        assertThat(new ShareLinkPage(PACKAGE, blank).html("tokenA"))
                .contains("href=\"intent://s/tokenA#Intent;scheme=travelconnect;package=" + PACKAGE + ";end\"")
                .doesNotContain("Tải ứng dụng", "browser_fallback_url");
    }

    @ParameterizedTest
    @ValueSource(strings = {"javascript:alert(1)", "http://example.com", "example.com/app", "https://", "https://a b"})
    void badDownloadUrl_failsAtStartup(String url) {
        assertThatThrownBy(() -> new ShareLinkPage(PACKAGE, url))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("APP_DOWNLOAD_URL");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "app", "vn.app;end", "vn..app", "vn.travel connect"})
    void badPackage_failsAtStartup(String name) {
        assertThatThrownBy(() -> new ShareLinkPage(name, DOWNLOAD))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ANDROID_PACKAGE");
    }
}
