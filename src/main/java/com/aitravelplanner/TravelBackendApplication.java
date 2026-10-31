package com.aitravelplanner;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

/**
 * Đặt ở package gốc để component scan, JPA repository và entity scan phủ mọi module
 * (account, trip, planner, integrations, ...) theo rule 03.
 * Tắt user/mật khẩu mặc định của Spring Security: xác thực đi qua guard ID token (TASK-002).
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class TravelBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(TravelBackendApplication.class, args);
	}

}
