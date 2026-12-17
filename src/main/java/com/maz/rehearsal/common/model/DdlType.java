package com.maz.rehearsal.common.model;

/** 浅分类类型常量（change_statement.ddl_type，未识别一律 UNKNOWN，原文照跑让 MySQL 当裁判）。 */
public final class DdlType {
    private DdlType() {}

    public static final String ALTER_ADD_COLUMN = "ALTER_ADD_COLUMN";
    public static final String ALTER_DROP_COLUMN = "ALTER_DROP_COLUMN";
    public static final String ALTER_MODIFY_COLUMN = "ALTER_MODIFY_COLUMN";
    public static final String ALTER_CHANGE_COLUMN = "ALTER_CHANGE_COLUMN";
    public static final String ALTER_RENAME_COLUMN = "ALTER_RENAME_COLUMN";
    public static final String ALTER_COLUMN_DEFAULT = "ALTER_COLUMN_DEFAULT";
    public static final String ALTER_ADD_INDEX = "ALTER_ADD_INDEX";
    public static final String ALTER_DROP_INDEX = "ALTER_DROP_INDEX";
    public static final String ALTER_ENGINE = "ALTER_ENGINE";
    public static final String ALTER_OTHER = "ALTER_OTHER";

    public static final String CREATE_TABLE = "CREATE_TABLE";
    public static final String CREATE_INDEX = "CREATE_INDEX";
    public static final String CREATE_ROUTINE = "CREATE_ROUTINE"; // PROCEDURE/FUNCTION/TRIGGER/EVENT
    public static final String DROP_OBJECT = "DROP_OBJECT";
    public static final String TRUNCATE_TABLE = "TRUNCATE_TABLE";
    public static final String RENAME_OBJECT = "RENAME_OBJECT";

    /** 白名单前缀之外的语句：不进执行列表，计入 ignoredCount。 */
    public static final String NON_DDL = "NON_DDL";
    public static final String UNKNOWN = "UNKNOWN";
}
