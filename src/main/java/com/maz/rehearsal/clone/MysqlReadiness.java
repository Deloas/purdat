package com.maz.rehearsal.clone;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * 克隆实例就绪探活：docker 状态 + JDBC SELECT 1 + performance_schema 可查（逻辑/物理路径共用）。
 */
@Component
public class MysqlReadiness {

    private static final Logger log = LoggerFactory.getLogger(MysqlReadiness.class);

    private final DockerCli docker;

    public MysqlReadiness(DockerCli docker) {
        this.docker = docker;
    }

    public void waitReady(String containerName, int port, String password, int timeoutS) {
        long deadline = System.currentTimeMillis() + timeoutS * 1000L;
        Exception last = null;
        String url = "jdbc:mysql://127.0.0.1:" + port + "/?useSSL=false&allowPublicKeyRetrieval=true"
                + "&serverTimezone=Asia/Shanghai&connectTimeout=2000&socketTimeout=2000";
        while (System.currentTimeMillis() < deadline) {
            if (!docker.isRunning(containerName)) {
                throw new CloneProvisioner.CloneException("CONTAINER_EXITED",
                        "容器 " + containerName + " 启动后退出。日志尾部:\n" + docker.logs(containerName));
            }
            try (Connection c = DriverManager.getConnection(url, "root", password);
                 Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT 1")) {
                rs.next();
                // 额外等待系统表/性能 schema 完全就绪（首次初始化后立即查 p_s 偶发不可用）
                try (Statement st2 = c.createStatement();
                     ResultSet rs2 = st2.executeQuery(
                             "SELECT COUNT(*) FROM performance_schema.events_stages_history_long")) {
                    rs2.next();
                }
                log.info("[provision] {} MySQL 就绪 (port {})", containerName, port);
                return;
            } catch (Exception e) {
                last = e;
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new CloneProvisioner.CloneException("WAIT_INTERRUPTED", "等待 MySQL 就绪被中断", ie);
                }
            }
        }
        throw new CloneProvisioner.CloneException("MYSQL_NOT_READY",
                "容器 " + containerName + " 在 " + timeoutS + "s 内未就绪: "
                        + (last == null ? "timeout" : last.getMessage()));
    }
}
