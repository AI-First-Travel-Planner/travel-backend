package com.aitravelplanner.collab.api;

import com.aitravelplanner.collab.domain.JoinCodes;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.api.ShareLinkPageController;
import com.aitravelplanner.community.application.ShareLinkPage;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /j/{code}}: trang công khai của link mời đi cùng ({@code collab-api.md} §3.8, TASK-212). Không tra mã, không
 * có nội dung chuyến; người mở vẫn xin vào và chờ Trưởng nhóm đồng ý. Không log mã.
 */
@RestController
public class JoinLinkPageController {

    private final ShareLinkPage page;

    public JoinLinkPageController(ShareLinkPage page) {
        this.page = page;
    }

    @GetMapping(ApiPaths.JOIN_LINK_PAGE + "/{*rest}")
    public ResponseEntity<String> open(@PathVariable String rest) {
        return ShareLinkPageController.respond(
                page.joinHtml(JoinCodes.normalize(rest.startsWith("/") ? rest.substring(1) : rest)));
    }
}
