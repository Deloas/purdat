package com.maz.rehearsal.cleanup;

import com.maz.rehearsal.orchestrator.RunRegistry;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * 基于进程内 {@link RunRegistry} 的存活判定。
 *
 * <p>repeat&gt;1 时资源打在子轮 runCode（{@code RH-...-R2}）上，而 Progress 只按父 runCode
 * 注册，因此子码先直查、查不到再回溯父批次码；父批次处于活动态时整组资源都受保护。
 * 终态集合与 RehearsalOrchestrator 实际写入的 SUCCEEDED/FAILED 对齐，并预留
 * TIMEOUT/CANCELED。
 */
@Component
public class RegistryRunLiveness implements RunLiveness {

    private static final Pattern ATTEMPT_SUFFIX = Pattern.compile("-R\\d+$");
    private static final Set<String> TERMINAL = Set.of(
            "SUCCEEDED", "FAILED", "TIMEOUT", "CANCELED");

    private final RunRegistry registry;

    public RegistryRunLiveness(RunRegistry registry) {
        this.registry = registry;
    }

    @Override
    public boolean isRunActive(String runCode) {
        if (runCode == null || runCode.isBlank()) {
            return false;
        }
        RunRegistry.Progress p = registry.get(runCode);
        if (p == null) {
            String parent = parentCodeOfAttempt(runCode);
            if (parent != null) {
                p = registry.get(parent);
            }
        }
        if (p == null) {
            // 本进程没有该 run 的注册表项：要么是上一进程硬崩溃的遗留（应回收），
            // 要么资源标签来自外部伪造——后者仍受 owner 标签 + 年龄阈值约束。
            return false;
        }
        return !TERMINAL.contains(p.status());
    }

    /** RH-20261218-0006-R1 → RH-20261218-0006；非子轮码返回 null。 */
    static String parentCodeOfAttempt(String code) {
        if (!ATTEMPT_SUFFIX.matcher(code).find()) {
            return null;
        }
        return ATTEMPT_SUFFIX.matcher(code).replaceFirst("");
    }
}
