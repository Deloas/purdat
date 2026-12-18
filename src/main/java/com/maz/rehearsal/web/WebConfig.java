package com.maz.rehearsal.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;

/**
 * 前端路由：/ 由 static/index.html（VS-5 起为 Vite 构建的 Vue 入口页：粘贴 + 目标/克隆 + 最近运行）承担；
 * /runs/{runCode} 是真实可刷新/可直接访问的报告路径，VS-4 起转发到 Vite 构建的
 * static/report.html（Vue 3 报告应用，History 路由）。仅视图转发变化，/api 契约不变。
 *
 * <p>VS-13 缓存策略（消除「改了但用户看到旧包」）：
 * <ul>
 *   <li>HTML 入口（{@code /}、{@code /index.html}、{@code /report.html}、{@code /runs/**} 的 forward）
 *       统一 {@code Cache-Control: no-cache}——浏览器可以存，但每次使用前必须带条件重新验证，
 *       静态资源处理器会按 Last-Modified 返回 304，不牺牲回访成本；</li>
 *   <li>{@code /report-assets/**} 是 Vite 内容指纹资源（文件名含 hash，内容变更即换 URL），
 *       给 {@code public, max-age=31536000, immutable}，允许一年强缓存且无需 revalidate。</li>
 * </ul>
 * 策略放在 servlet Filter 而非各 ResourceHandler：欢迎页 {@code /} 与 {@code forward:/report.html}
 * 都经过同一 Filter，路径判定只有一份事实源；Filter 只设响应头，不改任何响应体与 /api 契约。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /** HTML 入口：每次使用前必须重新验证（配合 Last-Modified/304）。 */
    public static final String HTML_CACHE_CONTROL = "no-cache";

    /** 内容指纹静态资源：一年强缓存 + immutable。 */
    public static final String FINGERPRINTED_ASSET_CACHE_CONTROL = "public, max-age=31536000, immutable";

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/runs/{runCode}").setViewName("forward:/report.html");
    }

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> rehearsalCacheControlFilter() {
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain filterChain) throws ServletException, IOException {
                String path = request.getRequestURI();
                String contextPath = request.getContextPath();
                if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
                    path = path.substring(contextPath.length());
                }
                if (isFingerprintedAssetPath(path)) {
                    response.setHeader(HttpHeaders.CACHE_CONTROL, FINGERPRINTED_ASSET_CACHE_CONTROL);
                } else if (isHtmlEntryPath(path)) {
                    response.setHeader(HttpHeaders.CACHE_CONTROL, HTML_CACHE_CONTROL);
                }
                filterChain.doFilter(request, response);
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setName("rehearsalCacheControlFilter");
        registration.addUrlPatterns("/*");
        return registration;
    }

    /**
     * HTML 入口路径：根入口、两个构建 HTML，以及 /runs/{runCode} 报告页（WebConfig forward 到 report.html，
     * Filter 在 REQUEST 入口按原始 URI 命中，forward 后响应头保留）。
     */
    static boolean isHtmlEntryPath(String path) {
        return "/".equals(path)
                || "/index.html".equals(path)
                || "/report.html".equals(path)
                || "/runs".equals(path)
                || (path != null && path.startsWith("/runs/"));
    }

    /** Vite 构建回灌的内容指纹资源目录（JS/CSS/woff2，文件名均带内容 hash）。 */
    static boolean isFingerprintedAssetPath(String path) {
        return path != null && path.startsWith("/report-assets/");
    }
}
