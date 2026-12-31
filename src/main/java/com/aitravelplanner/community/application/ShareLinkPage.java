package com.aitravelplanner.community.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Trang chờ của link chia sẻ ({@code community-api.md} §3.12, TASK-207): chỉ mời mở app hoặc tải app. Không tra token,
 * không có nội dung chuyến, nên token sai, đã đổi hay đã thu hồi đều ra cùng một trang.
 */
@Component
public class ShareLinkPage {

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z]\\w*(\\.[A-Za-z]\\w*)+");

    private static final String TEMPLATE = """
            <!DOCTYPE html>
            <html lang="vi">
            <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <meta property="og:title" content="Travel Connect">
            <title>Travel Connect</title>
            <link rel="icon" href="data:,">
            <style>
            :root{color-scheme:light dark}
            body{font-family:system-ui,sans-serif;max-width:420px;margin:0 auto;padding:64px 24px;line-height:1.5;text-align:center}
            h1{font-size:26px;margin:0 0 12px}
            p{font-size:17px;margin:0 0 32px}
            a{display:block;padding:14px;margin:0 0 12px;border:1px solid #0b6e5f;border-radius:16px;font-weight:600;text-decoration:none;color:inherit}
            a.main{background:#0b6e5f;color:#fff}
            small{display:block;margin-top:24px;font-size:14px}
            </style>
            </head>
            <body>
            <h1>Travel Connect</h1>
            <p>{{message}}</p>
            <a class="main" href="{{open}}">Mở app</a>
            {{download}}<small>Không mở được? Hãy mở trang này bằng Chrome. Ứng dụng hiện chỉ có trên Android.</small>
            </body>
            </html>
            """;

    /** Phần sau {@code intent://s[/token]} hoặc {@code intent://j[/mã]}: ghi rõ tên gói để app khác không nhận được token. */
    private final String intentTail;
    private final String template;

    public ShareLinkPage(@Value("${app.community.android-package}") String androidPackage,
                         @Value("${app.community.app-download-url:}") String appDownloadUrl) {
        if (!PACKAGE.matcher(androidPackage).matches()) {
            throw new IllegalStateException("ANDROID_PACKAGE phải là tên gói Android, ví dụ vn.travelconnect.app");
        }
        String download = appDownloadUrl.strip();
        if (!download.isEmpty() && !isHttps(download)) {
            throw new IllegalStateException("APP_DOWNLOAD_URL phải là địa chỉ https://…");
        }
        String fallback = download.isEmpty() ? ""
                : "S.browser_fallback_url=" + URLEncoder.encode(download, StandardCharsets.UTF_8) + ";";
        this.intentTail = "#Intent;scheme=travelconnect;package=" + androidPackage + ";" + fallback + "end";
        this.template = TEMPLATE.replace("{{download}}", download.isEmpty() ? ""
                : "<a href=\"" + HtmlUtils.htmlEscape(download) + "\">Tải ứng dụng</a>\n");
    }

    /** Token sai dạng hoặc {@code null}: không đưa vào HTML, "Mở app" chỉ mở app. */
    public String html(String linkToken) {
        String path = linkToken != null && TOKEN.matcher(linkToken).matches() ? "/" + linkToken : "";
        return page("Có người chia sẻ một chuyến đi với bạn.", "s" + path);
    }

    /**
     * Trang của link mời đi cùng (TASK-212). Có mã để người chưa cài app nhập tay sau khi cài.
     *
     * @param code mã đúng dạng, chưa tra có thật hay không; {@code null} ⇒ "Mở app" chỉ mở app
     */
    public String joinHtml(String code) {
        return code == null ? page("Có người mời bạn đi cùng một chuyến.", "j")
                : page("Có người mời bạn đi cùng một chuyến. Mã tham gia: <b>" + HtmlUtils.htmlEscape(code) + "</b>",
                        "j/" + code);
    }

    private String page(String message, String target) {
        return template.replace("{{message}}", message).replace("{{open}}", "intent://" + target + intentTail);
    }

    private static boolean isHttps(String url) {
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
