package com.maz.rehearsal.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 两个前端路由（规格 §6）：/ 由 static/index.html welcome page 承担；
 * /runs/{runCode} 是真实可刷新/可直接访问的路径，转发到同一个单页应用，由前端 History 路由渲染报告。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/runs/{runCode}").setViewName("forward:/index.html");
    }
}
