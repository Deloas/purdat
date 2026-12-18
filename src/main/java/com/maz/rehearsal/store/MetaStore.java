package com.maz.rehearsal.store;

import com.maz.rehearsal.common.model.StatementDraft;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 6 张元数据表的唯一读写入口（规格 §2）。
 * JSON 列以 String 写入（MySQL 负责校验）；时间由数据库默认值与显式 Timestamp 双轨。
 */
@Repository
public class MetaStore {

    private final JdbcTemplate jdbc;

    public MetaStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---------------- change_order ----------------

    public long insertChangeOrder(String runCodePrefix, String title, String sourceType,
                                  String sourceRef, String rawText, String targetRef,
                                  String targetHost, Integer targetPort,
                                  String declaredHash, String sqlMode, long seed) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO change_order(run_code_prefix,title,source_type,source_ref,raw_text,"
                            + "target_ref,target_host,target_port,declared_schema_hash,sql_mode,seed) "
                            + "VALUES(?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, runCodePrefix);
            ps.setString(2, title);
            ps.setString(3, sourceType);
            ps.setString(4, sourceRef);
            ps.setString(5, rawText);
            ps.setString(6, targetRef);
            ps.setString(7, targetHost);
            if (targetPort == null) ps.setNull(8, java.sql.Types.INTEGER); else ps.setInt(8, targetPort);
            ps.setString(9, declaredHash);
            ps.setString(10, sqlMode);
            ps.setLong(11, seed);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    public void updateBaselineHash(long orderId, String hash) {
        jdbc.update("UPDATE change_order SET baseline_schema_hash=? WHERE id=?", hash, orderId);
    }

    // ---------------- change_statement ----------------

    public long insertStatement(long orderId, StatementDraft d, String stmtHash, String reversibleClass) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO change_statement(change_order_id,seq,raw_sql,stmt_hash,object_schema,"
                            + "object_name,ddl_type,parse_status,parse_detail,source_file,source_line,"
                            + "reversible_class) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, orderId);
            ps.setInt(2, d.seq());
            ps.setString(3, d.rawSql());
            ps.setString(4, stmtHash);
            if (d.object() == null || d.object().schema() == null) ps.setNull(5, java.sql.Types.VARCHAR);
            else ps.setString(5, d.object().schema());
            if (d.object() == null) ps.setNull(6, java.sql.Types.VARCHAR); else ps.setString(6, d.object().name());
            ps.setString(7, d.kind());
            ps.setString(8, d.parseStatus().name());
            String detail = d.issues().isEmpty() ? null : String.join("; ",
                    d.issues().stream().map(i -> i.code() + ":" + i.message()).toList());
            ps.setString(9, truncate(detail, 500));
            ps.setString(10, d.source() == null ? null : d.source().file());
            if (d.startLine() <= 0) ps.setNull(11, java.sql.Types.INTEGER); else ps.setInt(11, d.startLine());
            ps.setString(12, reversibleClass);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    public List<StatementRow> listStatements(long changeOrderId) {
        return jdbc.query("SELECT id,seq,raw_sql,stmt_hash,object_schema,object_name,ddl_type,"
                        + "parse_status,parse_detail,source_file,source_line,reversible_class "
                        + "FROM change_statement WHERE change_order_id=? ORDER BY seq",
                (rs, n) -> new StatementRow(
                        rs.getLong("id"),
                        rs.getInt("seq"),
                        rs.getString("raw_sql"),
                        rs.getString("stmt_hash"),
                        rs.getString("object_schema"),
                        rs.getString("object_name"),
                        rs.getString("ddl_type"),
                        rs.getString("parse_status"),
                        rs.getString("parse_detail"),
                        rs.getString("source_file"),
                        (Integer) rs.getObject("source_line"),
                        rs.getString("reversible_class")),
                changeOrderId);
    }

    // ---------------- rehearsal_run ----------------

    public long insertRun(String runCode, long orderId, String mode, String status,
                          long seed, String sqlMode, int hardTimeoutS) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO rehearsal_run(run_code,change_order_id,mode,status,seed,sql_mode,hard_timeout_s) "
                            + "VALUES(?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, runCode);
            ps.setLong(2, orderId);
            ps.setString(3, mode);
            ps.setString(4, status);
            ps.setLong(5, seed);
            ps.setString(6, sqlMode);
            ps.setInt(7, hardTimeoutS);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    public void updateStatus(long runId, String status, String errorCode, String errorMessage) {
        if (errorCode == null && errorMessage == null) {
            jdbc.update("UPDATE rehearsal_run SET status=? WHERE id=?", status, runId);
        } else {
            jdbc.update("UPDATE rehearsal_run SET status=?,error_code=?,error_message=? WHERE id=?",
                    status, errorCode, truncate(errorMessage, 65000), runId);
        }
    }

    public void markStarted(long runId, String serverVersion, String envFingerprint, long bufferPoolBytes) {
        jdbc.update("UPDATE rehearsal_run SET status='PREFLIGHT',started_at=?,"
                        + "server_version=?,env_fingerprint=?,buffer_pool_bytes=? WHERE id=?",
                Timestamp.valueOf(LocalDateTime.now()), serverVersion, envFingerprint, bufferPoolBytes, runId);
    }

    public void updateCloneStats(long runId, String cloneMethod, long rows, long dataBytes, long indexBytes) {
        jdbc.update("UPDATE rehearsal_run SET clone_method=?,clone_rows=?,clone_data_bytes=?,"
                        + "clone_index_bytes=? WHERE id=?",
                cloneMethod, rows, dataBytes, indexBytes, runId);
    }

    public void completeRun(long runId, String status, long durationMs, String fingerprint,
                            String reportJson, String markdown, String errorCode, String errorMessage) {
        jdbc.update("UPDATE rehearsal_run SET status=?,finished_at=?,duration_ms=?,"
                        + "fingerprint_sha256=?,report_json=?,markdown=?,error_code=?,error_message=? WHERE id=?",
                status, Timestamp.valueOf(LocalDateTime.now()), durationMs, fingerprint,
                reportJson, markdown, errorCode, truncate(errorMessage, 65000), runId);
    }

    public int countRunsWithCodePrefix(String prefix) {
        // VS-8：重复测量子轮 code 形如 RH-...-0019-R1，不计入父 run 的日序号，
        // 否则一次 repeat=3 会让当天后续父 run 跳号。过滤放在 Java 侧以兼容 H2/MySQL。
        List<String> codes = jdbc.queryForList(
                "SELECT run_code FROM rehearsal_run WHERE run_code LIKE ?",
                String.class, prefix + "-%");
        int count = 0;
        for (String code : codes) {
            if (code != null && !code.matches(".*-R\\d+$")) {
                count++;
            }
        }
        return count;
    }

    public RunRow findRunByCode(String runCode) {
        List<RunRow> rows = jdbc.query(
                "SELECT * FROM rehearsal_run WHERE run_code=?", RUN_ROW_MAPPER, runCode);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<RunRow> recentRuns(int limit) {
        return jdbc.query("SELECT * FROM rehearsal_run ORDER BY id DESC LIMIT ?",
                RUN_ROW_MAPPER, Math.max(1, Math.min(limit, 100)));
    }

    // ---------------- baseline_snapshot ----------------

    public long insertBaselineSnapshot(long runId, String observedHash, String declaredHash,
                                       boolean drift, String sqlMode, String mysqlVersion,
                                       String targetMetadataJson) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO baseline_snapshot(run_id,observed_hash,declared_hash,drift,sql_mode,"
                            + "mysql_version,target_metadata) VALUES(?,?,?,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, runId);
            ps.setString(2, observedHash);
            ps.setString(3, declaredHash);
            ps.setBoolean(4, drift);
            ps.setString(5, sqlMode);
            ps.setString(6, mysqlVersion);
            ps.setString(7, targetMetadataJson);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    // ---------------- statement_run ----------------

    public long insertStatementRun(long runId, long statementId, int seq, String status) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO statement_run(run_id,statement_id,seq,status,started_at) "
                            + "VALUES(?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, runId);
            ps.setLong(2, statementId);
            ps.setInt(3, seq);
            ps.setString(4, status);
            ps.setTimestamp(5, Timestamp.valueOf(LocalDateTime.now()));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    public void finishStatementRun(long statementRunId, String status, Integer errno, String sqlState,
                                   String errorMessageRaw, Long elapsedClientMs, String rebuilt,
                                   String actualAlgorithm, String tableIdBefore, String tableIdAfter,
                                   String evidenceJson, Long binlogDdlBytes, Long binlogDmlBytes,
                                   Long lockBlockedMs, Integer mdlPeakQueue,
                                   String reversibleClass) {
        jdbc.update("UPDATE statement_run SET status=?,errno=?,`sqlstate`=?,error_message_raw=?,"
                        + "elapsed_client_ms=?,rebuilt=?,actual_algorithm=?,table_id_before=?,"
                        + "table_id_after=?,evidence_json=?,binlog_ddl_bytes=?,binlog_dml_bytes=?,"
                        + "lock_blocked_ms=?,mdl_peak_queue=?,reversible_class=?,finished_at=? WHERE id=?",
                status, errno, sqlState, truncate(errorMessageRaw, 65000), elapsedClientMs, rebuilt,
                actualAlgorithm, tableIdBefore, tableIdAfter, evidenceJson, binlogDdlBytes,
                binlogDmlBytes, lockBlockedMs, mdlPeakQueue, reversibleClass,
                Timestamp.valueOf(LocalDateTime.now()), statementRunId);
    }

    // ---------------- metric_sample ----------------

    public void insertMetricSample(long runId, Integer seq, int tOffsetMs, Integer mdlQueueLen,
                                   java.math.BigDecimal qps, Integer p50, Integer p99,
                                   Integer threadsRunning) {
        jdbc.update("INSERT INTO metric_sample(run_id,seq,t_offset_ms,mdl_queue_len,qps,p50_ms,p99_ms,"
                        + "threads_running) VALUES(?,?,?,?,?,?,?,?)",
                runId, seq, tOffsetMs, mdlQueueLen, qps, p50, p99, threadsRunning);
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static final org.springframework.jdbc.core.RowMapper<RunRow> RUN_ROW_MAPPER = (rs, n) ->
            new RunRow(
                    rs.getLong("id"),
                    rs.getString("run_code"),
                    rs.getLong("change_order_id"),
                    rs.getString("mode"),
                    rs.getString("status"),
                    rs.getString("clone_method"),
                    rs.getString("server_version"),
                    rs.getString("env_fingerprint"),
                    rs.getLong("seed"),
                    rs.getString("sql_mode"),
                    rs.getInt("hard_timeout_s"),
                    (Long) rs.getObject("clone_rows"),
                    (Long) rs.getObject("clone_data_bytes"),
                    (Long) rs.getObject("clone_index_bytes"),
                    (Long) rs.getObject("buffer_pool_bytes"),
                    rs.getObject("started_at", LocalDateTime.class),
                    rs.getObject("finished_at", LocalDateTime.class),
                    (Long) rs.getObject("duration_ms"),
                    rs.getString("error_code"),
                    rs.getString("error_message"),
                    rs.getString("fingerprint_sha256"),
                    rs.getString("report_json"),
                    rs.getString("markdown"),
                    rs.getObject("created_at", LocalDateTime.class)
            );
}
