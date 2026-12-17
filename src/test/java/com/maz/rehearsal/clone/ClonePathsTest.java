package com.maz.rehearsal.clone;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CLONE 物理路径资源命名/路径规则单测（VS-2）：
 * runCode 消毒、容器/helper/卷命名、donor 目录拼接（尾斜杠/相对路径）、宿主中转目录绝对化。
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
    void containerHelperAndVolumeNamesAreUniqueAndPrefixed() {
        assertEquals("rh-run-rh-20261217-0007",
                ClonePaths.containerName("rh-run-", SUFFIX));
        assertEquals("rh-run-cp-rh-20261217-0007",
                ClonePaths.helperContainerName("rh-run-", SUFFIX));
        assertEquals("rh-clone-rh-20261217-0007", ClonePaths.volumeName(SUFFIX));
    }

    @Test
    void donorDirNormalizesBase() {
        assertEquals("/tmp/rh-clone-rh-20261217-0007", ClonePaths.donorDir("/tmp", SUFFIX));
        // 尾斜杠去除，避免出现双斜杠
        assertEquals("/tmp/rh-clone-rh-20261217-0007", ClonePaths.donorDir("/tmp/", SUFFIX));
        // 相对父目录补前导斜杠（容器内路径必须绝对）
        assertEquals("/tmp/rh-clone-rh-20261217-0007", ClonePaths.donorDir("tmp", SUFFIX));
        // 空值回退 /tmp
        assertEquals("/tmp/rh-clone-rh-20261217-0007", ClonePaths.donorDir("  ", SUFFIX));
    }

    @Test
    void hostStageIsAbsoluteAndScopedBySuffix() {
        Path p = ClonePaths.hostStage("target/clone-stage", SUFFIX);
        assertTrue(p.isAbsolute(), "宿主中转目录必须绝对化，避免 docker cp 受工作目录影响");
        assertTrue(p.endsWith(Path.of("target", "clone-stage", SUFFIX)),
                "实际: " + p);
        Path fallback = ClonePaths.hostStage(null, SUFFIX);
        assertTrue(fallback.endsWith(Path.of("target", "clone-stage", SUFFIX)));
    }
}
