package com.maz.rehearsal.clone;

import com.maz.rehearsal.cleanup.RehearsalLabels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 逻辑克隆兜底路径（规格 §3.5 原路径）：docker 起空实例 → SHOW CREATE + JDBC 批量搬数 → ANALYZE/校验。
 * 默认主路径是 {@link PhysicalCloneProvisioner}（CLONE LOCAL DATA DIRECTORY），
 * 本类由 {@link RoutingCloneProvisioner} 在显式 LOGICAL 或物理路径降级时调用。
 *
 * <p>默认先走 {@link WarmDatadirTemplate} 预热 datadir（卷内复制 + 已初始化 datadir 起实例，
 * 规避 ~25s 的 mysqld --initialize 冷启税）；预热准备或预热实例启动/就绪失败时，
 * 自动清理并回退到本类原始的空卷冷启路径，正确性校验（COUNT/CHECKSUM）与降级语义不变。
 *
 * <p>纪律：同一时间只允许存在一个 rh-run-* 测量容器（编排层单飞 + 元数据 GET_LOCK 保证）；
 * 容器在 orchestrator finally 中强制 rm -f；预热产生的 rh-run-data-* 一次性卷由 {@link #destroy} 删除，
 * 预热模板卷 rh-warm-datadir 是 fixture 资源，保留复用。
 */
@Component
public class DockerCloneProvisioner implements CloneProvisioner {

    private static final Logger log = LoggerFactory.getLogger(DockerCloneProvisioner.class);

    private final DockerCli docker;
    private final LogicalCloner cloner;
    private final MysqlReadiness readiness;
    private final WarmDatadirTemplate warmTemplate;

    public DockerCloneProvisioner(DockerCli docker, LogicalCloner cloner, MysqlReadiness readiness,
                                  WarmDatadirTemplate warmTemplate) {
        this.docker = docker;
        this.cloner = cloner;
        this.readiness = readiness;
        this.warmTemplate = warmTemplate;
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

        // 预热路径：模板卷 → 一次性 run 卷（卷内复制）；任何准备失败都退回冷启
        String runVolume = null;
        boolean warmUsed = false;
        if (req.warmDatadirEnabled()) {
            String candidateVolume = "rh-run-data-" + suffix;
            try {
                WarmDatadirTemplate.WarmTemplate template = warmTemplate.ensure(req);
                long copyMs = warmTemplate.copyToRunVolume(req, candidateVolume);
                runVolume = candidateVolume;
                warmUsed = true;
                warnings.add("WARM_DATADIR: 模板 " + template.volume()
                        + (template.reused() ? " 复用" : " 新建")
                        + "，卷内复制 " + copyMs + "ms → " + runVolume);
            } catch (RuntimeException e) {
                log.warn("[logical-clone] 预热准备失败，回退原生冷启: {}", e.toString());
                warnings.add("WARM_DATADIR_FALLBACK: " + e.getClass().getSimpleName() + " " + e.getMessage());
                warmTemplate.discardRunVolume(candidateVolume);
                runVolume = null;
                warmUsed = false;
            }
        }

        if (warmUsed) {
            try {
                launchAndAwait(req, warmStartArgs(req, containerName, port, runVolume, suffix),
                        containerName, port);
                // 模板只含系统库；冷启路径由 MYSQL_DATABASE 自动建 exp3，预热路径必须显式补建，
                // 否则 LogicalCloner 的 JDBC URL 带 /<schema>，获取连接即 1049 Unknown database。
                ensureSchema(req, port);
            } catch (RuntimeException warmFailure) {
                // 预热实例起不来/不健康/建库失败：清理预热产物，用原始空卷冷启重试一次，不牺牲可用性
                log.warn("[logical-clone] 预热实例启动/就绪/建库失败，清理后回退冷启: {}", warmFailure.toString());
                warnings.add("WARM_START_FAILED_RETRY_COLD: " + warmFailure.getMessage());
                docker.removeForce(containerName);
                warmTemplate.discardRunVolume(runVolume);
                runVolume = null;
                warmUsed = false;
                launchAndAwait(req, coldStartArgs(req, containerName, port), containerName, port);
            }
        } else {
            launchAndAwait(req, coldStartArgs(req, containerName, port), containerName, port);
        }

        // 「起临时实例」段包含（预热时：模板探测+卷内复制+docker run+mysqld 启动+建库；
        // 冷启时：docker run + mysqld --initialize）+ JDBC 探活成功（真实墙钟）
        long tStartContainer = System.currentTimeMillis() - t0;

        try {
            CloneHandle base = new CloneHandle(req.runCode(), containerName, "127.0.0.1", port,
                    "root", req.rootPassword(), req.schemaName(),
                    "jdbc:mysql://127.0.0.1:" + port + "/" + req.schemaName()
                            + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai",
                    System.currentTimeMillis(), warnings, null, tStartContainer, 0, 0,
                    ClonePathPolicy.LOGICAL, ClonePathPolicy.LOGICAL, null,
                    null, null, null, null, null, warmUsed ? runVolume : null);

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
                    null, null, null, null, null, warmUsed ? runVolume : null);
        } catch (RuntimeException e) {
            // provision 未成功返回句柄时编排层 finally 拿不到 handle，无法清理；
            // 这里兜底删除测量容器与预热一次性卷，堵住 clone/verify 失败的资源泄漏
            // （冷启路径同样受益；不碰 fixture 级模板卷 rh-warm-datadir）。
            log.warn("[logical-clone] 克隆/校验失败，兜底清理容器 {} 与卷 {}", containerName, runVolume);
            docker.removeForce(containerName);
            if (warmUsed) {
                warmTemplate.discardRunVolume(runVolume);
            }
            throw e;
        }
    }

    @Override
    public void destroy(CloneHandle handle) {
        if (handle == null) {
            return;
        }
        docker.removeForce(handle.containerName());
        // LOGICAL 预热句柄的 stageVolume 字段复用承载一次性数据卷 rh-run-data-*；
        // CLONE 句柄不会进入本方法（Routing 按 actualMethod 分发到 PhysicalCloneProvisioner），
        // 这里再用 actualMethod 双保险，绝不能误删共享克隆卷 slice-clone-stage。
        if (ClonePathPolicy.LOGICAL.equals(handle.actualMethod()) && handle.stageVolume() != null) {
            warmTemplate.discardRunVolume(handle.stageVolume());
        }
    }

    // ------------------------------------------------------------------
    // 启动参数
    // ------------------------------------------------------------------

    /** 原始冷启：空匿名卷 + root 口令 + 业务库名，entrypoint 执行 mysqld --initialize（~25s）。 */
    private List<String> coldStartArgs(CloneRequest req, String containerName, int port) {
        List<String> args = new ArrayList<>(List.of(
                "run", "-d", "--name", containerName));
        args.addAll(RehearsalLabels.labelArgs(req.runCode()));
        args.addAll(List.of(
                "-p", port + ":3306",
                "-e", "MYSQL_ROOT_PASSWORD=" + req.rootPassword(),
                "-e", "MYSQL_DATABASE=" + req.schemaName(),
                req.image(),
                "--innodb-buffer-pool-size=" + req.bufferPoolBytes(),
                "--performance-schema=ON",
                "--local-infile=ON"
        ));
        return args;
    }

    /**
     * 预热启动：一次性 run 卷（已含初始化好的系统库 datadir）直接挂到 /var/lib/mysql；
     * 禁止再传 MYSQL_ROOT_PASSWORD/MYSQL_DATABASE（否则 entrypoint 误入初始化分支），
     * root 口令沿用模板构建时的 req.rootPassword()。
     */
    private List<String> warmStartArgs(CloneRequest req, String containerName, int port,
                                       String runVolume, String suffix) {
        List<String> args = new ArrayList<>(List.of(
                "run", "-d", "--name", containerName));
        args.addAll(RehearsalLabels.labelArgs(req.runCode()));
        args.addAll(List.of(
                "-p", port + ":3306",
                "-v", runVolume + ":/var/lib/mysql",
                req.image(),
                "--innodb-buffer-pool-size=" + req.bufferPoolBytes(),
                "--performance-schema=ON",
                "--local-infile=ON",
                // 双保险：复制后已删 auto.cnf，显式唯一 server-id 避免同机标识冲突
                "--server-id=" + (30000 + Math.floorMod(suffix.hashCode(), 40000))
        ));
        return args;
    }

    /** 预热实例上补建业务库（等价冷启 entrypoint 的 MYSQL_DATABASE 行为），幂等。 */
    private void ensureSchema(CloneRequest req, int port) {
        String url = "jdbc:mysql://127.0.0.1:" + port
                + "/?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai";
        try (Connection c = DriverManager.getConnection(url, "root", req.rootPassword());
             Statement st = c.createStatement()) {
            st.execute("CREATE DATABASE IF NOT EXISTS `" + req.schemaName()
                    + "` CHARACTER SET utf8mb4");
            log.info("[logical-clone] 预热实例 {} 已确保业务库 `{}` 存在", port, req.schemaName());
        } catch (SQLException e) {
            throw new CloneProvisioner.CloneException("WARM_SCHEMA_INIT_FAILED",
                    "预热实例创建业务库 " + req.schemaName() + " 失败: " + e.getMessage(), e);
        }
    }

    private void launchAndAwait(CloneRequest req, List<String> args, String containerName, int port) {
        DockerCli.Result run = docker.run(args, 120);
        if (!run.ok()) {
            throw new CloneProvisioner.CloneException("CONTAINER_START_FAILED",
                    "docker run 失败: " + run.stderr());
        }
        log.info("[logical-clone] 容器 {} 已启动 hostPort={} args={}", containerName, port,
                String.join(" ", args));
        readiness.waitReady(containerName, port, req.rootPassword(), req.startupTimeoutS());
    }
}
