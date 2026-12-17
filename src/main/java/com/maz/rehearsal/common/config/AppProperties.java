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
                        int startupTimeoutS, int batchSize, int fetchSize) {}

    public record Execution(int lockWaitTimeoutS, int hardTimeoutS) {}
}
