-- ============================================================================
-- db-rehearsal VS-1 元数据库初始化（规格《架构与第一个VerticalSlice规格》§2）
-- 6 张表：change_order / change_statement / baseline_snapshot /
--         rehearsal_run / statement_run / metric_sample
-- 本文件为规格 DDL 原文落地，不做平行分叉。
-- ============================================================================

CREATE TABLE change_order (
  id                   BIGINT PRIMARY KEY AUTO_INCREMENT,
  run_code_prefix      VARCHAR(16)  NOT NULL,          -- 展示编号 RH-yyyyMMdd
  title                VARCHAR(200) NULL,
  source_type          VARCHAR(8)   NOT NULL,          -- PASTE | FILE
  source_ref           VARCHAR(500) NULL,              -- 粘贴='paste'；文件=路径
  raw_text             MEDIUMTEXT   NOT NULL,
  target_ref           VARCHAR(200) NOT NULL,          -- 已注册目标的逻辑名
  target_host          VARCHAR(255) NULL,             -- 提交时快照，不存凭证
  target_port          INT          NULL,
  declared_schema_hash CHAR(64)     NULL,              -- 用户声明的基线（可空）
  baseline_schema_hash CHAR(64)     NULL,              -- 实际抓取，preflight 回填
  sql_mode             VARCHAR(500) NOT NULL,
  seed                 BIGINT       NOT NULL DEFAULT 42,
  created_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE change_statement (
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  change_order_id BIGINT NOT NULL,
  seq           INT          NOT NULL,
  raw_sql       MEDIUMTEXT   NOT NULL,
  stmt_hash     CHAR(64)     NOT NULL,                 -- sha256(normalize(sql))
  object_schema VARCHAR(64)  NULL,
  object_name   VARCHAR(64)  NULL,
  ddl_type      VARCHAR(40)  NOT NULL DEFAULT 'UNKNOWN', -- ALTER_ADD_COLUMN/ALTER_MODIFY/...
  parse_status  VARCHAR(12)  NOT NULL,                 -- OK | FALLBACK | FAILED
  parse_detail  VARCHAR(500) NULL,
  source_file   VARCHAR(500) NULL,
  source_line   INT          NULL,
  reversible_class VARCHAR(24) NULL,
  UNIQUE KEY uk_order_seq (change_order_id, seq),
  KEY idx_object (object_schema, object_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE baseline_snapshot (
  id                 BIGINT PRIMARY KEY AUTO_INCREMENT,
  run_id             BIGINT NOT NULL,
  observed_hash      CHAR(64) NOT NULL,  -- sha256(排序后的 SHOW CREATE TABLE，剔除 AUTO_INCREMENT 值)
  declared_hash      CHAR(64) NULL,
  drift              TINYINT(1) NOT NULL DEFAULT 0,
  sql_mode           VARCHAR(500) NOT NULL,
  mysql_version      VARCHAR(32)  NOT NULL,
  target_metadata    JSON NULL,          -- 相关对象 SHOW CREATE、I_S 行、前置 TABLE_ID
  captured_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY idx_run (run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE rehearsal_run (
  id                  BIGINT PRIMARY KEY AUTO_INCREMENT,
  run_code            VARCHAR(32) NOT NULL UNIQUE,
  change_order_id     BIGINT NOT NULL,
  mode                VARCHAR(8)  NOT NULL DEFAULT 'FULL',  -- FULL | SCREEN
  status              VARCHAR(16) NOT NULL, -- QUEUED|PREFLIGHT|CLONING|RUNNING|AGGREGATING|SUCCEEDED|FAILED|TIMEOUT|CANCELED
  clone_method        VARCHAR(16) NULL,      -- LOGICAL | CLONE_PLUGIN
  server_version      VARCHAR(32) NULL,
  env_fingerprint     JSON NULL,             -- 版本+buffer_pool+flush_method+io_capacity+change_buffering+disk...
  seed                BIGINT NOT NULL,
  sql_mode            VARCHAR(500) NOT NULL,
  hard_timeout_s      INT NOT NULL DEFAULT 900,
  clone_rows          BIGINT NULL,
  clone_data_bytes    BIGINT NULL,           -- 克隆落地后实测，禁止用 I_S.DATA_LENGTH 预估值
  clone_index_bytes   BIGINT NULL,
  buffer_pool_bytes   BIGINT NULL,
  started_at          DATETIME(3) NULL,
  finished_at         DATETIME(3) NULL,
  duration_ms         BIGINT NULL,
  error_code          VARCHAR(64) NULL,      -- 编排级失败（克隆失败/超时/源不可达）
  error_message       TEXT NULL,
  fingerprint_sha256  CHAR(64) NULL,
  report_json         JSON NULL,             -- 不可变报告快照，前端直接渲染
  markdown            MEDIUMTEXT NULL,
  created_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY idx_order (change_order_id),
  KEY idx_status_created (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE statement_run (
  id                BIGINT PRIMARY KEY AUTO_INCREMENT,
  run_id            BIGINT NOT NULL,
  statement_id      BIGINT NOT NULL,
  seq               INT NOT NULL,
  status            VARCHAR(12) NOT NULL,   -- APPLIED | FAILED | SKIPPED
  errno             INT NULL,
  `sqlstate`        VARCHAR(8) NULL,         -- SQLSTATE 是 MySQL 保留字，必须反引号（规格 §2 原文未加引号，落地冲突记录于 README）
  error_message_raw TEXT NULL,              -- 必须逐字保留，H2/H3 靠解析它
  elapsed_client_ms BIGINT NULL,            -- 客户端墙钟包住 execute()，不用 ps 语句计时
  rebuilt           VARCHAR(8) NULL,        -- YES | NO | UNKNOWN（UNKNOWN=判定不可用，禁止落 NO）
  actual_algorithm  VARCHAR(24) NULL,      -- INSTANT|INPLACE_NON_REBUILD|INPLACE_REBUILD|COPY|UNKNOWN
  table_id_before   VARCHAR(128) NULL,     -- 单值或分区聚合 JSON 字符串
  table_id_after    VARCHAR(128) NULL,
  evidence_json     JSON NULL,              -- 探测阶梯、stage 序列、MDL 峰值、原始片段
  binlog_ddl_bytes  BIGINT NULL,
  binlog_dml_bytes  BIGINT NULL,            -- slice 无负载时为 NULL（未采集），禁止写 0
  lock_blocked_ms   BIGINT NULL,
  mdl_peak_queue    INT NULL,
  truncated_rows    BIGINT NULL,
  reversible_class  VARCHAR(24) NULL,
  started_at        DATETIME(3) NULL,
  finished_at       DATETIME(3) NULL,
  UNIQUE KEY uk_run_seq (run_id, seq),
  KEY idx_statement (statement_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE metric_sample (               -- 时序曲线，100–200ms 采样（slice 可不写）
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  run_id        BIGINT NOT NULL,
  seq           INT NULL,                   -- 关联执行中的语句；全局段为 NULL
  t_offset_ms   INT NOT NULL,
  mdl_queue_len INT NULL,
  qps           DECIMAL(12,2) NULL,
  p50_ms        INT NULL,
  p99_ms        INT NULL,
  threads_running INT NULL,
  KEY idx_run_t (run_id, t_offset_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
