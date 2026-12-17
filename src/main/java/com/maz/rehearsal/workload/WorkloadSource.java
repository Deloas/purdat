package com.maz.rehearsal.workload;

import com.maz.rehearsal.clone.CloneHandle;

/**
 * 可插拔负载源 SPI（VS-3）。本轮唯一实现是 {@link SysbenchWorkloadSource}；
 * 后续「慢查询回放」实现该接口即可接入同一套采样/对齐/结论/报告管线，编排器不感知具体工具。
 *
 * <p>生命周期：{@link #prepare}（网络/账号/造数，不计入测量窗口）→
 * {@link #startLoad}（持续负载，返回会话）→ DDL 与服务端采样由编排器对齐 →
 * {@link LoadSession#await} 取负载端汇总 → {@link #cleanup} 删容器/网络。
 */
public interface WorkloadSource {

    /** 负载源类型标识，对应请求 scenario.workload.source（如 SYSBENCH）。 */
    String type();

    /** 准备阶段产物（版本/造数日志/精确命令），全部进报告保证可复现。 */
    record Preparation(String sysbenchVersion, String prepareLog,
                       String prepareCommand, String runCommand) {}

    /** 一次性准备：自建 Docker 网络、接入克隆容器、建账号、造 sbtest 数据。 */
    Preparation prepare(WorkloadOptions options, CloneHandle handle) throws Exception;

    /** 启动持续负载（非阻塞，负载在独立线程/容器中运行）。 */
    LoadSession startLoad(WorkloadOptions options) throws Exception;

    /** 异常/结束路径清理：负载容器、网络断开与删除；必须幂等且不抛断编排。 */
    void cleanup(WorkloadOptions options, CloneHandle handle);

    /** 负载结束产物：解析结果 + 原始文本（原始文本随报告留存，便于复核解析）。 */
    record LoadOutput(SysbenchOutputParser.SysbenchResult result, String rawLog) {}

    /** 一次运行中的负载会话。 */
    interface LoadSession {
        /** 阻塞等待负载结束并返回解析后的负载端统计（sysbench interval/百分位/直方图）。 */
        LoadOutput await(long timeoutSeconds) throws Exception;

        /** 中止负载（编排异常路径），尽量删掉运行容器。 */
        void cancel();
    }
}
