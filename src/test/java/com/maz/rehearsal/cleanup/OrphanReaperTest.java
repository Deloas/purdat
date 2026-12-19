package com.maz.rehearsal.cleanup;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * OrphanReaper 编排层测试：用内存假网关验证「该删的调 remove、不该删的不碰、
 * 清单失败按种类 fail-closed、开关关闭完全不探测、删除失败计数」。
 * 判定矩阵本身在 {@link OrphanPolicyTest}。
 */
class OrphanReaperTest {

    private static final Duration THIRTY_MIN = Duration.ofMinutes(30);
    private static final long OLD = Instant.now().minus(Duration.ofMinutes(31)).toEpochMilli();
    private static final long YOUNG = Instant.now().minus(Duration.ofMinutes(2)).toEpochMilli();
    private static final String RUN = "RH-20261219-0007";

    private static DockerResource our(ResourceKind kind, String run, Long created) {
        return new DockerResource(kind + "-id", "rh-x-" + kind, kind,
                RehearsalLabels.labelMap(run, Instant.ofEpochMilli(created)), created, false);
    }

    private static DockerResource unlabeled(ResourceKind kind) {
        return new DockerResource(kind + "-id", "rh-run-foreign", kind,
                Map.of(), OLD, false);
    }

    /** 可编程假网关：按种类存放资源，记录 remove 调用与被请求的清单种类。 */
    static final class FakeGateway implements DockerResourceGateway {
        final Map<ResourceKind, List<DockerResource>> resources = new EnumMap<>(ResourceKind.class);
        final List<DockerResource> removed = new ArrayList<>();
        final Set<ResourceKind> listedKinds = new HashSet<>();
        final Set<ResourceKind> failListKinds = new HashSet<>();
        boolean available = true;
        boolean removeResult = true;
        int availableChecks = 0;

        FakeGateway add(DockerResource r) {
            resources.computeIfAbsent(r.kind(), k -> new ArrayList<>()).add(r);
            return this;
        }

        @Override
        public boolean available() {
            availableChecks++;
            return available;
        }

        @Override
        public List<DockerResource> listOurResources(ResourceKind kind) {
            listedKinds.add(kind);
            if (failListKinds.contains(kind)) {
                throw new IllegalStateException("simulated inspect/list failure for " + kind);
            }
            return List.copyOf(resources.getOrDefault(kind, List.of()));
        }

        @Override
        public boolean remove(DockerResource resource) {
            removed.add(resource);
            return removeResult;
        }
    }

    private static OrphanReaper reaper(FakeGateway gw, Set<String> activeRuns, boolean reapVolumes) {
        RunLiveness liveness = activeRuns::contains;
        return new OrphanReaper(gw, liveness, true, THIRTY_MIN, reapVolumes);
    }

    @Test
    void deletesOldInactiveResourcesAcrossAllThreeKinds() {
        FakeGateway gw = new FakeGateway()
                .add(our(ResourceKind.CONTAINER, RUN, OLD))
                .add(our(ResourceKind.NETWORK, RUN, OLD))
                .add(our(ResourceKind.VOLUME, RUN, OLD));
        OrphanReaper.ReapReport report = reaper(gw, Set.of(), true).reapOnce("test");

        assertEquals(3, report.deleted());
        assertEquals(0, report.kept());
        assertEquals(3, gw.removed.size());
        assertTrue(gw.removed.stream().anyMatch(r -> r.kind() == ResourceKind.CONTAINER));
        assertTrue(gw.removed.stream().anyMatch(r -> r.kind() == ResourceKind.NETWORK));
        assertTrue(gw.removed.stream().anyMatch(r -> r.kind() == ResourceKind.VOLUME));
    }

    @Test
    void keepsUnlabeledForeignYoungAndActiveWithoutCallingRemove() {
        FakeGateway gw = new FakeGateway()
                .add(unlabeled(ResourceKind.CONTAINER))
                .add(our(ResourceKind.NETWORK, "OTHER-OWNER-RUN", OLD))
                .add(our(ResourceKind.CONTAINER, RUN, YOUNG))
                .add(our(ResourceKind.VOLUME, RUN, OLD));
        // 第二个资源伪造 owner 不是我们
        gw.resources.get(ResourceKind.NETWORK).set(0,
                new DockerResource("n", "rhbench-x", ResourceKind.NETWORK,
                        Map.of(RehearsalLabels.OWNER, "stranger",
                                RehearsalLabels.RUN, "OTHER-OWNER-RUN"), OLD, false));

        OrphanReaper.ReapReport report = reaper(gw, Set.of(RUN), true).reapOnce("test");

        assertEquals(0, report.deleted());
        assertEquals(4, report.kept());
        assertTrue(gw.removed.isEmpty(), "任何受保护资源都不允许触发 remove");
    }

    @Test
    void activeChildAttemptRunIsProtectedByLivenessPredicate() {
        // repeat 子轮码 RH-...-R2：生产 liveness 实现负责回溯父批次，这里验证编排层只认谓词
        FakeGateway gw = new FakeGateway().add(our(ResourceKind.CONTAINER, RUN + "-R2", OLD));
        OrphanReaper.ReapReport report = reaper(gw, Set.of(RUN + "-R2"), true).reapOnce("test");
        assertEquals(0, report.deleted());
        assertEquals(1, report.kept());
        assertTrue(gw.removed.isEmpty());
    }

    @Test
    void volumesAreNotListedWhenReapVolumesDisabled() {
        FakeGateway gw = new FakeGateway()
                .add(our(ResourceKind.CONTAINER, RUN, OLD))
                .add(our(ResourceKind.VOLUME, RUN, OLD));
        OrphanReaper.ReapReport report = reaper(gw, Set.of(), false).reapOnce("test");

        assertEquals(1, report.deleted());
        assertFalse(gw.listedKinds.contains(ResourceKind.VOLUME), "关闭卷回收时不应请求卷清单");
        assertTrue(gw.listedKinds.contains(ResourceKind.CONTAINER));
        assertTrue(gw.listedKinds.contains(ResourceKind.NETWORK));
    }

    @Test
    void disabledReaperDoesNotProbeDockerNorList() {
        FakeGateway gw = new FakeGateway().add(our(ResourceKind.CONTAINER, RUN, OLD));
        OrphanReaper disabled = new OrphanReaper(gw, Set.of()::contains, false, THIRTY_MIN, true);

        OrphanReaper.ReapReport report = disabled.reapOnce("test");

        assertEquals(0, report.deleted());
        assertEquals(0, gw.availableChecks);
        assertTrue(gw.listedKinds.isEmpty());
        assertTrue(gw.removed.isEmpty());
    }

    @Test
    void unavailableDockerSkipsWholeCycleFailClosed() {
        FakeGateway gw = new FakeGateway();
        gw.available = false;
        gw.add(our(ResourceKind.CONTAINER, RUN, OLD));

        OrphanReaper.ReapReport report = reaper(gw, Set.of(), true).reapOnce("test");

        assertEquals(0, report.deleted());
        assertTrue(gw.listedKinds.isEmpty(), "daemon 不可用时不应列清单");
        assertTrue(gw.removed.isEmpty());
    }

    @Test
    void listingFailureForOneKindSkipsOnlyThatKind() {
        FakeGateway gw = new FakeGateway()
                .add(our(ResourceKind.CONTAINER, RUN, OLD))
                .add(our(ResourceKind.NETWORK, RUN, OLD));
        gw.failListKinds.add(ResourceKind.NETWORK);

        OrphanReaper.ReapReport report = reaper(gw, Set.of(), true).reapOnce("test");

        assertEquals(1, report.deleted(), "容器仍应正常回收");
        assertEquals(1, report.scanErrors());
        assertEquals(1, gw.removed.size());
        assertEquals(ResourceKind.CONTAINER, gw.removed.get(0).kind());
    }

    @Test
    void removeFailureIsCountedAndDoesNotAbortCycle() {
        FakeGateway gw = new FakeGateway();
        gw.removeResult = false;
        gw.add(our(ResourceKind.CONTAINER, RUN, OLD));
        gw.add(our(ResourceKind.NETWORK, RUN, OLD));

        OrphanReaper.ReapReport report = reaper(gw, Set.of(), true).reapOnce("test");

        assertEquals(0, report.deleted());
        assertEquals(2, report.deleteFailed());
        assertEquals(2, gw.removed.size(), "两个资源都应尝试删除，单个失败不中断");
    }

    @Test
    void listingOrderIsContainerThenNetworkThenVolume() {
        FakeGateway gw = new FakeGateway();
        List<ResourceKind> order = new ArrayList<>();
        OrphanReaper tracking = new OrphanReaper(
                new DockerResourceGateway() {
                    @Override public boolean available() { return true; }
                    @Override public List<DockerResource> listOurResources(ResourceKind kind) {
                        order.add(kind);
                        return List.of();
                    }
                    @Override public boolean remove(DockerResource resource) { return true; }
                },
                Set.of()::contains, true, THIRTY_MIN, true);
        tracking.reapOnce("test");
        assertEquals(List.of(ResourceKind.CONTAINER, ResourceKind.NETWORK, ResourceKind.VOLUME), order);
    }
}
