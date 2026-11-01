package com.aitravelplanner.support;

import com.aitravelplanner.account.api.AllowUnregistered;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.security.AuthenticatedIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Controller chỉ có trong {@code src/test}, để thử guard token và bộ xử lý lỗi. Không có trong bản build.
 * {@link AllowUnregistered} (TASK-003): các test của TASK-002 kiểm riêng tầng token, không phụ thuộc bảng account.
 */
@RestController
@AllowUnregistered
public class WhoAmITestController {

    public static final String BASE = ApiPaths.APP_V1 + "/_test";

    @GetMapping(BASE + "/whoami")
    public ApiResponse<Map<String, Object>> whoami(@AuthenticationPrincipal AuthenticatedIdentity identity) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("subject", identity.subject());
        data.put("email", identity.email());
        data.put("emailVerified", identity.emailVerified());
        data.put("signInMethod", identity.signInMethod());
        return ApiResponse.ok(data);
    }

    @GetMapping(BASE + "/boom")
    public ApiResponse<Void> boom() {
        throw new IllegalStateException("secret-internal-detail");
    }

    @PostMapping(BASE + "/echo")
    public ApiResponse<EchoRequest> echo(@Valid @RequestBody EchoRequest body) {
        return ApiResponse.ok(body);
    }

    public record EchoRequest(@NotBlank String name, @NotNull @Valid Inner inner) {
        public record Inner(@NotBlank String value) {
        }
    }
}
