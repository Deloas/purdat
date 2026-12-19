package com.maz.rehearsal.cleanup;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本系统创建的全部 Docker 资源（一次性容器 / 自建网络 / 一次性卷）的统一归属标签。
 *
 * <p>孤儿回收的安全契约：回收器只选择带 {@link #OWNER}= {@link #OWNER_VALUE} 标签的资源，
 * 再叠加 run 标签、创建时间与 run 存活判定；<b>禁止仅按 rh-run- / rh-sb- / rhbench-
 * 名字前缀删除</b>。slice-src、rehearsal-meta、rh-warm-datadir、slice-clone-stage
 * 等 fixture 资源由人工脚本创建，不带这些标签，因此永远不会被回收器选中。
 *
 * <p>标签键遵循 Docker 标签键规范（反向域名前缀）；标签值走 ProcessBuilder 显式 argv，
 * 不经 shell，{@link #safeRunCode(String)} 再做一次白名单纵深校验。
 */
public final class RehearsalLabels {

    public static final String LABEL_PREFIX = "com.maz.rehearsal";
    public static final String OWNER = LABEL_PREFIX + ".owner";
    public static final String RUN = LABEL_PREFIX + ".run";
    public static final String CREATED_AT = LABEL_PREFIX + ".created_at";

    public static final String OWNER_VALUE = "purdat";

    private RehearsalLabels() {
    }

    /**
     * 追加到 {@code docker run} / {@code docker network create} / {@code docker volume create}
     * 的 6 个 argv 片段（3 个 {@code --label k=v}）。创建时间取调用瞬间的 UTC ISO-8601。
     */
    public static List<String> labelArgs(String runCode) {
        return labelArgs(runCode, Instant.now());
    }

    /** 可注入固定时钟的版本（测试与需要精确对齐的场景）。 */
    public static List<String> labelArgs(String runCode, Instant createdAt) {
        List<String> args = new ArrayList<>(6);
        args.add("--label");
        args.add(OWNER + "=" + OWNER_VALUE);
        args.add("--label");
        args.add(RUN + "=" + safeRunCode(runCode));
        args.add("--label");
        args.add(CREATED_AT + "=" + createdAt.toString());
        return args;
    }

    /** 标签 Map 形态（网关测试/内存构造用），保证与 argv 版本同键同值。 */
    public static Map<String, String> labelMap(String runCode, Instant createdAt) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(OWNER, OWNER_VALUE);
        m.put(RUN, safeRunCode(runCode));
        m.put(CREATED_AT, createdAt.toString());
        return m;
    }

    /** runCode 形如 RH-20261218-0006 或 RH-20261218-0006-R1；非法值直接 fail-fast。 */
    public static String safeRunCode(String runCode) {
        if (runCode == null || runCode.isBlank()) {
            throw new IllegalArgumentException("打标签需要非空 runCode");
        }
        if (!runCode.matches("[A-Za-z0-9_.-]+")) {
            throw new IllegalArgumentException("runCode 含 Docker 标签值非法字符: " + runCode);
        }
        return runCode;
    }
}
