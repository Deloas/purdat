package com.maz.rehearsal.orchestrator;

import com.maz.rehearsal.clone.LogicalCloner;
import com.maz.rehearsal.common.config.AppProperties;
import com.maz.rehearsal.common.model.DbObject;
import com.maz.rehearsal.common.model.TargetRef;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

/** 目标实例只读探活（GET /api/target 与提交时默认 sql_mode 抓取）。不碰任何业务数据。 */
@Component
public class TargetProbe {

    private final AppProperties props;
    private final LogicalCloner cloner;

    public TargetProbe(AppProperties props, LogicalCloner cloner) {
        this.props = props;
        this.cloner = cloner;
    }

    public TargetRef targetRef() {
        AppProperties.Target t = props.target();
        return new TargetRef(t.name(), t.host(), t.port(), t.user(), t.password(), t.defaultSchema());
    }

    public record TargetInfo(String name, String host, int port, String defaultSchema,
                             boolean reachable, String mysqlVersion, String sqlMode,
                             String baselineHash, String error) {
    }

    public TargetInfo probe() {
        TargetRef t = targetRef();
        try (Connection c = cloner.openSource(t, t.defaultSchema())) {
            String version = scalar(c, "SELECT VERSION()");
            String sqlMode = scalar(c, "SELECT @@GLOBAL.sql_mode");
            List<DbObject> tables = baseTables(c, t.defaultSchema());
            String hash = BaselineHasher.compute(c, tables, t.defaultSchema()).hash();
            return new TargetInfo(t.name(), t.host(), t.port(), t.defaultSchema(),
                    true, version, sqlMode, hash, null);
        } catch (Exception e) {
            return new TargetInfo(t.name(), t.host(), t.port(), t.defaultSchema(),
                    false, null, null, null, e.getMessage());
        }
    }

    static String scalar(Connection c, String sql) throws Exception {
        try (var st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    static List<DbObject> baseTables(Connection c, String schema) throws Exception {
        List<DbObject> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT TABLE_NAME FROM information_schema.TABLES "
                        + "WHERE TABLE_SCHEMA=? AND TABLE_TYPE='BASE TABLE' ORDER BY TABLE_NAME")) {
            ps.setString(1, schema);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new DbObject(schema, rs.getString(1)));
                }
            }
        }
        return out;
    }
}
