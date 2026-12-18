package com.maz.rehearsal.orchestrator;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * VS-8 重复测量协议入参与 runCode 约定：
 * 默认 3、快速模式 1、越界 400；子轮 code 可被识别且不污染父 run 编号。
 */
class RepeatProtocolTest {

    @Test
    void defaultRepeatIsThree() {
        assertEquals(3, RehearsalOrchestrator.normalizeRepeat(null));
    }

    @Test
    void fastModeOneIsAccepted() {
        assertEquals(1, RehearsalOrchestrator.normalizeRepeat(1));
        assertEquals(5, RehearsalOrchestrator.normalizeRepeat(5));
    }

    @Test
    void outOfRangeRejectedWith400() {
        ResponseStatusException low = assertThrows(ResponseStatusException.class,
                () -> RehearsalOrchestrator.normalizeRepeat(0));
        assertEquals(400, low.getStatusCode().value());
        ResponseStatusException high = assertThrows(ResponseStatusException.class,
                () -> RehearsalOrchestrator.normalizeRepeat(6));
        assertEquals(400, high.getStatusCode().value());
    }

    @Test
    void attemptCodeSuffixRecognition() {
        assertEquals("RH-20261218-0019-R3",
                RehearsalOrchestrator.attemptRunCode("RH-20261218-0019", 3));
        assertTrue(RehearsalOrchestrator.isAttemptRunCode("RH-20261218-0019-R1"));
        assertTrue(RehearsalOrchestrator.isAttemptRunCode("RH-20261218-0019-R12"));
        assertFalse(RehearsalOrchestrator.isAttemptRunCode("RH-20261218-0019"));
        // 普通 run 编号恰好以 R+数字 结尾的形态不存在（序号是纯数字），无误判
        assertFalse(RehearsalOrchestrator.isAttemptRunCode("RH-20261218-0018"));
        assertFalse(RehearsalOrchestrator.isAttemptRunCode(null));
    }
}
