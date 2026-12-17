package com.maz.rehearsal.common.model;

/** 解析问题（不抛业务异常，规格 §1 ChangeAdapter 边界）。 */
public record ParseIssue(String code, String message, Integer line) {
}
