package com.maz.rehearsal.report;

import org.springframework.stereotype.Component;

/**
 * 可直接贴 PR 的 Markdown 摘要（规格 §4 markdown / AC-3）：
 * 批次结论横幅语义 + 每条判决 + 关键证据 + 环境指纹 + 复现命令。不写愿景。
 */
@Component
public class MarkdownRenderer {

    public String render(Report r) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 数据库变更预演报告 ").append(r.runCode()).append("\n\n");
        sb.append("- 编排状态：**").append(r.status()).append("**");
        sb.append("　结论级别：**").append(r.conclusionLevel()).append("**");
        sb.append("　判决可用性：**").append(r.verdictStatus()).append("**\n");
        sb.append("- 生成时间：").append(r.createdAt()).append("\n\n");

        if (r.batch() != null) {
            sb.append("## 批次结论\n\n");
            if (r.batch().failedSeq() != null) {
                sb.append("> ⚠️ 第 ").append(r.batch().failedSeq())
                        .append(" 条失败，前 ").append(r.batch().applied())
                        .append(" 条已生效；生产同序执行将留下半成品，DDL 隐式提交、无法整体回滚\n\n");
            } else {
                sb.append("> 全部 ").append(r.batch().total()).append(" 条语句在克隆实例执行成功。\n\n");
            }
            sb.append("总计 ").append(r.batch().total())
                    .append(" · 已生效 ").append(r.batch().applied())
                    .append(" · 失败 #").append(r.batch().failedSeq() == null ? "-" : r.batch().failedSeq())
                    .append(" · 跳过 ").append(r.batch().skipped()).append("\n\n");
        }

        if (r.environment() != null) {
            Report.Environment e = r.environment();
            sb.append("## 环境与指纹\n\n");
            sb.append("| 项 | 值 |\n|---|---|\n");
            sb.append("| MySQL | ").append(nullToDash(e.mysqlVersion())).append(" ")
                    .append(nullToDash(e.versionComment())).append(" |\n");
            sb.append("| cloneMethod | ").append(nullToDash(e.cloneMethod())).append(" |\n");
            sb.append("| bufferPool | ").append(e.bufferPoolBytes()).append(" B |\n");
            sb.append("| flushMethod / ioCapacity / changeBuffering | ")
                    .append(nullToDash(e.flushMethod())).append(" / ")
                    .append(e.ioCapacity() == null ? "-" : e.ioCapacity()).append(" / ")
                    .append(nullToDash(e.changeBuffering())).append(" |\n");
            sb.append("| disk | ").append(nullToDash(e.disk())).append(" |\n");
            if (r.changeSet() != null) {
                sb.append("| sql_mode | `").append(nullToDash(r.changeSet().sqlMode())).append("` |\n");
                sb.append("| seed | ").append(r.changeSet().seed()).append(" |\n");
                sb.append("| baseline hash | `").append(nullToDash(r.changeSet().baselineSchemaHash())).append("` |\n");
            }
            sb.append("\n");
        }

        if (r.cloneSection() != null) {
            Report.CloneSection c = r.cloneSection();
            sb.append("## 克隆\n\n");
            sb.append("- 行数：").append(c.rowsCloned())
                    .append("；落地 data/index：").append(c.dataBytes()).append(" / ").append(c.indexBytes()).append(" B");
            if (c.tableToPoolRatio() != null) {
                sb.append("；tableToPoolRatio=").append(String.format("%.4f", c.tableToPoolRatio()));
            }
            sb.append("\n- 耗时：总 ").append(c.durationMs()).append(" ms（起实例 ")
                    .append(c.startContainerMs()).append(" / 逻辑克隆 ").append(c.logicalCloneMs())
                    .append(" / 校验 ").append(c.verifyMs()).append("）\n");
            sb.append("- 校验：countMatch=").append(c.verify().countMatch())
                    .append("，checksumMatch=").append(c.verify().checksumMatch()).append("\n\n");
        }

        sb.append("## 语句判决\n\n");
        if (r.statements() != null) {
            for (Report.StatementReport s : r.statements()) {
                sb.append("### #").append(s.seq()).append(" ")
                        .append(s.execution() == null ? s.ddlType() : s.execution().status()).append("\n\n");
                sb.append("```sql\n").append(s.rawSql()).append("\n```\n\n");
                if (s.execution() != null) {
                    sb.append("- 执行：").append(s.execution().status());
                    if (s.execution().elapsedClientMs() != null) {
                        sb.append("，客户端耗时 ").append(s.execution().elapsedClientMs()).append(" ms");
                    }
                    if (s.execution().errno() != null) {
                        sb.append("，errno=").append(s.execution().errno())
                                .append("，SQLSTATE=").append(s.execution().sqlstate());
                    }
                    sb.append("\n");
                    if (s.execution().errorMessageRaw() != null) {
                        sb.append("- 错误原文：`").append(s.execution().errorMessageRaw().replace("`", "'")).append("`\n");
                    }
                }
                if (s.reconstruction() != null) {
                    Report.Reconstruction rec = s.reconstruction();
                    sb.append("- 重建判定：**rebuilt=").append(rec.rebuilt())
                            .append("**，actualAlgorithm=").append(rec.actualAlgorithm())
                            .append("，judgementStatus=").append(rec.judgementStatus()).append("\n");
                    if (rec.tableId() != null) {
                        sb.append("- TABLE_ID：before=").append(nullToDash(rec.tableId().before()))
                                .append(" / after=").append(nullToDash(rec.tableId().after()))
                                .append(" / aggregatedPartitions=").append(rec.tableId().aggregatedPartitions()).append("\n");
                    }
                    if (rec.stageEvents() != null && !rec.stageEvents().isEmpty()) {
                        sb.append("- stage：").append(String.join(" → ", rec.stageEvents())).append("\n");
                    }
                    if (rec.unavailableReasons() != null && !rec.unavailableReasons().isEmpty()) {
                        for (Report.Reason reason : rec.unavailableReasons()) {
                            sb.append("- 不可用原因：`").append(reason.code()).append("` ")
                                    .append(nullToDash(reason.message())).append("\n");
                        }
                    }
                }
                if (s.binlog() != null && s.binlog().ddlSelfBytes() != null) {
                    sb.append("- binlog DDL 自身：").append(s.binlog().ddlSelfBytes()).append(" B（")
                            .append(nullToDash(s.binlog().positionBefore())).append(" → ")
                            .append(nullToDash(s.binlog().positionAfter())).append("）\n");
                }
                if (s.reversibility() != null) {
                    sb.append("- 可逆性：").append(s.reversibility().clazz())
                            .append("，reversible=").append(s.reversibility().reversible()).append("\n");
                }
                sb.append("\n");
            }
        }

        if (r.fingerprint() != null) {
            sb.append("## 复现与指纹\n\n");
            sb.append("- fingerprint sha256：`").append(r.fingerprint().sha256()).append("`\n");
            sb.append("- 复现命令：`").append(r.fingerprint().reproduceCommand()).append("`\n");
        }
        return sb.toString();
    }

    private static String nullToDash(String s) {
        return s == null || s.isEmpty() ? "—" : s;
    }
}
