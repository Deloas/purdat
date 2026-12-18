package com.maz.rehearsal.report;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * VS-8 重复测量汇总：只从各轮落盘 Report 提取的真实观测计算。
 *
 * <p>硬规则：
 * <ul>
 *   <li>指纹跨轮不一致 → INCOMPARABLE，stats=null，原因逐项列出，绝不静默合并；</li>
 *   <li>n&lt;3 不给离散度结论（range/sampleStddev=null，dispersionAssessed=false）；</li>
 *   <li>中位数/极差/样本标准差都是计算统计量，不冒充任何一次实测；</li>
 *   <li>本类不产生任何原始指标值，缺测指标按缺失处理（该指标 n 相应减少）。</li>
 * </ul>
 */
@Component
public class RepeatAggregator {

    public static final String COMPARABLE = "COMPARABLE";
    public static final String INCOMPARABLE = "INCOMPARABLE";

    public static final String DROP_PCT = "dropPct";
    public static final String BASELINE_QPS = "baselineQps";
    public static final String TROUGH_QPS = "troughQps";
    public static final String RECOVERY_SECONDS = "recoverySeconds";
    public static final String DDL_WAITED_MS = "ddlWaitedClientMs";
    public static final String PEAK_MDL_PENDING = "peakMdlPending";
    public static final String PEAK_LOCK_WAITS = "peakLockWaits";
    public static final String STATEMENT_ELAPSED_MS = "statementElapsedClientMs";
    public static final String WALL_DURATION_MS = "wallDurationMs";

    /** 指标中文标签（报告渲染与 API 消费共用同一份，避免两处各写一份）。 */
    public static final Map<String, String> METRIC_LABELS = Map.ofEntries(
            Map.entry(DROP_PCT, "QPS 跌幅 (%)"),
            Map.entry(BASELINE_QPS, "基线 QPS"),
            Map.entry(TROUGH_QPS, "谷底 QPS"),
            Map.entry(RECOVERY_SECONDS, "恢复用时 (s)"),
            Map.entry(DDL_WAITED_MS, "DDL 客户端等待 (ms)"),
            Map.entry(PEAK_MDL_PENDING, "MDL 峰值排队"),
            Map.entry(PEAK_LOCK_WAITS, "锁等待峰值"),
            Map.entry(STATEMENT_ELAPSED_MS, "语句客户端耗时 (ms)"),
            Map.entry(WALL_DURATION_MS, "单轮总耗时 (ms)"));

    /** 编排层从单轮 Report 提取的不可变观测。 */
    public record Observation(
            int index,
            String runCode,
            String status,
            String errorCode,
            Long wallDurationMs,
            Map<String, BigDecimal> metrics,
            String fingerprintSha256,
            String cloneMethod,
            // 六要素指纹 + seed/sql_mode/cloneMethod，有序键
            Map<String, String> fingerprint,
            // VS-9：该轮完成时刻（带偏移 ISO-8601）
            String measuredAt) {}

    /**
     * @param batchId           批次标识（repeat&gt;1 时为父 runCode）
     * @param batchStartedAtIso 批次开始时刻（带偏移 ISO-8601）
     * @param batchFinishedAtIso 批次结束时刻（带偏移 ISO-8601）
     */
    public Report.RepeatMeasurement aggregate(int requestedRepeats, List<Observation> observations,
                                              String batchId, String batchStartedAtIso,
                                              String batchFinishedAtIso) {
        List<Report.RepeatAttempt> attempts = new ArrayList<>();
        List<Observation> succeeded = new ArrayList<>();
        for (Observation o : observations) {
            Map<String, BigDecimal> metrics = o.metrics() == null ? Map.of() : o.metrics();
            Map<String, String> fp = o.fingerprint() == null ? Map.of() : o.fingerprint();
            attempts.add(new Report.RepeatAttempt(o.index(), o.runCode(), o.status(), o.errorCode(),
                    o.wallDurationMs(), metrics, o.fingerprintSha256(), o.cloneMethod(), fp,
                    o.measuredAt()));
            if ("SUCCEEDED".equals(o.status())) {
                succeeded.add(o);
            }
        }

        List<String> reasons = new ArrayList<>();
        boolean comparable = checkComparability(succeeded, reasons);

        Map<String, Report.MetricStat> stats = null;
        String comparabilityStatus = comparable ? COMPARABLE : INCOMPARABLE;
        if (comparable && !succeeded.isEmpty()) {
            stats = computeStats(succeeded);
        }

        String basis = "每轮为独立一次性克隆实例，同一 ChangeSet/seed/参数串行执行；"
                + "中位数、区间与样本标准差均由各轮真实观测计算（样本标准差分母 n-1），"
                + "属于汇总统计而非任何一次实测；n<3 时不输出离散度结论。";

        return new Report.RepeatMeasurement(
                requestedRepeats,
                observations.size(),
                succeeded.size(),
                comparabilityStatus,
                reasons,
                basis,
                List.copyOf(attempts),
                stats,
                batchId,
                batchStartedAtIso,
                batchFinishedAtIso,
                Report.MeasurementContext.systemZoneId(),
                Report.MeasurementContext.BATCH_NOTICE);
    }

    /** 指纹逐字段比对；任何字段在轮次间出现两个及以上非空取值即漂移（含缺失 vs 有值）。 */
    private boolean checkComparability(List<Observation> succeeded, List<String> reasons) {
        if (succeeded.isEmpty()) {
            reasons.add("没有成功完成的重复轮次，无法汇总");
            return false;
        }
        Map<String, String> reference = succeeded.get(0).fingerprint();
        // 收集所有出现过的键，保证某轮多出的键也被检查
        TreeSet<String> keys = new TreeSet<>();
        for (Observation o : succeeded) {
            keys.addAll(o.fingerprint().keySet());
        }
        boolean ok = true;
        for (String key : keys) {
            List<String> distinct = new ArrayList<>();
            for (Observation o : succeeded) {
                String v = o.fingerprint().get(key);
                String normalized = (v == null || v.isBlank()) ? null : v;
                if (!distinct.contains(normalized)) {
                    distinct.add(normalized);
                }
            }
            if (distinct.size() > 1) {
                ok = false;
                List<String> shown = distinct.stream().map(v -> v == null ? "缺失" : v).toList();
                reasons.add("指纹字段 `" + key + "` 跨轮不一致：" + String.join(" / ", shown)
                        + "；该组重复测量标记为不可比，不做汇总合并");
            }
        }
        // 报告级指纹 sha256 也必须一致（它覆盖 sql_mode/seed/schema 哈希/场景参数等输入）
        List<String> hashes = new ArrayList<>();
        for (Observation o : succeeded) {
            String h = (o.fingerprintSha256() == null || o.fingerprintSha256().isBlank())
                    ? null : o.fingerprintSha256();
            if (!hashes.contains(h)) {
                hashes.add(h);
            }
        }
        if (hashes.size() > 1) {
            ok = false;
            reasons.add("报告指纹 sha256 跨轮不一致（" + hashes.size() + " 种取值），输入或环境发生漂移，不做汇总合并");
        }
        return ok;
    }

    private Map<String, Report.MetricStat> computeStats(List<Observation> succeeded) {
        // 保持指标键的稳定展示顺序
        Map<String, List<BigDecimal>> series = new LinkedHashMap<>();
        for (String key : METRIC_LABELS.keySet()) {
            series.put(key, new ArrayList<>());
        }
        for (Observation o : succeeded) {
            for (Map.Entry<String, BigDecimal> e : o.metrics().entrySet()) {
                series.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue());
            }
        }
        Map<String, Report.MetricStat> stats = new LinkedHashMap<>();
        for (Map.Entry<String, List<BigDecimal>> e : series.entrySet()) {
            String key = e.getKey();
            List<BigDecimal> values = e.getValue();
            if (values.isEmpty()) {
                continue;
            }
            stats.put(key, statOf(key, values));
        }
        return stats;
    }

    private Report.MetricStat statOf(String metric, List<BigDecimal> raw) {
        List<BigDecimal> values = new ArrayList<>(raw);
        values.sort(BigDecimal::compareTo);
        int n = values.size();
        BigDecimal min = values.get(0);
        BigDecimal max = values.get(n - 1);
        BigDecimal median = median(values);
        boolean dispersion = n >= 3;
        BigDecimal range = dispersion ? max.subtract(min) : null;
        BigDecimal stddev = dispersion ? sampleStddev(values) : null;
        String note = dispersion
                ? null
                : "有效样本 n=" + n + " < 3，按协议不输出离散度（极差/标准差）结论；中位数与区间仍为真实汇总";
        return new Report.MetricStat(metric, n, scale(median), scale(min), scale(max),
                scale(range), scale(stddev), dispersion, note);
    }

    private BigDecimal median(List<BigDecimal> sortedAsc) {
        int n = sortedAsc.size();
        if (n % 2 == 1) {
            return sortedAsc.get(n / 2);
        }
        return sortedAsc.get(n / 2 - 1).add(sortedAsc.get(n / 2))
                .divide(BigDecimal.valueOf(2), MathContext.DECIMAL64);
    }

    /** 样本标准差，分母 n-1；调用方保证 n>=2（实际仅在 n>=3 时输出）。 */
    private BigDecimal sampleStddev(List<BigDecimal> values) {
        int n = values.size();
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal v : values) {
            sum = sum.add(v);
        }
        BigDecimal mean = sum.divide(BigDecimal.valueOf(n), MathContext.DECIMAL64);
        BigDecimal sq = BigDecimal.ZERO;
        for (BigDecimal v : values) {
            BigDecimal d = v.subtract(mean);
            sq = sq.add(d.multiply(d));
        }
        BigDecimal variance = sq.divide(BigDecimal.valueOf(n - 1), MathContext.DECIMAL64);
        return variance.sqrt(MathContext.DECIMAL64);
    }

    private BigDecimal scale(BigDecimal v) {
        return v == null ? null : v.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
    }
}
