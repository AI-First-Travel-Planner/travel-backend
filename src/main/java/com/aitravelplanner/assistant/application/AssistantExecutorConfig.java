package com.aitravelplanner.assistant.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** Thread pool riêng, để hỏi La Cà không chiếm chỗ của job tạo phương án (ADR-E02 Decision 3). */
@Configuration
public class AssistantExecutorConfig {

    static final String ASSISTANT_EXECUTOR = "assistantExecutor";

    @Bean(ASSISTANT_EXECUTOR)
    public ThreadPoolTaskExecutor assistantExecutor(@Value("${app.assistant.executor.size:4}") int size,
                                                    @Value("${app.assistant.executor.queue-capacity:20}") int queue) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(size);
        executor.setMaxPoolSize(size);
        executor.setQueueCapacity(queue);
        executor.setThreadNamePrefix("assistant-");
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }
}
