package com.maz.rehearsal.cleanup;

import java.util.List;

/** 回收器认识的 Docker 资源种类；清单命令统一用 owner 标签过滤。 */
public enum ResourceKind {

    CONTAINER {
        @Override
        public List<String> listArgs(String ownerFilter) {
            return List.of("ps", "-a", "--filter", ownerFilter, "--format", "{{.ID}}");
        }
    },
    NETWORK {
        @Override
        public List<String> listArgs(String ownerFilter) {
            return List.of("network", "ls", "--filter", ownerFilter, "--format", "{{.ID}}");
        }
    },
    VOLUME {
        @Override
        public List<String> listArgs(String ownerFilter) {
            // volume inspect 接受 Name；volume ls 的 {{.ID}} 为空，必须取 {{.Name}}
            return List.of("volume", "ls", "--filter", ownerFilter, "--format", "{{.Name}}");
        }
    };

    /** 该种类的「按标签列出全部引用（ID 或 Name）」docker argv。 */
    public abstract List<String> listArgs(String ownerFilter);
}
