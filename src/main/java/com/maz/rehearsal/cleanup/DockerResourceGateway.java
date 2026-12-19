package com.maz.rehearsal.cleanup;

import java.util.List;

/**
 * Docker 资源清单与删除的抽象网关：生产用 CLI 实现，单测用内存假实现，
 * 保证判定矩阵测试不依赖 Docker Desktop。
 */
public interface DockerResourceGateway {

    /** Docker daemon 是否可用（不可用时整轮跳过，fail-closed）。 */
    boolean available();

    /** 列出指定种类下带本系统 owner 标签的全部资源（含已停止容器）。 */
    List<DockerResource> listOurResources(ResourceKind kind);

    /**
     * 强制删除单个资源（容器 rm -f / network rm / volume rm -f）。
     * 删除失败返回 false 并由实现记录 stderr，不抛异常中断整轮审计。
     */
    boolean remove(DockerResource resource);
}
