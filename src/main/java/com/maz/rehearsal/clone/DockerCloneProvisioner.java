package com.maz.rehearsal.clone;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 逻辑克隆兜底路径（规格 §3.5 原路径）：docker 起空实例 → SHOW CREATE + JDBC 批量搬数 → ANALYZE/校验。
 * VS-2 起默认主路径是 {@link PhysicalCloneProvisioner}（CLONE LOCAL DATA DIRECTORY），
 * 本类由 {@link RoutingCloneProvisioner} 在显式 LOGICAL 或物理路径降级时调用。
 * 纪律：同一时间只允许存在一个 rh-run-* 测量容器（编排层单飞 + 元数据 GET_LOCK 保证）；
 * 容器在 orchestrator finally 中强制 rm -f。
 */
@Component
public class DockerCloneProvisioner implements CloneProvisioner {

    private static final Logger log = LoggerFactory.getLogger(DockerCloneProvisioner.class);

    private final DockerCli docker;
    private final LogicalCloner cloner;
    private final MysqlReadiness readiness;

    public DockerCloneProvisioner(DockerCli docker, LogicalCloner cloner, MysqlReadiness readiness) {
        this.docker = docker;
        this.cloner = cloner;
        this.readiness = readiness;
    }

    @Override
    public CloneHandle provision(CloneRequest req) {
        long t0 = System.currentTimeMillis();
        String suffix = ClonePaths.suffix(req.runCode());
        String containerName = ClonePaths.containerName(req.containerNamePrefix(), suffix);
        int port = req.hostPort() > 0 ? req.hostPort() : PortPicker.freePort();
        List<String> warnings = new ArrayList<>();

        // 残留同名容器先清理（上次运行崩溃的善后，不碰非 rh-run-* 容器）
        if (docker.containerExists(containerName)) {
            log.warn("发现残留容器 {}，先强制删除", containerName);
            docker.removeForce(containerName);
        }

        List<String> args = new ArrayList<>(List.of(
                "run", "-d", "--name", containerName,
                "-p", port + ":3306",
                "-e", "MYSQL_ROOT_PASSWORD=" + req.rootPassword(),
                "-e", "MYSQL_DATABASE=" + req.schemaName(),
                req.image(),
                "--innodb-buffer-pool-size=" + req.bufferPoolBytes(),
                "--performance-schema=ON",
                "--local-infile=ON"
        ));
        DockerCli.Result run = docker.run(args, 120);
        if (!run.ok()) {
            throw new CloneException("CONTAINER_START_FAILED",
                    "docker run 失败: " + run.stderr());
        }
        log.info("[logical-clone] 容器 {} 已启动 hostPort={}", containerName, port);

        readiness.waitReady(containerName, port, req.rootPassword(), req.startupTimeoutS());
        // 「起临时实例」段包含 docker run + mysqld 初始化 + JDBC 探活成功（AC-1 真实墙钟）
        long tStartContainer = System.currentTimeMillis() - t0;

        CloneHandle base = new CloneHandle(req.runCode(), containerName, "127.0.0.1", port,
                "root", req.rootPassword(), req.schemaName(),
                "jdbc:mysql://127.0.0.1:" + port + "/" + req.schemaName()
                        + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai",
                System.currentTimeMillis(), warnings, null, tStartContainer, 0, 0,
                ClonePathPolicy.LOGICAL, ClonePathPolicy.LOGICAL, null,
                null, null, null, null, null, null, null);

        long c0 = System.currentTimeMillis();
        List<CloneStats.TableCloneStat> cloned = cloner.cloneData(req, base);
        long logicalMs = System.currentTimeMillis() - c0;

        long v0 = System.currentTimeMillis();
        CloneStats stats = cloner.verify(req, base, cloned);
        long verifyMs = System.currentTimeMillis() - v0;

        return new CloneHandle(base.runCode(), base.containerName(), base.host(), base.port(),
                base.user(), base.password(), base.schema(), base.jdbcUrl(),
                base.startedAtEpochMs(), warnings, stats, tStartContainer, logicalMs, verifyMs,
                ClonePathPolicy.LOGICAL, ClonePathPolicy.LOGICAL, null,
                null, null, null, null, null, null, null);
    }

    @Override
    public void destroy(CloneHandle handle) {
        if (handle == null) {
            return;
        }
        docker.removeForce(handle.containerName());
    }
}
