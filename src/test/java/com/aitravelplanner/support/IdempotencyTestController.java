package com.aitravelplanner.support;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Chỉ có trong {@code src/test}: handler idempotent đếm số lần chạy và một handler luôn lỗi 500. */
@RestController
public class IdempotencyTestController {

    public static final String COUNT = ApiPaths.APP_V1 + "/_test/idem/count";
    public static final String BOOM = ApiPaths.APP_V1 + "/_test/idem/boom";

    public static final AtomicInteger CALLS = new AtomicInteger();

    @PostMapping(COUNT)
    @Idempotent
    public ApiResponse<Map<String, Object>> count(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(Map.of("call", CALLS.incrementAndGet()));
    }

    @PostMapping(BOOM)
    @Idempotent
    public ApiResponse<Void> boom(@RequestBody Map<String, Object> body) {
        throw new IllegalStateException("boom");
    }
}
