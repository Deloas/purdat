package com.maz.rehearsal.clone;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 基于本机 docker 的一次性 MySQL 8.0 克隆实例（规格 §5.1/§7）。
 * 纪律：同一时间只允许存在一个 rh-run-* 测量容器（由编排层单飞 + 元数据 GET_LOCK 保证）；
 * 容器在 orchestrator finally 中强制 rm -f。
 */
@Component
public class DockerCloneProvisioner implements CloneProvisioner {

    private static final Logger log = LoggerFactory.getLogger(DockerCloneProvisioner.class);

    private final DockerCli docker;
    private final LogicalCloner cloner;

    public DockerCloneProvisioner(DockerCli docker, LogicalCloner cloner) {
        this.docker = docker;
        this.cloner = cloner;
    }

    @Override
    public CloneHandle provision(CloneRequest req) {
        long t0 = System.currentTimeMillis();
        String containerName = req.containerNamePrefix()
                + req.runCode().toLowerCase().replaceAll("[^a-z0-9_.-]", "-");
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
        log.info("[provision] 容器 {} 已启动 hostPort={}", containerName, port);

        waitForMysql(containerName, port, req.rootPassword(), req.startupTimeoutS());
        // 「起临时实例」段包含 docker run + mysqld 初始化 + JDBC 探活成功（AC-1 真实墙钟）
        long tStartContainer = System.currentTimeMillis() - t0;

        CloneHandle base = new CloneHandle(req.runCode(), containerName, "127.0.0.1", port,
                "root", req.rootPassword(), req.schemaName(),
                "jdbc:mysql://127.0.0.1:" + port + "/" + req.schemaName()
                        + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai",
                System.currentTimeMillis(), warnings, null, tStartContainer, 0, 0);

        long c0 = System.currentTimeMillis();
        List<CloneStats.TableCloneStat> cloned = cloner.cloneData(req, base);
        long logicalMs = System.currentTimeMillis() - c0;

        long v0 = System.currentTimeMillis();
        CloneStats stats = cloner.verify(req, base, cloned);
        long verifyMs = System.currentTimeMillis() - v0;

        return new CloneHandle(base.runCode(), base.containerName(), base.host(), base.port(),
                base.user(), base.password(), base.schema(), base.jdbcUrl(),
                base.startedAtEpochMs(), warnings, stats, tStartContainer, logicalMs, verifyMs);
    }

    @Override
    public void destroy(CloneHandle handle) {
        if (handle == null) {
            return;
        }
        docker.removeForce(handle.containerName());
    }

    /** JDBC 探活：docker exec mysqladmin 与直连双保险，直到能执行 SELECT 1。 */
    private void waitForMysql(String containerName, int port, String password, int timeoutS) {
        long deadline = System.currentTimeMillis() + timeoutS * 1000L;
        SQLExceptionHolder last = new SQLExceptionHolder();
        String url = "jdbc:mysql://127.0.0.1:" + port + "/?useSSL=false&allowPublicKeyRetrieval=true"
                + "&serverTimezone=Asia/Shanghai&connectTimeout=2000&socketTimeout=2000";
        while (System.currentTimeMillis() < deadline) {
            if (!docker.isRunning(containerName)) {
                String logs = docker.logs(containerName);
                throw new CloneException("CONTAINER_EXITED",
                        "容器 " + containerName + " 启动后退出。日志尾部:\n" + logs);
            }
            try (Connection c = DriverManager.getConnection(url, "root", password);
                 Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT 1")) {
                rs.next();
                // 额外等待系统表/性能 schema 完全就绪（首次初始化后立即查 p_s 偶发不可用）
                try (Statement st2 = c.createStatement();
                     ResultSet rs2 = st2.executeQuery("SELECT COUNT(*) FROM performance_schema.events_stages_history_long")) {
                    rs2.next();
                }
                log.info("[provision] {} MySQL 就绪 (port {})", containerName, port);
                return;
            } catch (Exception e) {
                last.e = e;
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new CloneException("WAIT_INTERRUPTED", "等待 MySQL 就绪被中断", ie);
                }
            }
        }
        throw new CloneException("MYSQL_NOT_READY",
                "容器 " + containerName + " 在 " + timeoutS + "s 内未就绪: "
                        + (last.e == null ? "timeout" : last.e.getMessage()));
    }

    private static final class SQLExceptionHolder {
        Exception e;
    }
}
