package com.maz.rehearsal.report;

import com.maz.rehearsal.common.model.DdlType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 可逆性粗分类（规格 §4 reversibility；首个切片只做规则占位，截断行数实测在 CLONE 切片补齐）。
 * 注意 AGENTS 纪律 4：sql_mode 缺失时不得给确定「可逆/安全」结论——编排层在 sqlMode 为空时
 * 会把 reversible 置 null 并加 SQL_MODE_MISSING 警告。
 */
@Component
public class ReversibilityClassifier {

    public Report.Reversibility classify(String ddlType, String sqlMode, boolean executed) {
        List<String> warnings = new ArrayList<>();
        if (!executed) {
            return new Report.Reversibility("UNKNOWN", null, null, null, List.of());
        }
        boolean modeKnown = sqlMode != null && !sqlMode.isBlank();
        if (!modeKnown) {
            warnings.add("SQL_MODE_MISSING: 未取得会话 sql_mode，按纪律不得给出确定的可逆/安全结论");
        }

        String clazz;
        Boolean reversible;
        String probeSql = null;
        switch (ddlType == null ? DdlType.UNKNOWN : ddlType) {
            case DdlType.ALTER_ADD_COLUMN, DdlType.ALTER_ADD_INDEX, DdlType.ALTER_DROP_INDEX,
                 DdlType.ALTER_COLUMN_DEFAULT, DdlType.RENAME_OBJECT -> {
                clazz = "REVERSIBLE_METADATA";
                reversible = modeKnown ? Boolean.TRUE : null;
            }
            case DdlType.ALTER_DROP_COLUMN, DdlType.TRUNCATE_TABLE, DdlType.DROP_OBJECT -> {
                clazz = "DATA_LOSS_RISK";
                reversible = Boolean.FALSE;
                warnings.add("该操作删除数据/对象，回滚只能依赖备份，不属于在线可逆");
            }
            case DdlType.ALTER_MODIFY_COLUMN, DdlType.ALTER_CHANGE_COLUMN -> {
                clazz = "REVERSIBLE_REBUILD";
                reversible = modeKnown ? Boolean.TRUE : null;
                probeSql = "SELECT COUNT(*) FROM <table> WHERE CHAR_LENGTH(<col>) > <new_length>";
                if (modeKnown && !sqlMode.contains("STRICT_TRANS_TABLES")) {
                    warnings.add("非 strict sql_mode 下收窄列可能静默截断（Warning 1265），需先跑截断探测");
                }
            }
            case DdlType.ALTER_ENGINE, DdlType.ALTER_OTHER -> {
                clazz = "REVERSIBLE_REBUILD";
                reversible = modeKnown ? Boolean.TRUE : null;
            }
            default -> {
                clazz = "UNKNOWN";
                reversible = null;
            }
        }
        return new Report.Reversibility(clazz, reversible, null, probeSql, warnings);
    }
}
