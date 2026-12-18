package com.maz.rehearsal.metrics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * DDL 执行期间的 stage 实时旁路采集器（VS-7 负载下空 stage 缺陷修复）。
 *
 * <p>为什么需要它：{@code events_stages_history_long} 是实例级全局环形表（默认仅 10000 槽），
 * sysbench 8 线程洪泛时，目标 DDL 线程的判别 stage（copy to tmp table / innodb alter 系列）
 * 在 DDL 结束前就被其他线程的事件挤出；而每线程 {@code events_stages_history} 默认只留 10 行，
 * DDL 尾部的通用 stage 同样会把判别 stage 冲掉（均有容器实测，见 debug-workload-empty-stage.md）。</p>
 *
 * <p>做法：在<b>独立于 DDL 会话的旁路连接</b>上，以固定高频（默认 100ms）轮询目标线程的
 * {@code events_stages_current}（正在执行的长 stage）与 {@code events_stages_history}
 * （刚完成、尚未被该线程后续事件挤出的 stage），按 EVENT_ID 累积进 {@link StageEventSequence}。
 * 轮询线程是 daemon，任何 SQL 异常只计数/降级，绝不影响 DDL 主流程；采集失败时最终序列仍可能为空，
 * 由 {@code RebuildJudge} 诚实落 STAGE_EVIDENCE_MISSING，不伪造算法。</p>
 */
public final class StageEvidenceWatcher implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(StageEvidenceWatcher.class);

    /** 实测 100ms 间隔可完整捕获 FORCE 重建的全部 innodb/alter 判别阶段；0/负值时的兜底间隔。 */
    public static final long DEFAULT_INTERVAL_MS = 100L;

    private final Connection observer;
    private final long threadId;
    private final StageEventSequence sequence;
    private final ScheduledExecutorService scheduler;
    private final AtomicLong polls = new AtomicLong();
    private final AtomicLong pollErrors = new AtomicLong();
    private volatile boolean closed;

    private StageEvidenceWatcher(Connection observer, long threadId,
                                 StageEventSequence sequence, long intervalMs) {
        this.observer = observer;
        this.threadId = threadId;
        this.sequence = sequence;
        long interval = intervalMs <= 0 ? DEFAULT_INTERVAL_MS : intervalMs;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "stage-evidence-watcher-tid" + threadId);
            t.setDaemon(true);
            return t;
        });
        this.scheduler.scheduleWithFixedDelay(this::pollQuietly, 0L, interval, TimeUnit.MILLISECONDS);
    }

    /**
     * 启动轮询。observer 必须是与被观测 DDL 会话不同的连接（同一实例、同一 performance_schema 可见性）。
     * 连接不可用或已关闭时抛 SQLException，由调用方降级为纯事后采集。
     */
    public static StageEvidenceWatcher start(Connection observer, long threadId,
                                             StageEventSequence sequence, long intervalMs)
            throws SQLException {
        if (observer == null || observer.isClosed()) {
            throw new SQLException("stage watcher observer connection is unavailable");
        }
        return new StageEvidenceWatcher(observer, threadId, sequence, intervalMs);
    }

    public long pollCount() {
        return polls.get();
    }

    public long pollErrorCount() {
        return pollErrors.get();
    }

    public boolean isClosed() {
        return closed;
    }

    private void pollQuietly() {
        try {
            pollOnce();
        } catch (Exception e) {
            // 轮询是证据增强路径：任何异常都不能让 scheduler 周期任务静默停摆，也不能波及 DDL 线程。
            pollErrors.incrementAndGet();
            log.debug("stage 旁路轮询异常 threadId={}: {}", threadId, e.getMessage());
        }
    }

    /** 单次轮询：current 抓正在进行的长 stage，history 抓刚结束的 stage；两者按 EVENT_ID 合并去重。 */
    void pollOnce() throws SQLException {
        polls.incrementAndGet();
        drain("SELECT EVENT_ID, EVENT_NAME FROM performance_schema.events_stages_current "
                + "WHERE THREAD_ID=? AND EVENT_ID>?");
        drain("SELECT EVENT_ID, EVENT_NAME FROM performance_schema.events_stages_history "
                + "WHERE THREAD_ID=? AND EVENT_ID>?");
    }

    private void drain(String sql) throws SQLException {
        try (PreparedStatement ps = observer.prepareStatement(sql)) {
            ps.setLong(1, threadId);
            ps.setLong(2, sequence.baselineEventId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    sequence.offer(rs.getLong(1), rs.getString(2));
                }
            }
        }
    }

    /**
     * DDL 一返回就必须调用（早于 WorkloadRunner.collect() 的数十秒等待）：停调度并做最后一次
     * 同步 drain，确保 DDL 收尾阶段不丢。幂等；重复调用无副作用。
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        scheduler.shutdownNow();
        try {
            scheduler.awaitTermination(2L, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            pollOnce();
        } catch (Exception e) {
            log.debug("stage 收口最后一次 drain 失败 threadId={}: {}", threadId, e.getMessage());
        }
        log.info("stage 旁路轮询结束 threadId={} polls={} pollErrors={} capturedStages={}",
                threadId, polls.get(), pollErrors.get(), sequence.size());
    }
}
