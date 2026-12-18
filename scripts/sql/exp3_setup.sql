-- ============================================================================
-- 实验三：克隆路径端到端吞吐
-- 源库侧准备：建 nums（10 万行的数字表，用于批量灌数）+ orders（目标表）
-- 表结构与实验二 t2 完全一致，便于与 §3.2 的 COPY 耗时直接对照
-- 用法：mysql ... < exp3_setup.sql   （灌数由 exp3_fill.sql + 参数完成）
-- ============================================================================
CREATE DATABASE IF NOT EXISTS exp3;
USE exp3;
SET SESSION cte_max_recursion_depth = 200000;

DROP TABLE IF EXISTS d10;
CREATE TABLE d10 (n INT);
INSERT INTO d10 VALUES (0),(1),(2),(3),(4),(5),(6),(7),(8),(9);

DROP TABLE IF EXISTS nums;
CREATE TABLE nums (n INT PRIMARY KEY);
INSERT INTO nums
  SELECT a.n + 10*b.n + 100*c.n + 1000*d.n + 10000*e.n
    FROM d10 a, d10 b, d10 c, d10 d, d10 e;   -- 10^5 = 100,000 行

DROP TABLE IF EXISTS orders;
CREATE TABLE orders (
  id         INT NOT NULL PRIMARY KEY,
  user_id    INT NOT NULL,
  status     TINYINT NOT NULL,
  qty        INT NOT NULL,
  amount     DECIMAL(12,2) NOT NULL,
  remark     VARCHAR(64) NOT NULL DEFAULT '',
  created_at DATETIME NOT NULL,
  KEY idx_user (user_id),
  KEY idx_status_created (status, created_at),
  KEY idx_amount (amount)
) ENGINE=InnoDB ROW_FORMAT=DYNAMIC;

SELECT VERSION() AS ver, @@innodb_buffer_pool_size AS bp, @@datadir AS datadir;
