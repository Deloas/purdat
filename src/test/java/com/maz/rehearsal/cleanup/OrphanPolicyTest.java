package com.maz.rehearsal.cleanup;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 孤儿判定矩阵：应删 / 不应删（无标签、标签不属于我们、缺 run、年龄不足、run 仍在运行、
 * 时间不可解析、未来时间、存活判定抛异常）。规则核心必须纯函数、零 Docker 依赖。
 */
class OrphanPolicyTest {

    private static final Instant NOW = Instant.parse("2026-12-19T12:00:00Z");
    private static final Duration THIRTY_MIN = Duration.ofMinutes(30);
    private static final long OLD_MS = NOW.minus(Duration.ofMinutes(31)).toEpochMilli();
    private static final long YOUNG_MS = NOW.minus(Duration.ofMinutes(5)).toEpochMilli();
    private static final String RUN = "RH-20261219-0001";

    private final RunLiveness noActiveRun = code -> false;
    private final RunLiveness activeRun = Set.of(RUN)::contains;

    private static Map<String, String> ourLabels(String run) {
        return RehearsalLabels.labelMap(run, Instant.ofEpochMilli(OLD_MS));
    }

    private static DockerResource resource(ResourceKind kind, Map<String, String> labels,
                                           Long createdMs, boolean running) {
        return new DockerResource("id-" + kind, "rh-run-x", kind, labels, createdMs, running);
    }

    @Test
    void oldLabeledInactiveContainerIsDeletedEvenWhenStillRunning() {
        // 强杀 JVM 后容器可能仍处于 running（detached），rm -f 负责强停；
        // 「Docker 态 running」不能作为保留理由，run 存活以进程注册表为准。
        DockerResource c = resource(ResourceKind.CONTAINER, ourLabels(RUN), OLD_MS, true);
        OrphanPolicy.Decision d = OrphanPolicy.evaluate(c, NOW, THIRTY_MIN, noActiveRun);
        assertTrue(d.delete(), d.reason());
        assertTrue(d.reason().contains("硬崩溃残留"));
    }

    @Test
    void oldLabeledInactiveNetworkAndVolumeAreDeleted() {
        for (ResourceKind kind : new ResourceKind[]{ResourceKind.NETWORK, ResourceKind.VOLUME}) {
            OrphanPolicy.Decision d = OrphanPolicy.evaluate(
                    resource(kind, ourLabels(RUN), OLD_MS, false), NOW, THIRTY_MIN, noActiveRun);
            assertTrue(d.delete(), kind + ": " + d.reason());
        }
    }

    @Test
    void missingOwnerLabelIsKept() {
        Map<String, String> labels = new HashMap<>();
        labels.put(RehearsalLabels.RUN, RUN);
        labels.put(RehearsalLabels.CREATED_AT, Instant.ofEpochMilli(OLD_MS).toString());
        OrphanPolicy.Decision d = OrphanPolicy.evaluate(
                resource(ResourceKind.CONTAINER, labels, OLD_MS, false),
                NOW, THIRTY_MIN, noActiveRun);
        assertFalse(d.delete());
        assertTrue(d.reason().contains("owner"));
    }

    @Test
    void foreignOwnerValueIsKept() {
        Map<String, String> labels = ourLabels(RUN);
        labels.put(RehearsalLabels.OWNER, "some-other-tool");
        OrphanPolicy.Decision d = OrphanPolicy.evaluate(
                resource(ResourceKind.CONTAINER, labels, OLD_MS, false),
                NOW, THIRTY_MIN, noActiveRun);
        assertFalse(d.delete());
        assertTrue(d.reason().contains("不属于本系统"));
    }

    @Test
    void missingRunLabelIsKept() {
        Map<String, String> labels = new HashMap<>();
        labels.put(RehearsalLabels.OWNER, RehearsalLabels.OWNER_VALUE);
        labels.put(RehearsalLabels.CREATED_AT, Instant.ofEpochMilli(OLD_MS).toString());
        OrphanPolicy.Decision d = OrphanPolicy.evaluate(
                resource(ResourceKind.NETWORK, labels, OLD_MS, false),
                NOW, THIRTY_MIN, noActiveRun);
        assertFalse(d.delete());
        assertTrue(d.reason().contains("run 标签"));
    }

    @Test
    void unparseableCreatedTimeIsKeptFailClosed() {
        // inspect Created 与 created_at 标签都不可用 → createdAtEpochMs=null，绝不按名字猜年龄
        OrphanPolicy.Decision d = OrphanPolicy.evaluate(
                resource(ResourceKind.VOLUME, ourLabels(RUN), null, false),
                NOW, THIRTY_MIN, noActiveRun);
        assertFalse(d.delete());
        assertTrue(d.reason().contains("时间缺失或无法解析"));
    }

    @Test
    void youngResourceIsKept() {
        OrphanPolicy.Decision d = OrphanPolicy.evaluate(
                resource(ResourceKind.CONTAINER, ourLabels(RUN), YOUNG_MS, false),
                NOW, THIRTY_MIN, activeRun);
        assertFalse(d.delete());
        assertTrue(d.reason().contains("小于回收阈值"));
    }

    @Test
    void activeRunResourceIsKeptEvenIfOld() {
        OrphanPolicy.Decision d = OrphanPolicy.evaluate(
                resource(ResourceKind.CONTAINER, ourLabels(RUN), OLD_MS, true),
                NOW, THIRTY_MIN, activeRun);
        assertFalse(d.delete());
        assertTrue(d.reason().contains("仍处于运行态"));
    }

    @Test
    void futureTimestampIsKept() {
        long future = NOW.plus(Duration.ofMinutes(10)).toEpochMilli();
        OrphanPolicy.Decision d = OrphanPolicy.evaluate(
                resource(ResourceKind.NETWORK, ourLabels(RUN), future, false),
                NOW, THIRTY_MIN, noActiveRun);
        assertFalse(d.delete());
        assertTrue(d.reason().contains("时钟漂移"));
    }

    @Test
    void livenessProbeThrowsThenKept() {
        RunLiveness exploding = code -> {
            throw new RuntimeException("registry down");
        };
        OrphanPolicy.Decision d = OrphanPolicy.evaluate(
                resource(ResourceKind.CONTAINER, ourLabels(RUN), OLD_MS, false),
                NOW, THIRTY_MIN, exploding);
        assertFalse(d.delete());
        assertTrue(d.reason().contains("存活判定异常"));
    }

    @Test
    void nullLabelsMapDoesNotThrowAndIsKept() {
        OrphanPolicy.Decision d = OrphanPolicy.evaluate(
                new DockerResource("i", "n", ResourceKind.CONTAINER, null, OLD_MS, false),
                NOW, THIRTY_MIN, noActiveRun);
        assertFalse(d.delete());
    }
}
