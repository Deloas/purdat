package com.maz.rehearsal.cleanup;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * 孤儿回收的纯判定核心（无 Docker / Spring 依赖，单测完整覆盖矩阵）。
 *
 * <p>删除必须<b>同时</b>满足全部条件，任一不满足即保留并给出可读理由：
 * <ol>
 *   <li>owner 标签存在且精确等于 {@link RehearsalLabels#OWNER_VALUE}（无标签 / 属主不是我们 → 保留）；</li>
 *   <li>run 标签存在（无法定位归属 run 的资源不删）；</li>
 *   <li>创建时间可解析（inspect Created 与 created_at 标签都解析失败 → fail-closed 保留）；</li>
 *   <li>年龄 ≥ 阈值（默认 30 分钟，防止误删刚创建、时钟偏移或仍在初始化的资源）；</li>
 *   <li>对应 run 在本进程不处于运行态（repeat 子轮由 {@link RunLiveness} 实现回溯父批次）。</li>
 * </ol>
 * 任何一步解析失败都导向「不删」，绝不按名字前缀猜测。
 */
public final class OrphanPolicy {

    /** 判定结果：delete=true 才允许执行删除；reason 必须可直接进审计日志。 */
    public record Decision(boolean delete, String reason) {
        public static Decision keep(String reason) {
            return new Decision(false, reason);
        }

        public static Decision delete(String reason) {
            return new Decision(true, reason);
        }
    }

    private OrphanPolicy() {
    }

    public static Decision evaluate(DockerResource resource, Instant now,
                                    Duration minAge, RunLiveness runLiveness) {
        Map<String, String> labels = resource.labels() == null ? Map.of() : resource.labels();

        String owner = labels.get(RehearsalLabels.OWNER);
        if (owner == null || owner.isBlank()) {
            return Decision.keep("缺少 " + RehearsalLabels.OWNER + " 标签，非本系统资源，保留");
        }
        if (!RehearsalLabels.OWNER_VALUE.equals(owner)) {
            return Decision.keep("owner 标签值=" + owner + " 不属于本系统（期望 "
                    + RehearsalLabels.OWNER_VALUE + "），保留");
        }

        String runCode = labels.get(RehearsalLabels.RUN);
        if (runCode == null || runCode.isBlank()) {
            return Decision.keep("缺少 " + RehearsalLabels.RUN + " 标签，无法判定归属 run，保留");
        }

        Long createdMs = resource.createdAtEpochMs();
        if (createdMs == null) {
            return Decision.keep("创建时间缺失或无法解析（inspect Created 与 "
                    + RehearsalLabels.CREATED_AT + " 标签均不可用），fail-closed 保留");
        }

        long ageMs = now.toEpochMilli() - createdMs;
        if (ageMs < 0) {
            return Decision.keep("资源创建时间晚于当前时钟 " + (-ageMs)
                    + "ms（时钟漂移或时间戳解析异常），保留");
        }
        long thresholdMs = minAge == null ? 0L : minAge.toMillis();
        if (ageMs < thresholdMs) {
            return Decision.keep("年龄 " + ageMs + "ms 小于回收阈值 " + thresholdMs + "ms，保留");
        }

        boolean active;
        try {
            active = runLiveness.isRunActive(runCode);
        } catch (Exception e) {
            return Decision.keep("run 存活判定异常（" + e.getClass().getSimpleName()
                    + ": " + e.getMessage() + "），fail-closed 保留");
        }
        if (active) {
            return Decision.keep("归属 run " + runCode + " 在本进程仍处于运行态，保留");
        }

        return Decision.delete("owner/run 标签匹配，年龄 " + ageMs + "ms ≥ 阈值 "
                + thresholdMs + "ms，且归属 run " + runCode + " 已不在运行，判定为硬崩溃残留");
    }
}
