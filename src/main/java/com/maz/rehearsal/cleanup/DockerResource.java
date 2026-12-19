package com.maz.rehearsal.cleanup;

import java.util.Map;

/**
 * 回收器视角的一个 Docker 资源（容器/网络/卷）的最小事实集。
 *
 * @param id                 容器/网络为完整或短 ID；卷与 name 相同
 * @param name               去掉容器名前导 {@code /} 后的名字
 * @param kind               资源种类
 * @param labels             完整标签 Map（解析失败为空 Map，判定按缺标签 fail-closed）
 * @param createdAtEpochMs   Docker 权威创建时间（解析失败为 null；允许回退 created_at 标签）
 * @param running            仅容器有意义：当前是否处于 running 态（强杀 JVM 后容器可能仍在跑）
 */
public record DockerResource(
        String id,
        String name,
        ResourceKind kind,
        Map<String, String> labels,
        Long createdAtEpochMs,
        boolean running
) {
}
