package com.maz.rehearsal.adapter;

import com.maz.rehearsal.common.model.SourceRef;
import com.maz.rehearsal.common.model.SourceType;

/**
 * 变更提取适配器（规格 §1）。
 * 规格签名为 {@code ChangeSet extract(SourceRef)}；实现细化为返回 {@link ExtractedScript}，
 * 因为 ChangeSet 的 target/sqlMode/seed 由编排层在 preflight/提交时装配，适配器边界不连数据库。
 */
public interface ChangeAdapter {

    SourceType type();

    ExtractedScript extract(SourceRef ref);
}
