-- 复验脚本（只读，库 rehearsal / 容器 rehearsal-meta）：
-- 证明 clone_method 落实际路径、MDL 等待毫秒与 PENDING 峰值落 statement_run，
-- 以及每个 run 的环境指纹与 sql_mode 已持久化。
SELECT run_code, status, mode, clone_method, server_version, seed,
       clone_rows, clone_data_bytes, clone_index_bytes, buffer_pool_bytes,
       duration_ms, error_code,
       LEFT(fingerprint_sha256, 16) AS fp16,
       started_at, finished_at
FROM rehearsal_run
ORDER BY id;

SELECT sr.run_id, rr.run_code, sr.seq, sr.status, sr.errno, sr.sqlstate,
       sr.elapsed_client_ms, sr.rebuilt, sr.actual_algorithm,
       sr.lock_blocked_ms, sr.mdl_peak_queue,
       LEFT(sr.error_message_raw, 90) AS error_message
FROM statement_run sr
JOIN rehearsal_run rr ON rr.id = sr.run_id
ORDER BY sr.id;
