package com.maz.rehearsal.clone;

import java.util.Locale;

/**
 * 克隆路径选择策略（实验记录 §6.6：120 万行 CLONE 7.3x，CLONE 反转为主路径）。
 * 纯函数，便于单测：默认 CLONE；仅显式 LOGICAL 走逻辑克隆；无法识别的值按主路径 CLONE 处理。
 */
public final class ClonePathPolicy {

    public static final String CLONE = "CLONE";
    public static final String LOGICAL = "LOGICAL";

    private ClonePathPolicy() {
    }

    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return CLONE;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        return LOGICAL.equals(upper) ? LOGICAL : CLONE;
    }

    /**
     * CLONE 主路径失败后的决策。
     *
     * @param requested       归一化后的请求路径
     * @param fallbackAllowed app.clone.logical-fallback
     * @return 是否降级 + 实际路径 + 写入报告的原因（不降级时 reason 为 null）
     */
    public static FallbackDecision afterPhysicalFailure(String requested, String errorCode,
                                                        String errorMessage, boolean fallbackAllowed) {
        if (!CLONE.equals(requested) || !fallbackAllowed) {
            return new FallbackDecision(false, requested, null);
        }
        String reason = "CLONE 主路径失败[" + errorCode + "]"
                + (errorMessage == null ? "" : " " + truncate(errorMessage, 300))
                + "；已按 app.clone.logical-fallback=true 降级 LOGICAL";
        return new FallbackDecision(true, LOGICAL, reason);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    public record FallbackDecision(boolean fallbackToLogical, String actualMethod, String reason) {
    }
}
