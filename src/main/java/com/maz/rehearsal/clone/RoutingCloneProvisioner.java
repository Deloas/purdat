package com.maz.rehearsal.clone;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * 克隆路径路由（规格 §3.5 + 实验记录 §6.6 的反转结论）：
 * 默认 {@link ClonePathPolicy#CLONE} 走 {@link PhysicalCloneProvisioner}；
 * 显式 LOGICAL 或 CLONE 失败且 app.clone.logical-fallback=true 时走
 * {@link DockerCloneProvisioner}，并在句柄/报告中保留请求路径、实际路径与降级原因。
 */
@Component
@Primary
public class RoutingCloneProvisioner implements CloneProvisioner {

    private static final Logger log = LoggerFactory.getLogger(RoutingCloneProvisioner.class);

    private final PhysicalCloneProvisioner physical;
    private final DockerCloneProvisioner logical;

    public RoutingCloneProvisioner(PhysicalCloneProvisioner physical, DockerCloneProvisioner logical) {
        this.physical = physical;
        this.logical = logical;
    }

    @Override
    public CloneHandle provision(CloneRequest req) {
        String requested = ClonePathPolicy.normalize(req.requestedMethod());
        if (ClonePathPolicy.LOGICAL.equals(requested)) {
            log.info("[clone-route] 显式指定 LOGICAL，走逻辑克隆兜底路径");
            return logical.provision(req);
        }

        try {
            CloneHandle h = physical.provision(req);
            log.info("[clone-route] 实际路径 CLONE（{}）", h.containerName());
            return h;
        } catch (CloneProvisioner.CloneException e) {
            ClonePathPolicy.FallbackDecision decision =
                    ClonePathPolicy.afterPhysicalFailure(requested, e.code(), e.getMessage(),
                            req.logicalFallbackAllowed());
            if (!decision.fallbackToLogical()) {
                throw e;
            }
            log.warn("[clone-route] {} → 降级 LOGICAL：{}", e.code(), e.getMessage());
            CloneHandle lh = logical.provision(req);
            return CloneHandle.withFallback(lh, requested, decision.reason());
        }
    }

    @Override
    public void destroy(CloneHandle handle) {
        if (handle == null) {
            return;
        }
        if (ClonePathPolicy.CLONE.equals(handle.actualMethod())) {
            physical.destroy(handle);
        } else {
            logical.destroy(handle);
        }
    }
}
