package com.maz.rehearsal.clone;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * docker CLI 薄封装（规格 §1 clone 模块允许 Docker 客户端；不引入 docker-java 重依赖）。
 * 所有命令显式参数数组，不经 shell，避免 PowerShell 管道/编码坑（实验 §4.3 教训）。
 */
@Component
public class DockerCli {

    private static final Logger log = LoggerFactory.getLogger(DockerCli.class);

    public record Result(int exitCode, String stdout, String stderr) {
        public boolean ok() {
            return exitCode == 0;
        }
    }

    public Result run(List<String> args, long timeoutSeconds) {
        try {
            ProcessBuilder pb = new ProcessBuilder();
            pb.command().add("docker");
            pb.command().addAll(args);
            pb.redirectErrorStream(false);
            Process p = pb.start();

            String out = drain(p, false);
            String err = drain(p, true);
            boolean finished = p.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                throw new CloneProvisioner.CloneException("DOCKER_TIMEOUT",
                        "docker " + String.join(" ", args) + " 超过 " + timeoutSeconds + "s");
            }
            return new Result(p.exitValue(), out.trim(), err.trim());
        } catch (IOException e) {
            throw new CloneProvisioner.CloneException("DOCKER_IO",
                    "无法执行 docker（Docker Desktop 是否在运行？）: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CloneProvisioner.CloneException("DOCKER_INTERRUPTED", "docker 调用被中断", e);
        }
    }

    private String drain(Process p, boolean errorStream) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                errorStream ? p.getErrorStream() : p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(line);
            }
        }
        return sb.toString();
    }

    public boolean containerExists(String name) {
        Result r = run(List.of("ps", "-a", "--filter", "name=^/" + name + "$",
                "--format", "{{.Names}}"), 30);
        return r.ok() && name.equals(r.stdout());
    }

    public boolean isRunning(String name) {
        Result r = run(List.of("inspect", "-f", "{{.State.Running}}", name), 30);
        return r.ok() && "true".equalsIgnoreCase(r.stdout());
    }

    public String logs(String name) {
        Result r = run(List.of("logs", "--tail", "80", name), 30);
        return (r.stdout() + "\n" + r.stderr()).trim();
    }

    /** 幂等强制删除；失败只告警不抛（规格 S7：删除失败不影响结论）。 */
    public void removeForce(String name) {
        try {
            Result r = run(List.of("rm", "-f", name), 60);
            if (!r.ok()) {
                log.warn("清理容器 {} 失败（残留资源需人工确认）: {}", name, r.stderr());
            } else {
                log.info("已清理临时容器 {}", name);
            }
        } catch (Exception e) {
            log.warn("清理容器 {} 异常: {}", name, e.getMessage());
        }
    }
}
