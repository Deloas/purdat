-- ============================================================================
-- V2: 删除死表 metric_sample（可信度缺口修复，2026-12-19）
--
-- 定性证据（详见 docs/decisions/2026-12-19-metric-sample-drop-and-orphan-reaper.md）：
-- 1. 该表自 V1 落地以来没有任何写入方：MetaStore.insertMetricSample 在 src 内零调用；
-- 2. 也没有任何读取方：报告曲线实际来自内存采样器 DbMetricsSampler 的 Point 列表，
--    经 ReportAssembler 写入 report_json 的 workloadImpact.series（含 tps /
--    threadsConnected / lockWaits / complete 等字段）；报告顶层 timeline 恒为空列表；
-- 3. metric_sample 的列（mdl_queue_len/qps/p50_ms/p99_ms/threads_running）装不下
--    实际采样结构，p50/p99 属于 sysbench 客户端 interval 口径而非服务端采样点口径，
--    强行接线需要二次加工，违背「同一份数据写两处、禁止二次计算漂移」。
--
-- 因此选择删表而不是接线。历史 migration V1 保持不动；需要时序落库时按决策记录中的
-- 演进方案新增 V3（对齐 WorkloadPoint 结构或直接存 JSON 序列），不要复活本 V1 定义。
-- ============================================================================

DROP TABLE IF EXISTS metric_sample;
