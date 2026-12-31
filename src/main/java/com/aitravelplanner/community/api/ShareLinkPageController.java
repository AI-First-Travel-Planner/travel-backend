package com.aitravelplanner.community.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.application.ShareLinkPage;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/**
 * {@code GET /s/{linkToken}}: trang HTML công khai của link chia sẻ ({@code community-api.md} §3.12, TASK-207).
 * Token mang quyền xem chuyến: không log.
 */
@RestController
public class ShareLinkPageController {

    private static final MediaType HTML = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);
    private static final String CONTENT_SECURITY_POLICY = "default-src 'none'; style-src 'unsafe-inline'; img-src data:; "
            + "base-uri 'none'; form-action 'none'; frame-ancestors 'none'";

    private final ShareLinkPage page;

    public ShareLinkPageController(ShareLinkPage page) {
        this.page = page;
    }

    /** {@code rest} là phần sau {@code /s}, gồm cả dấu {@code /} đầu; nhiều đoạn hay thừa {@code /} cũng ra trang này. */
    @GetMapping(ApiPaths.SHARE_LINK_PAGE + "/{*rest}")
    public ResponseEntity<String> open(@PathVariable String rest) {
        return respond(page.html(rest.startsWith("/") ? rest.substring(1) : rest));
    }

    /** Trang công khai có token trong đường dẫn: không lưu đệm, không lộ đường dẫn sang trang khác. */
    public static ResponseEntity<String> respond(String html) {
        return ResponseEntity.ok()
                .contentType(HTML)
                .cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .header("X-Robots-Tag", "noindex")
                .header("Content-Security-Policy", CONTENT_SECURITY_POLICY)
                .body(html);
    }
}
