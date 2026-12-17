package com.maz.rehearsal.adapter;

import com.maz.rehearsal.common.model.DbObject;
import com.maz.rehearsal.common.model.ParseIssue;
import com.maz.rehearsal.common.model.ParseStatus;

import java.util.List;

/** 分类器输出（不含 seq 与来源行号，那些由解析服务装配）。 */
public record Classification(
        String kind,
        DbObject object,
        ParseStatus status,
        List<ParseIssue> issues,
        boolean executable,
        boolean routineBody,
        boolean transactionControl,
        String parser
) {
}
