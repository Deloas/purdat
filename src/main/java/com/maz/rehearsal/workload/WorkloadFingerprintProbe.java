package com.maz.rehearsal.workload;

import com.maz.rehearsal.clone.CloneHandle;
import com.maz.rehearsal.clone.DockerCli;
import com.maz.rehearsal.clone.PhysicalCloneProvisioner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 测量指纹采集（AGENTS 纪律 2：MySQL 版本/buffer pool/flush_method/io_capacity/磁盘类型/并发度
 * 缺一不可，缺项数字不得给 MEASURED）。
 *
 * <p>MySQL 四项全部对<b>被测克隆实例</b>实查（禁止照抄源库或假设默认值）；
 * 磁盘类型两路取证：容器内 {@code df -T} 与 {@code /sys/block/<dev>/queue/rotational}，
 * 以及宿主 PowerShell {@code Get-PhysicalDisk}（Docker Desktop/WSL2 虚拟磁盘背后的真实介质）。
 */
@Component
public class WorkloadFingerprintProbe {

    private static final Logger log = LoggerFactory.getLogger(WorkloadFingerprintProbe.class);

    public record Fingerprint(String mysqlVersion, Long bufferPoolBytes, String flushMethod,
                              Integer ioCapacity, String disk, String diskProbeCommand,
                              int concurrency, boolean complete, List<String> missingFields) {}

    private final DockerCli docker;

    public WorkloadFingerprintProbe(DockerCli docker) {
        this.docker = docker;
    }

    public Fingerprint probe(CloneHandle handle, WorkloadOptions opts) {
        String mysqlVersion = null;
        Long bufferPool = null;
        String flushMethod = null;
        Integer ioCapacity = null;
        List<String> caveats = new ArrayList<>();

        try (Connection c = PhysicalCloneProvisioner.openJdbc(handle);
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT VERSION(), @@innodb_buffer_pool_size, @@innodb_flush_method, "
                             + "@@innodb_io_capacity")) {
            if (rs.next()) {
                mysqlVersion = rs.getString(1);
                bufferPool = rs.getLong(2);
                flushMethod = rs.getString(3);
                ioCapacity = rs.getInt(4);
            }
        } catch (Exception e) {
            log.warn("[{}] 负载指纹 MySQL 项采集失败: {}", handle.runCode(), e.getMessage());
            caveats.add("mysql 指纹查询失败: " + e.getMessage());
        }

        DiskFacts diskFacts = probeDisk(handle);
        List<String> missing = new ArrayList<>();
        if (isBlank(mysqlVersion)) {
            missing.add("mysqlVersion");
        }
        if (bufferPool == null || bufferPool <= 0) {
            missing.add("innodb_buffer_pool_size");
        }
        if (isBlank(flushMethod)) {
            missing.add("innodb_flush_method");
        }
        if (ioCapacity == null || ioCapacity <= 0) {
            missing.add("innodb_io_capacity");
        }
        if (isBlank(diskFacts.disk())) {
            missing.add("disk");
        }
        if (opts.threads() <= 0) {
            missing.add("concurrency");
        }
        boolean complete = missing.isEmpty();
        return new Fingerprint(mysqlVersion, bufferPool, flushMethod, ioCapacity,
                diskFacts.disk(), diskFacts.command(), opts.threads(), complete,
                List.copyOf(missing));
    }

    private DiskFacts probeDisk(CloneHandle handle) {
        // 容器内：文件系统 + 块设备旋转标志（0=非旋转类 SSD/虚拟盘，1=HDD）。
        // 脚本内刻意不使用双引号：Windows ProcessBuilder 组装命令行时内嵌 '"' 会被
        // Go/CRT 参数解析啃掉，实测导致 sh 收到截断脚本、stdout 全空（RH-20261217-0018）。
        String containerScript = "df -T /var/lib/mysql | tail -n 1; echo ---ROTA---; "
                + "for f in /sys/block/sd*/queue/rotational /sys/block/vd*/queue/rotational "
                + "/sys/block/nvme*/queue/rotational; do "
                + "[ -f $f ] && echo $f=$(cat $f); done; echo ---LSBLK---; "
                + "lsblk -dn -o NAME,ROTA,TYPE 2>/dev/null || true";
        DockerCli.Result inContainer = docker.run(List.of(
                "exec", handle.containerName(), "sh", "-c", containerScript), 30);
        String rawContainerFacts = (inContainer.stdout() == null ? "" : inContainer.stdout()).trim();
        if (!inContainer.ok() || rawContainerFacts.isBlank()) {
            // 取证失败必须留下出口码/stderr，禁止静默拼成空数组让磁盘字段看起来“取到了”
            rawContainerFacts = (rawContainerFacts.isBlank() ? "" : rawContainerFacts + " | ")
                    + "[probe exit=" + inContainer.exitCode()
                    + " stderr=" + (inContainer.stderr() == null ? "" : inContainer.stderr().trim()) + "]";
            log.warn("[{}] 容器内磁盘取证异常: {}", handle.runCode(), rawContainerFacts);
        }
        // VS-8：指纹只保留稳定磁盘身份；df 的容量/已用/可用/用量百分比是随写入波动的监控量，
        // 原样入指纹会让同配置的重复轮次被误判 INCOMPARABLE（真跑 RH-20261218-0019 实测暴露）。
        String containerFacts = stabilizeDiskFacts(rawContainerFacts);

        // 宿主：物理磁盘介质/总线（Windows PowerShell 5，ConvertTo-Json 单行）
        String hostCommand = "powershell.exe -NoProfile -Command \""
                + "Get-PhysicalDisk | Select-Object FriendlyName,MediaType,BusType,Size "
                + "| ConvertTo-Json -Compress\"";
        String hostFacts = runHostPowerShell();

        String rotaClassification = classifyRotational(containerFacts);
        String hostClassification = classifyHostDisk(hostFacts);

        StringBuilder disk = new StringBuilder();
        disk.append("容器内[").append(containerFacts.replace("\n", " | ")).append("]");
        disk.append("；宿主Get-PhysicalDisk[").append(hostFacts == null ? "不可用" : hostFacts).append("]");
        if (hostClassification != null) {
            disk.append("；介质判定=").append(hostClassification);
        } else if (rotaClassification != null) {
            disk.append("；介质判定=").append(rotaClassification);
        } else {
            disk.append("；介质判定=未知（rotational 与 Get-PhysicalDisk 均未取到）");
        }
        String probeCommand = "docker exec " + handle.containerName() + " sh -c '"
                + containerScript.replace("'", "'\\''") + "' ; " + hostCommand;
        return new DiskFacts(disk.toString(), probeCommand);
    }

    private String runHostPowerShell() {
        try {
            ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-Command",
                    "Get-PhysicalDisk | Select-Object FriendlyName,MediaType,BusType,Size "
                            + "| ConvertTo-Json -Compress");
            pb.redirectErrorStream(false);
            Process p = pb.start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    out.append(line);
                }
            }
            boolean finished = p.waitFor(20, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                return null;
            }
            return p.exitValue() == 0 ? out.toString().trim() : null;
        } catch (Exception e) {
            log.debug("Get-PhysicalDisk 采集失败: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 把磁盘取证文本稳定化为「环境身份指纹」。
     *
     * <p>{@code df -T} 数据行形如
     * {@code /dev/sde ext4 1055762868 36314952 965744444 4% /var/lib/mysql}，
     * 其中 1K-blocks/Used/Available/Use% 每轮都可能变化（克隆与系统写入），
     * 不属于 AGENTS 规则 2 要求的「磁盘类型」指纹。逐行把以设备名开头、列数 ≥7 的
     * df 数据行压缩为 {@code 设备 文件系统 挂载点}；ROTA、lsblk、错误后缀等其他行原样保留。
     */
    static String stabilizeDiskFacts(String facts) {
        if (facts == null || facts.isBlank()) {
            return facts;
        }
        List<String> out = new ArrayList<>();
        for (String line : facts.split("\\R", -1)) {
            String trimmed = line.trim();
            if (trimmed.startsWith("/")) {
                String[] cols = trimmed.split("\\s+");
                if (cols.length >= 7) {
                    String mount = String.join(" ",
                            java.util.Arrays.copyOfRange(cols, 6, cols.length));
                    out.add(cols[0] + " " + cols[1] + " " + mount);
                    continue;
                }
            }
            out.add(line);
        }
        return String.join("\n", out).trim();
    }

    /** 从容器 rotational 输出给粗略介质结论；虚拟盘通常暴露 sda rotational=0。 */
    static String classifyRotational(String containerFacts) {
        if (containerFacts == null) {
            return null;
        }
        List<String> flags = new ArrayList<>();
        for (String token : containerFacts.split("\\s+")) {
            if (token.endsWith("=0")) {
                flags.add("non-rotational(SSD/虚拟盘," + token.substring(0, token.length() - 2) + ")");
            } else if (token.endsWith("=1")) {
                flags.add("rotational(HDD," + token.substring(0, token.length() - 2) + ")");
            }
        }
        return flags.isEmpty() ? null : String.join(",", flags);
    }

    /** Get-PhysicalDisk JSON（单对象或数组）里 MediaType/BusType 的保守汇总。 */
    static String classifyHostDisk(String hostJson) {
        if (hostJson == null || hostJson.isBlank()) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (String token : hostJson.replace("{", "\n{").split("\\R")) {
            String media = extractJsonString(token, "MediaType");
            String bus = extractJsonString(token, "BusType");
            String name = extractJsonString(token, "FriendlyName");
            if (media != null || bus != null) {
                parts.add((name == null ? "disk" : name) + ":" + media + "/" + bus);
            }
        }
        return parts.isEmpty() ? null : String.join(",", parts);
    }

    private static String extractJsonString(String jsonFragment, String key) {
        String pat = "\"" + key + "\"\\s*:\\s*\"([^\"]*)\"";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(pat).matcher(jsonFragment);
        return m.find() ? m.group(1) : null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private record DiskFacts(String disk, String command) {}
}
