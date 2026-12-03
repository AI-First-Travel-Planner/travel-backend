package com.aitravelplanner.trip.application;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Job nền nạp place cho điểm đến (cùng mô hình ADR-E02 Decision 3). Một luồng: nạp lần lượt, giữ fair use của máy chủ
 * Overpass công cộng.
 */
@Configuration
public class PlaceSyncExecutorConfig {

    public static final String EXECUTOR = "placeSyncExecutor";

    @Bean(name = EXECUTOR)
    public ThreadPoolTaskExecutor placeSyncExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("place-sync-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
