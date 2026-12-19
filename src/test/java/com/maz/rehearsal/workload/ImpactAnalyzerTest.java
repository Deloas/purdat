package com.maz.rehearsal.workload;

import com.maz.rehearsal.workload.DbMetricsSampler.Point;
import com.maz.rehearsal.workload.SysbenchOutputParser.IntervalPoint;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 掉点/恢复/峰值/结论纯函数单测：
 * 基线中位数、谷底、连续 N 点恢复判据、未恢复分支、DDL 未获锁分支、指纹缺项降级、P99 窗口对齐。
 */
class ImpactAnalyzerTest {

    private static final long DDL_START = 15_000L;
    private static final long DDL_END = 15_200L;

    private WorkloadOptions opts() {
        return new WorkloadOptions(
                "SYSBENCH", "img:latest", "rhbench-x", "rh-sb-x", "rh-sb-prep-x",
                "rh-run-x", 3306, "sb", "pw", "exp3", "oltp_read_write",
                1, 100_000, 8, 75, 15, 1, 42L, 99,
                30, 0.9d, 3, 300, 180, "RH-TEST");
    }

    private Point p(long offset, double qps, int conn, int mdl, int locks) {
        return new Point(offset, qps, qps / 20.0d, conn, 4, mdl, locks, true);
    }

    /** 1s 一个点：DDL 前 1000；15-19s 掉到 100；20s 起恢复 1000；峰值 MDL=3/连接=12。 */
    private List<Point> dipAndRecoverSeries() {
        List<Point> points = new ArrayList<>();
        for (long off = 1000; off <= 60_000; off += 1000) {
            if (off < DDL_START) {
                points.add(p(off, 1000, 8, 0, 0));
            } else if (off < 20_000) {
                points.add(p(off, 100, 12, off == 16_000 ? 3 : 1, off == 17_000 ? 2 : 0));
            } else {
                points.add(p(off, 1000, 8, 0, 0));
            }
        }
        return points;
    }

    @Test
    void computesBaselineTroughDropAndConsecutiveRecoverySeconds() {
        ImpactAnalyzer.Summary s = ImpactAnalyzer.analyze(opts(), dipAndRecoverSeries(),
                List.of(), 0L, DDL_START, DDL_END, true, null, null, 183L, true);

        assertEquals(1000.0d, s.baselineQps(), 0.01);
        assertEquals(100.0d, s.troughQps(), 0.01);
        assertEquals(90.0d, s.dropPct(), 0.01);
        assertTrue(s.recovered());
        // 连续 3 个 ≥900 的首点是 20000ms；相对 DDL_END(15200) = 4.8s
        assertEquals(4.8d, s.recoverySeconds(), 0.01);
        assertEquals(12, s.peakConnections());
        assertEquals(3, s.peakMdlPending());
        assertEquals(2, s.peakLockWaits());
        assertEquals("MEASURED", s.conclusionLevel());

        // 规定主句式：QPS 从 X 掉到 Y，恢复用了 Z 秒
        assertTrue(s.conclusion().contains("QPS 从 1000 掉到 100"), s.conclusion());
        assertTrue(s.conclusion().contains("-90%"), s.conclusion());
        assertTrue(s.conclusion().contains("恢复用了 4.8 秒"), s.conclusion());
        assertTrue(s.conclusion().contains("DDL 已执行"), s.conclusion());
    }

    @Test
    void neverRecoveredReportsHonestWindowExhaustion() {
        List<Point> points = new ArrayList<>();
        for (long off = 1000; off <= 60_000; off += 1000) {
            double qps = off < DDL_START ? 1000 : 200;
            points.add(p(off, qps, 8, 0, 0));
        }
        ImpactAnalyzer.Summary s = ImpactAnalyzer.analyze(opts(), points, List.of(),
                0L, DDL_START, DDL_END, true, null, null, 30_000L, true);

        assertFalse(s.recovered());
        assertEquals(null, s.recoverySeconds());
        assertTrue(s.conclusion().contains("QPS 从 1000 掉到 200"), s.conclusion());
        assertTrue(s.conclusion().contains("恢复用了 >"), s.conclusion());
        assertTrue(s.conclusion().contains("未达到恢复判据"), s.conclusion());
    }

    @Test
    void lockWaitTimeoutIsRecordedAsNotAcquiredWithoutBeautification() {
        ImpactAnalyzer.Summary s = ImpactAnalyzer.analyze(opts(), dipAndRecoverSeries(),
                List.of(), 0L, DDL_START, DDL_END, false, 1205, "40001", 30_002L, true);

        assertFalse(s.conclusion().contains("DDL 已执行"), "未获锁时不得声称 DDL 已执行");
        assertTrue(s.conclusion().contains("未获得 MDL"), s.conclusion());
        assertTrue(s.conclusion().contains("30s 锁等待上限"), s.conclusion());
        assertTrue(s.conclusion().contains("errno=1205"), s.conclusion());
        assertTrue(s.conclusion().contains("SQLSTATE=40001"), s.conclusion());
        // 即使 DDL 未执行，真实 QPS 曲线句式仍在
        assertTrue(s.conclusion().contains("QPS 从 1000 掉到 100"), s.conclusion());
    }

    @Test
    void missingFingerprintDowngradesLevelToPartial() {
        ImpactAnalyzer.Summary s = ImpactAnalyzer.analyze(opts(), dipAndRecoverSeries(),
                List.of(), 0L, DDL_START, DDL_END, true, null, null, 100L, false);
        assertEquals("PARTIAL", s.conclusionLevel());
    }

    @Test
    void clientP99IntervalsAlignToDdlWindowByMidpoint() {
        // sysbench 比采样器晚 2s 启动；interval k 中点 = 2000 + (k-0.5)*1000
        List<IntervalPoint> intervals = List.of(
                new IntervalPoint(1, 8, 50.0, 1000.0, 10.0, 0.0),   // 中点 2500 before
                new IntervalPoint(14, 8, 5.0, 100.0, 800.0, 0.0),   // 中点 15500 during
                new IntervalPoint(20, 8, 50.0, 1000.0, 12.0, 0.0));  // 中点 21500 after
        ImpactAnalyzer.Summary s = ImpactAnalyzer.analyze(opts(), dipAndRecoverSeries(),
                intervals, 2000L, DDL_START, DDL_END, true, null, null, 183L, true);

        assertEquals(10.0d, s.p99BeforeMs(), 0.01);
        assertEquals(800.0d, s.p99DuringMaxMs(), 0.01);
        assertEquals(12.0d, s.p99AfterMs(), 0.01);
    }

    @Test
    void allZeroBaselineIsInvalidAndDowngradesToPartial() {
        // RH-20261217-0018 回归：采样器误查 performance_schema.global_status，
        // Com_* 计数器全部读成 0，旧逻辑输出“QPS 从 0 掉到 0”且判 MEASURED。
        List<Point> points = new ArrayList<>();
        for (long off = 1000; off <= 60_000; off += 1000) {
            points.add(new Point(off, 0.0, 0.0, 10, 10, 0, 0, true));
        }
        ImpactAnalyzer.Summary s = ImpactAnalyzer.analyze(opts(), points, List.of(),
                0L, DDL_START, DDL_END, true, null, null, 25_829L, true);

        assertEquals("PARTIAL", s.conclusionLevel());
        assertEquals(0.0d, s.baselineQps(), 0.0);
        assertFalse(s.recovered());
        assertTrue(s.conclusion().contains("基线采样不足"), s.conclusion());
        assertFalse(s.conclusion().contains("QPS 从 0"), "不得输出伪掉点句式: " + s.conclusion());
    }

    @Test
    void sparsePointsDoNotFabricateBaseline() {
        // 只有 DDL 后的点，基线不可用 -> 结论级别 PARTIAL，结论文字声明不可用而非编数字
        List<Point> points = List.of(p(16_000, 500, 8, 1, 0), p(17_000, 500, 8, 0, 0));
        ImpactAnalyzer.Summary s = ImpactAnalyzer.analyze(opts(), points, List.of(),
                0L, DDL_START, DDL_END, true, null, null, 100L, true);
        assertEquals(null, s.baselineQps());
        assertEquals("PARTIAL", s.conclusionLevel());
        assertTrue(s.conclusion().contains("基线采样不足"), s.conclusion());
    }
}
