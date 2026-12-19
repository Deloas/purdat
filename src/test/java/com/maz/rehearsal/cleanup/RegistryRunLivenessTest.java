package com.maz.rehearsal.cleanup;

import com.maz.rehearsal.orchestrator.RunRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 进程内 run 存活判定：父批次状态 + repeat 子轮码回溯。
 * 硬崩溃后的旧 run 在新进程注册表里没有项 → false（其残留可被年龄阈值兜底回收）。
 */
class RegistryRunLivenessTest {

    private final RunRegistry registry = new RunRegistry();
    private final RegistryRunLiveness liveness = new RegistryRunLiveness(registry);

    @Test
    void unknownRunIsNotActive() {
        assertFalse(liveness.isRunActive("RH-20261219-9999"));
        assertFalse(liveness.isRunActive(""));
        assertFalse(liveness.isRunActive(null));
    }

    @Test
    void registeredNonTerminalRunIsActiveThenTerminalIsNot() {
        RunRegistry.Progress p = registry.create("RH-20261219-0001", 1L);
        assertTrue(liveness.isRunActive("RH-20261219-0001"));

        p.status("RUNNING");
        assertTrue(liveness.isRunActive("RH-20261219-0001"));

        p.status("SUCCEEDED");
        assertFalse(liveness.isRunActive("RH-20261219-0001"));

        p.status("FAILED");
        assertFalse(liveness.isRunActive("RH-20261219-0001"));
    }

    @Test
    void attemptSuffixCodeFallsBackToParentStatus() {
        RunRegistry.Progress parent = registry.create("RH-20261219-0002", 2L);
        // repeat 子轮资源标签 RH-...-R2 没有独立 Progress，回溯父批次
        assertTrue(liveness.isRunActive("RH-20261219-0002-R2"));

        parent.status("SUCCEEDED");
        assertFalse(liveness.isRunActive("RH-20261219-0002-R2"));

        // 父批次不存在时子码同样不活动
        assertFalse(liveness.isRunActive("RH-20261219-0003-R1"));
    }

    @Test
    void parentCodeExtraction() {
        assertNull(RegistryRunLiveness.parentCodeOfAttempt("RH-20261219-0006"));
        assertNull(RegistryRunLiveness.parentCodeOfAttempt("RH-20261219-0006-X"));
        // 只认结尾的 -R<digits>
        assertTrue("RH-20261219-0006".equals(
                RegistryRunLiveness.parentCodeOfAttempt("RH-20261219-0006-R1")));
        assertTrue("RH-20261219-0006".equals(
                RegistryRunLiveness.parentCodeOfAttempt("RH-20261219-0006-R12")));
    }
}
