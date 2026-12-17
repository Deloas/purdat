package com.maz.rehearsal.clone;

/**
 * CLONE 物理路径的资源命名/路径规则（纯函数，单测覆盖）。
 * runCode 形如 RH-20261217-0007，统一消毒为 docker/卷/目录安全后缀。
 *
 * <p>VS-2.1 起克隆落点直接在 donor 已挂载的共享命名卷上（默认 slice-clone-stage
 * 挂到 donor 的 /clone-target），不再经 Windows 宿主中转：
 * donor 内路径为 {@code <donorCloneBase>/rh-clone-<suffix>}；
 * 同一卷挂到一次性实例的 /var/lib/mysql 后，该副本即其子目录 datadir。
 */
public final class ClonePaths {

    /** 一次性克隆实例内共享卷的挂载点（官方 mysql 镜像标准 datadir 父目录）。 */
    public static final String MYSQL_DATADIR_MOUNT = "/var/lib/mysql";

    private ClonePaths() {
    }

    public static String suffix(String runCode) {
        return runCode.toLowerCase().replaceAll("[^a-z0-9_.-]", "-");
    }

    public static String containerName(String prefix, String suffix) {
        return prefix + suffix;
    }

    /** 共享克隆卷名（fixture 级，跨多次 run 复用；默认 slice-clone-stage）。 */
    public static String stageVolume(String configured) {
        return configured == null || configured.isBlank() ? "slice-clone-stage" : configured.trim();
    }

    /** donor 容器内克隆落点的父目录规范化（共享卷在 donor 内的挂载点）。 */
    public static String cloneBase(String donorCloneBase) {
        String base = donorCloneBase == null || donorCloneBase.isBlank() ? "/clone-target" : donorCloneBase.trim();
        if (!base.startsWith("/")) {
            base = "/" + base;
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    /** donor 容器内克隆落点：父目录 + 唯一末级目录；CLONE 要求末级目录事先不存在。 */
    public static String donorDir(String donorCloneBase, String suffix) {
        return cloneBase(donorCloneBase) + "/rh-clone-" + suffix;
    }

    /**
     * 克隆副本在一次性实例容器内的 datadir 绝对路径。
     * 共享卷挂在 {@link #MYSQL_DATADIR_MOUNT}，donor 落点末级目录名即卷内副本目录名。
     */
    public static String clonedDatadirInContainer(String donorCloneBase, String suffix) {
        String donorDir = donorDir(donorCloneBase, suffix);
        String leaf = donorDir.substring(donorDir.lastIndexOf('/') + 1);
        return MYSQL_DATADIR_MOUNT + "/" + leaf;
    }
}
