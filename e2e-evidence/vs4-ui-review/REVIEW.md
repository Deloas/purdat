# VS-4 报告页视觉层级复核：问题清单与证据

- 对象：`/runs/RH-20261217-0020?fixture=1`（离线快照，数据为 e2e 真实响应副本 `frontend/public/fixtures/RH-20261217-0020-view.json`）
- 方式：Playwright（Chromium，1440×900 / 768×1024 / 390×844，DPR 2 截图）实跑；同一脚本 `evidence.py before|after`
- 结果：**改后 16/16 PASS**（[after/checks.json](after/checks.json)）；改前 12/15（[before/checks.json](before/checks.json)），3 个 FAIL 定性见下表第 6–8 行
- 录像：[after-flow.webm](after/video/after-flow.webm)（17 s，1.72 MB，最终代码）、[before-flow.webm](before/video/before-flow.webm)（改前基线）
- 对照图：[compare-1440-top.png](compare-1440-top.png)、[compare-768-top.png](compare-768-top.png)、[compare-390-top.png](compare-390-top.png)、[compare-region-2-l1.png](compare-region-2-l1.png)、[compare-region-4-chart.png](compare-region-4-chart.png)

## 发现 → 修法 → 证据

| # | 发现（用户反馈对应） | 修法（最小差异，未推翻「暖纸证据仪器」基线） | 证据 |
| --- | --- | --- | --- |
| 1 | 四个指标卡等权、发丝线成框，41.2% 与 11.9s/906.53/25.97 同音量；11.9 还用绿色与主跌幅抢色（反馈 1） | 指标行去外框/底色/均分卡片；建立 L1 层级：`.metric--drop` 用 `--fs-lead`（clamp 54–80px）赭橙唯一主导，`.metric--recovery` 用 `--fs-lead-sub`（38–54px）墨色次之，谷底/等待降为 `--fs-support`（23–29px）；仅保留第 2/3 列间一根组间竖线；11.9 绿色改墨色（绿只留给 ok 语义） | [compare-1440-top.png](compare-1440-top.png)、[region-2](after/screenshots/region-2-l1-metrics.png) |
| 2 | 每个区块都被边框/发丝线同等对待，分区框过多（反馈 1） | `.section` 去掉 `border-bottom`，纵向节奏改 `clamp(56px,8vh,96px)` 留白；批次/参数/环境网格新增 `.dgrid--quiet`（去外框、底色与全部格线）；通过条/说明条改 `.callout--quiet` / `.callout--note`（无盒，仅左色条或引导线）；05 节整体改为通栏 `.appendix`（沉纸底 + 顶部一根线），L3 附录明显退后，不再与 L1 并排同重量 | [1440-full.png](after/screenshots/1440-full.png)、[region-6](after/screenshots/region-6-environment.png) |
| 3 | 标签、单位、脚注挤在同一字号/字色档，是「乱」的直接来源（反馈 2） | 注释三档工具类：`.t-label`（11.5px/600/.04em/ink-3，区块标签）、`.t-note`（12px/1.65/ink-3，口径）、`.t-foot`（11.5px/1.75/ink-4，脚注/引用）；数字单位统一 `.num-unit`；eyebrow/`dt` 字距从 `.12–.16em` uppercase 收敛到 `.04em`，避免中英混排时汉字被打散；中文标题负字距归零；全部数值走 tnum | [region-5](after/screenshots/region-5-statement.png)、[region-3](after/screenshots/region-3-track.png) |
| 4 | 曲线参考线数值以 SVG `<text>` 压在折线/右缘，窄屏 viewBox 缩放后不可读且与线相交（反馈 1/3） | 删除 SVG 内基线/恢复线长数值标签，数值移到 HTML 图例（`.chart-legend__num` mono 11.5 tnum）；保留谷底/恢复点短标注并加 5px 纸色 `paint-order:stroke` 光晕；修掉切口径 Tab 后 `activeIndex` 越界（watch 钳制到末点/null） | [compare-region-4-chart.png](compare-region-4-chart.png)、[interact-tooltip.png](after/screenshots/interact-tooltip.png) |
| 5 | 动效与按键交互「截图看不出来」（反馈 3） | 全部用 Playwright 实跑留证：曲线描绘/条增长/入场由录像与 reduced-motion 终态断言覆盖；scrubber 方向键 `40→44` 且读数联动；hover 出十字线+tooltip（41.0s / 906.5 QPS / TPS 751.8 / MDL 8 / 线程 11）；三 Tab `aria-selected` 与口径注记同步；两个 `<details>` 展开内容完整；scrollspy 点「05」active=05、scrollY≈9302；复制按钮有「已复制」成功态；hover/active/focus 截图；全页 0 disabled 按钮 | [after/video/after-flow.webm](after/video/after-flow.webm)、[interact-scrub.png](after/screenshots/interact-scrub.png)、[interact-tab-client.png](after/screenshots/interact-tab-client.png)、[interact-details-sqlmode.png](after/screenshots/interact-details-sqlmode.png)、[button-hover.png](after/screenshots/button-hover.png)、[button-active.png](after/screenshots/button-active.png)、[button-copy-feedback.png](after/screenshots/button-copy-feedback.png) |
| 6 | 改前 skip-link「跳到报告正文」目标 `#main` 不存在（真 a11y 缺陷，改前 FAIL） | 四个 `<main>` 分支（loading/error/非终态/报告主体）统一补 `id="main" tabindex="-1"`；改后断言 `exists=true`，首个 Tab 落点为 skip-link，2px 赭橙焦点环 `rgb(184,73,42)` 可见 | [a11y-focus-first.png](after/screenshots/a11y-focus-first.png)、[a11y-focus-button.png](after/screenshots/a11y-focus-button.png) |
| 7 | 改前 reduced-motion 断言 FAIL 实为序列化口径：Chromium 把 `0.01ms` 序列化为 `1e-05s`，实测曲线 dashoffset=0、reveal opacity=1、条 transition=`1e-05s`、scroll-behavior=auto，动效确已关 | 断言接受 `0.01ms|1e-05s|0s`；改后 PASS，结论是降级有效而非缺陷 | [reduced-motion.png](after/screenshots/reduced-motion.png) |
| 8 | 改前 key-numbers FAIL：断言把原始字节 `7103822` 与页面渲染值混为一谈（页面经 `fmtBytes` 显示 `6.77 MB`） | 页面数字断言去掉 `7103822`；新增 `raw-bytes` 检查直读磁盘 fixture：JSON `statements[0].binlog.ddlSelfBytes===7103822` 且 `report.markdown` 含 `7103822`，原始证据不丢 | [after/checks.json](after/checks.json) `raw-bytes` 条 |
| 9 | 粘性 subnav 用半透明 color-mix，滚动内容从 nav 底下透出 | 改实色 `var(--paper)`，删除 @supports 透明兜底 | [interact-scrollspy.png](after/screenshots/interact-scrollspy.png) |
| 10 | 390/768/1440 三视口横向滚动与排版风险 | 三宽度 `scrollWidth===innerWidth` 全过；390 指标/图例/代码块均正常换行，hash `overflow-wrap:anywhere` | [compare-390-top.png](compare-390-top.png)、[compare-768-top.png](compare-768-top.png)、[390-full.png](after/screenshots/390-full.png) |

## 仍未解决 / 建议下一批

1. **中段三个深色原始日志块重量偏大**：`sysbench 运行命令 / sysbenchRawLog / prepareLog`（`EvidenceBlock`，其中 raw log 为长 `<pre>`）在 03 节连续平铺，深色面积甚至超过主图。本批遵守「不做无关重构」未改；建议 VS-5 把长日志默认收进 `<details>`（最大高 420px 内滚，design-system §10 本就如此要求，当前实现未遵守），命令块可保留展开。
2. **hero 基线 Schema hash 末尾留 2 字孤行（`…0eb` / `79`）**：`overflow-wrap:anywhere` 已生效，余数行是 64 位 hash 在固定右栏宽下的自然换行；除非缩小字号或放宽右栏，无法在所有宽度消除，优先级低。
3. **区域截图左缘偶发 1–4px 裁切感**：`region-*` 是 Playwright 元素截图按 boundingBox 取整 + DPR2 的取整误差，整页/视口截图与真实页面无此问题（三视口无横向滚动可佐证），非产品缺陷。
4. **磁盘类型字段仍是诚实缺口**：`docker-desktop/WSL2 overlayfs, 未独立标定` 为数据采集现状，UI 已显式标注，不能在前端「修」成实测值。
5. **200% 缩放与真实读屏器未在本批跑**：本批覆盖 390/768/1440 与键盘/焦点/reduced-motion；WCAG 缩放 200% 与 NVDA/VoiceOver 实测建议并入下一轮证据。
6. 录像为脚本化操作流（含 scrub、Tab、details、nav、复制、hover），用于证明动效/交互真实存在；不是人工探索式 QA。

## 复现

```powershell
# 终端 A（仓库 rehearsal/）
npm --prefix frontend run dev   # 已在 :5173 运行可直接用

# 终端 B
python e2e-evidence\vs4-ui-review\evidence.py after
python e2e-evidence\vs4-ui-review\make_compare.py
```

产物目录：`after/screenshots/`（25 张）、`after/video/after-flow.webm`、`after/checks.json`；改前基线在 `before/`。
