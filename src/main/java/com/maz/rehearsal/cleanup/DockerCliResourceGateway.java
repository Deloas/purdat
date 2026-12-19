package com.maz.rehearsal.cleanup;

import com.fasterxml.jackson.databind.JsonNode;
import com.maz.rehearsal.clone.DockerCli;
import com.maz.rehearsal.common.util.Json;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 基于 {@link DockerCli}（显式 argv，不经 shell）的资源网关：
 * 先用 owner 标签过滤的 ls 取引用，再用一次 {@code docker inspect} 取权威
 * Created / Config.Labels / State.Running，避免解析 {@code docker ps} 的本地化时间列。
 *
 * <p>任何清单命令失败或 inspect JSON 解析失败都向上抛异常，由 {@link OrphanReaper}
 * 按种类 fail-closed 跳过——清单不可信时绝不进入删除。
 */
@Component
public class DockerCliResourceGateway implements DockerResourceGateway {

    private static final Logger log = LoggerFactory.getLogger(DockerCliResourceGateway.class);

    /** 单次 inspect 引用数上限，避免 Windows 命令行长度限制。 */
    private static final int INSPECT_CHUNK = 20;

    private final DockerCli docker;

    public DockerCliResourceGateway(DockerCli docker) {
        this.docker = docker;
    }

    @Override
    public boolean available() {
        try {
            DockerCli.Result r = docker.run(
                    List.of("version", "--format", "{{.Server.Version}}"), 15);
            if (r.ok() && !r.stdout().isBlank()) {
                return true;
            }
            log.warn("[orphan-reaper] docker version 探测失败: {}", r.stderr());
            return false;
        } catch (Exception e) {
            log.warn("[orphan-reaper] docker 不可用: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public List<DockerResource> listOurResources(ResourceKind kind) {
        String ownerFilter = "label=" + RehearsalLabels.OWNER + "=" + RehearsalLabels.OWNER_VALUE;
        DockerCli.Result ls = docker.run(kind.listArgs(ownerFilter), 30);
        if (!ls.ok()) {
            throw new IllegalStateException(kind + " ls 失败: " + ls.stderr());
        }
        List<String> refs = ls.stdout().lines()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
        if (refs.isEmpty()) {
            return List.of();
        }

        List<DockerResource> result = new ArrayList<>();
        for (int i = 0; i < refs.size(); i += INSPECT_CHUNK) {
            List<String> chunk = refs.subList(i, Math.min(i + INSPECT_CHUNK, refs.size()));
            List<String> args = new ArrayList<>(List.of("inspect"));
            args.addAll(chunk);
            DockerCli.Result inspect = docker.run(args, 60);
            if (!inspect.ok()) {
                throw new IllegalStateException(kind + " inspect 失败: " + inspect.stderr());
            }
            result.addAll(parseInspect(kind, inspect.stdout()));
        }
        return result;
    }

    @Override
    public boolean remove(DockerResource r) {
        List<String> args = switch (r.kind()) {
            case CONTAINER -> List.of("rm", "-f", r.id());
            case NETWORK -> List.of("network", "rm", r.id() != null ? r.id() : r.name());
            case VOLUME -> List.of("volume", "rm", "-f", r.name());
        };
        try {
            DockerCli.Result res = docker.run(args, 60);
            if (!res.ok()) {
                log.warn("[orphan-reaper] 删除失败 kind={} id={} name={} stderr={}",
                        r.kind(), r.id(), r.name(), res.stderr());
            }
            return res.ok();
        } catch (Exception e) {
            log.warn("[orphan-reaper] 删除异常 kind={} id={} name={}: {}",
                    r.kind(), r.id(), r.name(), e.getMessage());
            return false;
        }
    }

    // ---------------- 解析（包可见以便单测直接喂 inspect JSON） ----------------

    static List<DockerResource> parseInspect(ResourceKind kind, String json) {
        try {
            JsonNode arr = Json.mapper().readTree(json);
            List<DockerResource> out = new ArrayList<>();
            if (arr == null || !arr.isArray()) {
                return out;
            }
            for (JsonNode n : arr) {
                String id = textOrNull(n, "Id");
                String name = textOrNull(n, "Name");
                if (name != null && name.startsWith("/")) {
                    name = name.substring(1);
                }
                JsonNode labelsNode = kind == ResourceKind.CONTAINER
                        ? n.path("Config").path("Labels")
                        : n.path("Labels");
                Map<String, String> labels = new TreeMap<>();
                if (labelsNode.isObject()) {
                    labelsNode.fields().forEachRemaining(e ->
                            labels.put(e.getKey(), e.getValue().asText("")));
                }
                // 卷的时间字段叫 CreatedAt；容器/网络叫 Created。都失败再回退我们自己的标签。
                String createdRaw = kind == ResourceKind.VOLUME
                        ? textOrNull(n, "CreatedAt")
                        : textOrNull(n, "Created");
                Long createdMs = parseTimestampMs(createdRaw);
                if (createdMs == null) {
                    createdMs = parseTimestampMs(labels.get(RehearsalLabels.CREATED_AT));
                }
                boolean running = kind == ResourceKind.CONTAINER
                        && n.path("State").path("Running").asBoolean(false);
                out.add(new DockerResource(id, name, kind, Map.copyOf(labels), createdMs, running));
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("解析 " + kind + " inspect JSON 失败: " + e.getMessage(), e);
        }
    }

    /** 兼容 Docker 的 RFC3339 纳秒时间（2026-12-19T12:00:00.123456789Z）与普通偏移 ISO。 */
    static Long parseTimestampMs(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim();
        try {
            return Instant.parse(s).toEpochMilli();
        } catch (Exception ignored) {
            // 落到 OffsetDateTime 宽松解析
        }
        try {
            return OffsetDateTime.parse(s, DateTimeFormatter.ISO_DATE_TIME).toInstant().toEpochMilli();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }
}
