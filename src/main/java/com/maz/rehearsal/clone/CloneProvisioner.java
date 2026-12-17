package com.maz.rehearsal.clone;

/** 临时实例生命周期（规格 §1）。实现可插拔：VS-1 逻辑克隆，VS-2 增加 CLONE PLUGIN 实现。 */
public interface CloneProvisioner {

    /** 起实例 → 回放结构 → 搬数 → 行数/CHECKSUM 校验。 */
    CloneHandle provision(CloneRequest req) throws CloneException;

    /** 幂等销毁；orchestrator 在 finally 调用。 */
    void destroy(CloneHandle handle);

    class CloneException extends RuntimeException {
        private final String code;

        public CloneException(String code, String message) {
            super(message);
            this.code = code;
        }

        public CloneException(String code, String message, Throwable cause) {
            super(message, cause);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }
}
