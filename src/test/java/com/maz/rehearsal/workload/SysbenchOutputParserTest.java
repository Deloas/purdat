package com.maz.rehearsal.workload;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * sysbench 1.0.17 输出解析夹具（VS-3）。
 * 文本按 severalnines/sysbench:latest 实测格式构造（OLTP interval 行 + 末段统计 + histogram）；
 * 真实 e2e 的原始日志另存 e2e-evidence/run-j-sysbench.log 做二次校准。
 */
class SysbenchOutputParserTest {

    private static final String SAMPLE = String.join("\n",
            "sysbench 1.0.17 (using bundled LuaJIT 2.1.0-beta2)",
            "Running the test with following options:",
            "Number of threads: 8",
            "Initializing random number generator from 42",
            "",
            "Threads started!",
            "",
            "[ 1s ] thds: 8 tps: 130.12 qps: 2602.34 (r/w/o: 1821.64/520.48/260.22) lat (ms,99%): 45.67 err/s: 0.00 reconn/s: 0.00",
            "[ 2s ] thds: 8 tps: 141.00 qps: 2820.01 (r/w/o: 1974.01/564.00/282.00) lat (ms,99%): 12.34 err/s: 0.00 reconn/s: 0.00",
            "[ 3s ] thds: 8 tps: 12.50 qps: 250.00 (r/w/o: 175.00/50.00/25.00) lat (ms,99%): 812.30 err/s: 0.00 reconn/s: 0.00",
            "",
            "SQL statistics:",
            "    queries performed:",
            "        read:                            60000",
            "        write:                           16000",
            "        other:                           8000",
            "        total:                           84000",
            "    transactions:                        4200   (140.00 per sec.)",
            "    queries:                             84000  (2800.00 per sec.)",
            "    ignored errors:                      0      (0.00 per sec.)",
            "    reconnects:                          0      (0.00 per sec.)",
            "",
            "General statistics:",
            "    total time:                          30.0012s",
            "    total number of events:              4200",
            "",
            "Latency (ms):",
            "         min:                                    1.20",
            "         avg:                                    7.89",
            "         max:                                  900.10",
            "         99th percentile:                       420.00",
            "         sum:                                33138.00",
            "",
            "Latency histogram (values are in milliseconds):",
            "       1.500 |**************************************** 1000",
            "       5.000 |******************************************************************************** 2000",
            "      12.000 |**************************************** 1000",
            "     420.000 |*                                                                    200",
            "",
            "Threads fairness:");

    @Test
    void parsesVersionIntervalsAndFinalStats() {
        SysbenchOutputParser.SysbenchResult r = SysbenchOutputParser.parse(SAMPLE);

        assertEquals("1.0.17", r.version());
        assertEquals(3, r.intervals().size());

        SysbenchOutputParser.IntervalPoint first = r.intervals().get(0);
        assertEquals(1, first.second());
        assertEquals(8, first.threads());
        assertEquals(130.12d, first.tps(), 0.001);
        assertEquals(2602.34d, first.qps(), 0.001);
        assertEquals(45.67d, first.latencyPctMs(), 0.001);
        assertEquals(0.0d, first.errorsPerSec(), 0.001);

        // DDL 窗口的掉点行必须被解析（第 3 秒 qps 250 / p99 812.3）
        SysbenchOutputParser.IntervalPoint dip = r.intervals().get(2);
        assertEquals(250.00d, dip.qps(), 0.001);
        assertEquals(812.30d, dip.latencyPctMs(), 0.001);

        assertEquals(4200L, r.transactions());
        assertEquals(140.00d, r.transactionsPerSec(), 0.001);
        assertEquals(84000L, r.queries());
        assertEquals(2800.00d, r.queriesPerSec(), 0.001);
        assertEquals(1.20d, r.latencyMinMs(), 0.001);
        assertEquals(7.89d, r.latencyAvgMs(), 0.001);
        assertEquals(900.10d, r.latencyMaxMs(), 0.001);
        assertEquals(420.00d, r.latencyP99Ms(), 0.001);
        // 样本给的是 99th 行，P95 缺失时由 histogram 近似
        assertNotNull(r.latencyP95Ms());
        assertTrue(r.latencyP95Ms() >= 5.0d && r.latencyP95Ms() <= 12.0d,
                "P95 应落在累计 95% 桶上界附近，实际=" + r.latencyP95Ms());
        assertEquals(4, r.histogram().size());
    }

    @Test
    void parsesVerbatimReal1017HistogramLines() {
        // 逐字取自 RH-20261217-0019 的 sysbench 1.0.17 真实输出（319 个同构桶行）
        String log = String.join("\n",
                "sysbench 1.0.17 (using bundled LuaJIT 2.1.0-beta2)",
                "Latency histogram (values are in milliseconds):",
                "       value  ------------- distribution ------------- count",
                "       0.163 |                                         1",
                "       0.176 |*                                        22",
                "       0.203 |******                                   213",
                "      52.890 |**************************************   5000",
                "     219.358 |                                         1",
                "",
                "SQL statistics:");
        SysbenchOutputParser.SysbenchResult r = SysbenchOutputParser.parse(log);

        assertEquals(5, r.histogram().size());
        assertEquals(0.163d, r.histogram().get(0).upperMs(), 1e-9);
        assertEquals(1L, r.histogram().get(0).count());
        assertEquals(0.176d, r.histogram().get(1).upperMs(), 1e-9);
        assertEquals(22L, r.histogram().get(1).count());
        assertEquals(52.890d, r.histogram().get(3).upperMs(), 1e-9);
        assertEquals(5000L, r.histogram().get(3).count());
        // 无显式 95th 行：total=5237，P95 累计落在 52.890 桶
        assertEquals(52.890d, r.latencyP95Ms(), 1e-9);
    }

    @Test
    void percentileFromHistogramIsCumulative() {
        List<SysbenchOutputParser.HistogramBucket> buckets = List.of(
                new SysbenchOutputParser.HistogramBucket(1.0, 50),
                new SysbenchOutputParser.HistogramBucket(10.0, 40),
                new SysbenchOutputParser.HistogramBucket(100.0, 10));
        // total=100；P95 累计到第 3 桶 -> 100
        assertEquals(100.0, SysbenchOutputParser.percentileFromHistogram(buckets, 0.95));
        // P50 在第 1 桶内 -> 1
        assertEquals(1.0, SysbenchOutputParser.percentileFromHistogram(buckets, 0.50));
        assertNull(SysbenchOutputParser.percentileFromHistogram(List.of(), 0.99));
    }

    @Test
    void emptyOutputYieldsWarningsInsteadOfFabricatedNumbers() {
        SysbenchOutputParser.SysbenchResult r = SysbenchOutputParser.parse("   ");
        assertNull(r.version());
        assertTrue(r.intervals().isEmpty());
        assertNull(r.transactions());
        assertTrue(r.parseWarnings().stream().anyMatch(w -> w.contains("输出为空")));
    }

    @Test
    void cpuStyleLineWithoutQpsIsIgnored() {
        // CPU 自检行用 eps 且无 qps，不得被误当成 OLTP interval
        String cpu = "[ 1s ] thds: 2 eps: 2373.77 lat (ms,95%): 1.08\n";
        SysbenchOutputParser.SysbenchResult r = SysbenchOutputParser.parse(cpu);
        assertTrue(r.intervals().isEmpty());
    }
}
