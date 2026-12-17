package com.maz.rehearsal.clone;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 克隆路径选择/降级策略单测（VS-2）。
 * 纪律：CLONE 是默认主路径；只有显式 LOGICAL 才走逻辑克隆；CLONE 失败且允许兜底才降级。
 */
class ClonePathPolicyTest {

    @Test
    void blankOrUnknownMethodDefaultsToClone() {
        assertEquals(ClonePathPolicy.CLONE, ClonePathPolicy.normalize(null));
        assertEquals(ClonePathPolicy.CLONE, ClonePathPolicy.normalize(""));
        assertEquals(ClonePathPolicy.CLONE, ClonePathPolicy.normalize("   "));
        assertEquals(ClonePathPolicy.CLONE, ClonePathPolicy.normalize("COPY"));
        assertEquals(ClonePathPolicy.CLONE, ClonePathPolicy.normalize("clone-local"));
    }

    @Test
    void logicalIsCaseInsensitiveAndTrimmed() {
        assertEquals(ClonePathPolicy.LOGICAL, ClonePathPolicy.normalize("LOGICAL"));
        assertEquals(ClonePathPolicy.LOGICAL, ClonePathPolicy.normalize("logical"));
        assertEquals(ClonePathPolicy.LOGICAL, ClonePathPolicy.normalize("  Logical "));
    }

    @Test
    void physicalFailureFallsBackOnlyWhenAllowedAndRequestedClone() {
        ClonePathPolicy.FallbackDecision d = ClonePathPolicy.afterPhysicalFailure(
                ClonePathPolicy.CLONE, "CLONE_LOCAL_FAILED", "errno=3870 clone failure", true);
        assertTrue(d.fallbackToLogical());
        assertEquals(ClonePathPolicy.LOGICAL, d.actualMethod());
        assertTrue(d.reason().contains("CLONE_LOCAL_FAILED"));
        assertTrue(d.reason().contains("降级 LOGICAL"));

        ClonePathPolicy.FallbackDecision denied = ClonePathPolicy.afterPhysicalFailure(
                ClonePathPolicy.CLONE, "CLONE_LOCAL_FAILED", "boom", false);
        assertFalse(denied.fallbackToLogical());
        assertEquals(ClonePathPolicy.CLONE, denied.actualMethod());

        // 显式 LOGICAL 路径自身失败不允许再降级（没有第二条兜底链）
        ClonePathPolicy.FallbackDecision logicalFailed = ClonePathPolicy.afterPhysicalFailure(
                ClonePathPolicy.LOGICAL, "CONTAINER_START_FAILED", "boom", true);
        assertFalse(logicalFailed.fallbackToLogical());
        assertEquals(ClonePathPolicy.LOGICAL, logicalFailed.actualMethod());
    }
}
