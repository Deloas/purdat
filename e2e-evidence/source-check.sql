-- 复验脚本（只读）：证明所有 DDL 只作用于一次性克隆实例，源库 slice-src 未被修改。
-- Run A 的 channel 列、Run C/D 的 idx_user_status 索引都不应出现在这里。
SELECT '== mysql version / fingerprint vars ==' AS section;
SELECT VERSION() AS mysql_version,
       @@innodb_buffer_pool_size AS buffer_pool_bytes,
       @@innodb_flush_method AS flush_method,
       @@innodb_io_capacity AS io_capacity,
       @@GLOBAL.sql_mode AS sql_mode;

SELECT '== exp3.orders columns (expect original 7 columns, NO channel) ==' AS section;
SHOW COLUMNS FROM exp3.orders;

SELECT '== exp3.orders indexes (expect PRIMARY/idx_user/idx_status_created/idx_amount, NO idx_channel/idx_user_status) ==' AS section;
SELECT INDEX_NAME, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) AS cols, NON_UNIQUE
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA='exp3' AND TABLE_NAME='orders'
GROUP BY INDEX_NAME, NON_UNIQUE
ORDER BY INDEX_NAME;

SELECT '== row count still 100000 ==' AS section;
SELECT COUNT(*) AS rows_total FROM exp3.orders;

SELECT '== donor clone residue dirs inside slice-src (expect no rh-clone rows) ==' AS section;
-- 该检查在宿主 shell 用 docker exec ls /tmp 完成，见 source-slice-src-output.txt 末尾
SELECT 'see docker exec ls /tmp/rh-clone-* in the captured output file' AS note;
