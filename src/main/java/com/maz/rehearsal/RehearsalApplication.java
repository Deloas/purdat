package com.maz.rehearsal;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * 数据库变更预演 VS-1 启动类。
 * 包即模块：adapter / orchestrator / clone / exec / metrics / report / store / web / common。
 */
@EnableAsync
@SpringBootApplication
@ConfigurationPropertiesScan
public class RehearsalApplication {

    public static void main(String[] args) {
        SpringApplication.run(RehearsalApplication.class, args);
    }
}
