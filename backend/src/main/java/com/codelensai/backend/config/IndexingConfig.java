package com.codelensai.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@EnableAsync
@org.springframework.scheduling.annotation.EnableScheduling
public class IndexingConfig {
    @Bean
    ThreadPoolTaskExecutor indexingExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("repo-index-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(8);
        return executor;
    }
}
