package com.maz.rehearsal.clone;

import com.maz.rehearsal.common.model.DbObject;
import com.maz.rehearsal.common.model.TargetRef;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 逻辑克隆（VS-1 唯一路径，规格 §5 决策 / §7 开放问题 4）：
 * SHOW CREATE TABLE 回放结构 + 显式列清单 JDBC 批量写（避免 SELECT * 列顺序漂移）。
 * 克隆连接开 rewriteBatchedStatements=true；逐表提交。
 */
@Component
public class LogicalCloner {

    private static final Logger log = LoggerFactory.getLogger(LogicalCloner.class);

    public Connection openSource(TargetRef source, String schema) throws SQLException {
        return DriverManager.getConnection(source.jdbcUrl(schema), source.user(), source.password());
    }

    public Connection openClone(CloneHandle h) throws SQLException {
        String url = "jdbc:mysql://" + h.host() + ":" + h.port() + "/" + h.schema()
                + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"
                + "&characterEncoding=UTF-8&rewriteBatchedStatements=true&allowMultiQueries=false";
        return DriverManager.getConnection(url, h.user(), h.password());
    }

    /** 回放结构 + 搬数；返回每表行数。 */
    public List<CloneStats.TableCloneStat> cloneData(CloneRequest req, CloneHandle handle) {
        List<CloneStats.TableCloneStat> stats = new ArrayList<>();
        try (Connection src = openSource(req.source(), req.schemaName());
             Connection dst = openClone(handle)) {

            try (Statement st = dst.createStatement()) {
                st.execute("CREATE DATABASE IF NOT EXISTS `" + req.schemaName()
                        + "` CHARACTER SET utf8mb4");
            }
            dst.setCatalog(req.schemaName());

            for (DbObject obj : req.objects()) {
                String schema = obj.schema() == null || obj.schema().isBlank()
                        ? req.source().defaultSchema() : obj.schema();
                String table = obj.name();
                log.info("[clone] {} : 回放结构 + 搬数 {}.{}", req.runCode(), schema, table);

                String createDdl = showCreateTable(src, schema, table);
                List<String> columns = resolveColumns(src, schema, table);
                try (Statement st = dst.createStatement()) {
                    st.execute(createDdl);
                }

                long rows = copyTable(src, dst, schema, table, columns, req.batchSize(), req.fetchSize());
                long[] bytes = tableBytes(dst, req.schemaName(), table);
                stats.add(new CloneStats.TableCloneStat(schema, table, rows, rows,
                        null, null, bytes[0], bytes[1]));
                // 此处为灌数后即时 I_S 统计，InnoDB 持久化统计尚未刷新，常见空表初值；
                // 权威体积在 verify() 的 ANALYZE TABLE 之后重新测量并写入 CloneStats/报告。
                log.info("[clone] {}.{} 完成 {} 行（ANALYZE 前临时统计 data={}B index={}B，体积以 verify 为准）",
                        schema, table, rows, bytes[0], bytes[1]);
            }
        } catch (SQLException e) {
            throw new CloneProvisioner.CloneException("CLONE_FAILED",
                    "逻辑克隆失败: " + e.getMessage(), e);
        }
        return stats;
    }

    /** 行数 + CHECKSUM TABLE 双重校验（规格 S3 / AC-3）。 */
    public CloneStats verify(CloneRequest req, CloneHandle handle,
                             List<CloneStats.TableCloneStat> cloned) {
        boolean allCountMatch = true;
        Boolean allChecksumMatch = Boolean.TRUE;
        List<CloneStats.TableCloneStat> out = new ArrayList<>();
        long totalRows = 0;
        long totalData = 0;
        long totalIndex = 0;

        try (Connection src = openSource(req.source(), req.schemaName());
             Connection dst = openClone(handle)) {
            dst.setCatalog(req.schemaName());
            for (CloneStats.TableCloneStat t : cloned) {
                long srcCount = countRows(src, t.schema(), t.table());
                long dstCount = countRows(dst, req.schemaName(), t.table());
                String srcCk = checksum(src, t.schema(), t.table());
                String dstCk = checksum(dst, req.schemaName(), t.table());
                boolean countMatch = srcCount == dstCount;
                Boolean ckMatch = (srcCk == null || dstCk == null) ? null : srcCk.equals(dstCk);
                allCountMatch &= countMatch;
                if (ckMatch == null) {
                    allChecksumMatch = null;
                } else if (allChecksumMatch != null) {
                    allChecksumMatch &= ckMatch;
                }
                // 批量灌数后 I_S 统计陈旧（曾实测 data/index=16KB/48KB 的空表初值），
                // 量体积前先 ANALYZE 刷新持久化统计，保证 AC-3 落地体积与 tableToPoolRatio 不失真。
                analyzeTable(dst, req.schemaName(), t.table());
                long[] bytes = tableBytes(dst, req.schemaName(), t.table());
                out.add(new CloneStats.TableCloneStat(t.schema(), t.table(), srcCount, dstCount,
                        srcCk, dstCk, bytes[0], bytes[1]));
                totalRows += dstCount;
                totalData += bytes[0];
                totalIndex += bytes[1];
                log.info("[verify] {}.{} count {}={} checksum {}={} match={}",
                        t.schema(), t.table(), srcCount, dstCount, srcCk, dstCk, ckMatch);
            }
        } catch (SQLException e) {
            throw new CloneProvisioner.CloneException("VERIFY_FAILED",
                    "克隆校验查询失败: " + e.getMessage(), e);
        }

        if (!allCountMatch) {
            throw new CloneProvisioner.CloneException("VERIFY_MISMATCH",
                    "行数校验不一致，终止预演（规格 S3）");
        }
        return new CloneStats(totalRows, totalData, totalIndex, true,
                allChecksumMatch, null, null, out);
    }

    static String showCreateTable(Connection conn, String schema, String table) throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SHOW CREATE TABLE `" + schema + "`.`" + table + "`")) {
            if (rs.next()) {
                return rs.getString(2);
            }
            throw new SQLException("源表不存在: " + schema + "." + table);
        }
    }

    /** 显式列清单（按 ORDINAL_POSITION 排序），写入端固定列集合，杜绝 SELECT * 顺序漂移。 */
    static List<String> resolveColumns(Connection conn, String schema, String table) throws SQLException {
        List<String> cols = new ArrayList<>();
        String sql = "SELECT COLUMN_NAME FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA=? AND TABLE_NAME=? ORDER BY ORDINAL_POSITION";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    cols.add(rs.getString(1));
                }
            }
        }
        if (cols.isEmpty()) {
            throw new SQLException("无法解析列清单: " + schema + "." + table);
        }
        return cols;
    }

    private long copyTable(Connection src, Connection dst, String schema, String table,
                           List<String> columns, int batchSize, int fetchSize) throws SQLException {
        String colList = String.join(",", columns.stream().map(c -> "`" + c + "`").toList());
        String selectSql = "SELECT " + colList + " FROM `" + schema + "`.`" + table + "`";
        String insertSql = "INSERT INTO `" + schema + "`.`" + table + "` (" + colList + ") VALUES ("
                + "?,".repeat(columns.size() - 1) + "?)";

        long total = 0;
        try (Statement rsSt = src.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
            rsSt.setFetchSize(fetchSize);
            try (ResultSet rs = rsSt.executeQuery(selectSql);
                 PreparedStatement ps = dst.prepareStatement(insertSql)) {
                dst.setAutoCommit(false);
                int pending = 0;
                ResultSetMetaData md = rs.getMetaData();
                while (rs.next()) {
                    for (int i = 1; i <= md.getColumnCount(); i++) {
                        ps.setObject(i, rs.getObject(i));
                    }
                    ps.addBatch();
                    pending++;
                    total++;
                    if (pending >= batchSize) {
                        ps.executeBatch();
                        dst.commit();
                        pending = 0;
                    }
                }
                if (pending > 0) {
                    ps.executeBatch();
                    dst.commit();
                }
                dst.setAutoCommit(true);
            } finally {
                if (!dst.getAutoCommit()) {
                    dst.rollback();
                    dst.setAutoCommit(true);
                }
            }
        }
        return total;
    }

    static long countRows(Connection conn, String schema, String table) throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM `" + schema + "`.`" + table + "`")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** CHECKSUM TABLE；InnoDB 8.0 走实时扫描，返回字符串形式校验值；不可用时返回 null。 */
    static String checksum(Connection conn, String schema, String table) {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("CHECKSUM TABLE `" + schema + "`.`" + table + "`")) {
            if (rs.next()) {
                long c = rs.getLong(2);
                return rs.wasNull() ? null : Long.toUnsignedString(c);
            }
        } catch (SQLException e) {
            log.warn("CHECKSUM TABLE {}.{} 失败: {}", schema, table, e.getMessage());
        }
        return null;
    }

    /** 刷新表统计（10 万行采样页很小，毫秒级）；失败不阻断，调用方仍可读 I_S 旧值。 */
    static void analyzeTable(Connection conn, String schema, String table) {
        try (Statement st = conn.createStatement()) {
            st.execute("ANALYZE TABLE `" + schema + "`.`" + table + "`");
        } catch (SQLException e) {
            log.warn("ANALYZE TABLE {}.{} 失败，落地体积可能为陈旧统计: {}", schema, table, e.getMessage());
        }
    }

    static long[] tableBytes(Connection conn, String schema, String table) throws SQLException {
        String sql = "SELECT COALESCE(DATA_LENGTH,0), COALESCE(INDEX_LENGTH,0) "
                + "FROM information_schema.TABLES WHERE TABLE_SCHEMA=? AND TABLE_NAME=?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new long[]{rs.getLong(1), rs.getLong(2)};
                }
            }
        }
        return new long[]{0, 0};
    }
}
