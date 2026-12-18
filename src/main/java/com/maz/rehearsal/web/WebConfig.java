package com.maz.rehearsal.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 前端路由：/ 由 static/index.html（VS-5 起为 Vite 构建的 Vue 入口页：粘贴 + 目标/克隆 + 最近运行）承担；
 * /runs/{runCode} 是真实可刷新/可直接访问的报告路径，VS-4 起转发到 Vite 构建的
 * static/report.html（Vue 3 报告应用，History 路由）。仅视图转发变化，/api 契约不变。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/runs/{runCode}").setViewName("forward:/report.html");
    }
}
