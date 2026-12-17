package com.maz.rehearsal.common.model;

/** 已注册目标实例（VS-1 只有 local-docker-80 一个配置化数据源）。 */
public record TargetRef(String name, String host, int port, String user,
                        String password, String defaultSchema) {
    public String jdbcUrl(String schema) {
        return "jdbc:mysql://" + host + ":" + port + "/" + schema
                + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"
                + "&characterEncoding=UTF-8&connectTimeout=5000&allowMultiQueries=false";
    }
}
