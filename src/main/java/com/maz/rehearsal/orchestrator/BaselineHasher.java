package com.maz.rehearsal.orchestrator;

import com.maz.rehearsal.common.model.DbObject;
import com.maz.rehearsal.common.util.Hashes;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 基线 schema hash（规格 §2 baseline_snapshot）：
 * 对每个相关对象取 SHOW CREATE TABLE，剔除 AUTO_INCREMENT=&lt;n&gt; 等易变值，
 * 按对象名排序后做 sha256。同一源库重复计算结果必须一致。
 */
final class BaselineHasher {

    private BaselineHasher() {
    }

    record Baseline(String hash, Map<String, String> showCreate) {
    }

    static Baseline compute(Connection c, List<DbObject> objects, String defaultSchema) throws Exception {
        List<String> names = new ArrayList<>();
        for (DbObject o : objects) {
            names.add(o.qualified(defaultSchema));
        }
        Collections.sort(names);

        Map<String, String> raw = new LinkedHashMap<>();
        StringBuilder canonical = new StringBuilder();
        try (Statement st = c.createStatement()) {
            for (String name : names) {
                String ddl;
                try (ResultSet rs = st.executeQuery("SHOW CREATE TABLE " + name)) {
                    if (!rs.next()) {
                        throw new IllegalStateException("基线对象不存在: " + name);
                    }
                    ddl = rs.getString(2);
                }
                raw.put(name, ddl);
                canonical.append(name).append('\n').append(normalize(ddl)).append("\n----\n");
            }
        }
        return new Baseline(Hashes.sha256Hex(canonical.toString()), raw);
    }

    /** 去掉 AUTO_INCREMENT=N 与多余空白，避免行数/计数器污染 hash。 */
    static String normalize(String showCreate) {
        if (showCreate == null) {
            return "";
        }
        return showCreate
                .replaceAll("AUTO_INCREMENT=\\d+", "AUTO_INCREMENT=")
                .replaceAll("\\s+", " ")
                .trim();
    }
}
