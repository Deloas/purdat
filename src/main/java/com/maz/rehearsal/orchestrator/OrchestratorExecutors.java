package com.maz.rehearsal.orchestrator;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 编排线程池核心=1（规格 §3.1：JVM 内全局测量单飞，计时段绝不并行）。
 * 多实例部署的互斥由元数据库 GET_LOCK 兜底。
 */
@Configuration
public class OrchestratorExecutors {

    @Bean(name = "rehearsalWorker", destroyMethod = "shutdown")
    public ExecutorService rehearsalWorker() {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "rehearsal-worker");
            t.setDaemon(false);
            return t;
        });
    }
}
