package com.maz.rehearsal.common.model;

/** 语句作用对象；schema 可空（非限定名时由目标默认库补全）。 */
public record DbObject(String schema, String name) {
    public String qualified(String defaultSchema) {
        String s = (schema == null || schema.isBlank()) ? defaultSchema : schema;
        return s + "." + name;
    }
}
