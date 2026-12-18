package com.maz.rehearsal.clone;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 路由编排单测（VS-2.1）：CLONE 成功不碰 LOGICAL；CLONE 失败按开关自动降级且句柄保留
 * 请求/实际路径与降级原因；关闭降级时原异常抛出；显式 LOGICAL 直接走逻辑路径。
 * 不启 Docker、不连数据库，stub 仅覆盖 provision/destroy。
 */
class RoutingCloneProvisionerTest {

    private CloneRequest req(String requestedMethod, boolean fallbackAllowed) {
        return new CloneRequest("RH-TEST-0001", null, List.of(), "exp3", "mysql:8.0",
                "pw", 0, 512L, "rh-run-", 1, 100, 100,
                requestedMethod, fallbackAllowed, "slice-src", "/clone-target", "slice-clone-stage",
                false, "rh-warm-datadir");
    }

    private CloneHandle logicalHandle() {
        return new CloneHandle("RH-TEST-0001", "rh-run-test", "127.0.0.1", 13399, "root", "pw",
                "exp3", "jdbc:mysql://127.0.0.1:13399/exp3", 1L, List.of(), null,
                10L, 20L, 30L, "LOGICAL", "LOGICAL", null,
                null, null, null, null, null, null);
    }

    private static class StubPhysical extends PhysicalCloneProvisioner {
        boolean called;
        CloneHandle result;
        CloneProvisioner.CloneException failure;

        StubPhysical() {
            super(null, null, null);
        }

        @Override
        public CloneHandle provision(CloneRequest request) {
            called = true;
            if (failure != null) {
                throw failure;
            }
            return result;
        }
    }

    private static class StubLogical extends DockerCloneProvisioner {
        boolean called;
        CloneHandle result;

        StubLogical() {
            super(null, null, null, null);
        }

        @Override
        public CloneHandle provision(CloneRequest request) {
            called = true;
            return result;
        }
    }

    @Test
    void cloneSuccessSkipsLogical() {
        StubPhysical physical = new StubPhysical();
        StubLogical logical = new StubLogical();
        CloneHandle ok = logicalHandle();
        physical.result = ok; // 任意句柄即可，路由原样返回
        RoutingCloneProvisioner router = new RoutingCloneProvisioner(physical, logical);

        CloneHandle out = router.provision(req(null, true));

        assertTrue(physical.called);
        assertFalse(logical.called);
        assertSame(ok, out);
    }

    @Test
    void physicalFailureFallsBackToLogicalWithReason() {
        StubPhysical physical = new StubPhysical();
        StubLogical logical = new StubLogical();
        physical.failure = new CloneProvisioner.CloneException(
                "CLONE_STAGE_NOT_MOUNTED", "donor 内不存在 /clone-target");
        logical.result = logicalHandle();
        RoutingCloneProvisioner router = new RoutingCloneProvisioner(physical, logical);

        CloneHandle out = router.provision(req("CLONE", true));

        assertTrue(physical.called);
        assertTrue(logical.called);
        assertEquals("CLONE", out.requestedMethod());
        assertEquals("LOGICAL", out.actualMethod());
        assertTrue(out.fallbackReason().contains("CLONE_STAGE_NOT_MOUNTED"));
        assertTrue(out.fallbackReason().contains("降级 LOGICAL"));
        // 降级句柄不得保留伪造的物理段指标
        assertNull(out.physicalCloneMs());
        assertNull(out.datadirPrepareMs());
        assertNull(out.stageVolume());
        // 逻辑段测量值保留
        assertEquals(20L, out.logicalCloneMs());
    }

    @Test
    void physicalFailureWithoutFallbackRethrows() {
        StubPhysical physical = new StubPhysical();
        StubLogical logical = new StubLogical();
        physical.failure = new CloneProvisioner.CloneException("CLONE_LOCAL_FAILED", "boom");
        RoutingCloneProvisioner router = new RoutingCloneProvisioner(physical, logical);

        CloneProvisioner.CloneException ex = assertThrows(CloneProvisioner.CloneException.class,
                () -> router.provision(req("CLONE", false)));
        assertEquals("CLONE_LOCAL_FAILED", ex.code());
        assertFalse(logical.called);
    }

    @Test
    void explicitLogicalBypassesPhysicalEntirely() {
        StubPhysical physical = new StubPhysical();
        StubLogical logical = new StubLogical();
        logical.result = logicalHandle();
        RoutingCloneProvisioner router = new RoutingCloneProvisioner(physical, logical);

        CloneHandle out = router.provision(req("LOGICAL", true));

        assertFalse(physical.called);
        assertTrue(logical.called);
        assertEquals("LOGICAL", out.actualMethod());
        assertNull(out.fallbackReason());
    }
}
