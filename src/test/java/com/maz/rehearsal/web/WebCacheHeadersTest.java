package com.maz.rehearsal.web;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * VS-13 缓存头策略的轻量断言：直接调用 WebConfig 注册的 Filter，
 * 用 Spring Mock servlet 对象验证路径分类与 Cache-Control 头，不启动 Spring 上下文/MySQL。
 *
 * <p>真实 HTTP 头的端到端佐证另存 e2e-evidence/vs13-rebrand-final/cache-headers.txt
 * （重启 :18080 后对 /、index.html、report.html、/runs/{code}、指纹资源逐一 curl）。
 */
class WebCacheHeadersTest {

    private final Filter filter = new WebConfig().rehearsalCacheControlFilter().getFilter();

    private MockHttpServletResponse invokeGet(String requestUri) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", requestUri);
        request.setContextPath("");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        // Filter 必须放行，不能因为设头而中断请求。
        assertNotNull(chain.getRequest(), "请求必须继续沿过滤链传递: " + requestUri);
        return response;
    }

    @Test
    void htmlEntriesAndRunsForwardAreNoCache() throws Exception {
        for (String uri : new String[]{"/", "/index.html", "/report.html",
                "/runs", "/runs/RH-20261218-0002", "/runs/RH-20261218-0002-R1"}) {
            MockHttpServletResponse response = invokeGet(uri);
            assertEquals(WebConfig.HTML_CACHE_CONTROL, response.getHeader("Cache-Control"),
                    "HTML 入口必须 no-cache: " + uri);
        }
    }

    @Test
    void fingerprintedAssetsAreImmutableOneYear() throws Exception {
        for (String uri : new String[]{
                "/report-assets/main-yM925ue0.js",
                "/report-assets/main-BoAztBcK.css",
                "/report-assets/ibm-plex-mono-latin-400-normal-B6RhGwqP.woff2"}) {
            MockHttpServletResponse response = invokeGet(uri);
            assertEquals(WebConfig.FINGERPRINTED_ASSET_CACHE_CONTROL,
                    response.getHeader("Cache-Control"), "指纹资源必须 immutable: " + uri);
        }
    }

    @Test
    void apiAndUnfingerprintedPathsAreUntouched() throws Exception {
        // /api/** 契约与缓存策略无关，Filter 不得加头（避免影响 API 客户端/轮询语义）。
        for (String uri : new String[]{
                "/api/runs", "/api/runs/RH-20261218-0002", "/api/target",
                "/favicon.ico", "/favicon.svg", "/brand/purdat-mark-current.svg"}) {
            MockHttpServletResponse response = invokeGet(uri);
            assertNull(response.getHeader("Cache-Control"),
                    "非 HTML/非指纹资源不应由本 Filter 设置 Cache-Control: " + uri);
        }
    }

    @Test
    void pathClassifiersCoverForwardTargets() {
        assertTrue(WebConfig.isHtmlEntryPath("/report.html"));
        assertTrue(WebConfig.isHtmlEntryPath("/runs/RH-20261218-0002"));
        assertTrue(WebConfig.isFingerprintedAssetPath("/report-assets/main-yM925ue0.js"));
        // 不能把 /runsxxx 误判成 /runs/**，也不能把别的 assets 目录误判成指纹资源。
        assertEquals(false, WebConfig.isHtmlEntryPath("/runs-extra"));
        assertEquals(false, WebConfig.isFingerprintedAssetPath("/assets/x.js"));
    }
}
