package com.maz.rehearsal.clone;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * CLONE 物理路径的资源命名/路径规则（纯函数，单测覆盖）。
 * runCode 形如 RH-20261217-0007，统一消毒为 docker/卷/目录安全后缀。
 */
public final class ClonePaths {

    private ClonePaths() {
    }

    public static String suffix(String runCode) {
        return runCode.toLowerCase().replaceAll("[^a-z0-9_.-]", "-");
    }

    public static String containerName(String prefix, String suffix) {
        return prefix + suffix;
    }

    /** 中转 helper 容器（只负责把 docker cp 进来的 datadir 灌进命名卷并改属主/删 auto.cnf）。 */
    public static String helperContainerName(String prefix, String suffix) {
        return prefix + "cp-" + suffix;
    }

    public static String volumeName(String suffix) {
        return "rh-clone-" + suffix;
    }

    /** donor 容器内克隆落点：父目录 + 唯一末级目录；CLONE 要求末级目录事先不存在。 */
    public static String donorDir(String donorCloneBase, String suffix) {
        String base = donorCloneBase == null || donorCloneBase.isBlank() ? "/tmp" : donorCloneBase.trim();
        if (!base.startsWith("/")) {
            base = "/" + base;
        }
        String trimmed = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        return trimmed + "/rh-clone-" + suffix;
    }

    /** 宿主侧中转目录（在 gitignore 的 target/clone-stage 下）。 */
    public static Path hostStage(String stagingDir, String suffix) {
        return Paths.get(stagingDir == null || stagingDir.isBlank() ? "target/clone-stage" : stagingDir)
                .toAbsolutePath().normalize().resolve(suffix);
    }
}
