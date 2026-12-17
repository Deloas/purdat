package com.maz.rehearsal.workload;

import com.maz.rehearsal.workload.DbMetricsSampler.Point;
import com.maz.rehearsal.workload.SysbenchOutputParser.IntervalPoint;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 把服务端秒级采样 + sysbench 客户端 interval 对齐到 DDL 窗口，产出掉点/恢复/延迟/峰值结论。
 * 全部为纯函数，单测覆盖：中位数基线、谷底、连续 N 点恢复判据、未恢复分支、锁未获取分支。
 */
public final class ImpactAnalyzer {

    private ImpactAnalyzer() {
    }

    public record Summary(
            Double baselineQps,
            Double troughQps,
            Double dropPct,
            Double recoverySeconds,
            boolean recovered,
            String recoveryCriterion,
            Double p99BeforeMs,
            Double p99DuringMaxMs,
            Double p99AfterMs,
            int peakConnections,
            int peakThreadsRunning,
            int peakMdlPending,
            int peakLockWaits,
            String conclusion,
            String conclusionLevel) {}

    /**
     * @param ddlStartOffsetMs DDL 客户端调用前打的采样时钟偏移
     * @param ddlEndOffsetMs   DDL 返回（成功/失败）后的偏移
     * @param lockAcquired     DDL 是否真正执行成功（APPLIED）；false=锁超时/失败，未完成重建
     * @param ddlErrno         DDL 错误码（可空）
     * @param ddlSqlstate      DDL SQLSTATE（可空）
     * @param ddlWaitedMs      DDL 客户端实测耗时
     * @param fingerprintComplete 六项性能指纹是否齐全；缺项时结论级别不得为 MEASURED
     */
    public static Summary analyze(WorkloadOptions opts,
                                  List<Point> points,
                                  List<IntervalPoint> intervals,
                                  long sysbenchStartOffsetMs,
                                  long ddlStartOffsetMs,
                                  long ddlEndOffsetMs,
                                  boolean lockAcquired,
                                  Integer ddlErrno,
                                  String ddlSqlstate,
                                  Long ddlWaitedMs,
                                  boolean fingerprintComplete) {
        List<Point> valid = points == null ? List.of()
                : points.stream().filter(Point::complete).toList();

        // ---- 基线：DDL 前最后 10 个完整采样点的 QPS 中位数（抗抖动） ----
        List<Double> beforeQps = new ArrayList<>();
        for (Point p : valid) {
            if (p.offsetMs() < ddlStartOffsetMs && p.qps() != null) {
                beforeQps.add(p.qps());
            }
        }
        List<Double> baselineWindow = beforeQps.size() > 10
                ? beforeQps.subList(beforeQps.size() - 10, beforeQps.size()) : beforeQps;
        Double baseline = median(baselineWindow);

        // ---- 谷底：DDL 起点之后整个观察窗的最低 QPS（覆盖排队、执行与恢复前段） ----
        Double trough = null;
        for (Point p : valid) {
            if (p.offsetMs() >= ddlStartOffsetMs && p.qps() != null) {
                trough = trough == null ? p.qps() : Math.min(trough, p.qps());
            }
        }
        Double dropPct = (baseline == null || trough == null || baseline <= 0)
                ? null : Math.max(0d, (baseline - trough) / baseline * 100d);

        // ---- 恢复：DDL 结束后，连续 N 点 QPS ≥ 基线 × threshold，以该连续段首点计时 ----
        String criterion = "DDL 结束后 QPS 连续 " + opts.recoveryConsecutive()
                + " 个 1s 采样点 ≥ 基线 " + Math.round(opts.recoveryThreshold() * 100) + "%";
        boolean recovered = false;
        Double recoverySeconds = null;
        if (baseline != null && baseline > 0) {
            double thresholdQps = baseline * opts.recoveryThreshold();
            List<Point> after = valid.stream()
                    .filter(p -> p.offsetMs() >= ddlEndOffsetMs && p.qps() != null)
                    .toList();
            int run = 0;
            for (int i = 0; i < after.size(); i++) {
                if (after.get(i).qps() >= thresholdQps) {
                    run++;
                    if (run >= opts.recoveryConsecutive()) {
                        int firstIndex = i - opts.recoveryConsecutive() + 1;
                        recoverySeconds = round1((after.get(firstIndex).offsetMs() - ddlEndOffsetMs) / 1000d);
                        recovered = true;
                        break;
                    }
                } else {
                    run = 0;
                }
            }
        }

        // ---- 峰值：连接/运行线程/MDL 排队/锁等待（缺值不计，禁止当 0） ----
        int peakConn = maxInt(valid, Point::threadsConnected);
        int peakRunning = maxInt(valid, Point::threadsRunning);
        int peakMdl = maxInt(valid, Point::mdlPending);
        int peakLocks = maxInt(valid, Point::lockWaits);

        // ---- 客户端 P99 interval 按秒对齐 DDL 窗口 ----
        // interval k 的中点映射到采样器时钟：sysbenchStartOffset + (k-0.5)*intervalS。
        // 容器启动/线程初始化带来 ≤2s 固定偏移，按 1 秒粒度归类，报告中注明对齐精度。
        Double p99Before = null;
        Double p99DuringMax = null;
        Double p99After = null;
        if (intervals != null && !intervals.isEmpty()) {
            List<Double> beforeLat = new ArrayList<>();
            List<Double> duringLat = new ArrayList<>();
            List<Double> afterLat = new ArrayList<>();
            long duringEnd = Math.max(ddlEndOffsetMs, ddlStartOffsetMs + 1000L);
            for (IntervalPoint ip : intervals) {
                Double lat = ip.latencyPctMs();
                if (lat == null) {
                    continue;
                }
                double midpoint = sysbenchStartOffsetMs
                        + (ip.second() - 0.5d) * opts.reportIntervalS() * 1000d;
                if (midpoint < ddlStartOffsetMs) {
                    beforeLat.add(lat);
                } else if (midpoint <= duringEnd) {
                    duringLat.add(lat);
                } else {
                    afterLat.add(lat);
                }
            }
            p99Before = median(beforeLat);
            p99DuringMax = duringLat.stream().max(Double::compare).orElse(null);
            p99After = median(afterLat);
        }

        String conclusion = buildConclusion(opts, baseline, trough, dropPct,
                recovered, recoverySeconds, lockAcquired, ddlErrno, ddlSqlstate, ddlWaitedMs,
                ddlStartOffsetMs, ddlEndOffsetMs, points);

        // baseline<=0 视为基线无效（采样器全零通常意味着计数器采集失败，如 PS 视图缺 Com_*），
        // 禁止输出“QPS 从 0 掉到 0”的伪 MEASURED 结论（RH-20261217-0018 教训）。
        String level = fingerprintComplete && baseline != null && baseline > 0
                && trough != null && valid.size() >= 10
                ? "MEASURED" : "PARTIAL";
        return new Summary(round2(baseline), round2(trough), round1(dropPct),
                recoverySeconds, recovered, criterion,
                round2(p99Before), round2(p99DuringMax), round2(p99After),
                peakConn, peakRunning, peakMdl, peakLocks, conclusion, level);
    }

    private static String buildConclusion(WorkloadOptions opts, Double baseline, Double trough,
                                          Double dropPct, boolean recovered, Double recoverySeconds,
                                          boolean lockAcquired, Integer ddlErrno, String ddlSqlstate,
                                          Long ddlWaitedMs, long ddlStart, long ddlEnd,
                                          List<Point> points) {
        // 结论文本必须与 Summary 字段使用同一套舍入后的数字，禁止把 double 全精度串进报告
        String x = (baseline == null || baseline <= 0)
                ? "不可用（基线采样不足）" : trim(round2(baseline));
        String y = trough == null ? "不可用（窗口内无有效采样）" : trim(round2(trough));
        String z;
        if (recovered) {
            z = trim(round1(recoverySeconds));
        } else {
            long observedAfterMs = points == null ? 0 : points.stream()
                    .filter(p -> p.offsetMs() >= ddlEnd && p.complete())
                    .mapToLong(Point::offsetMs).max().orElse(ddlEnd) - ddlEnd;
            double observedS = Math.max(0, observedAfterMs / 1000d);
            z = ">" + trim(round1(observedS)) + "（观察窗结束仍未达到恢复判据）";
        }
        StringBuilder sb = new StringBuilder();
        if (!lockAcquired) {
            sb.append("DDL 在 ").append(opts.ddlLockWaitTimeoutS())
                    .append("s 锁等待上限内未获得 MDL（errno=")
                    .append(ddlErrno == null ? "null" : ddlErrno)
                    .append(", SQLSTATE=").append(ddlSqlstate == null ? "null" : ddlSqlstate)
                    .append("），语句失败、未完成重建；负载曲线如实记录排队影响。");
        } else {
            sb.append("DDL 已执行（客户端耗时 ")
                    .append(ddlWaitedMs == null ? "-" : ddlWaitedMs).append(" ms）。");
        }
        // 规定主句式：QPS 从 X 掉到 Y，恢复用了 Z 秒
        sb.append("QPS 从 ").append(x).append(" 掉到 ").append(y);
        if (dropPct != null) {
            sb.append("（-").append(trim(round1(dropPct))).append("%）");
        }
        sb.append("，恢复用了 ").append(z).append(" 秒。");
        return sb.toString();
    }

    private static int maxInt(List<Point> points,
                              java.util.function.Function<Point, Integer> getter) {
        return points.stream().map(getter).filter(java.util.Objects::nonNull)
                .max(Integer::compare).orElse(0);
    }

    private static Double median(List<Double> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        List<Double> sorted = new ArrayList<>(values);
        sorted.sort(Comparator.naturalOrder());
        int n = sorted.size();
        if (n % 2 == 1) {
            return sorted.get(n / 2);
        }
        return (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0d;
    }

    private static Double round1(Double v) {
        return v == null ? null : Math.round(v * 10.0d) / 10.0d;
    }

    private static Double round2(Double v) {
        return v == null ? null : Math.round(v * 100.0d) / 100.0d;
    }

    private static String trim(Double v) {
        if (v == null) {
            return "-";
        }
        // 紧凑输出：1000.0 -> "1000"，4.8 -> "4.8"，90.123 -> "90.12"
        return java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
    }
}
