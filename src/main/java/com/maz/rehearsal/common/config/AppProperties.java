package com.maz.rehearsal.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Name;

/** application.yml 中 app.* 配置（规格 §7 开放问题 2/8：目标与容器参数全部配置化）。 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        Target target,
        // clone 是 Object 的受保护方法名，不能做 record 组件，用 @Name 保住 yml 键 app.clone
        @Name("clone") Clone cloneConfig,
        Execution execution,
        // QPS_IMPACT 场景的可插拔负载源默认参数（sysbench 为首个实现）
        Workload workload,
        String benchLockName,
        // 硬崩溃残留（rh-run-*/rh-sb-*/rhbench-* 及一次性卷）的标签化孤儿回收
        Reaper reaper
) {
    public record Target(String name, String host, int port, String user,
                         String password, String defaultSchema) {}

    public record Clone(String image, String rootPassword, int hostPort,
                        long bufferPoolBytes, String containerNamePrefix,
                        int startupTimeoutS, int batchSize, int fetchSize,
                        // CLONE 物理路径为默认主路径（实验记录 §6.6），LOGICAL 仅兜底
                        String method,                 // CLONE | LOGICAL
                        boolean logicalFallback,       // CLONE 失败后是否自动降级逻辑克隆
                        String sourceContainer,        // donor 容器名（CLONE LOCAL 在其内执行）
                        String donorCloneBase,         // donor 内共享克隆卷挂载点（默认 /clone-target）
                        String stageVolume,            // 共享克隆命名卷（挂到 donor:donorCloneBase）
                        // LOGICAL 冷启税治理——预初始化干净 datadir 模板，run 时卷内复制
                        boolean warmDatadirEnabled,    // app.clone.warm-datadir-enabled（默认 true）
                        String warmVolume) {           // 预热模板命名卷（默认 rh-warm-datadir）
    }

    public record Execution(int lockWaitTimeoutS, int hardTimeoutS,
                            long longTrxThresholdS,    // innodb_trx 长事务阈值（秒）
                            boolean longTrxBlockDdl,   // 预检命中非演练长事务时是否阻断 DDL
                            // 负载下 history_long 全局环会被冲掉：DDL 期间旁路轮询 stage 的间隔（毫秒，<=0 用内置 100ms）
                            long stagePollIntervalMs) {}

    /**
     * 负载测量默认参数（app.workload）。请求场景里的 WorkloadRequest 可逐字段覆盖。
     * 所有计时字段都必须落进报告，保证一次测量可照单复现。
     */
    public record Workload(
            String source,                 // SYSBENCH（本轮唯一实现；为慢查询回放源留 SPI）
            String image,                  // sysbench 容器镜像
            String networkPrefix,          // 自建 user-defined bridge 名前缀（rhbench-<suffix>）
            String containerPrefix,        // 一次性 sysbench 容器名前缀（rh-sb-<suffix>）
            String dbUser,                 // 在克隆实例上临时创建的账号
            String dbPassword,
            String script,                 // sysbench 内置脚本名（oltp_read_write）
            int tables,                    // prepare 的 sbtest 表数量
            int tableSize,                 // 每张表行数
            int threads,                   // 并发度（=性能指纹必需字段 concurrency）
            int durationS,                 // sysbench --time 总时长（覆盖预热+DDL+恢复窗口）
            int warmupS,                   // Java 侧预热（sysbench 1.0.17 无 --warmup）
            int reportIntervalS,           // --report-interval
            long seed,                     // --rand-seed
            int percentile,                // --percentile（interval 行与末段百分位共用）
            int ddlLockWaitTimeoutS,       // 测量场景 DDL 会话 lock_wait_timeout 上限
            double recoveryThreshold,      // 恢复判据：QPS ≥ 基线 × 该比例
            int recoveryConsecutive,       // 连续 N 个采样点达标才算恢复
            int prepareTimeoutS,           // sysbench prepare 容器硬超时
            int runTimeoutS) {}            // sysbench run 容器硬超时（应 ≥ durationS+余量）

    /**
     * 孤儿回收器配置（app.reaper）。
     * 只回收带 com.maz.rehearsal.owner=purdat 标签、年龄超过 staleAfterMs
     * 且归属 run 在本进程非运行态的资源；禁止按名字前缀删除。
     */
    public record Reaper(
            boolean enabled,          // 默认 true，可由 ORPHAN_REAPER_ENABLED=false 关闭
            long intervalMs,          // 周期扫描间隔（默认 5 分钟）
            long staleAfterMs,        // 年龄阈值（默认 30 分钟）
            boolean reapVolumes) {}   // 是否回收带标签的一次性卷（rh-run-data-* 等）
}
