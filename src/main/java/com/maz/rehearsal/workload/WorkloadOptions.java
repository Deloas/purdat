package com.maz.rehearsal.workload;

import com.maz.rehearsal.clone.CloneHandle;
import com.maz.rehearsal.clone.ClonePaths;
import com.maz.rehearsal.common.config.AppProperties;
import com.maz.rehearsal.web.ApiDtos;

/**
 * 一次 QPS_IMPACT 测量的全部生效参数（请求覆盖 + app.workload 默认值合并后的不可变结果）。
 * 并发/时长/表规模/seed/脚本/镜像/精确命令都会进报告，保证可照单复现。
 */
public record WorkloadOptions(
        String source,
        String image,
        String networkName,
        String containerName,
        String prepareContainerName,
        String targetHost,
        int targetPort,
        String dbUser,
        String dbPassword,
        String schema,
        String script,
        int tables,
        int tableSize,
        int threads,
        int durationS,
        int warmupS,
        int reportIntervalS,
        long seed,
        int percentile,
        int ddlLockWaitTimeoutS,
        double recoveryThreshold,
        int recoveryConsecutive,
        int prepareTimeoutS,
        int runTimeoutS,
        // 资源归属身份：打在 rh-sb-* 容器与 rhbench-* 网络的 com.maz.rehearsal.run 标签上，
        // 供硬崩溃孤儿回收器判定归属 run（含 repeat 子轮码）
        String runCode
) {

    public static WorkloadOptions resolve(AppProperties.Workload d,
                                          ApiDtos.WorkloadRequest override,
                                          String runCode,
                                          CloneHandle handle,
                                          String schema) {
        if (d == null) {
            throw new IllegalStateException("app.workload 配置缺失，无法执行 QPS_IMPACT 场景");
        }
        ApiDtos.WorkloadRequest o = override;
        String suffix = ClonePaths.suffix(runCode);
        String source = pick(o == null ? null : o.source(), d.source(), "SYSBENCH").trim().toUpperCase();
        String networkPrefix = d.networkPrefix() == null || d.networkPrefix().isBlank()
                ? "rhbench-" : d.networkPrefix();
        String containerPrefix = d.containerPrefix() == null || d.containerPrefix().isBlank()
                ? "rh-sb-" : d.containerPrefix();
        String script = pick(o == null ? null : o.script(), d.script(), "oltp_read_write");
        int threads = pickInt(o == null ? null : o.threads(), d.threads(), 8);
        int durationS = pickInt(o == null ? null : o.durationS(), d.durationS(), 75);
        int warmupS = pickInt(o == null ? null : o.warmupS(), d.warmupS(), 15);
        int tableSize = pickInt(o == null ? null : o.tableSize(), d.tableSize(), 100_000);
        int reportIntervalS = pickInt(o == null ? null : o.reportIntervalS(), d.reportIntervalS(), 1);
        long seed = pickLong(o == null ? null : o.seed(), d.seed(), 42L);
        int ddlLockTimeoutS = pickInt(o == null ? null : o.ddlLockWaitTimeoutS(),
                d.ddlLockWaitTimeoutS(), 30);
        double recoveryThreshold = pickDouble(o == null ? null : o.recoveryThreshold(),
                d.recoveryThreshold(), 0.9d);
        int recoveryConsecutive = pickInt(o == null ? null : o.recoveryConsecutive(),
                d.recoveryConsecutive(), 3);
        return new WorkloadOptions(
                source,
                d.image(),
                networkPrefix + suffix,
                containerPrefix + suffix,
                containerPrefix + "prep-" + suffix,
                handle.containerName(),
                3306,
                d.dbUser(),
                d.dbPassword(),
                schema,
                script,
                d.tables(),
                tableSize,
                threads,
                durationS,
                warmupS,
                reportIntervalS,
                seed,
                d.percentile() <= 0 ? 99 : d.percentile(),
                ddlLockTimeoutS,
                recoveryThreshold,
                recoveryConsecutive,
                d.prepareTimeoutS(),
                d.runTimeoutS(),
                runCode);
    }

    private static String pick(String requestValue, String defaultValue, String fallback) {
        if (requestValue != null && !requestValue.isBlank()) {
            return requestValue;
        }
        if (defaultValue != null && !defaultValue.isBlank()) {
            return defaultValue;
        }
        return fallback;
    }

    private static int pickInt(Integer requestValue, int defaultValue, int fallback) {
        if (requestValue != null && requestValue > 0) {
            return requestValue;
        }
        return defaultValue > 0 ? defaultValue : fallback;
    }

    private static long pickLong(Long requestValue, long defaultValue, long fallback) {
        if (requestValue != null && requestValue > 0) {
            return requestValue;
        }
        return defaultValue > 0 ? defaultValue : fallback;
    }

    private static double pickDouble(Double requestValue, double defaultValue, double fallback) {
        if (requestValue != null && requestValue > 0 && requestValue < 1) {
            return requestValue;
        }
        return defaultValue > 0 && defaultValue < 1 ? defaultValue : fallback;
    }
}
