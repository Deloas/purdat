-- VS-3 custom mixed read/write workload against exp3.orders (100000 rows).
-- Self-contained sysbench 1.0.17 script (does NOT require oltp_common), delivered
-- read-only into the one-shot sysbench container via bind mount.
--
-- Each event is one explicit transaction so the server-side sampler can derive TPS
-- from Com_commit/Com_rollback:
--   1 point SELECT by primary key (always)
--   20% probability point UPDATE qty=qty+1 by primary key
-- The DDL under test (ALTER TABLE exp3.orders FORCE) rebuilds the same table, so
-- MDL exclusivity and row contention line up with the measured workload.

sysbench.cmdline.options = {
  table_size = {"Number of rows in exp3.orders (id range 1..N)", 100000}
}

local drv = sysbench.sql.driver()
local con

function thread_init()
  con = drv:connect()
end

function thread_done()
  if con ~= nil then
    con:disconnect()
    con = nil
  end
end

local function random_id()
  return sysbench.rand.uniform(1, sysbench.opt.table_size)
end

function event()
  local id = random_id()
  con:query("BEGIN")

  local rs = con:query(
    "SELECT id, user_id, status, qty, amount FROM exp3.orders WHERE id = " .. id)
  if rs ~= nil then
    rs:free()
  end

  if sysbench.rand.uniform(1, 100) <= 20 then
    con:query("UPDATE exp3.orders SET qty = qty + 1 WHERE id = " .. id)
  end

  con:query("COMMIT")
end
