package com.maz.rehearsal.common.model;

/** 编排状态，枚举值同 rehearsal_run.status（规格 §2/§4 四套状态之第 1 套）。 */
public enum RunStatus {
    QUEUED, PREFLIGHT, CLONING, RUNNING, AGGREGATING,
    SUCCEEDED, FAILED, TIMEOUT, CANCELED
}
