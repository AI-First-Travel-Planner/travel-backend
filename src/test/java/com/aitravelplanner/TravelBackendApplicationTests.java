package com.aitravelplanner;

import com.aitravelplanner.support.PostgisContainerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Nạp toàn bộ context kể cả CSDL (Postgres + PostGIS qua Testcontainers, cần Docker) — không phụ thuộc CSDL dev
 * trong {@code .env}, nên chạy được trên CI.
 */
@SpringBootTest(classes = {TravelBackendApplication.class, PostgisContainerConfig.class},
		properties = {
				"app.integration.ai.mode=mock",
				"app.integration.maps.mode=mock"
		})
class TravelBackendApplicationTests {

	@Test
	void contextLoads() {
	}

}
