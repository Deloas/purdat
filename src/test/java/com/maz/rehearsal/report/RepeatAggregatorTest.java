package com.maz.rehearsal.report;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * VS-8 重复测量汇总协议：
 * 汇总只能来自各轮真实观测；指纹漂移必须不可比；n<3 不得输出离散度结论；
 * 中位数/极差/样本标准差与原始数据手工核算一致。
 */
class RepeatAggregatorTest {

    private final RepeatAggregator aggregator = new RepeatAggregator();

    private static Map<String, String> fp(String version, String ioCapacity) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("mysqlVersion", version);
        m.put("bufferPoolBytes", "536870912");
        m.put("flushMethod", "fsync");
        m.put("ioCapacity", ioCapacity);
        m.put("disk", "tmpfs");
        m.put("concurrency", "8");
        m.put("seed", "42");
        m.put("sqlMode", "STRICT_TRANS_TABLES");
        return m;
    }

    private static RepeatAggregator.Observation obs(int index, String status, String dropPct,
                                                    Map<String, String> fingerprint, String hash) {
        Map<String, BigDecimal> metrics = new LinkedHashMap<>();
        if (dropPct != null) {
            metrics.put(RepeatAggregator.DROP_PCT, new BigDecimal(dropPct));
            metrics.put(RepeatAggregator.BASELINE_QPS, new BigDecimal("1200"));
        }
        return new RepeatAggregator.Observation(index, "RH-X-" + index + "-R" + index,
                status, "FAILED".equals(status) ? "X" : null, 90000L,
                metrics, hash, "LOGICAL", fingerprint,
                "2026-12-18T17:0" + index + ":30+08:00");
    }

    /** VS-9：测试统一补批次标识与带时区的批次起止时刻。 */
    private Report.RepeatMeasurement aggregate(int requested,
                                               List<RepeatAggregator.Observation> list) {
        return aggregator.aggregate(requested, list, "RH-TEST-BATCH",
                "2026-12-18T17:00:00+08:00", "2026-12-18T17:03:00+08:00");
    }

    @Test
    void threeRunsProduceMedianRangeAndSampleStddevMatchingRawValues() {
        // 真实事故序列：-37.3 / -41.1 / -52.6
        List<RepeatAggregator.Observation> obs = List.of(
                obs(1, "SUCCEEDED", "37.3", fp("8.0.46", "200"), "h1"),
                obs(2, "SUCCEEDED", "41.1", fp("8.0.46", "200"), "h1"),
                obs(3, "SUCCEEDED", "52.6", fp("8.0.46", "200"), "h1"));

        Report.RepeatMeasurement rm = aggregate(3, obs);

        assertEquals(3, rm.requestedRepeats());
        assertEquals(3, rm.completedRepeats());
        assertEquals(3, rm.sampleCount());
        assertEquals(RepeatAggregator.COMPARABLE, rm.comparabilityStatus());
        assertTrue(rm.incomparableReasons().isEmpty());
        assertEquals(3, rm.attempts().size(), "逐轮原始观测必须全部保留");

        // VS-9：批次标识/时刻/时区/可比声明/逐轮测量时刻
        assertEquals("RH-TEST-BATCH", rm.batchId());
        assertEquals("2026-12-18T17:00:00+08:00", rm.batchStartedAt());
        assertEquals("2026-12-18T17:03:00+08:00", rm.batchFinishedAt());
        assertEquals(Report.MeasurementContext.systemZoneId(), rm.zoneId());
        assertFalse(rm.zoneId().isBlank());
        assertTrue(rm.comparabilityNotice().contains("本结果仅在本次批次内可比"));
        assertEquals("2026-12-18T17:01:30+08:00", rm.attempts().get(0).measuredAt());

        Report.MetricStat drop = rm.stats().get(RepeatAggregator.DROP_PCT);
        assertEquals(3, drop.n());
        assertEquals(new BigDecimal("41.1"), drop.median(), "中位数必须是排序后的中间值");
        assertEquals(new BigDecimal("37.3"), drop.min());
        assertEquals(new BigDecimal("52.6"), drop.max());
        assertEquals(new BigDecimal("15.3"), drop.range(), "极差=max-min");
        assertTrue(drop.dispersionAssessed());
        // 手工核算：mean=43.6666..., 样本方差=63.4633..., sqrt≈7.9664
        assertEquals(7.9664, drop.sampleStddev().doubleValue(), 0.001,
                "样本标准差分母 n-1，应与手工核算一致");
        assertNull(drop.note());

        Report.MetricStat baseline = rm.stats().get(RepeatAggregator.BASELINE_QPS);
        assertEquals(0, new BigDecimal("1200").compareTo(baseline.median()),
                "stripTrailingZeros 后用 compareTo 比较数值");
    }

    @Test
    void singleRunDoesNotAssessDispersionButKeepsRawValue() {
        Report.RepeatMeasurement rm = aggregate(1,
                List.of(obs(1, "SUCCEEDED", "37.3", fp("8.0.46", "200"), "h1")));

        assertEquals(1, rm.sampleCount());
        Report.MetricStat drop = rm.stats().get(RepeatAggregator.DROP_PCT);
        assertEquals(new BigDecimal("37.3"), drop.median());
        assertEquals(new BigDecimal("37.3"), drop.min());
        assertEquals(new BigDecimal("37.3"), drop.max());
        assertFalse(drop.dispersionAssessed());
        assertNull(drop.range(), "n<3 不得输出极差");
        assertNull(drop.sampleStddev(), "n<3 不得输出样本标准差");
        assertTrue(drop.note().contains("n=1"), "必须如实标注样本不足");
    }

    @Test
    void twoRunsDoNotAssessDispersion() {
        Report.RepeatMeasurement rm = aggregate(2, List.of(
                obs(1, "SUCCEEDED", "37.3", fp("8.0.46", "200"), "h1"),
                obs(2, "SUCCEEDED", "41.1", fp("8.0.46", "200"), "h1")));

        Report.MetricStat drop = rm.stats().get(RepeatAggregator.DROP_PCT);
        assertEquals(2, drop.n());
        assertEquals(new BigDecimal("39.2"), drop.median(), "偶数 n 中位数取中间两值平均");
        assertFalse(drop.dispersionAssessed());
        assertNull(drop.range());
        assertTrue(drop.note().contains("n=2"));
    }

    @Test
    void fingerprintDriftMarksIncomparableAndNeverMerges() {
        Map<String, String> fpA = fp("8.0.46", "200");
        Map<String, String> fpB = fp("8.4.3", "200");
        Report.RepeatMeasurement rm = aggregate(3, List.of(
                obs(1, "SUCCEEDED", "37.3", fpA, "h1"),
                obs(2, "SUCCEEDED", "41.1", fpB, "h2"),
                obs(3, "SUCCEEDED", "52.6", fpA, "h1")));

        assertEquals(RepeatAggregator.INCOMPARABLE, rm.comparabilityStatus());
        assertNull(rm.stats(), "不可比时禁止产出汇总统计");
        assertTrue(rm.incomparableReasons().stream().anyMatch(s -> s.contains("mysqlVersion")));
        assertTrue(rm.incomparableReasons().stream().anyMatch(s -> s.contains("sha256")));
        // 原始观测仍完整保留，审计不丢
        assertEquals(3, rm.attempts().size());
        assertEquals("52.6",
                rm.attempts().get(2).metrics().get(RepeatAggregator.DROP_PCT).toPlainString());
    }

    @Test
    void missingFingerprintValueVsPresentCountsAsDrift() {
        Map<String, String> fpA = fp("8.0.46", "200");
        Map<String, String> fpMissingIo = fp("8.0.46", null);
        Report.RepeatMeasurement rm = aggregate(2, List.of(
                obs(1, "SUCCEEDED", "37.3", fpA, "h1"),
                obs(2, "SUCCEEDED", "41.1", fpMissingIo, "h1")));

        assertEquals(RepeatAggregator.INCOMPARABLE, rm.comparabilityStatus());
        assertNull(rm.stats());
        assertTrue(rm.incomparableReasons().stream().anyMatch(s -> s.contains("ioCapacity")));
    }

    @Test
    void failedAttemptsAreExcludedFromSampleButListed() {
        Report.RepeatMeasurement rm = aggregate(3, List.of(
                obs(1, "SUCCEEDED", "37.3", fp("8.0.46", "200"), "h1"),
                obs(2, "FAILED", null, fp("8.0.46", "200"), null),
                obs(3, "SUCCEEDED", "52.6", fp("8.0.46", "200"), "h1")));

        assertEquals(3, rm.completedRepeats(), "完成轮数含失败轮（请求被执行过）");
        assertEquals(2, rm.sampleCount(), "有效样本只算成功轮");
        assertEquals(3, rm.attempts().size());
        assertEquals("FAILED", rm.attempts().get(1).status());
        Report.MetricStat drop = rm.stats().get(RepeatAggregator.DROP_PCT);
        assertEquals(2, drop.n());
        assertFalse(drop.dispersionAssessed(), "只有 2 个有效样本时仍不得给离散度结论");
    }

    @Test
    void allFailedYieldsNoStatsAndIncomparable() {
        Report.RepeatMeasurement rm = aggregate(2, List.of(
                obs(1, "FAILED", null, Map.of(), null),
                obs(2, "FAILED", null, Map.of(), null)));

        assertEquals(RepeatAggregator.INCOMPARABLE, rm.comparabilityStatus());
        assertNull(rm.stats());
        assertTrue(rm.incomparableReasons().stream().anyMatch(s -> s.contains("没有成功")));
    }
}
