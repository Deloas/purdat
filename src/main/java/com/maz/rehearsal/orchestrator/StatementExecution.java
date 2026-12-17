package com.maz.rehearsal.orchestrator;

import com.maz.rehearsal.exec.ProbeLadderResult;
import com.maz.rehearsal.exec.StatementJudgement;
import com.maz.rehearsal.exec.StatementOutcome;
import com.maz.rehearsal.metrics.BinlogPosition;
import com.maz.rehearsal.metrics.H1TableIdAggregator;
import com.maz.rehearsal.store.StatementRow;

import java.util.List;

/** 一条语句从执行到判决的全部运行期证据（S4/S5 采集，S6 装配报告与 evidence_json）。 */
public record StatementExecution(
        StatementRow row,
        String status,                         // APPLIED | FAILED | SKIPPED
        StatementOutcome outcome,              // SKIPPED（未执行）时为 null
        ProbeLadderResult probes,
        H1TableIdAggregator.Aggregated idBefore,
        H1TableIdAggregator.Aggregated idAfter,
        List<String> stages,
        BinlogPosition binlogBefore,
        BinlogPosition binlogAfter,
        Long binlogDdlBytes,
        StatementJudgement judgement,
        String skipReason,
        Long statementRunId
) {
}
