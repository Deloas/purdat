package com.maz.rehearsal.workload;

import com.maz.rehearsal.cleanup.RehearsalLabels;
import com.maz.rehearsal.clone.CloneHandle;
import com.maz.rehearsal.clone.DockerCli;
import com.maz.rehearsal.clone.PhysicalCloneProvisioner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * sysbench 1.0.17（severalnines/sysbench 镜像）负载源——第一个、也是本轮唯一实现。
 *
 * <p>网络：自建 user-defined bridge（{@code rhbench-<suffix>}），sysbench 容器与克隆容器都接入，
 * sysbench 用 {@code --mysql-host=<克隆容器名>} 直连 3306，<b>不走宿主端口映射</b>。
 * 账号：在一次性克隆上建 {@code 'sb'@'%'}（mysql_native_password，规避 8.0 caching_sha2
 * 与老客户端握手风险；克隆随容器销毁）。
 * 造数：内置 {@code oltp_read_write.lua prepare} 建 sbtest1（10 万行），prepare 不计入测量窗口。
 */
@Component
public class SysbenchWorkloadSource implements WorkloadSource {

    private static final Logger log = LoggerFactory.getLogger(SysbenchWorkloadSource.class);
    private static final Pattern VERSION = Pattern.compile("sysbench\\s+([0-9][0-9A-Za-z.\\-]*)");

    /** 自定 Lua 负载名（请求 scenario.workload.script 传此值即走自定义脚本而非内置 oltp_*）。 */
    static final String CUSTOM_ORDERS_SCRIPT = "orders_read_write";
    private static final String LUA_RESOURCE = "/workload/orders_read_write.lua";
    private static final String CONTAINER_LUA_PATH = "/workload/orders_read_write.lua";
    // 单飞锁保证同一时间只有一个测量，固定宿主投递文件名即可；位于 ASCII 路径，规避中文工作目录挂载问题
    private static final String HOST_LUA_PATH =
            Paths.get(System.getProperty("java.io.tmpdir"), "rh-orders_read_write.lua").toString();

    private final DockerCli docker;

    public SysbenchWorkloadSource(DockerCli docker) {
        this.docker = docker;
    }

    @Override
    public String type() {
        return "SYSBENCH";
    }

    @Override
    public Preparation prepare(WorkloadOptions o, CloneHandle handle) {
        // 1) 自建 bridge（幂等：已存在不报错）。带归属标签供硬崩溃孤儿回收；
        //    已存在但无标签的旧网络不会被补标签，回收器也不会按名字前缀碰它。
        List<String> netArgs = new ArrayList<>(List.of("network", "create"));
        netArgs.addAll(RehearsalLabels.labelArgs(handle.runCode()));
        netArgs.add(o.networkName());
        DockerCli.Result net = docker.run(netArgs, 30);
        if (!net.ok() && !net.stderr().contains("already exists")) {
            throw new WorkloadException("NETWORK_CREATE_FAILED",
                    "docker network create " + o.networkName() + " 失败: " + net.stderr());
        }
        // 2) 克隆容器接入网络（幂等：已连接不报错）
        DockerCli.Result conn = docker.run(List.of("network", "connect",
                o.networkName(), handle.containerName()), 30);
        if (!conn.ok() && !conn.stderr().contains("already exists")) {
            throw new WorkloadException("NETWORK_CONNECT_FAILED",
                    "克隆容器接入 " + o.networkName() + " 失败: " + conn.stderr());
        }
        // 3) 一次性压测账号
        createSbUser(handle, o);
        // 4) 版本（报告复现字段）
        String version = detectVersion(o);
        String runCommand = String.join(" ", sysbenchArgv(o, "run", true));

        // 4b) 自定义 Lua（orders_read_write）：目标表 exp3.orders 由克隆自带，无需 sysbench prepare
        if (isCustomScript(o)) {
            String luaContent = materializeCustomLua();
            String prepareLog = "自定义 Lua 混合负载，跳过 sysbench prepare（目标表 "
                    + o.schema() + ".orders 由物理克隆自带 100000 行）。\n"
                    + "Lua 源：src/main/resources" + LUA_RESOURCE + "\n"
                    + "投递：" + HOST_LUA_PATH + " -> 容器 " + CONTAINER_LUA_PATH + " (ro)\n"
                    + "---- lua begin ----\n" + luaContent + "\n---- lua end ----";
            log.info("[{}] 自定义 Lua 已投递并挂载: {}", handle.runCode(), HOST_LUA_PATH);
            return new Preparation(version, prepareLog,
                    "(custom script: no prepare step; orders pre-existing in clone)", runCommand);
        }

        // 5) 内置 oltp_* 脚本：prepare 造数（串行纪律：prepare 不是计时测量，也不与其他压测并行）
        List<String> prepareArgv = sysbenchArgv(o, "prepare", false);
        log.info("[{}] sysbench prepare 开始 tableSize={} threads={}", handle.runCode(),
                o.tableSize(), o.threads());
        DockerCli.Result prep = docker.run(prepareArgv, o.prepareTimeoutS());
        if (!prep.ok()) {
            throw new WorkloadException("SYSBENCH_PREPARE_FAILED",
                    "sysbench prepare 退出码 " + prep.exitCode() + ": " + prep.stderr());
        }
        String prepareLog = combine(prep);
        log.info("[{}] sysbench prepare 完成（{} 字符日志）", handle.runCode(), prepareLog.length());
        return new Preparation(version, prepareLog, String.join(" ", prepareArgv), runCommand);
    }

    @Override
    public LoadSession startLoad(WorkloadOptions o) {
        docker.removeForce(o.containerName());
        List<String> argv = sysbenchArgv(o, "run", true);
        ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "sysbench-run-" + o.networkName());
            t.setDaemon(true);
            return t;
        });
        Future<DockerCli.Result> future = exec.submit(() -> docker.run(argv, o.runTimeoutS()));
        log.info("sysbench run 已启动 container={} threads={} time={}s seed={}",
                o.containerName(), o.threads(), o.durationS(), o.seed());
        return new LoadSession() {
            @Override
            public LoadOutput await(long timeoutSeconds) throws Exception {
                DockerCli.Result result;
                try {
                    result = future.get(timeoutSeconds, TimeUnit.SECONDS);
                } finally {
                    exec.shutdownNow();
                }
                String raw = combine(result);
                if (!result.ok()) {
                    // 容器被 --rm 删除后仍可从退出码/stderr 拿到失败事实；输出照样解析（可能有 interval）
                    log.warn("sysbench run 非零退出 exit={} stderr={}", result.exitCode(),
                            result.stderr());
                }
                return new LoadOutput(SysbenchOutputParser.parse(raw), raw);
            }

            @Override
            public void cancel() {
                future.cancel(true);
                exec.shutdownNow();
                docker.removeForce(o.containerName());
            }
        };
    }

    @Override
    public void cleanup(WorkloadOptions o, CloneHandle handle) {
        docker.removeForce(o.containerName());
        // 先断开克隆的网络端点，否则 network rm 在仍有连接时失败
        try {
            docker.run(List.of("network", "disconnect", "-f",
                    o.networkName(), handle.containerName()), 30);
        } catch (Exception e) {
            log.warn("network disconnect 失败（继续尝试 rm）: {}", e.getMessage());
        }
        try {
            DockerCli.Result rm = docker.run(List.of("network", "rm", o.networkName()), 30);
            if (!rm.ok() && !rm.stderr().contains("No such network")) {
                log.warn("网络 {} 删除失败: {}", o.networkName(), rm.stderr());
            } else {
                log.info("已清理临时网络 {}", o.networkName());
            }
        } catch (Exception e) {
            log.warn("network rm 异常: {}", e.getMessage());
        }
        // 删除投递到宿主 ASCII 临时目录的 Lua（best-effort）
        try {
            Files.deleteIfExists(Path.of(HOST_LUA_PATH));
        } catch (Exception e) {
            log.warn("临时 Lua 文件删除失败 {}: {}", HOST_LUA_PATH, e.getMessage());
        }
    }

    private static boolean isCustomScript(WorkloadOptions o) {
        return CUSTOM_ORDERS_SCRIPT.equalsIgnoreCase(o.script());
    }

    /** 把打包在 jar 内的 Lua 释放到宿主 ASCII 临时路径，供单文件 bind mount。 */
    private String materializeCustomLua() {
        try (InputStream in = SysbenchWorkloadSource.class.getResourceAsStream(LUA_RESOURCE)) {
            if (in == null) {
                throw new WorkloadException("LUA_RESOURCE_MISSING", "classpath 找不到 " + LUA_RESOURCE);
            }
            String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Files.writeString(Path.of(HOST_LUA_PATH), content, StandardCharsets.UTF_8);
            return content;
        } catch (WorkloadException we) {
            throw we;
        } catch (Exception e) {
            throw new WorkloadException("LUA_MATERIALIZE_FAILED",
                    "自定义 Lua 投递失败: " + e.getMessage(), e);
        }
    }

    // ---------------- internals ----------------

    private void createSbUser(CloneHandle handle, WorkloadOptions o) {
        String create = "CREATE USER IF NOT EXISTS '" + o.dbUser() + "'@'%' "
                + "IDENTIFIED WITH mysql_native_password BY '" + o.dbPassword() + "'";
        String grant = "GRANT ALL PRIVILEGES ON *.* TO '" + o.dbUser() + "'@'%'";
        try (Connection c = PhysicalCloneProvisioner.openJdbc(handle);
             Statement st = c.createStatement()) {
            st.execute(create);
            st.execute(grant);
            st.execute("FLUSH PRIVILEGES");
        } catch (Exception e) {
            throw new WorkloadException("SB_USER_CREATE_FAILED",
                    "克隆实例创建 sysbench 账号失败: " + e.getMessage(), e);
        }
    }

    private String detectVersion(WorkloadOptions o) {
        DockerCli.Result r = docker.run(List.of("run", "--rm", o.image(), "sysbench", "--version"), 60);
        String text = combine(r);
        Matcher m = VERSION.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    /**
     * 组装 sysbench 命令（显式参数数组，不经 shell）。
     * run 与 prepare 共用连接/规模参数；run 额外带计时/随机/百分位/直方图参数。
     */
    private List<String> sysbenchArgv(WorkloadOptions o, String action, boolean timed) {
        boolean custom = isCustomScript(o);
        List<String> a = new ArrayList<>();
        a.add("run");
        a.add("--rm");
        a.add("--network");
        a.add(o.networkName());
        a.add("--name");
        a.add(timed ? o.containerName() : o.prepareContainerName());
        // 归属标签（owner/run/created_at）：prepare 与 run 容器都是 --rm 一次性容器，
        // 被强杀残留时由 OrphanReaper 按标签+年龄+run 存活回收，不按名字前缀删除。
        a.addAll(RehearsalLabels.labelArgs(o.runCode()));
        if (custom) {
            // 单文件只读挂载；宿主路径统一用正斜杠给 Docker Desktop
            a.add("-v");
            a.add(HOST_LUA_PATH.replace('\\', '/') + ":" + CONTAINER_LUA_PATH + ":ro");
        }
        a.add(o.image());
        a.add("sysbench");
        a.add(custom ? CONTAINER_LUA_PATH : "/usr/share/sysbench/" + o.script() + ".lua");
        a.add("--db-driver=mysql");
        a.add("--mysql-host=" + o.targetHost());
        a.add("--mysql-port=" + o.targetPort());
        a.add("--mysql-user=" + o.dbUser());
        a.add("--mysql-password=" + o.dbPassword());
        a.add("--mysql-db=" + o.schema());
        // --tables 是内置 oltp_common 的脚本选项；自定脚本只声明了 table_size
        if (!custom) {
            a.add("--tables=" + o.tables());
        }
        a.add("--table-size=" + o.tableSize());
        a.add("--threads=" + o.threads());
        if (timed) {
            a.add("--time=" + o.durationS());
            a.add("--report-interval=" + o.reportIntervalS());
            a.add("--rand-seed=" + o.seed());
            a.add("--percentile=" + o.percentile());
            a.add("--histogram=on");
        }
        a.add(action);
        return a;
    }

    private static String combine(DockerCli.Result r) {
        String out = r.stdout() == null ? "" : r.stdout();
        String err = r.stderr() == null ? "" : r.stderr();
        return err.isBlank() ? out : out + "\n" + err;
    }

    /** 负载准备/执行编排级失败（区别于 DDL 业务失败；后者必须如实进报告而不是抛异常）。 */
    public static class WorkloadException extends RuntimeException {
        private final String code;

        public WorkloadException(String code, String message) {
            super(message);
            this.code = code;
        }

        public WorkloadException(String code, String message, Throwable cause) {
            super(message, cause);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }
}
