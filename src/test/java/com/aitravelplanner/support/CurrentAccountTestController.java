package com.aitravelplanner.support;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Chỉ có trong {@code src/test}: thử guard {@code ACCOUNT_NOT_REGISTERED} và {@code @CurrentAccount} (R-03). */
@RestController
public class CurrentAccountTestController {

    public static final String PATH = ApiPaths.APP_V1 + "/_test/current-account";

    /** {@code accountId} trên query cố ý bị bỏ qua: mã tài khoản chỉ lấy từ token. */
    @GetMapping(PATH)
    public ApiResponse<Map<String, Object>> current(@CurrentAccount AccountRef account,
                                                    @RequestParam(name = "accountId", required = false)
                                                    String ignored) {
        return ApiResponse.ok(Map.of("accountId", account.id().toString()));
    }
}
