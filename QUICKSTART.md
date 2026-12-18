# QUICKSTART · 三步上手 DB Rehearsal

前置：Docker Desktop 已启动、JDK 21+（脚本会自检；冷启首次需拉 `mysql:8.0` 并灌 10 万行示例库，约几分钟）。

## 1. 启动

```powershell
# cd 到 clone 后的仓库根目录（含 pom.xml 的目录）
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\start-demo.ps1
```

看到 `DB Rehearsal is ready.` 后浏览器会自动打开 <http://localhost:18080/>（没弹就手动开）。脚本幂等可重复运行，只使用本机容器 `slice-src`(13306)、`rehearsal-meta`(13307) 与命名卷，不连接任何真实业务库。

## 2. 粘这条 SQL，提交

```sql
ALTER TABLE exp3.orders FORCE;
```

打开「负载测量」开关，保持默认 `durationS=45` / `warmupS=10` / 线程 8，「重复测量」保持 3 轮，点「全量克隆并真跑」。单条 `FORCE` 才能把 QPS 负载压在真实重建窗口上；每轮都是全新一次性克隆、串行执行，3 轮约 2–3 分钟。想更快先看一眼：重复测量选 1、关闭负载，约十几秒出报告。

## 3. 看报告

提交后自动跳到 `http://localhost:18080/runs/<runCode>`（历史 run 在首页右侧列表）。按页面顺序看四块，数字全部来自当次真实报告 JSON：

1. 顶部「**可比性边界 · 本结果仅在本次批次内可比**」：测量时刻（含时区偏移）、批次标识（父 runCode）、本轮归属；
2. 「**QPS 影响**」：掉点曲线、谷底 / 跌幅 / 恢复标注与环境指纹；
3. 「**语句级结论**」：算法药丸 `INPLACE_REBUILD`，展开「Stage 证据序列」看逐条 stage 证据；
4. 「**重复测量**」：三轮原始观测（含每轮测量时刻）+ 中位数 / 最小 / 最大 / 极差。

完整说明、无界面 curl 复现与历史证据见 [README.md](README.md)。
