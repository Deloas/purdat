# -*- coding: utf-8 -*-
"""VS-6 预热 datadir 配对实测驱动（改造前/后同一请求）。

串行纪律（AGENTS.md 规则 1）：一次只提交一个 run，轮询到终态后才返回；
不并行任何压测/导入/DDL 计时。

用法：
  python pair_measure.py --label before-logical --method LOGICAL --out before-logical.json
  python pair_measure.py --label after-warm-logical --method LOGICAL --out after-warm-logical.json
  # --method CLONE 走物理主路径；--base 可指向临时第二实例（组合降级验证）

产物：--out 指定的 JSON（runView 关键字段 + 客户端墙钟 + docker 指纹）。
"""
import argparse
import json
import subprocess
import sys
import time
import urllib.request
import urllib.error

SQL = "\n".join([
    "ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';",
    "ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';",
    "CREATE TABLE slice_should_skip (id INT PRIMARY KEY);",
])


def http(method: str, url: str, body=None, timeout=30):
    data = None
    headers = {"Accept": "application/json"}
    if body is not None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        raw = resp.read().decode("utf-8")
        return resp.status, json.loads(raw) if raw else None


def wait_target(base: str, deadline_s=120):
    t0 = time.time()
    last = None
    while time.time() - t0 < deadline_s:
        try:
            st, doc = http("GET", base + "/api/target", timeout=10)
            if st == 200 and doc and doc.get("reachable"):
                return doc
            last = doc
        except Exception as e:  # 启动中
            last = repr(e)
        time.sleep(1.5)
    raise RuntimeError("后端 /api/target 未在 %ss 内就绪: %r" % (deadline_s, last))


def docker_fingerprint():
    def run(args):
        try:
            p = subprocess.run(["docker"] + args, capture_output=True, text=True, timeout=30)
            return p.stdout.strip()
        except Exception as e:
            return "ERROR: %r" % e

    return {
        "dockerVersion": run(["version", "--format", "{{.Server.Version}}"]),
        "storageDriver": run(["info", "--format", "{{.Driver}}"]),
        "dockerRootDir": run(["info", "--format", "{{.DockerRootDir}}"]),
        "collectedAt": time.strftime("%Y-%m-%d %H:%M:%S"),
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="http://localhost:18080")
    ap.add_argument("--method", default="LOGICAL", choices=["LOGICAL", "CLONE", ""])
    ap.add_argument("--label", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--expect-fallback", action="store_true",
                    help="断言 actualMethod=LOGICAL 且 fallbackReason 非空（CLONE→预热LOGICAL 组合）")
    args = ap.parse_args()

    target = wait_target(args.base)
    payload = {"sql": SQL, "seed": 42, "cloneMethod": args.method or None}

    t0 = time.time()
    st, created = http("POST", args.base + "/api/runs", payload, timeout=30)
    if st not in (200, 201):
        print("POST /api/runs 失败", st, created)
        sys.exit(2)
    code = created["runCode"]
    print("[%s] submitted %s method=%s" % (args.label, code, args.method or "(default)"))

    view = None
    terminal = None
    deadline = time.time() + 300
    while time.time() < deadline:
        time.sleep(1.0)
        try:
            _, view = http("GET", "%s/api/runs/%s" % (args.base, code), timeout=15)
        except urllib.error.HTTPError as e:
            print("poll HTTP", e.code)
            continue
        status = view.get("status")
        if status in ("SUCCEEDED", "FAILED", "TIMEOUT", "CANCELED"):
            terminal = status
            break
    wall_ms = round((time.time() - t0) * 1000)
    if terminal is None:
        print("run 未在 300s 内终态")
        sys.exit(3)

    # 列表摘要里的元数据库 duration_ms
    db_duration_ms = None
    try:
        _, listing = http("GET", args.base + "/api/runs", timeout=15)
        items = listing if isinstance(listing, list) else listing.get("runs", [])
        for it in items:
            if it.get("runCode") == code:
                db_duration_ms = it.get("durationMs")
                break
    except Exception as e:
        print("fetch /api/runs failed:", e)

    report = view.get("report") or {}
    clone = report.get("clone") or {}
    env = report.get("environment") or {}
    stages = view.get("stageTrack") or report.get("stageTrack") or []

    out = {
        "label": args.label,
        "requestedMethod": args.method or None,
        "runCode": code,
        "terminalStatus": terminal,
        "clientWallToTerminalMs": wall_ms,
        "dbDurationMs": db_duration_ms,
        "currentStageAtEnd": view.get("currentStage"),
        "errorCode": view.get("errorCode"),
        "errorMessage": view.get("errorMessage"),
        "clone": clone,
        "environment": env,
        "stageTrack": stages,
        "targetAtSubmit": {
            "name": target.get("name"),
            "mysqlVersion": target.get("mysqlVersion"),
            "sqlMode": target.get("sqlMode"),
            "reachable": target.get("reachable"),
        },
        "dockerHost": docker_fingerprint(),
    }

    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=2)

    print(json.dumps({
        "runCode": code,
        "status": terminal,
        "wallMs": wall_ms,
        "dbDurationMs": db_duration_ms,
        "requested": clone.get("requestedMethod"),
        "actual": clone.get("actualMethod"),
        "fallbackReason": clone.get("fallbackReason"),
        "startContainerMs": clone.get("startContainerMs"),
        "logicalCloneMs": clone.get("logicalCloneMs"),
        "verifyMs": clone.get("verifyMs"),
        "physicalCloneMs": clone.get("physicalCloneMs"),
        "datadirPrepareMs": clone.get("datadirPrepareMs"),
        "cloneDurationMs": clone.get("durationMs"),
        "rowsCloned": clone.get("rowsCloned"),
        "verify": clone.get("verify"),
    }, ensure_ascii=False, indent=2))

    if args.expect_fallback:
        if clone.get("actualMethod") != "LOGICAL" or not clone.get("fallbackReason"):
            print("!! 期望 CLONE→LOGICAL 降级未发生")
            sys.exit(4)
        print("OK: 组合降级证据成立 ->", clone.get("fallbackReason")[:160])


if __name__ == "__main__":
    main()
