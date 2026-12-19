package com.maz.rehearsal.cleanup;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 标签 argv/map 契约：三种键齐全、值精确、runCode 白名单拦截注入。 */
class RehearsalLabelsTest {

    @Test
    void labelArgsContainThreeLabelPairsWithExactValues() {
        Instant t = Instant.parse("2026-12-19T11:00:00Z");
        List<String> args = RehearsalLabels.labelArgs("RH-20261219-0001-R2", t);

        // 6 个片段：--label k=v ×3
        assertEquals(6, args.size());
        long labelFlags = args.stream().filter("--label"::equals).count();
        assertEquals(3, labelFlags);
        assertTrue(args.contains("--label"));
        assertTrue(args.contains(RehearsalLabels.OWNER + "=purdat"));
        assertTrue(args.contains(RehearsalLabels.RUN + "=RH-20261219-0001-R2"));
        assertTrue(args.contains(RehearsalLabels.CREATED_AT + "=2026-12-19T11:00:00Z"));
    }

    @Test
    void labelMapMirrorsArgValues() {
        Map<String, String> m = RehearsalLabels.labelMap("RH-1", Instant.parse("2026-12-19T11:00:00Z"));
        assertEquals("purdat", m.get(RehearsalLabels.OWNER));
        assertEquals("RH-1", m.get(RehearsalLabels.RUN));
        assertEquals("2026-12-19T11:00:00Z", m.get(RehearsalLabels.CREATED_AT));
    }

    @Test
    void illegalRunCodeFailsFast() {
        assertThrows(IllegalArgumentException.class, () -> RehearsalLabels.safeRunCode(null));
        assertThrows(IllegalArgumentException.class, () -> RehearsalLabels.safeRunCode("  "));
        // 标签值里塞空格 / shell 元字符 / 换行都必须被拒（虽然走 argv 不经 shell，纵深防御）
        assertThrows(IllegalArgumentException.class, () -> RehearsalLabels.safeRunCode("RH-1 && rm -rf /"));
        assertThrows(IllegalArgumentException.class, () -> RehearsalLabels.safeRunCode("RH-1\n"));
    }
}
