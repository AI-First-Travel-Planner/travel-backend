package com.aitravelplanner.common.time;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Đồng hồ hệ thống (UTC) dùng chung để logic phụ thuộc "hôm nay" test được bằng giờ cố định.
 * "Hôm nay" theo nghiệp vụ tính ở múi {@link #BUSINESS_ZONE} (R-BE-06, BRULE-ATP-04).
 */
@Configuration
public class ClockConfig {

    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
