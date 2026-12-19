package com.maz.rehearsal.cleanup;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * docker inspect JSON 解析单测：覆盖容器/网络/卷三种结构、纳秒 RFC3339 时间、
 * 标签位置差异（容器在 Config.Labels）、以及 Created 缺失时回退 created_at 标签。
 * 不调用真实 docker。
 */
class DockerCliResourceGatewayParseTest {

    @Test
    void parsesContainerInspectWithNestedLabelsAndState() {
        String json = """
                [
                  {
                    "Id": "abc123def456",
                    "Name": "/rh-run-rh-20261219-0001",
                    "Created": "2026-12-19T11:29:00.123456789Z",
                    "Config": {
                      "Labels": {
                        "com.maz.rehearsal.owner": "purdat",
                        "com.maz.rehearsal.run": "RH-20261219-0001",
                        "com.maz.rehearsal.created_at": "2026-12-19T11:29:00Z"
                      }
                    },
                    "State": {"Running": true, "Status": "running"}
                  }
                ]
                """;
        List<DockerResource> list = DockerCliResourceGateway.parseInspect(ResourceKind.CONTAINER, json);
        assertEquals(1, list.size());
        DockerResource r = list.get(0);
        assertEquals("abc123def456", r.id());
        assertEquals("rh-run-rh-20261219-0001", r.name(), "容器名前导斜杠必须剥掉");
        assertTrue(r.running());
        assertEquals("purdat", r.labels().get(RehearsalLabels.OWNER));
        assertEquals("RH-20261219-0001", r.labels().get(RehearsalLabels.RUN));
        // 纳秒时间戳按毫秒截断（Instant 解析精度到毫秒）
        assertEquals(Instant.parse("2026-12-19T11:29:00.123456789Z").toEpochMilli(),
                r.createdAtEpochMs());
    }

    @Test
    void parsesNetworkAndVolumeTopLevelLabelsAndCreatedFields() {
        String networkJson = """
                [{"Id":"netid","Name":"rhbench-x","Created":"2026-12-19T11:00:00Z",
                  "Labels":{"com.maz.rehearsal.owner":"purdat"}}]
                """;
        DockerResource net = DockerCliResourceGateway.parseInspect(
                ResourceKind.NETWORK, networkJson).get(0);
        assertEquals("netid", net.id());
        assertEquals("rhbench-x", net.name());
        assertFalse(net.running());
        assertEquals(Instant.parse("2026-12-19T11:00:00Z").toEpochMilli(),
                net.createdAtEpochMs());

        String volumeJson = """
                [{"Name":"rh-run-data-x","CreatedAt":"2026-12-19T11:00:00Z",
                  "Labels":{"com.maz.rehearsal.owner":"purdat",
                             "com.maz.rehearsal.run":"RH-20261219-0001"}}]
                """;
        DockerResource vol = DockerCliResourceGateway.parseInspect(
                ResourceKind.VOLUME, volumeJson).get(0);
        assertEquals("rh-run-data-x", vol.name());
        assertEquals("RH-20261219-0001", vol.labels().get(RehearsalLabels.RUN));
        assertEquals(Instant.parse("2026-12-19T11:00:00Z").toEpochMilli(),
                vol.createdAtEpochMs());
    }

    @Test
    void fallsBackToCreatedAtLabelWhenInspectCreatedMissing() {
        String json = """
                [{"Id":"x","Name":"rh-sb-x",
                  "Config":{"Labels":{
                    "com.maz.rehearsal.owner":"purdat",
                    "com.maz.rehearsal.created_at":"2026-12-19T11:00:00Z"}}}]
                """;
        DockerResource r = DockerCliResourceGateway.parseInspect(ResourceKind.CONTAINER, json).get(0);
        assertEquals(Instant.parse("2026-12-19T11:00:00Z").toEpochMilli(),
                r.createdAtEpochMs());
    }

    @Test
    void unparseableCreatedYieldsNullTimestampNotException() {
        String json = """
                [{"Id":"x","Name":"n","Created":"not-a-date",
                  "Config":{"Labels":{"com.maz.rehearsal.owner":"purdat"}}}]
                """;
        DockerResource r = DockerCliResourceGateway.parseInspect(ResourceKind.CONTAINER, json).get(0);
        assertEquals(null, r.createdAtEpochMs());
    }

    @Test
    void malformedJsonThrowsSoCallerFailsClosed() {
        assertThrows(IllegalStateException.class, () ->
                DockerCliResourceGateway.parseInspect(ResourceKind.NETWORK, "[{not json"));
    }

    @Test
    void emptyArrayYieldsEmptyList() {
        assertEquals(0, DockerCliResourceGateway.parseInspect(ResourceKind.VOLUME, "[]").size());
    }
}
