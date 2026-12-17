package com.maz.rehearsal.report;

import com.maz.rehearsal.common.util.Hashes;
import com.maz.rehearsal.common.util.Json;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 运行指纹（规格 §4 fingerprint）：
 * 对 canonical JSON 求 sha256，输入只含可复现因子——语句 hash 列表、MySQL 版本、sql_mode、
 * seed、克隆方式、基线 hash、核心环境参数；显式排除时间戳、容器 ID、宿主端口、runCode。
 */
@Component
public class FingerprintService {

    public String sha256(List<String> orderedStmtHashes, String mysqlVersion, String sqlMode,
                         long seed, String cloneMethod, String baselineSchemaHash,
                         long bufferPoolBytes, String flushMethod, Integer ioCapacity,
                         String changeBuffering) {
        Map<String, Object> core = new LinkedHashMap<>();
        core.put("schemaVersion", "0.1");
        core.put("statementHashes", orderedStmtHashes);
        core.put("mysqlVersion", mysqlVersion);
        core.put("sqlMode", sqlMode);
        core.put("seed", seed);
        core.put("cloneMethod", cloneMethod);
        core.put("baselineSchemaHash", baselineSchemaHash);
        Map<String, Object> env = new LinkedHashMap<>();
        env.put("bufferPoolBytes", bufferPoolBytes);
        env.put("flushMethod", flushMethod);
        env.put("ioCapacity", ioCapacity);
        env.put("changeBuffering", changeBuffering);
        core.put("environment", env);
        return Hashes.sha256Hex(Json.toCanonicalJson(core));
    }

    public String reproduceCommand(String runCode, long seed) {
        return "rehearse --run " + runCode + " --seed " + seed;
    }
}
