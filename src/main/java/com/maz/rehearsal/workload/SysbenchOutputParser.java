package com.maz.rehearsal.workload;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * sysbench 1.0.17 文本输出解析（纯函数，不碰 Docker/DB）。
 *
 * <p>真实 interval 行（OLTP，{@code --report-interval=1 --percentile=99}）形如：
 * <pre>{@code
 * [ 1s ] thds: 8 tps: 123.45 qps: 2468.90 (r/w/o: 1851.60/493.78/123.52) lat (ms,99%): 42.10 err/s: 0.00 reconn/s: 0.00
 * }</pre>
 * CPU 自检行用 {@code eps:} 且没有 qps，解析器只收录带 qps 的 OLTP 行。
 * 末段 {@code transactions:/queries:/Latency (ms):/Histogram} 全部容错解析；
 * 任何一段缺失误返回 null/空列表，由上层记 caveat，不允许编数字。
 */
public final class SysbenchOutputParser {

    private SysbenchOutputParser() {
    }

    /** 单个 1s interval 的负载端视图；latencyPctMs 是该行 percentile（请求为 99）值。 */
    public record IntervalPoint(int second, int threads, Double tps, Double qps,
                                Double latencyPctMs, Double errorsPerSec) {}

    /** histogram 桶：上界毫秒 + 桶内事件数（sysbench 跳过空桶，不影响百分位近似）。 */
    public record HistogramBucket(double upperMs, long count) {}

    public record SysbenchResult(
            String version,
            List<IntervalPoint> intervals,
            Long transactions,
            Double transactionsPerSec,
            Long queries,
            Double queriesPerSec,
            Double latencyMinMs,
            Double latencyAvgMs,
            Double latencyMaxMs,
            Double latencyP95Ms,
            Double latencyP99Ms,
            Double latencySumMs,
            List<HistogramBucket> histogram,
            List<String> parseWarnings) {}

    // [ 1s ] thds: 8 tps: 1.00 qps: 2.00 (r/w/o: ...) lat (ms,99%): 3.00 err/s: 0.00 reconn/s: 0.00
    private static final Pattern INTERVAL = Pattern.compile(
            "^\\[\\s*(\\d+)s\\s*]\\s+thds:\\s*(\\d+)\\s+"
                    + "(?:tps|eps):\\s*([0-9.]+)\\s+qps:\\s*([0-9.]+).*?"
                    + "lat \\(ms,\\d+%\\):\\s*([0-9.]+)"
                    + "(?:.*?err/s:\\s*([0-9.]+))?");

    private static final Pattern VERSION = Pattern.compile("sysbench\\s+([0-9][0-9A-Za-z.\\-]*)");
    private static final Pattern TX = Pattern.compile(
            "transactions:\\s*(\\d+)\\s*\\(([0-9.]+)\\s*per sec\\.\\)");
    private static final Pattern QUERIES = Pattern.compile(
            "(?m)^\\s*queries:\\s*(\\d+)\\s*\\(([0-9.]+)\\s*per sec\\.\\)");
    private static final Pattern LAT_LINE = Pattern.compile(
            "(?m)^\\s*(min|avg|max|sum|95th percentile|99th percentile):\\s*([0-9.]+)");
    // 实测 sysbench 1.0.17 --histogram=on 的真实格式（severalnines/sysbench 镜像，
    // 2026-12 RH-20261217-0019 原始输出 319 个桶行，全部长这样；没有方括号计数）：
    //       0.163 |                                         1
    //       0.176 |*                                        22
    // 即：桶上界 + 空格 + '|' + 星条 + 行尾计数。旧版臆测的 'value [count] |' 格式不匹配真实输出。
    private static final Pattern HIST_BUCKET = Pattern.compile(
            "(?m)^\\s*([0-9]+(?:\\.[0-9]+)?)\\s+\\|[ \\t*]*([0-9]+)[ \\t]*$");

    public static SysbenchResult parse(String output) {
        List<String> warnings = new ArrayList<>();
        if (output == null || output.isBlank()) {
            return new SysbenchResult(null, List.of(), null, null, null, null,
                    null, null, null, null, null, null, List.of(),
                    List.of("sysbench 输出为空，负载端统计不可用"));
        }

        String version = null;
        Matcher vm = VERSION.matcher(output);
        if (vm.find()) {
            version = vm.group(1);
        }

        List<IntervalPoint> intervals = new ArrayList<>();
        for (String line : output.split("\\R")) {
            Matcher m = INTERVAL.matcher(line.trim());
            if (m.find()) {
                try {
                    intervals.add(new IntervalPoint(
                            Integer.parseInt(m.group(1)),
                            Integer.parseInt(m.group(2)),
                            parseDoubleOrNull(m.group(3)),
                            parseDoubleOrNull(m.group(4)),
                            parseDoubleOrNull(m.group(5)),
                            m.group(6) == null ? null : parseDoubleOrNull(m.group(6))));
                } catch (RuntimeException e) {
                    warnings.add("interval 行解析失败已跳过: " + line);
                }
            }
        }

        Long transactions = null;
        Double txPerSec = null;
        Matcher txm = TX.matcher(output);
        if (txm.find()) {
            transactions = Long.parseLong(txm.group(1));
            txPerSec = parseDoubleOrNull(txm.group(2));
        } else {
            warnings.add("未解析到 transactions 汇总行");
        }

        Long queries = null;
        Double qPerSec = null;
        Matcher qm = QUERIES.matcher(output);
        if (qm.find()) {
            queries = Long.parseLong(qm.group(1));
            qPerSec = parseDoubleOrNull(qm.group(2));
        }

        Double min = null, avg = null, max = null, p95 = null, p99 = null, sum = null;
        Matcher lm = LAT_LINE.matcher(output);
        while (lm.find()) {
            Double v = parseDoubleOrNull(lm.group(2));
            switch (lm.group(1)) {
                case "min" -> min = v;
                case "avg" -> avg = v;
                case "max" -> max = v;
                case "sum" -> sum = v;
                case "95th percentile" -> p95 = v;
                case "99th percentile" -> p99 = v;
                default -> { }
            }
        }

        List<HistogramBucket> histogram = new ArrayList<>();
        Matcher hm = HIST_BUCKET.matcher(output);
        while (hm.find()) {
            Double upper = parseDoubleOrNull(hm.group(1));
            if (upper != null) {
                histogram.add(new HistogramBucket(upper, Long.parseLong(hm.group(2))));
            }
        }
        if (p95 == null && !histogram.isEmpty()) {
            p95 = percentileFromHistogram(histogram, 0.95d);
        }
        if (p99 == null && !histogram.isEmpty()) {
            p99 = percentileFromHistogram(histogram, 0.99d);
        }
        if (intervals.isEmpty()) {
            warnings.add("未解析到任何 OLTP interval 行（检查 --report-interval 与脚本输出格式）");
        }
        return new SysbenchResult(version, List.copyOf(intervals), transactions, txPerSec,
                queries, qPerSec, min, avg, max, p95, p99, sum,
                List.copyOf(histogram), List.copyOf(warnings));
    }

    /**
     * 从 sysbench histogram 桶近似百分位：累计计数首次达到 p*N 的桶上界。
     * 空桶被跳过、桶宽非均匀，因此结果是桶粒度近似值，报告中按近似值标注。
     */
    public static Double percentileFromHistogram(List<HistogramBucket> buckets, double p) {
        if (buckets == null || buckets.isEmpty()) {
            return null;
        }
        long total = buckets.stream().mapToLong(HistogramBucket::count).sum();
        if (total <= 0) {
            return null;
        }
        double target = p * total;
        long cumulative = 0;
        for (HistogramBucket b : buckets) {
            cumulative += b.count();
            if (cumulative >= target) {
                return b.upperMs();
            }
        }
        return buckets.get(buckets.size() - 1).upperMs();
    }

    private static Double parseDoubleOrNull(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return Double.parseDouble(s.trim().toLowerCase(Locale.ROOT));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
