package com.maz.rehearsal.orchestrator;

import com.maz.rehearsal.adapter.ExtractedScript;
import com.maz.rehearsal.adapter.PasteChangeAdapter;
import com.maz.rehearsal.clone.CloneHandle;
import com.maz.rehearsal.clone.ClonePathPolicy;
import com.maz.rehearsal.clone.CloneProvisioner;
import com.maz.rehearsal.clone.CloneRequest;
import com.maz.rehearsal.clone.LogicalCloner;
import com.maz.rehearsal.common.config.AppProperties;
import com.maz.rehearsal.common.model.DbObject;
import com.maz.rehearsal.common.model.DdlType;
import com.maz.rehearsal.common.model.ParseStatus;
import com.maz.rehearsal.common.model.SourceRef;
import com.maz.rehearsal.common.model.StatementDraft;
import com.maz.rehearsal.common.model.TargetRef;
import com.maz.rehearsal.common.util.Hashes;
import com.maz.rehearsal.common.util.Json;
import com.maz.rehearsal.exec.ProbeLadder;
import com.maz.rehearsal.exec.ProbeLadderResult;
import com.maz.rehearsal.exec.ProbeResult;
import com.maz.rehearsal.exec.RebuildJudge;
import com.maz.rehearsal.exec.StatementExecutor;
import com.maz.rehearsal.exec.StatementJudgement;
import com.maz.rehearsal.exec.StatementOutcome;
import com.maz.rehearsal.lock.LongTransactionPrecheck;
import com.maz.rehearsal.lock.MdlEvidence;
import com.maz.rehearsal.lock.MdlLockScenario;
import com.maz.rehearsal.metrics.BinlogPosition;
import com.maz.rehearsal.metrics.EvidenceCollector;
import com.maz.rehearsal.metrics.H1TableIdAggregator;
import com.maz.rehearsal.metrics.StageEventSequence;
import com.maz.rehearsal.metrics.StageEvidenceWatcher;
import com.maz.rehearsal.report.Report;
import com.maz.rehearsal.report.ReportAssembler;
import com.maz.rehearsal.report.ReversibilityClassifier;
import com.maz.rehearsal.store.MetaStore;
import com.maz.rehearsal.store.RunRow;
import com.maz.rehearsal.store.StatementRow;
import com.maz.rehearsal.web.ApiDtos;
import com.maz.rehearsal.workload.WorkloadEvidence;
import com.maz.rehearsal.workload.WorkloadRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/**
 * VS-1 唯一编排：粘贴 ChangeSet → 元数据落库(QUEUED) → 单飞 GET_LOCK →
 * S1 preflight/基线 → S3 一次性容器逻辑克隆 → S4 证据开关 → S5 首败即停顺序执行 →
 * S6 装配报告 + 落 report_json → finally 销毁容器/释放锁。
 * 批次内语句失败是预期业务结果，run 仍为 SUCCEEDED；只有编排级故障 run=FAILED。
 */
@Service
public class RehearsalOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(RehearsalOrchestrator.class);
    private static final DateTimeFormatter CODE_DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private final AppProperties props;
    private final MetaStore store;
    private final DataSource metaDataSource;
    private final PasteChangeAdapter pasteAdapter;
    private final TargetProbe targetProbe;
    private final LogicalCloner cloner;
    private final CloneProvisioner provisioner;
    private final StatementExecutor executor;
    private final ProbeLadder probeLadder;
    private final EvidenceCollector evidence;
    private final RebuildJudge judge;
    private final ReportAssembler assembler;
    private final ReversibilityClassifier reversibilityClassifier;
    private final RunRegistry registry;
    private final ExecutorService worker;
    private final LongTransactionPrecheck longTrxPrecheck;
    private final MdlLockScenario mdlLockScenario;
    private final WorkloadRunner workloadRunner;

    public RehearsalOrchestrator(AppProperties props, MetaStore store,
                                 DataSource metaDataSource, PasteChangeAdapter pasteAdapter,
                                 TargetProbe targetProbe, LogicalCloner cloner,
                                 CloneProvisioner provisioner, StatementExecutor executor,
                                 ProbeLadder probeLadder, EvidenceCollector evidence,
                                 RebuildJudge judge, ReportAssembler assembler,
                                 ReversibilityClassifier reversibilityClassifier,
                                 RunRegistry registry,
                                 @Qualifier("rehearsalWorker") ExecutorService worker,
                                 LongTransactionPrecheck longTrxPrecheck,
                                 MdlLockScenario mdlLockScenario,
                                 WorkloadRunner workloadRunner) {
        this.props = props;
        this.store = store;
        this.metaDataSource = metaDataSource;
        this.pasteAdapter = pasteAdapter;
        this.targetProbe = targetProbe;
        this.cloner = cloner;
        this.provisioner = provisioner;
        this.executor = executor;
        this.probeLadder = probeLadder;
        this.evidence = evidence;
        this.judge = judge;
        this.assembler = assembler;
        this.reversibilityClassifier = reversibilityClassifier;
        this.registry = registry;
        this.worker = worker;
        this.longTrxPrecheck = longTrxPrecheck;
        this.mdlLockScenario = mdlLockScenario;
        this.workloadRunner = workloadRunner;
    }

    // ---------------- 提交（同步解析 + 落库 + 入队） ----------------

    public String submit(ApiDtos.SubmitRequest req) {
        if (req == null || req.sql() == null || req.sql().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sql 不能为空");
        }
        ExtractedScript extracted = pasteAdapter.extract(SourceRef.paste(req.sql()));
        if (extracted.statements().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "未识别到可执行 DDL（只有 SET/注释/事务控制语句），VS-1 不产生预演");
        }

        TargetRef target = targetProbe.targetRef();
        long seed = req.seed() == null ? 42L : req.seed();

        // sql_mode 是受控指纹字段且 change_order.sql_mode NOT NULL：
        // 请求未显式给定时，同步从目标全局值抓取；目标不可达直接 503，不制造必失败的 run。
        String sqlMode = req.sqlMode();
        if (sqlMode == null || sqlMode.isBlank()) {
            TargetProbe.TargetInfo info = targetProbe.probe();
            if (!info.reachable() || info.sqlMode() == null || info.sqlMode().isBlank()) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "无法从目标 " + target.host() + ":" + target.port()
                                + " 抓取 sql_mode，请在高级选项显式填写。原因: " + info.error());
            }
            sqlMode = info.sqlMode();
        }
        final String effectiveSqlMode = sqlMode;

        String day = LocalDate.now().format(CODE_DAY);
        String prefix = "RH-" + day;
        String runCode = prefix + "-" + String.format("%04d", store.countRunsWithCodePrefix(prefix) + 1);
        String title = (req.title() == null || req.title().isBlank())
                ? "粘贴变更 " + runCode : req.title();

        long orderId = store.insertChangeOrder(prefix, title, "PASTE", "paste", req.sql(),
                target.name(), target.host(), target.port(),
                req.declaredSchemaHash(), effectiveSqlMode, seed);

        for (StatementDraft d : extracted.statements()) {
            String hash = Hashes.stmtHash(d.rawSql());
            String reversibleClass = reversibilityClassifier
                    .classify(d.kind(), effectiveSqlMode, false).clazz();
            store.insertStatement(orderId, d, hash, reversibleClass);
        }

        long runId = store.insertRun(runCode, orderId, "FULL", "QUEUED",
                seed, effectiveSqlMode, props.execution().hardTimeoutS());
        registry.create(runCode, runId);
        log.info("[submit] {} orderId={} statements={} seed={}", runCode, orderId,
                extracted.statements().size(), seed);

        String requestedCloneMethod = (req.cloneMethod() == null || req.cloneMethod().isBlank())
                ? null : req.cloneMethod().trim();
        ApiDtos.ScenarioRequest scenario = req.scenario();
        worker.submit(() -> executeRun(runCode, runId, orderId, effectiveSqlMode, seed,
                req.declaredSchemaHash(), requestedCloneMethod, scenario));
        return runCode;
    }

    // ---------------- 异步执行状态机 ----------------

    private void executeRun(String runCode, long runId, long orderId,
                            String sqlMode, long seed, String declaredHash,
                            String requestedCloneMethod, ApiDtos.ScenarioRequest scenario) {
        RunRegistry.Progress progress = registry.get(runCode);
        long wallStart = System.currentTimeMillis();
        Connection lockConn = null;
        CloneHandle handle = null;
        Connection cloneConn = null;
        // VS-7 修复：stage 旁路轮询专用连接（独立于 DDL 会话，DDL 期间高频读 p_s）
        Connection stageConn = null;
        // VS-3 QPS_IMPACT 场景资源（finally 必须兜底清理容器/网络/采样器）
        WorkloadRunner.Prepared wlPrepared = null;
        WorkloadRunner.Measurement wlMeasurement = null;
        WorkloadEvidence workloadEvidence = null;

        try {
            // ---- 单飞：JVM 内单线程 executor 已串行；GET_LOCK 防多实例/遗留进程 ----
            lockConn = metaDataSource.getConnection();
            if (!acquireBenchLock(lockConn, progress, runCode)) {
                throw new OrchestratorFailure("LOCK_BUSY", "等待本机基准单飞锁超时（"
                        + props.benchLockName() + "）");
            }

            // ---- S1 PREFLIGHT：源环境 + 基线 hash + baseline_snapshot ----
            progress.status("PREFLIGHT");
            progress.currentStage("连接源实例并抓取基线");
            store.updateStatus(runId, "PREFLIGHT", null, null);

            TargetRef target = targetProbe.targetRef();
            SourceEnv env = fetchSourceEnv(target);
            List<StatementRow> planned = store.listStatements(orderId);
            List<DbObject> objects = objectsFromRows(planned, target.defaultSchema());

            BaselineHasher.Baseline baseline;
            try (Connection src = cloner.openSource(target, target.defaultSchema())) {
                baseline = BaselineHasher.compute(src, objects, target.defaultSchema());
            }

            boolean drift = declaredHash != null && !declaredHash.isBlank()
                    && !declaredHash.equalsIgnoreCase(baseline.hash());
            String driftNote;
            if (declaredHash == null || declaredHash.isBlank()) {
                driftNote = "未提供声明基线 hash，跳过漂移比对";
            } else {
                driftNote = drift ? "声明 schema hash 与源实例实际基线不一致" : "基线 hash 与声明一致";
            }

            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("showCreate", baseline.showCreate());
            store.insertBaselineSnapshot(runId, baseline.hash(), declaredHash, drift,
                    sqlMode, env.version(), Json.toCompactJson(metadata));
            store.updateBaselineHash(orderId, baseline.hash());

            Map<String, Object> envFingerprint = new LinkedHashMap<>();
            envFingerprint.put("mysqlVersion", env.version());
            envFingerprint.put("versionComment", env.versionComment());
            envFingerprint.put("bufferPoolBytes", env.bufferPoolBytes());
            envFingerprint.put("flushMethod", env.flushMethod());
            envFingerprint.put("ioCapacity", env.ioCapacity());
            envFingerprint.put("changeBuffering", env.changeBuffering());
            store.markStarted(runId, env.version(), Json.toCompactJson(envFingerprint),
                    env.bufferPoolBytes());

            // ---- S3 CLONING：一次性容器 + 逻辑克隆 + 校验（计时在 provisioner 内） ----
            progress.status("CLONING");
            progress.stageStart("START_CONTAINER", "起临时实例");
            store.updateStatus(runId, "CLONING", null, null);

            AppProperties.Clone cc = props.cloneConfig();
            // 单次请求可覆盖克隆路径；未指定时取 app.clone.method（默认 CLONE）
            String effectiveRequestedMethod = requestedCloneMethod != null
                    ? requestedCloneMethod : cc.method();
            CloneRequest cloneRequest = new CloneRequest(runCode, target, objects,
                    target.defaultSchema(), cc.image(), cc.rootPassword(), cc.hostPort(),
                    cc.bufferPoolBytes(), cc.containerNamePrefix(), cc.startupTimeoutS(),
                    cc.batchSize(), cc.fetchSize(),
                    effectiveRequestedMethod, cc.logicalFallback(),
                    cc.sourceContainer(), cc.donorCloneBase(), cc.stageVolume(),
                    cc.warmDatadirEnabled(), cc.warmVolume());
            handle = provisioner.provision(cloneRequest);
            var stats = handle.stats();
            // clone_method 落实际路径（CLONE/LOGICAL）；降级时与请求路径不同，报告另存 fallbackReason
            store.updateCloneStats(runId, handle.actualMethod(), stats.rowsCloned(),
                    stats.dataBytes(), stats.indexBytes());

            progress.addPoint(new Report.StageTrackPoint("START_CONTAINER",
                    "起临时实例（" + handle.actualMethod() + "）", "OK", handle.startContainerMs()));
            if (ClonePathPolicy.CLONE.equals(handle.actualMethod())) {
                progress.addPoint(new Report.StageTrackPoint("PHYSICAL_CLONE",
                        "CLONE LOCAL 物理克隆"
                                + (handle.physicalCloneBytes() != null
                                        ? "（" + handle.physicalCloneBytes() + " B，含固定税）" : ""),
                        "OK", handle.physicalCloneMs() == null ? 0L : handle.physicalCloneMs()));
                progress.addPoint(new Report.StageTrackPoint("DATADIR_PREPARE",
                        "清 auto.cnf/pid/sock（共享卷直写，无宿主中转）", "OK",
                        handle.datadirPrepareMs() == null ? 0L : handle.datadirPrepareMs()));
            } else {
                progress.addPoint(new Report.StageTrackPoint("LOGICAL_CLONE",
                        "逻辑克隆 " + stats.rowsCloned() + " 行", "OK", handle.logicalCloneMs()));
            }
            progress.addPoint(new Report.StageTrackPoint("VERIFY",
                    "ANALYZE + 校验（COUNT/CHECKSUM）", "OK", handle.verifyMs()));

            // ---- S4：克隆会话受控 sql_mode + p_s 采集开关 ----
            cloneConn = cloner.openClone(handle);
            executor.applySessionSqlMode(cloneConn, sqlMode);
            evidence.enableInstruments(cloneConn);
            long threadId = evidence.currentThreadId(cloneConn);
            // VS-7 修复：旁路观测连接（同一一次性克隆实例）。打开失败不致命——降级为原有事后 history_long 路径
            try {
                stageConn = cloner.openClone(handle);
            } catch (SQLException stageConnError) {
                log.warn("[run {}] stage 旁路观测连接打开失败，退化为纯事后采集: {}",
                        runCode, stageConnError.getMessage());
            }

            // ---- S4.5 执行前长事务预检（VS-2）：扫描 DDL 目标实例 innodb_trx ----
            long trxThresholdS = props.execution().longTrxThresholdS();
            LongTransactionPrecheck.Snapshot precheckSnapshot = longTrxPrecheck.scan(
                    cloneConn, trxThresholdS, false, props.execution().longTrxBlockDdl());
            boolean precheckBlocked = precheckSnapshot.ddlBlocked();
            if (precheckBlocked) {
                log.warn("[run {}] 长事务预检 BLOCKED：{}", runCode, precheckSnapshot.warning());
            }

            // ---- VS-2 MDL_LOCK_WAIT 场景目标解析（可选；不引入 sysbench/QPS） ----
            boolean mdlScenarioActive = scenario != null
                    && "MDL_LOCK_WAIT".equalsIgnoreCase(scenario.type());
            int mdlTargetSeq = -1;
            String mdlSchema = null;
            String mdlTable = null;
            int mdlLockTimeoutS = props.execution().lockWaitTimeoutS();
            long mdlWarmupMs = Math.max(4000L, (trxThresholdS + 1) * 1000L);
            if (mdlScenarioActive) {
                StatementRow firstObjectRow = planned.stream()
                        .filter(r -> r.objectName() != null && !r.objectName().isBlank())
                        .findFirst().orElse(null);
                mdlSchema = (scenario.targetSchema() != null && !scenario.targetSchema().isBlank())
                        ? scenario.targetSchema()
                        : (firstObjectRow != null && firstObjectRow.objectSchema() != null
                                && !firstObjectRow.objectSchema().isBlank()
                                ? firstObjectRow.objectSchema() : target.defaultSchema());
                mdlTable = (scenario.targetTable() != null && !scenario.targetTable().isBlank())
                        ? scenario.targetTable()
                        : (firstObjectRow == null ? null : firstObjectRow.objectName());
                if (mdlTable == null || mdlTable.isBlank()) {
                    throw new OrchestratorFailure("MDL_TARGET_UNRESOLVED",
                            "MDL_LOCK_WAIT 场景需要目标表：请求未给 targetTable，且 DDL 未解析出对象");
                }
                mdlTargetSeq = firstObjectRow != null
                        ? firstObjectRow.seq()
                        : (planned.isEmpty() ? -1 : planned.get(0).seq());
                if (scenario.lockWaitTimeoutS() != null) {
                    mdlLockTimeoutS = scenario.lockWaitTimeoutS();
                }
                if (scenario.holderWarmupMs() != null) {
                    mdlWarmupMs = scenario.holderWarmupMs();
                }
                log.info("[run {}] MDL_LOCK_WAIT 场景激活 target={}.{} targetSeq={} "
                                + "lockWaitTimeout={}s warmup={}ms",
                        runCode, mdlSchema, mdlTable, mdlTargetSeq, mdlLockTimeoutS, mdlWarmupMs);
            }
            MdlEvidence mdlEvidence = null;

            // ---- VS-3 QPS_IMPACT 场景目标解析 + 负载准备（网络/账号/sysbench prepare，不计测量窗口） ----
            boolean workloadScenarioActive = scenario != null
                    && "QPS_IMPACT".equalsIgnoreCase(scenario.type());
            int workloadTargetSeq = -1;
            String workloadSchema = null;
            String workloadTable = null;
            if (workloadScenarioActive) {
                StatementRow firstObjectRow = planned.stream()
                        .filter(r -> r.objectName() != null && !r.objectName().isBlank())
                        .findFirst().orElse(null);
                workloadSchema = (scenario.targetSchema() != null && !scenario.targetSchema().isBlank())
                        ? scenario.targetSchema()
                        : (firstObjectRow != null && firstObjectRow.objectSchema() != null
                                && !firstObjectRow.objectSchema().isBlank()
                                ? firstObjectRow.objectSchema() : target.defaultSchema());
                workloadTable = (scenario.targetTable() != null && !scenario.targetTable().isBlank())
                        ? scenario.targetTable()
                        : (firstObjectRow == null ? null : firstObjectRow.objectName());
                if (workloadTable == null || workloadTable.isBlank()) {
                    throw new OrchestratorFailure("WORKLOAD_TARGET_UNRESOLVED",
                            "QPS_IMPACT 场景需要目标表：请求未给 targetTable，且 DDL 未解析出对象");
                }
                workloadTargetSeq = firstObjectRow != null
                        ? firstObjectRow.seq()
                        : (planned.isEmpty() ? -1 : planned.get(0).seq());
                // prepare 造数（串行纪律：此刻机器上无其他压测；准备阶段本身不是计时测量）
                wlPrepared = workloadRunner.prepare(scenario, props, handle,
                        workloadSchema, workloadTable, workloadTargetSeq);
                log.info("[run {}] QPS_IMPACT 场景就绪 target={}.{} targetSeq={} source={} "
                                + "threads={} duration={}s tableSize={} seed={}",
                        runCode, workloadSchema, workloadTable, workloadTargetSeq,
                        wlPrepared.options().source(), wlPrepared.options().threads(),
                        wlPrepared.options().durationS(), wlPrepared.options().tableSize(),
                        wlPrepared.options().seed());
            }

            // ---- S5 RUNNING：按 seq 顺序执行，首败即停，剩余记 SKIPPED ----
            progress.status("RUNNING");
            progress.stageStart("EXECUTE", "顺序执行 " + planned.size() + " 条");
            store.updateStatus(runId, "RUNNING", null, null);

            List<StatementExecution> execs = new ArrayList<>();
            boolean failedAlready = false;
            for (StatementRow row : planned) {
                long statementRunId = store.insertStatementRun(runId, row.id(), row.seq(), "RUNNING");
                String resolvedSchema = row.objectSchema() == null || row.objectSchema().isBlank()
                        ? target.defaultSchema() : row.objectSchema();

                if (failedAlready) {
                    StatementJudgement sj = judge.judge("SKIPPED", null, null, null, null);
                    // 跳过=从未 execute()，客户端耗时落 NULL（不是 0），与报告 JSON 的 null 语义一致
                    store.finishStatementRun(statementRunId, "SKIPPED", null, null, null, null,
                            sj.rebuilt(), sj.actualAlgorithm(), null, null,
                            null, null, null, null, null, row.reversibleClass());
                    execs.add(new StatementExecution(row, "SKIPPED", null, null,
                            null, null, null, null, null, null, sj,
                            "FIRST_FAILURE_STOP", statementRunId));
                    log.info("[run {}] #{} SKIPPED（首败即停）", runCode, row.seq());
                    continue;
                }

                if (precheckBlocked) {
                    // 长事务预检命中且配置阻断：不执行任何 DDL，全部记 SKIPPED（区别于首败即停）
                    StatementJudgement sj = judge.judge("SKIPPED", null, null, null, null);
                    store.finishStatementRun(statementRunId, "SKIPPED", null, null, null, null,
                            sj.rebuilt(), sj.actualAlgorithm(), null, null,
                            null, null, null, null, null, row.reversibleClass());
                    execs.add(new StatementExecution(row, "SKIPPED", null, null,
                            null, null, null, null, null, null, sj,
                            "LONG_TRX_PRECHECK_BLOCK", statementRunId));
                    log.info("[run {}] #{} SKIPPED（长事务预检 BLOCKED，未执行 DDL）",
                            runCode, row.seq());
                    continue;
                }

                StatementDraft probeDraft = new StatementDraft(row.seq(), row.rawSql(),
                        row.ddlType(), new DbObject(row.objectSchema(), row.objectName()),
                        null, ParseStatus.OK, List.of(), 0, 0, true, false, false);

                // 探测阶梯先在影子表上跑（H3），与主语句证据分离
                ProbeLadderResult probes = probeLadder.run(cloneConn, probeDraft,
                        target.defaultSchema());

                H1TableIdAggregator.Aggregated idBefore =
                        evidence.tableIds(cloneConn, resolvedSchema, row.objectName());
                long sinceEventId = evidence.maxStageEventId(cloneConn, threadId);
                // VS-7 修复：本语句 stage 序列先由旁路 watcher 在 DDL 期间实时累积，
                // execute 返回后再与事后 history_long 按 EVENT_ID 合并（负载下后者可能为空）
                StageEventSequence stageSequence = new StageEventSequence(sinceEventId);
                StageEvidenceWatcher stageWatcher = null;
                BinlogPosition binlogBefore = evidence.binlogPosition(cloneConn);

                // VS-2：目标 seq 套 MDL 夹具（预挂长事务 → 短 lock_wait_timeout → 旁路探针）
                boolean mdlForThis = mdlScenarioActive && row.seq() == mdlTargetSeq;
                // VS-3：目标 seq 套 QPS_IMPACT 夹具（sysbench 混合负载 + 秒级采样 + DDL 窗口对齐）
                boolean workloadForThis = workloadScenarioActive && row.seq() == workloadTargetSeq;
                MdlLockScenario.Active mdlActive = null;
                StatementOutcome outcome;
                try {
                    int ddlLockTimeoutS = props.execution().lockWaitTimeoutS();
                    if (mdlForThis) {
                        mdlActive = mdlLockScenario.prepare(handle, mdlSchema, mdlTable,
                                mdlLockTimeoutS, mdlWarmupMs, trxThresholdS);
                        // 场景内预检为 SCENARIO（持有者是预期夹具），覆盖执行前的 CLEAN 快照进报告
                        if (mdlActive.precheckSnapshot() != null) {
                            precheckSnapshot = mdlActive.precheckSnapshot();
                        }
                        ddlLockTimeoutS = mdlLockTimeoutS;
                        // 必须紧贴 execute：先启动旁路阻塞探针，再提交排队 DDL
                        mdlLockScenario.beforeDdl(mdlActive);
                    }
                    if (workloadForThis) {
                        // 采样器 + sysbench 启动后先预热；markDdlStart 紧贴 execute，保证窗口对齐
                        wlMeasurement = workloadRunner.start(wlPrepared);
                        wlMeasurement.warmup();
                        wlMeasurement.markDdlStart();
                        // 负载下 DDL 抢不到 MDL 时用场景显式上限，超时如实记为未获锁，不美化
                        ddlLockTimeoutS = wlPrepared.options().ddlLockWaitTimeoutS();
                    }
                    if (stageConn != null) {
                        try {
                            stageWatcher = StageEvidenceWatcher.start(stageConn, threadId,
                                    stageSequence, props.execution().stagePollIntervalMs());
                        } catch (SQLException watcherStartError) {
                            log.warn("[run {}] #{} stage 旁路轮询启动失败，退化为纯事后采集: {}",
                                    runCode, row.seq(), watcherStartError.getMessage());
                        }
                    }
                    outcome = executor.execute(cloneConn, row.rawSql(), ddlLockTimeoutS);
                    // 关键时序：DDL 一返回立刻收口轮询，必须早于 workload collect() 的数十秒等待——
                    // 实测该等待窗口内全局 history_long 中本线程事件会被 sysbench 彻底覆盖
                    if (stageWatcher != null) {
                        stageWatcher.close();
                    }
                    if (workloadForThis) {
                        wlMeasurement.markDdlEnd();
                        // collect 等 sysbench 自然结束（duration 覆盖恢复曲线），随后关采样器
                        workloadEvidence = wlMeasurement.collect(outcome);
                        wlMeasurement = null;
                    }
                    if (mdlForThis) {
                        // collect 会等探针超时返回（2s），必须在 close/ROLLBACK 之前，否则探针会提前获锁
                        mdlEvidence = mdlLockScenario.collect(mdlActive, row.seq(), outcome);
                    }
                } finally {
                    if (stageWatcher != null) {
                        // 异常路径（execute 抛错/超时）也要停 daemon 轮询并做最后 drain；close 幂等
                        try {
                            stageWatcher.close();
                        } catch (Exception swCloseError) {
                            log.warn("[run {}] #{} stage 轮询收口异常: {}",
                                    runCode, row.seq(), swCloseError.getMessage());
                        }
                    }
                    if (mdlActive != null) {
                        mdlLockScenario.close(mdlActive);
                    }
                    if (wlMeasurement != null) {
                        // 异常路径取消负载/关采样器；容器与网络由外层 finally 的 workloadRunner.cleanup 删
                        try {
                            wlMeasurement.close();
                        } catch (Exception wlCloseError) {
                            log.warn("[run {}] 测量会话关闭异常: {}", runCode, wlCloseError.getMessage());
                        }
                    }
                }

                H1TableIdAggregator.Aggregated idAfter =
                        evidence.tableIds(cloneConn, resolvedSchema, row.objectName());
                // 事后 history_long（无负载时完整）与 DDL 期间轮询序列（负载下唯一可靠源）按 EVENT_ID 合并去重
                for (EvidenceCollector.StageEventRow stageRow :
                        evidence.stageRowsSince(cloneConn, threadId, sinceEventId)) {
                    stageSequence.offer(stageRow.eventId(), stageRow.name());
                }
                List<String> stages = stageSequence.names();
                BinlogPosition binlogAfter = evidence.binlogPosition(cloneConn);
                Long binlogDdlBytes = BinlogPosition.deltaBytes(binlogBefore, binlogAfter);

                StatementJudgement judgement = judge.judge(outcome.status(), idBefore, idAfter,
                        stages, probes == null ? null : probes.instantSupported());

                String evidenceJson = buildEvidenceJson(probes, idBefore, idAfter, stages,
                        binlogBefore, binlogAfter, binlogDdlBytes);

                store.finishStatementRun(statementRunId, outcome.status(), outcome.errno(),
                        outcome.sqlState(), outcome.messageRaw(), outcome.elapsedClientMs(),
                        judgement.rebuilt(), judgement.actualAlgorithm(),
                        idBefore == null ? null : idBefore.serialized(),
                        idAfter == null ? null : idAfter.serialized(),
                        evidenceJson, binlogDdlBytes, null,
                        (mdlEvidence != null && mdlEvidence.targetSeq() == row.seq())
                                ? mdlEvidence.waitedClientMs() : null,
                        (mdlEvidence != null && mdlEvidence.targetSeq() == row.seq())
                                ? mdlEvidence.peakPendingMdl() : null,
                        row.reversibleClass());

                execs.add(new StatementExecution(row, outcome.status(), outcome, probes,
                        idBefore, idAfter, stages, binlogBefore, binlogAfter, binlogDdlBytes,
                        judgement, null, statementRunId));

                if (!outcome.applied()) {
                    failedAlready = true;
                    log.info("[run {}] #{} FAILED errno={}，后续语句全部跳过",
                            runCode, row.seq(), outcome.errno());
                }
            }
            progress.stageEnd("EXECUTE", "顺序执行 " + planned.size() + " 条", "OK");

            // ---- S6 AGGREGATING：装配 §4 报告 + 落库 ----
            progress.status("AGGREGATING");
            progress.stageStart("AGGREGATE", "生成报告");
            store.updateStatus(runId, "AGGREGATING", null, null);

            RunRow persisted = store.findRunByCode(runCode);
            String createdAtIso = persisted != null && persisted.createdAt() != null
                    ? persisted.createdAt().toString() : java.time.Instant.now().toString();

            List<Report.StageTrackPoint> track = new ArrayList<>(progress.stages());
            ReportAssembler.AssemblyContext ctx = new ReportAssembler.AssemblyContext(
                    runCode, "SUCCEEDED", createdAtIso, "PASTE", "paste", target.name(),
                    declaredHash, baseline.hash(), sqlMode, seed,
                    env.version(), env.versionComment(), env.bufferPoolBytes(),
                    env.flushMethod(), env.ioCapacity(), env.changeBuffering(),
                    "docker-desktop/WSL2 overlayfs, 未独立标定",
                    handle, drift, driftNote, execs, track, plannedDrafts(planned),
                    props.execution().lockWaitTimeoutS(), precheckSnapshot, mdlEvidence,
                    workloadEvidence);

            long agg0 = System.nanoTime();
            Report report = assembler.assemble(ctx);
            long aggMs = Math.max(0L, (System.nanoTime() - agg0) / 1_000_000L);
            Report.StageTrackPoint aggPoint =
                    new Report.StageTrackPoint("AGGREGATE", "生成报告", "OK", aggMs);
            track.add(aggPoint);
            progress.addPoint(aggPoint);

            long totalMs = System.currentTimeMillis() - wallStart;
            // report 持有 track 同一 List 引用，补入 AGGREGATE 点后再序列化
            store.completeRun(runId, "SUCCEEDED", totalMs, report.fingerprint().sha256(),
                    Json.toJson(report), report.markdown(), null, null);
            progress.report(report);
            progress.status("SUCCEEDED");
            long cloneTotalMs = handle.startContainerMs() + handle.logicalCloneMs() + handle.verifyMs()
                    + (handle.physicalCloneMs() == null ? 0L : handle.physicalCloneMs())
                    + (handle.datadirPrepareMs() == null ? 0L : handle.datadirPrepareMs());
            log.info("[run {}] SUCCEEDED in {} ms (clone {} total={} ms)", runCode, totalMs,
                    handle.actualMethod(), cloneTotalMs);

        } catch (Exception e) {
            String code = (e instanceof CloneProvisioner.CloneException ce) ? ce.code()
                    : (e instanceof OrchestratorFailure of ? of.code() : "ORCHESTRATION_FAILED");
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.error("[run {}] 编排失败 code={}", runCode, code, e);
            long totalMs = System.currentTimeMillis() - wallStart;
            try {
                store.completeRun(runId, "FAILED", totalMs, null, null, null, code, message);
            } catch (Exception persistError) {
                log.error("[run {}] 失败状态落库再失败", runCode, persistError);
            }
            progress.status("FAILED");
            progress.errorCode(code);
            progress.errorMessage(message);
        } finally {
            // VS-3：先停采样/负载会话，再删 sysbench 容器与 rhbench 网络（必须在克隆容器删除前断网）
            if (wlMeasurement != null) {
                try { wlMeasurement.close(); } catch (Exception ignored) { }
            }
            if (wlPrepared != null) {
                try {
                    workloadRunner.cleanup(wlPrepared);
                } catch (Exception wlCleanupError) {
                    log.warn("[run {}] QPS_IMPACT 资源清理失败: {}", runCode, wlCleanupError.getMessage());
                }
            }
            if (cloneConn != null) {
                try { cloneConn.close(); } catch (Exception ignored) { }
            }
            if (stageConn != null) {
                try { stageConn.close(); } catch (Exception ignored) { }
            }
            if (handle != null) {
                try {
                    provisioner.destroy(handle);
                    log.info("[run {}] 临时容器 {} 已清理", runCode, handle.containerName());
                } catch (Exception cleanupError) {
                    // AC-5：销毁失败只告警，不改变已有结论
                    log.warn("[run {}] 容器清理失败: {}", runCode, cleanupError.getMessage());
                    progress.errorMessage("清理告警: " + cleanupError.getMessage());
                }
            }
            if (lockConn != null) {
                try (Statement st = lockConn.createStatement()) {
                    st.execute("SELECT RELEASE_LOCK('" + props.benchLockName() + "')");
                } catch (Exception ignored) { }
                try { lockConn.close(); } catch (Exception ignored) { }
            }
        }
    }

    // ---------------- 运行查询（Controller 用） ----------------

    public RunRegistry.Progress liveProgress(String runCode) {
        return registry.get(runCode);
    }

    public RunRow persistedRun(String runCode) {
        return store.findRunByCode(runCode);
    }

    public List<RunRow> recentRuns(int limit) {
        return store.recentRuns(limit);
    }

    // ---------------- helpers ----------------

    private boolean acquireBenchLock(Connection conn, RunRegistry.Progress progress, String runCode)
            throws Exception {
        String lockName = props.benchLockName();
        long deadline = System.currentTimeMillis() + 120_000L;
        boolean first = true;
        while (System.currentTimeMillis() < deadline) {
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT GET_LOCK('" + lockName + "', 0)")) {
                rs.next();
                if (rs.getInt(1) == 1) {
                    progress.queuedReason(null);
                    return true;
                }
            }
            if (first) {
                progress.status("QUEUED");
                progress.queuedReason("排队中：本机同一时间只运行一个预演（基准测量串行纪律）");
                log.info("[run {}] 等待单飞锁 {}", runCode, lockName);
                first = false;
            }
            Thread.sleep(500L);
        }
        return false;
    }

    private SourceEnv fetchSourceEnv(TargetRef target) throws Exception {
        try (Connection c = cloner.openSource(target, target.defaultSchema());
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT VERSION(), @@version_comment, @@GLOBAL.sql_mode, "
                             + "@@innodb_flush_method, @@innodb_io_capacity, "
                             + "@@innodb_change_buffering, @@innodb_buffer_pool_size")) {
            rs.next();
            // @@innodb_io_capacity 在 connector-j 9.x 下以 BigInteger 返回，直接 cast Integer 会炸
            Integer ioCapacity = rs.getInt(5);
            return new SourceEnv(rs.getString(1), rs.getString(2), rs.getString(3),
                    rs.getString(4), rs.wasNull() ? null : ioCapacity, rs.getString(6),
                    rs.getLong(7));
        }
    }

    private record SourceEnv(String version, String versionComment, String globalSqlMode,
                             String flushMethod, Integer ioCapacity, String changeBuffering,
                             long bufferPoolBytes) {
    }

    private static List<DbObject> objectsFromRows(List<StatementRow> rows, String defaultSchema) {
        Map<String, DbObject> unique = new LinkedHashMap<>();
        for (StatementRow r : rows) {
            if (r.objectName() == null || r.objectName().isBlank()) {
                continue;
            }
            // 基线与克隆只覆盖变更前已存在的对象：CREATE TABLE/ROUTINE 的目标在源库尚不存在，
            // 不能对它 SHOW CREATE，也无需克隆（#3 在首败批次里本来就会被 SKIPPED）。
            if (DdlType.CREATE_TABLE.equals(r.ddlType())
                    || DdlType.CREATE_ROUTINE.equals(r.ddlType())) {
                continue;
            }
            String schema = (r.objectSchema() == null || r.objectSchema().isBlank())
                    ? defaultSchema : r.objectSchema();
            unique.putIfAbsent(schema + "." + r.objectName(), new DbObject(schema, r.objectName()));
        }
        return new ArrayList<>(unique.values());
    }

    /** 报告装配只需要解析期字段；从持久化行重建最小 draft（evidence 已全部落 statement_run）。 */
    private static List<StatementDraft> plannedDrafts(List<StatementRow> rows) {
        List<StatementDraft> drafts = new ArrayList<>();
        for (StatementRow r : rows) {
            drafts.add(new StatementDraft(r.seq(), r.rawSql(), r.ddlType(),
                    new DbObject(r.objectSchema(), r.objectName()), null,
                    ParseStatus.valueOf(r.parseStatus() == null ? "OK" : r.parseStatus()),
                    List.of(), r.sourceLine() == null ? 0 : r.sourceLine(), 0,
                    true, false, false));
        }
        return drafts;
    }

    private static String buildEvidenceJson(ProbeLadderResult probes,
                                             H1TableIdAggregator.Aggregated idBefore,
                                             H1TableIdAggregator.Aggregated idAfter,
                                             List<String> stages,
                                             BinlogPosition bb, BinlogPosition ab,
                                             Long ddlBytes) {
        Map<String, Object> root = new LinkedHashMap<>();
        if (probes != null && probes.applicable()) {
            List<Map<String, Object>> attempts = new ArrayList<>();
            for (ProbeResult p : probes.attempts()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("level", p.level());
                m.put("algorithm", p.algorithm());
                m.put("lock", p.lock());
                m.put("supported", p.supported());
                m.put("status", p.status());
                m.put("errno", p.errno());
                m.put("sqlstate", p.sqlState());
                m.put("message", p.messageRaw());
                m.put("constructionError", p.constructionError());
                m.put("elapsedClientMs", p.elapsedClientMs());
                attempts.add(m);
            }
            root.put("probeLadder", attempts);
            root.put("instantSupported", probes.instantSupported());
        }
        if (idBefore != null) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("serialized", idBefore.serialized());
            m.put("partitioned", idBefore.partitioned());
            m.put("complete", idBefore.complete());
            m.put("expectedCount", idBefore.expectedCount());
            root.put("tableIdBefore", m);
        }
        if (idAfter != null) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("serialized", idAfter.serialized());
            m.put("partitioned", idAfter.partitioned());
            m.put("complete", idAfter.complete());
            m.put("expectedCount", idAfter.expectedCount());
            root.put("tableIdAfter", m);
        }
        root.put("stages", stages == null ? List.of() : stages);
        if (bb != null || ab != null) {
            Map<String, Object> binlog = new LinkedHashMap<>();
            binlog.put("positionBefore", bb == null ? null : bb.file() + ":" + bb.position());
            binlog.put("positionAfter", ab == null ? null : ab.file() + ":" + ab.position());
            binlog.put("ddlSelfBytes", ddlBytes);
            root.put("binlog", binlog);
        }
        return Json.toCompactJson(root);
    }

    /** 编排级失败（区别于批次内语句 FAILED）。 */
    private static final class OrchestratorFailure extends RuntimeException {
        private final String code;

        OrchestratorFailure(String code, String message) {
            super(message);
            this.code = code;
        }

        String code() {
            return code;
        }
    }
}
