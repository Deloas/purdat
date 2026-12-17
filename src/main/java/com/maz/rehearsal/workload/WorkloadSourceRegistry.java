package com.maz.rehearsal.workload;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Spring 自动收集所有 {@link WorkloadSource} 实现，按 type 选择；后续加回放源无需改编排器。 */
@Component
public class WorkloadSourceRegistry {

    private final Map<String, WorkloadSource> sources = new LinkedHashMap<>();

    public WorkloadSourceRegistry(List<WorkloadSource> discovered) {
        for (WorkloadSource s : discovered) {
            sources.put(s.type().toUpperCase(Locale.ROOT), s);
        }
    }

    public WorkloadSource require(String type) {
        String key = type == null ? "SYSBENCH" : type.trim().toUpperCase(Locale.ROOT);
        WorkloadSource s = sources.get(key);
        if (s == null) {
            throw new IllegalArgumentException("不支持的负载源: " + type + "，已注册: " + sources.keySet());
        }
        return s;
    }
}
