package com.maz.rehearsal.clone;

import com.maz.rehearsal.cleanup.RehearsalLabels;
import com.maz.rehearsal.common.model.DbObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * CLONE 物理克隆主路径（规格 §3.5；实验记录 §4.1–§4.7/§6.6）。
 *
 * <p>消除 Windows 宿主中转税：克隆目标直接落在 donor 已挂载的共享命名卷上，
 * 不再「docker cp 到宿主 → 再 cp 进 helper → 递归 chown」（旧路径 datadirPrepare 约 9.6–12.1s）。
 *
 * <p>流程（测量容器与本次副本子目录均为一次性资源；共享卷本身是 fixture 资源，随 slice-src 保留）：
 * <ol>
 *   <li>前置：donor 在线；共享克隆卷已挂到 {@code donorCloneBase}（默认 /clone-target）且 mysql(999) 可写；
 *       目标末级目录必须不存在；donor 已装 clone 插件、账号具备 BACKUP_ADMIN；</li>
 *   <li>在 donor 内执行 {@code CLONE LOCAL DATA DIRECTORY='<共享卷挂载点>/rh-clone-<suffix>'}，
 *       数据直接写入命名卷（本地克隆不经网络，binlog/redo 不计入体积，但包含系统表空间等
 *       固定开销；具体体积随版本与配置变化，由克隆完成后的实测目录取值，代码与文案不得写死区间）；</li>
 *   <li>在 donor 内删除副本的 auto.cnf/pid/sock（解决与 donor 的 server_uuid 冲突）；
 *       文件由 mysql 自己写出，属主天然正确，无需 chown，也无宿主搬运；</li>
 *   <li>一次性实例把同一共享卷挂到 /var/lib/mysql，以卷内副本子目录作为 --datadir 启动
 *       （datadir 已初始化，不再注入 MYSQL_ROOT_PASSWORD）；</li>
 *   <li>{@link LogicalCloner#verify} 对每表先 ANALYZE TABLE 再读 I_S 统计（踩过的坑），
 *       并完成 COUNT/CHECKSUM 校验。</li>
 * </ol>
 * 任何步骤失败都清理本次测量容器与副本子目录后抛出 {@link CloneProvisioner.CloneException}，
 * 由 {@link RoutingCloneProvisioner} 按配置决定是否降级 LOGICAL（例如旧 donor 没挂共享卷时
 * 前置直接报 CLONE_STAGE_NOT_MOUNTED 并自动降级，不会整体挂掉）。
 */
@Component
public class PhysicalCloneProvisioner implements CloneProvisioner {

    private static final Logger log = LoggerFactory.getLogger(PhysicalCloneProvisioner.class);

    /** mysql:8.0 镜像内 mysqld 运行 uid/gid（空命名卷根默认 root 属主，需一次性放权）。 */
    private static final String MYSQL_UID_GID = "999:999";

    private final DockerCli docker;
    private final LogicalCloner cloner;
    private final MysqlReadiness readiness;

    public PhysicalCloneProvisioner(DockerCli docker, LogicalCloner cloner, MysqlReadiness readiness) {
        this.docker = docker;
        this.cloner = cloner;
        this.readiness = readiness;
    }

    @Override
    public CloneHandle provision(CloneRequest req) {
        String suffix = ClonePaths.suffix(req.runCode());
        String containerName = ClonePaths.containerName(req.containerNamePrefix(), suffix);
        String stageVolume = ClonePaths.stageVolume(req.stageVolume());
        String donorContainer = req.sourceContainer();
        String cloneBase = ClonePaths.cloneBase(req.donorCloneBase());
        String donorDir = ClonePaths.donorDir(cloneBase, suffix);
        String clonedDatadir = ClonePaths.clonedDatadirInContainer(cloneBase, suffix);
        int port = req.hostPort() > 0 ? req.hostPort() : PortPicker.freePort();
        List<String> warnings = new ArrayList<>();

        long physicalMs;
        long physicalBytes;
        long prepareMs;
        long startContainerMs;

        try {
            cleanupResidue(containerName, donorContainer, donorDir);

            // 1) donor 前置：在线 + 共享卷挂载/可写 + 目标目录不存在 + clone 插件/BACKUP_ADMIN
            prepareDonor(req, donorContainer, cloneBase, donorDir);

            // 2) CLONE LOCAL DATA DIRECTORY，直接写共享命名卷
            long c0 = System.currentTimeMillis();
            runLocalClone(req, donorContainer, donorDir);
            physicalMs = System.currentTimeMillis() - c0;
            physicalBytes = donorDirBytes(donorContainer, donorDir);
            log.info("[physical-clone] CLONE LOCAL 完成 donor={}:{}（卷 {}）耗时={}ms 目录体积={}B（含固定税）",
                    donorContainer, donorDir, stageVolume, physicalMs, physicalBytes);

            // 3) 副本身份清理：删 auto.cnf（server_uuid 冲突处理）与 pid/sock；无搬运/无递归 chown
            long p0 = System.currentTimeMillis();
            prepareClonedDatadir(donorContainer, donorDir);
            prepareMs = System.currentTimeMillis() - p0;

            // 4) 同一共享卷挂到 /var/lib/mysql，以副本子目录为 datadir 起一次性 mysqld
            long s0 = System.currentTimeMillis();
            startClonedContainer(req, containerName, stageVolume, clonedDatadir, port, suffix);
            readiness.waitReady(containerName, port, req.source().password(), req.startupTimeoutS());
            startContainerMs = System.currentTimeMillis() - s0;

            CloneHandle base = new CloneHandle(req.runCode(), containerName, "127.0.0.1", port,
                    req.source().user(), req.source().password(), req.schemaName(),
                    "jdbc:mysql://127.0.0.1:" + port + "/" + req.schemaName()
                            + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai",
                    System.currentTimeMillis(), warnings, null, startContainerMs, 0, 0,
                    ClonePathPolicy.CLONE, ClonePathPolicy.CLONE, null,
                    physicalMs, physicalBytes, prepareMs,
                    donorContainer, donorDir, stageVolume);

            // 5) ANALYZE + COUNT/CHECKSUM + 落地体积（verify 内部先 ANALYZE 再读 I_S）
            List<CloneStats.TableCloneStat> seeded = new ArrayList<>();
            for (DbObject obj : req.objects()) {
                String schema = obj.schema() == null || obj.schema().isBlank()
                        ? req.schemaName() : obj.schema();
                seeded.add(new CloneStats.TableCloneStat(schema, obj.name(), 0, 0, null, null, 0, 0));
            }
            long v0 = System.currentTimeMillis();
            CloneStats stats = cloner.verify(req, base, seeded);
            long verifyMs = System.currentTimeMillis() - v0;

            return new CloneHandle(base.runCode(), base.containerName(), base.host(), base.port(),
                    base.user(), base.password(), base.schema(), base.jdbcUrl(),
                    base.startedAtEpochMs(), warnings, stats, startContainerMs, 0, verifyMs,
                    ClonePathPolicy.CLONE, ClonePathPolicy.CLONE, null,
                    physicalMs, physicalBytes, prepareMs,
                    donorContainer, donorDir, stageVolume);
        } catch (CloneProvisioner.CloneException e) {
            cleanupResidue(containerName, donorContainer, donorDir);
            throw e;
        } catch (Exception e) {
            cleanupResidue(containerName, donorContainer, donorDir);
            throw new CloneProvisioner.CloneException("PHYSICAL_CLONE_FAILED",
                    "CLONE 物理路径异常: " + e.getMessage(), e);
        }
    }

    @Override
    public void destroy(CloneHandle h) {
        if (h == null) {
            return;
        }
        // 测量容器强制删除；共享命名卷是 fixture 资源（挂在 slice-src 上），不删，只清本次副本子目录
        docker.removeForce(h.containerName());
        if (h.donorContainer() != null && h.donorDir() != null) {
            docker.run(List.of("exec", "-u", "root", h.donorContainer(),
                    "rm", "-rf", h.donorDir()), 60);
        }
    }

    // ------------------------------------------------------------------
    // 步骤实现
    // ------------------------------------------------------------------

    private void prepareDonor(CloneRequest req, String donorContainer, String cloneBase, String donorDir) {
        if (!docker.containerExists(donorContainer) || !docker.isRunning(donorContainer)) {
            throw new CloneProvisioner.CloneException("CLONE_DONOR_UNAVAILABLE",
                    "donor 容器 " + donorContainer + " 不存在或未运行（先跑 scripts/setup-source.ps1）");
        }

        // 共享卷挂载点必须存在：旧 fixture（只把匿名卷挂在 /var/lib/mysql）会在这里被识别，
        // 随后由 RoutingCloneProvisioner 自动降级 LOGICAL，而不是硬凑或整体失败。
        DockerCli.Result baseTest = docker.run(
                List.of("exec", donorContainer, "test", "-d", cloneBase), 30);
        if (baseTest.exitCode() != 0) {
            throw new CloneProvisioner.CloneException("CLONE_STAGE_NOT_MOUNTED",
                    "donor " + donorContainer + " 内不存在共享克隆卷挂载点 " + cloneBase
                            + "；请用更新后的 scripts/setup-source.ps1 重建 slice-src"
                            + "（需 -v <stageVolume>:" + cloneBase + "），或接受本次自动降级 LOGICAL");
        }

        // 空命名卷根默认 root:root；幂等放权给 mysql，随后用 999 身份做真实写探针
        DockerCli.Result chown = docker.run(
                List.of("exec", "-u", "root", donorContainer, "chown", MYSQL_UID_GID, cloneBase), 30);
        if (!chown.ok()) {
            throw new CloneProvisioner.CloneException("CLONE_STAGE_CHOWN_FAILED",
                    "共享克隆卷挂载点放权失败 " + cloneBase + ": " + chown.stderr());
        }
        String probe = cloneBase + "/.rh-write-probe";
        DockerCli.Result touch = docker.run(
                List.of("exec", "-u", MYSQL_UID_GID, donorContainer, "touch", probe), 30);
        if (!touch.ok()) {
            throw new CloneProvisioner.CloneException("CLONE_STAGE_NOT_WRITABLE",
                    "mysql(999) 无法写共享克隆卷 " + cloneBase + ": " + touch.stderr());
        }
        docker.run(List.of("exec", "-u", MYSQL_UID_GID, donorContainer, "rm", "-f", probe), 30);

        // 目标末级目录必须不存在（CLONE 强制要求；存在即报错，不做递归删除业务目录的危险动作）
        DockerCli.Result test = docker.run(
                List.of("exec", donorContainer, "test", "-e", donorDir), 30);
        if (test.exitCode() == 0) {
            throw new CloneProvisioner.CloneException("CLONE_TARGET_EXISTS",
                    "克隆目标目录已存在，CLONE 拒绝覆盖: " + donorContainer + ":" + donorDir
                            + "；请先清理该残留目录（编排层仅在运行前清理自己的 rh-clone-* 目录）");
        }

        try (Connection c = cloner.openSource(req.source(), req.schemaName())) {
            ensureClonePlugin(c);
            ensureBackupAdmin(c);
        } catch (SQLException e) {
            throw new CloneProvisioner.CloneException("CLONE_PREREQ_FAILED",
                    "donor 前置检查失败（clone 插件/BACKUP_ADMIN）: " + e.getMessage(), e);
        }
    }

    private void ensureClonePlugin(Connection c) throws SQLException {
        boolean active = false;
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT PLUGIN_STATUS FROM information_schema.PLUGINS WHERE PLUGIN_NAME='clone'")) {
            if (rs.next()) {
                active = "ACTIVE".equalsIgnoreCase(rs.getString(1));
            }
        }
        if (active) {
            return;
        }
        try (Statement st = c.createStatement()) {
            st.execute("INSTALL PLUGIN clone SONAME 'mysql_clone.so'");
        } catch (SQLException e) {
            // 并发/残留安装记录场景：再查一次状态，仍非 ACTIVE 才判定失败
            log.warn("INSTALL PLUGIN clone 返回 {}，复查插件状态", e.getMessage());
        }
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT PLUGIN_STATUS FROM information_schema.PLUGINS WHERE PLUGIN_NAME='clone'")) {
            if (rs.next() && "ACTIVE".equalsIgnoreCase(rs.getString(1))) {
                return;
            }
        }
        throw new CloneProvisioner.CloneException("CLONE_PLUGIN_UNAVAILABLE",
                "donor 的 clone 插件不可用（mysql_clone.so 缺失或安装失败）");
    }

    private void ensureBackupAdmin(Connection c) throws SQLException {
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SHOW GRANTS FOR CURRENT_USER()")) {
            while (rs.next()) {
                String grant = rs.getString(1).toUpperCase(Locale.ROOT);
                if (grant.contains("BACKUP_ADMIN")
                        || grant.contains("ALL PRIVILEGES")
                        || grant.contains("ALL ON *.*")) {
                    return;
                }
            }
        }
        throw new CloneProvisioner.CloneException("CLONE_PREREQ_FAILED",
                "当前 donor 账号缺少 BACKUP_ADMIN 权限（CLONE LOCAL 必需；root 默认具备）");
    }

    private void runLocalClone(CloneRequest req, String donorContainer, String donorDir) {
        String sql = "CLONE LOCAL DATA DIRECTORY = '" + donorDir + "'";
        try (Connection c = cloner.openSource(req.source(), req.schemaName());
             Statement st = c.createStatement()) {
            st.execute(sql);
        } catch (SQLException e) {
            throw new CloneProvisioner.CloneException("CLONE_LOCAL_FAILED",
                    "CLONE LOCAL DATA DIRECTORY 失败: errno=" + e.getErrorCode()
                            + " SQLSTATE=" + e.getSQLState() + " " + e.getMessage(), e);
        }
        // 落盘标记校验：缺 mysql.ibd 基本就是属主/权限坑（实验 §4.3：静默产生空目录）
        DockerCli.Result marker = docker.run(
                List.of("exec", donorContainer, "test", "-f", donorDir + "/mysql.ibd"), 30);
        if (marker.exitCode() != 0) {
            throw new CloneProvisioner.CloneException("CLONE_TARGET_EMPTY",
                    "CLONE 报告成功但 " + donorDir + "/mysql.ibd 不存在；"
                            + "已知坑：目标父目录必须对 mysql(uid=999) 可写（实验记录 §4.3）");
        }
    }

    private long donorDirBytes(String donorContainer, String donorDir) {
        DockerCli.Result r = docker.run(
                List.of("exec", donorContainer, "du", "-sb", donorDir), 60);
        if (r.ok()) {
            String first = r.stdout().split("\\s+")[0];
            try {
                return Long.parseLong(first);
            } catch (NumberFormatException ignored) {
                // 落到 -1 表示未取到，禁止伪造
            }
        }
        return -1;
    }

    /**
     * 删除克隆副本内的 auto.cnf（否则新实例沿用 donor 的 server_uuid，构成同机标识冲突）
     * 以及可能被一起克隆的 pid/sock。文件由 donor mysqld 以 999 写出，无需 chown。
     */
    private void prepareClonedDatadir(String donorContainer, String donorDir) {
        DockerCli.Result rm = docker.run(List.of(
                "exec", "-u", "root", donorContainer,
                "rm", "-f",
                donorDir + "/auto.cnf",
                donorDir + "/mysqld.pid",
                donorDir + "/mysql.sock",
                donorDir + "/mysql.sock.lock"), 60);
        if (!rm.ok()) {
            throw new CloneProvisioner.CloneException("CLONE_AUTO_CNF_REMOVE_FAILED",
                    "删除克隆副本 auto.cnf/pid/sock 失败: " + rm.stderr());
        }
        // 删除后必须确认 auto.cnf 确实不存在（server_uuid 冲突处理的正确性闭环）
        DockerCli.Result check = docker.run(
                List.of("exec", donorContainer, "test", "-e", donorDir + "/auto.cnf"), 30);
        if (check.exitCode() == 0) {
            throw new CloneProvisioner.CloneException("CLONE_AUTO_CNF_STILL_EXISTS",
                    donorDir + "/auto.cnf 删除后仍存在，新实例 server_uuid 将与 donor 冲突");
        }
    }

    private void startClonedContainer(CloneRequest req, String containerName,
                                      String stageVolume, String clonedDatadir,
                                      int port, String suffix) {
        // 注意：datadir 已由 CLONE 初始化，禁止再传 MYSQL_ROOT_PASSWORD/MYSQL_DATABASE，
        // 否则 entrypoint 会走初始化分支；root 口令沿用 donor（req.source().password()）。
        // 共享卷挂到 /var/lib/mysql，真正 datadir 是卷内副本子目录（--datadir）。
        List<String> args = new ArrayList<>(List.of(
                "run", "-d", "--name", containerName));
        // 归属标签：硬崩溃后由 OrphanReaper 按标签+年龄+run 存活回收（不按 rh-run- 前缀删除）
        args.addAll(RehearsalLabels.labelArgs(req.runCode()));
        args.addAll(List.of(
                "-p", port + ":3306",
                "-v", stageVolume + ":" + ClonePaths.MYSQL_DATADIR_MOUNT,
                req.image(),
                "--datadir=" + clonedDatadir,
                "--innodb-buffer-pool-size=" + req.bufferPoolBytes(),
                "--performance-schema=ON",
                "--local-infile=ON",
                // 双保险：即使 auto.cnf 处理遗漏，显式唯一 server-id 也避免同机标识冲突
                "--server-id=" + (20000 + Math.floorMod(suffix.hashCode(), 40000))
        ));
        DockerCli.Result run = docker.run(args, 120);
        if (!run.ok()) {
            throw new CloneProvisioner.CloneException("CONTAINER_START_FAILED",
                    "克隆实例 docker run 失败: " + run.stderr());
        }
        log.info("[physical-clone] 克隆实例 {} 已挂载共享卷 {}（datadir={}）启动 hostPort={}",
                containerName, stageVolume, clonedDatadir, port);
    }

    private void cleanupResidue(String containerName, String donorContainer, String donorDir) {
        docker.removeForce(containerName);
        if (donorContainer != null && donorDir != null) {
            docker.run(List.of("exec", "-u", "root", donorContainer, "rm", "-rf", donorDir), 60);
        }
    }

    /** 供 MDL 场景等模块复用：用克隆句柄开 JDBC 连接（口令为 donor 口令）。 */
    public static Connection openJdbc(CloneHandle h) throws SQLException {
        return DriverManager.getConnection(h.jdbcUrl(), h.user(), h.password());
    }
}
