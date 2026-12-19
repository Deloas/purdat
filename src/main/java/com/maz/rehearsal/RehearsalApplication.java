package com.maz.rehearsal;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 数据库变更预演服务启动类。
 * 包即模块：adapter / orchestrator / clone / exec / metrics / report / store / web / common / cleanup。
 */
@EnableAsync
@EnableScheduling
@SpringBootApplication
@ConfigurationPropertiesScan
public class RehearsalApplication {

    public static void main(String[] args) {
        SpringApplication.run(RehearsalApplication.class, args);
    }
}
