package com.maz.rehearsal.clone;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CLONE 物理路径资源命名/路径规则单测（VS-2 + VS-2.1 共享卷直写）：
 * runCode 消毒、容器/共享卷命名、donor 挂载点规范化、卷内副本 datadir 映射。
 */
class ClonePathsTest {

    private static final String SUFFIX = "rh-20261217-0007";

    @Test
    void suffixIsDockerAndPathSafe() {
        assertEquals("rh-20261217-0007", ClonePaths.suffix("RH-20261217-0007"));
        // 中文/空格/斜杠等一律消毒为 '-'，避免污染 docker volume 与 donor 目录
        String dirty = ClonePaths.suffix("RH/2026 12.17#0008");
        assertTrue(dirty.matches("[a-z0-9_.-]+"), "后缀必须只含 docker/路径安全字符: " + dirty);
        assertEquals("rh-2026-12.17-0008", dirty);
    }

    @Test
    void containerAndStageVolumeNamesAreUniqueAndPrefixed() {
        assertEquals("rh-run-rh-20261217-0007",
                ClonePaths.containerName("rh-run-", SUFFIX));
        // 共享卷是 fixture 级固定名（跨 run 复用），未配置时回退 slice-clone-stage
        assertEquals("slice-clone-stage", ClonePaths.stageVolume(null));
        assertEquals("slice-clone-stage", ClonePaths.stageVolume("  "));
        assertEquals("my-stage", ClonePaths.stageVolume(" my-stage "));
    }

    @Test
    void donorDirNormalizesCloneBase() {
        assertEquals("/clone-target/rh-clone-rh-20261217-0007",
                ClonePaths.donorDir("/clone-target", SUFFIX));
        // 尾斜杠去除，避免出现双斜杠
        assertEquals("/clone-target/rh-clone-rh-20261217-0007",
                ClonePaths.donorDir("/clone-target/", SUFFIX));
        // 相对父目录补前导斜杠（容器内路径必须绝对）
        assertEquals("/clone-target/rh-clone-rh-20261217-0007",
                ClonePaths.donorDir("clone-target", SUFFIX));
        // 空值回退 /clone-target（VS-2.1 共享卷挂载点）
        assertEquals("/clone-target/rh-clone-rh-20261217-0007",
                ClonePaths.donorDir("  ", SUFFIX));
        // 旧配置 /tmp 仍然按值拼接（由前置探针决定可写性，不做强制迁移）
        assertEquals("/tmp/rh-clone-rh-20261217-0007", ClonePaths.donorDir("/tmp", SUFFIX));
    }

    @Test
    void clonedDatadirMapsToVolumeSubdirUnderMysqlMount() {
        // donor 内 /clone-target/rh-clone-x 与最终容器 /var/lib/mysql/rh-clone-x
        // 是同一个共享卷里的同一个副本目录（仅挂载点不同）
        assertEquals("/var/lib/mysql/rh-clone-rh-20261217-0007",
                ClonePaths.clonedDatadirInContainer("/clone-target", SUFFIX));
        assertEquals("/var/lib/mysql/rh-clone-rh-20261217-0007",
                ClonePaths.clonedDatadirInContainer("/clone-target/", SUFFIX));
        assertEquals("/var/lib/mysql/rh-clone-rh-20261217-0007",
                ClonePaths.clonedDatadirInContainer(null, SUFFIX));
    }
}
