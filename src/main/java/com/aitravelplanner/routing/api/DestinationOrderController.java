package com.aitravelplanner.routing.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.routing.api.dto.DestinationOrderResponse;
import com.aitravelplanner.routing.application.DestinationOrderService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** {@code route-api.md} v0.3 §2.2 — đề xuất thứ tự điểm đến theo phương tiện liên tỉnh (TASK-035, 173). */
@RestController
public class DestinationOrderController {

    private final DestinationOrderService orders;

    public DestinationOrderController(DestinationOrderService orders) {
        this.orders = orders;
    }

    /** Tham số thiếu hoặc sai báo {@code 422 ROUTING_QUERY_INVALID} tại trường, không phải {@code 400}. */
    @GetMapping(ApiPaths.ROUTING_DESTINATION_ORDER)
    public ApiResponse<DestinationOrderResponse> suggest(@CurrentAccount AccountRef account,
                                                         @RequestParam(required = false) String destinationIds,
                                                         @RequestParam(required = false) String intercityTransport) {
        return ApiResponse.ok(DestinationOrderResponse.from(orders.suggest(destinationIds, intercityTransport)));
    }
}
