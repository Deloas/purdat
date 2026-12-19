package com.maz.rehearsal.clone;

import com.maz.rehearsal.cleanup.RehearsalLabels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 预热 datadir 模板：预初始化一个「干净的系统库 datadir」作为命名卷模板，
 * LOGICAL 兜底路径不再每次支付 ~25–27s 的 {@code mysqld --initialize} 冷启税，
 * 而是在 Docker VM 内把模板卷复制成一次性 run 卷（卷内 cp，无 Windows 宿主中转），
 * 再直接起 mysqld（datadir 已初始化，启动量级回到实验记录的 ~2.4s）。
 *
 * <p>与 CLONE 主路径的关系：CLONE 仍走 {@link PhysicalCloneProvisioner} 的共享命名卷直写，
 * 本组件只服务显式 LOGICAL 与「CLONE 失败 → 降级 LOGICAL」；两条路径互不共享 datadir。
 *
 * <p>基线一致性保护（模板过期风险）：
 * <ul>
 *   <li>模板只含 MySQL 系统库，不含业务 schema/数据；业务数据每次 run 由 {@link LogicalCloner}
 *       从实时 donor 重新搬入并做 COUNT/CHECKSUM 校验，模板不可能带入过期业务行；</li>
 *   <li>模板根目录写标记 {@link #MARKER_FILE}，记录 imageId 与 root 口令摘要；
 *       镜像 tag 漂移（mysql:8.0 指向新补丁版本）或口令配置变更时自动重建模板；</li>
 *   <li>允许采纳 {@code scripts/setup-warm-datadir.ps1} 外部预初始化的干净 datadir（无标记时），
 *       采纳后立即补写标记；</li>
 *   <li>每次 run 卷复制后删除 auto.cnf，保证 server_uuid 一次性；
 *       预热路径任何失败都由 {@link DockerCloneProvisioner} 回退原生冷启，不牺牲既有降级与校验。</li>
 * </ul>
 */
@Component
public class WarmDatadirTemplate {

    private static final Logger log = LoggerFactory.getLogger(WarmDatadirTemplate.class);

    /** 模板卷根内的标记文件名（点文件，mysqld 忽略 datadir 根下的普通文件）。 */
    public static final String MARKER_FILE = ".rh-warm-template.properties";

    /** 模板构建容器名（非 rh-run-* 测量容器；构建完即删，卷保留）。 */
    static final String INIT_CONTAINER = "rh-warm-init";

    static final String DEFAULT_VOLUME = "rh-warm-datadir";

    private final DockerCli docker;
    private final MysqlReadiness readiness;

    public WarmDatadirTemplate(DockerCli docker, MysqlReadiness readiness) {
        this.docker = docker;
        this.readiness = readiness;
    }

    /** ensure 结果：reused=true 表示模板已可用（含外部预初始化后采纳），false 表示本次新建。 */
    public record WarmTemplate(String volume, String imageId, boolean reused, long ensureMs) {
    }

    /** 确保模板卷存在、已初始化且与当前镜像/口令一致；不一致或缺失则（重）建。 */
    public WarmTemplate ensure(CloneRequest req) {
        long t0 = System.currentTimeMillis();
        String volume = volumeName(req);
        String imageId = currentImageId(req.image());
        String pwdHash = sha256(req.rootPassword());

        State state = readState(volume, req.image());
        if (state.marker != null) {
            String markedImage = state.marker.get("imageId");
            String markedPwd = state.marker.get("pwdSha256");
            if (imageId.equals(markedImage) && pwdHash.equals(markedPwd)) {
                log.info("[warm-datadir] 复用预热模板卷 {}（imageId={}，探测 {}ms）",
                        volume, imageId, System.currentTimeMillis() - t0);
                return new WarmTemplate(volume, imageId, true, System.currentTimeMillis() - t0);
            }
            log.warn("[warm-datadir] 模板标记失效（imageId 或口令摘要变化），重建卷 {}：markedImage={} currentImage={}",
                    volume, markedImage, imageId);
        } else if (state.ibdOk && state.mysqlDirOk) {
            // scripts/setup-warm-datadir.ps1 预初始化的产物：干净 datadir 已在卷内，采纳并补标记
            writeMarker(volume, req.image(), imageId, req.rootPassword());
            log.info("[warm-datadir] 采纳外部预初始化 datadir 卷 {} 并补写标记（{}ms）",
                    volume, System.currentTimeMillis() - t0);
            return new WarmTemplate(volume, imageId, true, System.currentTimeMillis() - t0);
        }

        rebuild(req, volume, imageId);
        return new WarmTemplate(volume, imageId, false, System.currentTimeMillis() - t0);
    }

    /**
     * 在 Docker VM 内把模板卷复制成一次性 run 卷（卷到卷，不经 Windows 宿主）。
     * 同时删除 auto.cnf（新 server_uuid）与模板标记（run datadir 保持纯净）。
     * 返回复制耗时（ms）。
     */
    public long copyToRunVolume(CloneRequest req, String runVolume) {
        long t0 = System.currentTimeMillis();
        // 一次性 run 卷打归属标签（区别于无标签 fixture 模板卷 rh-warm-datadir），
        // 硬崩溃残留时由 OrphanReaper 按标签+年龄+run 存活回收。
        List<String> volumeArgs = new ArrayList<>(List.of("volume", "create"));
        volumeArgs.addAll(RehearsalLabels.labelArgs(req.runCode()));
        volumeArgs.add(runVolume);
        DockerCli.Result created = docker.run(volumeArgs, 60);
        if (!created.ok()) {
            throw new CloneProvisioner.CloneException("WARM_RUN_VOLUME_CREATE_FAILED",
                    "创建一次性数据卷 " + runVolume + " 失败: " + created.stderr());
        }
        String script = String.join(" && ",
                "cp -a /template/. /data/",
                "rm -f /data/auto.cnf /data/mysqld.pid /data/mysql.sock /data/mysql.sock.lock",
                "rm -f /data/" + MARKER_FILE);
        List<String> copyArgs = new ArrayList<>(List.of(
                "run", "--rm"));
        copyArgs.addAll(RehearsalLabels.labelArgs(req.runCode()));
        copyArgs.addAll(List.of(
                "-v", volumeName(req) + ":/template:ro",
                "-v", runVolume + ":/data",
                req.image(),
                "sh", "-c", script));
        DockerCli.Result cp = docker.run(copyArgs, 180);
        if (!cp.ok()) {
            throw new CloneProvisioner.CloneException("WARM_COPY_FAILED",
                    "模板卷复制到 " + runVolume + " 失败: " + cp.stderr());
        }
        long ms = System.currentTimeMillis() - t0;
        log.info("[warm-datadir] {} → {} 卷内复制完成 {}ms", volumeName(req), runVolume, ms);
        return ms;
    }

    /** 删除一次性 run 卷（仅 LOGICAL 预热路径的 rh-run-data-* 卷；失败只告警）。 */
    public void discardRunVolume(String runVolume) {
        if (runVolume == null || runVolume.isBlank()) {
            return;
        }
        try {
            DockerCli.Result r = docker.run(List.of("volume", "rm", "-f", runVolume), 60);
            if (r.ok()) {
                log.info("[warm-datadir] 已清理一次性数据卷 {}", runVolume);
            } else {
                log.warn("[warm-datadir] 删除一次性数据卷 {} 失败（需人工确认）: {}", runVolume, r.stderr());
            }
        } catch (Exception e) {
            log.warn("[warm-datadir] 删除一次性数据卷 {} 异常: {}", runVolume, e.getMessage());
        }
    }

    public static String volumeName(CloneRequest req) {
        String v = req.warmVolume();
        return (v == null || v.isBlank()) ? DEFAULT_VOLUME : v.trim();
    }

    // ------------------------------------------------------------------
    // 内部实现
    // ------------------------------------------------------------------

    private void rebuild(CloneRequest req, String volume, String imageId) {
        log.info("[warm-datadir] 预初始化干净系统库模板卷 {}（一次性成本，后续 run 复用）", volume);
        docker.removeForce(INIT_CONTAINER);
        // 旧/坏模板整体废弃重建：volume rm -f 后重建为空卷
        docker.run(List.of("volume", "rm", "-f", volume), 60);
        DockerCli.Result vc = docker.run(List.of("volume", "create", volume), 60);
        if (!vc.ok()) {
            throw new CloneProvisioner.CloneException("WARM_VOLUME_CREATE_FAILED",
                    "创建预热模板卷 " + volume + " 失败: " + vc.stderr());
        }

        int port = PortPicker.freePort();
        // 空命名卷 + MYSQL_ROOT_PASSWORD：官方 entrypoint 走 --initialize-insecure 后设口令，
        // 与 LOGICAL 冷启完全相同的初始化路径，只是产物保留为模板。
        DockerCli.Result run = docker.run(List.of(
                "run", "-d", "--name", INIT_CONTAINER,
                "-p", port + ":3306",
                "-v", volume + ":/var/lib/mysql",
                "-e", "MYSQL_ROOT_PASSWORD=" + req.rootPassword(),
                req.image(),
                "--innodb-buffer-pool-size=134217728"), 120);
        if (!run.ok()) {
            throw new CloneProvisioner.CloneException("WARM_INIT_START_FAILED",
                    "模板初始化容器启动失败: " + run.stderr());
        }
        try {
            readiness.waitReady(INIT_CONTAINER, port, req.rootPassword(), req.startupTimeoutS());
            // 干净停机：让 InnoDB/系统表处于一致关闭状态，复制出的每个 run 卷无需崩溃恢复
            DockerCli.Result stop = docker.run(List.of("stop", "-t", "60", INIT_CONTAINER), 90);
            if (!stop.ok()) {
                log.warn("[warm-datadir] 模板容器优雅停止失败: {}", stop.stderr());
            }
        } finally {
            docker.removeForce(INIT_CONTAINER);
        }

        writeMarker(volume, req.image(), imageId, req.rootPassword());
        State after = readState(volume, req.image());
        if (after.marker == null || !after.ibdOk) {
            throw new CloneProvisioner.CloneException("WARM_MARKER_WRITE_FAILED",
                    "模板卷 " + volume + " 初始化后校验失败（marker/mysql.ibd 缺失）");
        }
        log.info("[warm-datadir] 模板卷 {} 就绪（imageId={}）", volume, imageId);
    }

    private void writeMarker(String volume, String image, String imageId, String password) {
        String content = String.join("\n",
                "imageId=" + imageId,
                "image=" + image,
                "pwdSha256=" + sha256(password),
                "builtAt=" + System.currentTimeMillis());
        // 单引号 heredoc：内容字符集仅 [A-Za-z0-9:._-]，不经宿主 shell（ProcessBuilder 直传）
        String script = "cat > /t/" + MARKER_FILE + " <<'RH_WARM_EOF'\n"
                + content + "\nRH_WARM_EOF\n"
                + "chown 999:999 /t/" + MARKER_FILE;
        DockerCli.Result w = docker.run(List.of(
                "run", "--rm",
                "-v", volume + ":/t",
                image,
                "sh", "-c", script), 60);
        if (!w.ok()) {
            throw new CloneProvisioner.CloneException("WARM_MARKER_WRITE_FAILED",
                    "写入模板标记失败: " + w.stderr());
        }
    }

    private record State(Map<String, String> marker, boolean ibdOk, boolean mysqlDirOk) {
    }

    /**
     * 用一次性 helper 容器读标记并探测 datadir 关键条目（镜像内有 cat/test，无需宿主访问 VM 卷）。
     * 挂载不存在的命名卷时 docker 会自动创建为空卷。
     */
    private State readState(String volume, String image) {
        String script = "echo __MARKER_BEGIN__; cat /t/" + MARKER_FILE + " 2>/dev/null; "
                + "echo; echo __MARKER_END__; "
                + "test -f /t/mysql.ibd && echo IBD_OK; "
                + "test -d /t/mysql && echo MYSQL_DIR_OK";
        DockerCli.Result r = docker.run(List.of(
                "run", "--rm",
                "-v", volume + ":/t",
                image,
                "sh", "-c", script), 60);
        Map<String, String> marker = new LinkedHashMap<>();
        boolean ibd = false;
        boolean mysqlDir = false;
        if (!r.ok()) {
            log.warn("[warm-datadir] 读取模板状态失败，按空模板处理: {}", r.stderr());
            return new State(null, false, false);
        }
        boolean inMarker = false;
        for (String rawLine : r.stdout().split("\\R")) {
            String line = rawLine.trim();
            if ("__MARKER_BEGIN__".equals(line)) {
                inMarker = true;
                continue;
            }
            if ("__MARKER_END__".equals(line)) {
                inMarker = false;
                continue;
            }
            if ("IBD_OK".equals(line)) {
                ibd = true;
            } else if ("MYSQL_DIR_OK".equals(line)) {
                mysqlDir = true;
            } else if (inMarker && !line.isEmpty()) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    marker.put(line.substring(0, eq), line.substring(eq + 1));
                }
            }
        }
        return new State(marker.isEmpty() ? null : marker, ibd, mysqlDir);
    }

    private String currentImageId(String image) {
        DockerCli.Result r = docker.run(
                List.of("image", "inspect", image, "--format", "{{.Id}}"), 30);
        return r.ok() ? r.stdout().trim() : "";
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
