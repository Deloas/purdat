package com.maz.rehearsal.clone;

import com.maz.rehearsal.common.model.DbObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * CLONE 物理克隆主路径（规格 §3.5；实验记录 §4.1–§4.7/§6.6）。
 *
 * <p>流程（全部为本次一次性资源）：
 * <ol>
 *   <li>前置：donor 安装 clone 插件、当前账号具备 BACKUP_ADMIN；目标末级目录必须不存在；</li>
 *   <li>在 donor 内执行 {@code CLONE LOCAL DATA DIRECTORY='...'}（本地克隆不经网络，
 *       binlog/redo 不计入体积，但有 110–190MB 固定税）；</li>
 *   <li>docker cp 克隆目录到宿主中转区，再经 helper 容器灌入独立命名卷，
 *       chown 999:999（mysql 用户），删除 auto.cnf 解决与 donor 的 server_uuid 冲突；</li>
 *   <li>用该命名卷启动一次性 mysqld（datadir 已初始化，不再注入 MYSQL_ROOT_PASSWORD）；</li>
 *   <li>{@link LogicalCloner#verify} 对每表先 ANALYZE TABLE 再读 I_S 统计（VS-1 踩过的坑），
 *       并完成 COUNT/CHECKSUM 校验。</li>
 * </ol>
 * 任何步骤失败都清理半成品资源后抛出 {@link CloneProvisioner.CloneException}，
 * 由 {@link RoutingCloneProvisioner} 按配置决定是否降级 LOGICAL。
 */
@Component
public class PhysicalCloneProvisioner implements CloneProvisioner {

    private static final Logger log = LoggerFactory.getLogger(PhysicalCloneProvisioner.class);

    /** mysql:8.0 镜像内 mysqld 运行 uid/gid（实验 §4.3：属主不对会静默起不来）。 */
    private static final String MYSQL_UID_GID = "999:999";
    private static final int CLONE_TIMEOUT_S = 600;
    private static final int COPY_TIMEOUT_S = 300;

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
        String helperName = ClonePaths.helperContainerName(req.containerNamePrefix(), suffix);
        String volume = ClonePaths.volumeName(suffix);
        String donorContainer = req.sourceContainer();
        String donorDir = ClonePaths.donorDir(req.donorCloneBase(), suffix);
        Path hostStage = ClonePaths.hostStage(req.stagingDir(), suffix);
        int port = req.hostPort() > 0 ? req.hostPort() : PortPicker.freePort();
        List<String> warnings = new ArrayList<>();

        long physicalMs = -1;
        long physicalBytes = -1;
        long prepareMs = -1;
        long startContainerMs;

        try {
            cleanupResidue(containerName, helperName, volume, donorContainer, donorDir, hostStage);

            // 1) donor 前置：clone 插件 + BACKUP_ADMIN + 目标目录不存在（三个已知坑）
            prepareDonor(req, donorContainer, donorDir);

            // 2) CLONE LOCAL DATA DIRECTORY（在 donor 容器的 MySQL 内执行）
            long c0 = System.currentTimeMillis();
            runLocalClone(req, donorDir);
            physicalMs = System.currentTimeMillis() - c0;
            physicalBytes = donorDirBytes(donorContainer, donorDir);
            log.info("[physical-clone] CLONE LOCAL 完成 donor={}:{} 耗时={}ms 目录体积={}B（含 110-190MB 固定税，不含 binlog/redo）",
                    donorContainer, donorDir, physicalMs, physicalBytes);

            // 3) 搬运到命名卷 + chown + 删除 auto.cnf（server_uuid 冲突处理）
            long p0 = System.currentTimeMillis();
            prepareVolumeFromClone(req, donorContainer, donorDir, hostStage, helperName, volume);
            prepareMs = System.currentTimeMillis() - p0;

            // 4) 用克隆 datadir 起一次性 mysqld
            long s0 = System.currentTimeMillis();
            startClonedContainer(req, containerName, volume, port, suffix);
            readiness.waitReady(containerName, port, req.source().password(), req.startupTimeoutS());
            startContainerMs = System.currentTimeMillis() - s0;

            CloneHandle base = new CloneHandle(req.runCode(), containerName, "127.0.0.1", port,
                    req.source().user(), req.source().password(), req.schemaName(),
                    "jdbc:mysql://127.0.0.1:" + port + "/" + req.schemaName()
                            + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai",
                    System.currentTimeMillis(), warnings, null, startContainerMs, 0, 0,
                    ClonePathPolicy.CLONE, ClonePathPolicy.CLONE, null,
                    physicalMs, physicalBytes, prepareMs,
                    donorContainer, donorDir, volume, hostStage.toString());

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
                    donorContainer, donorDir, volume, hostStage.toString());
        } catch (CloneProvisioner.CloneException e) {
            cleanupResidue(containerName, helperName, volume, donorContainer, donorDir, hostStage);
            throw e;
        } catch (Exception e) {
            cleanupResidue(containerName, helperName, volume, donorContainer, donorDir, hostStage);
            throw new CloneProvisioner.CloneException("PHYSICAL_CLONE_FAILED",
                    "CLONE 物理路径异常: " + e.getMessage(), e);
        }
    }

    @Override
    public void destroy(CloneHandle h) {
        if (h == null) {
            return;
        }
        // 测量容器 + 中转 helper + 命名卷 + donor 内克隆副本 + 宿主中转目录，全部为本次临时资源
        docker.removeForce(h.containerName());
        if (h.dataVolume() != null) {
            docker.run(List.of("volume", "rm", "-f", h.dataVolume()), 60);
        }
        if (h.donorContainer() != null && h.donorDir() != null) {
            docker.run(List.of("exec", "-u", "root", h.donorContainer(),
                    "rm", "-rf", h.donorDir()), 60);
        }
        if (h.hostStageDir() != null) {
            deleteQuietly(Path.of(h.hostStageDir()));
        }
    }

    // ------------------------------------------------------------------
    // 步骤实现
    // ------------------------------------------------------------------

    private void prepareDonor(CloneRequest req, String donorContainer, String donorDir) {
        if (!docker.containerExists(donorContainer) || !docker.isRunning(donorContainer)) {
            throw new CloneProvisioner.CloneException("CLONE_DONOR_UNAVAILABLE",
                    "donor 容器 " + donorContainer + " 不存在或未运行（先跑 scripts/setup-source.ps1）");
        }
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

    private void runLocalClone(CloneRequest req, String donorDir) {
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
                List.of("exec", req.sourceContainer(), "test", "-f", donorDir + "/mysql.ibd"), 30);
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

    private void prepareVolumeFromClone(CloneRequest req, String donorContainer, String donorDir,
                                        Path hostStage, String helperName, String volume) {
        // 3a. donor 容器 → 宿主中转（docker cp 不经 PowerShell 管道，二进制安全）
        try {
            Files.createDirectories(hostStage.getParent());
        } catch (Exception e) {
            throw new CloneProvisioner.CloneException("CLONE_STAGE_IO",
                    "创建宿主中转目录失败: " + hostStage.getParent() + " " + e.getMessage(), e);
        }
        DockerCli.Result cp1 = docker.run(
                List.of("cp", donorContainer + ":" + donorDir, hostStage.toString()), COPY_TIMEOUT_S);
        if (!cp1.ok()) {
            throw new CloneProvisioner.CloneException("CLONE_CP_OUT_FAILED",
                    "docker cp donor 克隆目录到宿主失败: " + cp1.stderr());
        }
        Path copied = hostStage;
        if (!Files.isDirectory(copied.resolve("mysql")) && !Files.exists(copied.resolve("mysql.ibd"))) {
            // docker cp 在目标末级不存在时会以源目录名落地；兼容两种行为
            Path nested = hostStage.resolve(hostStage.getFileName());
            if (Files.isDirectory(nested)) {
                copied = nested;
            }
        }
        if (!Files.exists(copied.resolve("mysql.ibd"))) {
            throw new CloneProvisioner.CloneException("CLONE_STAGE_INCOMPLETE",
                    "宿主中转目录缺少 mysql.ibd: " + copied);
        }

        // 3b. 命名卷 + helper：宿主中转 → /staged → 卷 /data，改属主并删 auto.cnf
        DockerCli.Result vol = docker.run(List.of("volume", "create", volume), 60);
        if (!vol.ok() && !vol.stderr().contains("already exists")) {
            throw new CloneProvisioner.CloneException("VOLUME_CREATE_FAILED",
                    "创建命名卷失败: " + vol.stderr());
        }
        DockerCli.Result helper = docker.run(List.of(
                "run", "-d", "--name", helperName,
                "-v", volume + ":/data",
                "--entrypoint", "sleep",
                req.image(), "infinity"), 120);
        if (!helper.ok()) {
            throw new CloneProvisioner.CloneException("HELPER_START_FAILED",
                    "克隆搬运 helper 启动失败: " + helper.stderr());
        }
        DockerCli.Result cp2 = docker.run(
                List.of("cp", copied.toString(), helperName + ":/staged"), COPY_TIMEOUT_S);
        if (!cp2.ok()) {
            throw new CloneProvisioner.CloneException("CLONE_CP_IN_FAILED",
                    "docker cp 中转目录进 helper 失败: " + cp2.stderr());
        }
        // cp -a 保留内容；删 auto.cnf 让新实例首次启动重新生成 server_uuid（实验 §4.3 冲突坑）；
        // 清掉可能被一起克隆的 pid/sock；最后递归改属主为 mysql uid/gid。
        String setup = String.join(" && ",
                "cp -a /staged/. /data/",
                "rm -rf /staged",
                "rm -f /data/auto.cnf /data/mysqld.pid /data/mysql.sock /data/mysql.sock.lock",
                "chown -R " + MYSQL_UID_GID + " /data",
                "test -f /data/mysql.ibd");
        DockerCli.Result exec = docker.run(
                List.of("exec", "-u", "root", helperName, "sh", "-c", setup), COPY_TIMEOUT_S);
        docker.removeForce(helperName);
        if (!exec.ok()) {
            throw new CloneProvisioner.CloneException("CLONE_VOLUME_PREPARE_FAILED",
                    "克隆 datadir 灌入命名卷/改属主/清 auto.cnf 失败: " + exec.stderr());
        }
    }

    private void startClonedContainer(CloneRequest req, String containerName,
                                     String volume, int port, String suffix) {
        // 注意：datadir 已由 CLONE 初始化，禁止再传 MYSQL_ROOT_PASSWORD/MYSQL_DATABASE，
        // 否则 entrypoint 会走初始化分支；root 口令沿用 donor（req.source().password()）。
        List<String> args = new ArrayList<>(List.of(
                "run", "-d", "--name", containerName,
                "-p", port + ":3306",
                "-v", volume + ":/var/lib/mysql",
                req.image(),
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
        log.info("[physical-clone] 克隆实例 {} 已挂载卷 {} 启动 hostPort={}", containerName, volume, port);
    }

    private void cleanupResidue(String containerName, String helperName, String volume,
                                String donorContainer, String donorDir, Path hostStage) {
        docker.removeForce(containerName);
        docker.removeForce(helperName);
        if (volume != null) {
            docker.run(List.of("volume", "rm", "-f", volume), 60);
        }
        if (donorContainer != null && donorDir != null) {
            docker.run(List.of("exec", "-u", "root", donorContainer, "rm", "-rf", donorDir), 60);
        }
        if (hostStage != null) {
            deleteQuietly(hostStage);
        }
    }

    private static void deleteQuietly(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (var paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (Exception ignored) {
                    // 中转目录清理失败不影响结论，可由 target/ 整体删除兜底
                }
            });
        } catch (Exception ignored) {
            // 同上
        }
    }

    /** 供 MDL 场景等模块复用：用克隆句柄开 JDBC 连接（口令为 donor 口令）。 */
    public static Connection openJdbc(CloneHandle h) throws SQLException {
        return DriverManager.getConnection(h.jdbcUrl(), h.user(), h.password());
    }
}
