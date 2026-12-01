package com.aitravelplanner.planner.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** Thread pool riêng cho job tạo phương án (ADR-E02 Decision 3: thread pool trong tiến trình + bảng job). */
@Configuration
public class PlannerExecutorConfig {

    public static final String PLAN_JOB_EXECUTOR = "planJobExecutor";

    @Bean(PLAN_JOB_EXECUTOR)
    public ThreadPoolTaskExecutor planJobExecutor(@Value("${app.planner.executor.core-size:2}") int core,
                                                  @Value("${app.planner.executor.max-size:4}") int max,
                                                  @Value("${app.planner.executor.queue-capacity:50}") int queue) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(core);
        executor.setMaxPoolSize(max);
        executor.setQueueCapacity(queue);
        executor.setThreadNamePrefix("plan-job-");
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }
}
