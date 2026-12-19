package com.maz.rehearsal.cleanup;

import com.maz.rehearsal.common.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 硬崩溃残留孤儿回收器：应用启动就绪后异步扫一轮，之后按固定间隔（默认 5 分钟）周期扫描。
 *
 * <p>审计契约：对每个带 owner 标签的候选资源打印 kind/id/name/年龄/判定理由与处置结果；
 * 清单获取或 inspect 解析按资源种类 fail-closed 跳过；删除失败只记录不重试爆炸。
 * 整个回收器可通过 {@code app.reaper.enabled=false}（{@code ORPHAN_REAPER_ENABLED=false}）关闭。
 *
 * <p>本类只做编排与审计日志，判定规则全部在 {@link OrphanPolicy}（可单测），
 * Docker 操作全部在 {@link DockerResourceGateway}（可替换内存假实现）。
 */
@Component
public class OrphanReaper {

    private static final Logger log = LoggerFactory.getLogger(OrphanReaper.class);

    /** 回收顺序：先容器（占着网络端点），再网络，最后卷。 */
    private static final List<ResourceKind> ORDER =
            List.of(ResourceKind.CONTAINER, ResourceKind.NETWORK, ResourceKind.VOLUME);

    private final DockerResourceGateway gateway;
    private final RunLiveness runLiveness;
    private final boolean enabled;
    private final Duration staleAfter;
    private final boolean reapVolumes;

    @Autowired
    public OrphanReaper(DockerResourceGateway gateway,
                        RunLiveness runLiveness,
                        AppProperties properties) {
        this(gateway, runLiveness,
                properties.reaper() == null ? true : properties.reaper().enabled(),
                Duration.ofMillis(properties.reaper() == null
                        ? 1_800_000L : properties.reaper().staleAfterMs()),
                properties.reaper() == null || properties.reaper().reapVolumes());
    }

    /** 测试专用：显式注入全部参数，不依赖 Spring 配置绑定。 */
    OrphanReaper(DockerResourceGateway gateway, RunLiveness runLiveness,
                 boolean enabled, Duration staleAfter, boolean reapVolumes) {
        this.gateway = gateway;
        this.runLiveness = runLiveness;
        this.enabled = enabled;
        this.staleAfter = staleAfter;
        this.reapVolumes = reapVolumes;
    }

    /** 启动后异步执行，避免 docker CLI 探测拖慢/阻塞应用就绪。 */
    @Async
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!enabled) {
            log.info("[orphan-reaper] 已关闭（app.reaper.enabled=false / ORPHAN_REAPER_ENABLED=false），启动扫描与周期扫描均不执行");
            return;
        }
        reapOnce("startup");
    }

    /** fixedDelay：上一轮结束后再等 interval-ms，避免 docker 慢时任务重叠。 */
    @Scheduled(
            fixedDelayString = "${app.reaper.interval-ms:300000}",
            initialDelayString = "${app.reaper.interval-ms:300000}")
    public void scheduledReap() {
        if (enabled) {
            reapOnce("scheduled");
        }
    }

    /**
     * 执行一轮回收。synchronized 防止启动轮与首个定时轮（或手工触发）并发操作同一资源。
     * 返回计数供测试与排障核对。
     */
    public synchronized ReapReport reapOnce(String trigger) {
        if (!enabled) {
            return ReapReport.disabled();
        }
        log.info("[orphan-reaper] 开始扫描 trigger={} staleAfterMs={} reapVolumes={}",
                trigger, staleAfter.toMillis(), reapVolumes);

        if (!gateway.available()) {
            log.warn("[orphan-reaper] Docker daemon 不可用，本轮整体跳过（fail-closed，不做任何删除）");
            return new ReapReport(0, 0, 0, 0);
        }

        Instant now = Instant.now();
        int deleted = 0;
        int kept = 0;
        int failed = 0;
        int scanErrors = 0;

        Set<ResourceKind> kinds = reapVolumes
                ? EnumSet.allOf(ResourceKind.class)
                : EnumSet.of(ResourceKind.CONTAINER, ResourceKind.NETWORK);

        for (ResourceKind kind : ORDER) {
            if (!kinds.contains(kind)) {
                continue;
            }
            List<DockerResource> resources;
            try {
                resources = gateway.listOurResources(kind);
            } catch (Exception e) {
                scanErrors++;
                log.error("[orphan-reaper] {} 清单获取/解析失败，跳过该种类全部资源（fail-closed）: {}",
                        kind, e.getMessage(), e);
                continue;
            }

            for (DockerResource r : resources) {
                OrphanPolicy.Decision d;
                try {
                    d = OrphanPolicy.evaluate(r, now, staleAfter, runLiveness);
                } catch (Exception e) {
                    // 判定本身绝不允许抛出导致误删
                    kept++;
                    log.error("[orphan-reaper] KEEP(判定异常) kind={} id={} name={} error={}",
                            kind, r.id(), r.name(), e.toString());
                    continue;
                }

                long ageMs = r.createdAtEpochMs() == null
                        ? -1L : now.toEpochMilli() - r.createdAtEpochMs();

                if (!d.delete()) {
                    kept++;
                    log.info("[orphan-reaper] KEEP kind={} id={} name={} ageMs={} running={} reason=\"{}\"",
                            kind, r.id(), r.name(), ageMs, r.running(), d.reason());
                    continue;
                }

                log.info("[orphan-reaper] DELETE kind={} id={} name={} ageMs={} running={} reason=\"{}\"",
                        kind, r.id(), r.name(), ageMs, r.running(), d.reason());
                boolean ok;
                try {
                    ok = gateway.remove(r);
                } catch (Exception e) {
                    ok = false;
                    log.error("[orphan-reaper] DELETE-ERROR kind={} id={} name={} error={}",
                            kind, r.id(), r.name(), e.toString());
                }
                if (ok) {
                    deleted++;
                    log.info("[orphan-reaper] DELETED kind={} id={} name={}", kind, r.id(), r.name());
                } else {
                    failed++;
                    log.error("[orphan-reaper] DELETE-FAILED kind={} id={} name={}（保留资源，下一轮重试）",
                            kind, r.id(), r.name());
                }
            }
        }

        log.info("[orphan-reaper] 扫描结束 trigger={} deleted={} kept={} deleteFailed={} scanErrors={}",
                trigger, deleted, kept, failed, scanErrors);
        return new ReapReport(deleted, kept, failed, scanErrors);
    }

    /** 一轮回收的审计计数。 */
    public record ReapReport(int deleted, int kept, int deleteFailed, int scanErrors) {
        static ReapReport disabled() {
            return new ReapReport(0, 0, 0, 0);
        }
    }
}
