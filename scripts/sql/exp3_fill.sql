-- ============================================================================
-- 实验三：按行数灌 orders（每批 10 万行，避免单语句过大）
-- 用法：mysql ... -e "SET @rows=1200000; source exp3_fill.sql"  不便，故用存储过程
--       mysql ... < exp3_fill.sql 后执行 CALL exp3_fill(1200000);
-- ============================================================================
USE exp3;
DROP PROCEDURE IF EXISTS exp3_fill;
DELIMITER $$
CREATE PROCEDURE exp3_fill(IN p_rows INT)
BEGIN
  DECLARE v_off INT DEFAULT 0;
  DECLARE v_lim INT;
  TRUNCATE TABLE orders;
  WHILE v_off < p_rows DO
    SET v_lim = LEAST(100000, p_rows - v_off);
    INSERT INTO orders (id, user_id, status, qty, amount, remark, created_at)
      SELECT v_off + n, n % 100000, n % 5, n, n * 1.5,
             CONCAT('remark-', n, '-payload-0123456789abcdef'),
             '2026-01-01 00:00:00' + INTERVAL (n % 86400) SECOND
        FROM nums WHERE n < v_lim;
    SET v_off = v_off + v_lim;
  END WHILE;
  ANALYZE TABLE orders;
END$$
DELIMITER ;
