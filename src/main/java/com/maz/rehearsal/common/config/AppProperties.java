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
        String benchLockName
) {
    public record Target(String name, String host, int port, String user,
                         String password, String defaultSchema) {}

    public record Clone(String image, String rootPassword, int hostPort,
                        long bufferPoolBytes, String containerNamePrefix,
                        int startupTimeoutS, int batchSize, int fetchSize,
                        // VS-2：CLONE 物理路径为默认主路径（实验记录 §6.6），LOGICAL 仅兜底
                        String method,                 // CLONE | LOGICAL
                        boolean logicalFallback,       // CLONE 失败后是否自动降级逻辑克隆
                        String sourceContainer,        // donor 容器名（CLONE LOCAL 在其内执行）
                        String donorCloneBase,         // donor 内共享克隆卷挂载点（默认 /clone-target）
                        String stageVolume) {          // 共享克隆命名卷（挂到 donor:donorCloneBase）
    }

    public record Execution(int lockWaitTimeoutS, int hardTimeoutS,
                            long longTrxThresholdS,    // innodb_trx 长事务阈值（秒）
                            boolean longTrxBlockDdl) {} // 预检命中非演练长事务时是否阻断 DDL
}
