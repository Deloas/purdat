# 朴数 Purdat · DB Rehearsal 前端设计基线（Design System v1）

> 适用范围：`rehearsal/frontend/`（Vue 3 + TS + Vite）及其产出到 `src/main/resources/static/` 的全部页面。
> 本文件是**执行标准**，不是风格散文：新页面/新组件必须使用这里的 token 与模式；偏离需在 PR 说明理由。
> 数据诚实规则（AGENTS.md H1–H4、sql_mode 绑定）在本文件中拥有最高优先级，与视觉规则冲突时以诚实表达为准。

---

## 0. 审美定调：暖纸证据仪器（Warm-Paper Evidence Instrument）

一句话：**像 Fathom/Stripe Press 的技术调查报告与老式测量仪器面板的交集——暖纸、墨字、衬线大数字、细发丝线、克制的赭橙信号色；信息密度高但呼吸充分；动效只用于呈现因果与状态变化。**

为什么这个方向不会第一眼像「AI 做的」（研究结论，依据见文末来源）：

1. **暖色纸张底色而非冷灰白**：Anthropic/claude.ai 最核心的识别决策是 cream canvas（`#faf9f5` 系）+ 暖墨 `#141413` + 珊瑚赭橙 `#d97757`，刻意区别于 AI 产品默认的冷蓝/紫渐变。本项目在此基础上再压深半档，更像「归档报告纸」。
2. **编辑级字体声音**：衬线展示面（Copernicus/Tiempos 风格）+ 人文无衬线正文 + 等宽证据文本的三层分工；大字号用 regular 字重、负字距。本项目用 Newsreader（衬线，数字有光学修养）+ IBM Plex Sans/Mono（工程血统）落地；中文走系统 CJK 栈，不下载庞大中文字体。
3. **发丝线和排版节奏承担结构，不靠卡片堆阴影**：成熟产品的高级感来自 1px 暖灰描边、编号小节、统一基线网格和大量「排版即层级」，不是圆角白卡 + 柔阴影。
4. **克制的强调色**：赭橙只用于 DDL 窗口、关键谷底、主按钮等「当前叙事焦点」；语义色全部压深以通过 AA。满屏彩色 = 模板感。
5. **动效有因果**：曲线描绘 = 测量过程的展开；轨道增长 = 阶段耗时；滚动联动 = 章节定位。没有任何无主漂浮、渐变流动、自动循环装饰。
6. **证据美学**：SQL、errno、hash、原始报文用深色「证物块」承载（对应 Claude 的 dark product surface 节奏），与暖纸主体形成明暗呼吸；证据缺失用**虚线 + 原因码**诚实表达，而不是塞一个绿色对勾。

明确不做（用户负面清单，违反即返工）：紫色/彩色渐变 hero；三列特性卡片；emoji 当图标；默认组件库长相（Element/AntD/Vuetify 等成品观感）；无意义漂浮/视差/循环动效；玻璃拟态堆叠（sticky 顶栏也用实色纸底，不做 backdrop-blur 玻璃）。

---

## 1. 色彩 Token

CSS 变量定义在 `frontend/src/styles/tokens.css`，组件只允许引用 `var(--*)`，禁止在组件里写死 hex（图表 SVG 同此约束，通过 `currentColor` 或 CSS 变量取色）。

### 1.1 纸面与墨

| Token | 值 | 用途 |
| --- | --- | --- |
| `--paper` | `#f6f3ea` | 页面底色（暖纸，比 claude.ai 略深半档） |
| `--paper-raised` | `#fbf9f3` | 抬升面：tooltip、下拉、证物块外的浅色块 |
| `--paper-sunken` | `#efe8d7` | 凹陷/填充面：inline code、callout、表头底 |
| `--paper-deep` | `#e7dfca` | 选中分段控件、强调条带 |
| `--ink` | `#1d1a14` | 标题、最重要数字 |
| `--ink-1` | `#2b271e` | 正文强文字 |
| `--ink-2` | `#454034` | 正文默认（纸底对比度 ≥ 9:1） |
| `--ink-3` | `#6e6858` | 次要文字、caption、轴标签（≥ 4.6:1） |
| `--ink-4` | `#978f7c` | 仅装饰性/非关键文字、占位；不承载关键信息 |
| `--rule` | `#e1d9c4` | 1px 发丝分隔线、卡片边 |
| `--rule-strong` | `#c7bda2` | 输入框边、图表坐标轴线、hover 描边 |

### 1.2 强调与语义（全部为压深的暖色/矿物色，不用高饱和默认色）

| Token | 值 | 用途 |
| --- | --- | --- |
| `--accent` | `#b8492a` | 赭橙（文字/细线/主按钮，纸底约 5.3:1，AA） |
| `--accent-hover` | `#9a3a20` | 主按钮 hover/active |
| `--accent-line` | `#d97757` | 仅大面积图形：DDL 窗口边、焦点环辅助 |
| `--accent-soft` | `#f2dacd` | DDL 窗口填充（8–12% 透明度场景用 `color-mix` 或 rgba） |
| `--ok` | `#476238` | APPLIED / recovered / 校验通过（深鼠尾草绿，AA） |
| `--ok-soft` | `#e3e8d4` | 成功态浅底 |
| `--ok-line` | `#788c5d` | 成功态图形/描边 |
| `--fail` | `#9e3527` | FAILED / errno / 错误（深砖红，AA） |
| `--fail-soft` | `#f2d7cf` | 失败浅底 |
| `--fail-line` | `#c64545` | 失败图形 |
| `--unknown` | `#6b6555` | UNAVAILABLE / UNKNOWN / SKIPPED（石灰，**不是红色**） |
| `--unknown-soft` | `#e9e3d3` | 不可用态浅底 |
| `--ochre` | `#94691c` | MDL/锁等待序列（赭黄） |
| `--ochre-soft` | `#f0e1bd` | MDL 柱填充 |
| `--info` | `#3d6388` | 次级数据序列（P99/TPS，暗板岩蓝） |
| `--info-soft` | `#dce5ee` | 次级浅底 |

语义纪律：

- **颜色永远不是唯一信道**：状态必须同时有文字（APPLIED/FAILED/判定不可用）与形状（实线/虚线/空心菱形）。
- `UNAVAILABLE/UNKNOWN/null` 使用 `--unknown` + 虚线/空心，**禁止借用红色**（红色只给失败与错误）。
- 深色证物面：`--code-bg:#201d17`、`--code-ink:#ece4d3`、`--code-muted:#a79e89`、`--code-rule:#38332a`。SQL/原始日志/报文一律深底，形成节奏。

### 1.3 主题取舍

**本轮只交付暖纸浅色主题**，所有 token 以 CSS 变量组织，为将来深色主题留映射层（深色不只是反色：证物块在深色主题里要变成纸色面）。报告页是长时间阅读 + 表格/图表 + 可能打印/导出的场景，浅色优先；不做无设计投入的 `prefers-color-scheme` 半成品深色。`<meta name="color-scheme" content="light">`。

---

## 2. 字体与字号阶梯

### 2.1 字体族（本地 fontsource 打包，运行时不依赖 Google Fonts）

```css
--font-serif: "Newsreader", "Source Han Serif SC", "Noto Serif SC", "Songti SC", "SimSun", Georgia, serif;
--font-sans:  "IBM Plex Sans", "PingFang SC", "Hiragino Sans GB", "Microsoft YaHei", "Noto Sans SC", system-ui, sans-serif;
--font-mono:  "IBM Plex Mono", "Cascadia Code", Consolas, "JetBrains Mono", monospace;
```

- 衬线**只用于**：关键大数字、英文展示词、引述句。中文标题默认走 sans（Windows 上中文衬线回退到 SimSun 风险高），通过 `.num-serif` / `.display-serif` 类显式使用。
- 所有指标数字、表格数值、轴标签：`font-variant-numeric: tabular-nums; font-feature-settings: "tnum" 1;`，防止数字宽度跳动。
- SQL、runCode、hash、errno、字段名、命令、JSON 路径：mono，且加 `translate="no"`。
- 中文正文用 `--font-sans`，行高 1.7；混排英文/数字时依赖字体回退，不手工切字体。

### 2.2 字号阶梯（桌面；移动端用 clamp 收敛）

| Token | 大小/行高/字重/字距 | 用途 |
| --- | --- | --- |
| `--fs-metric` | `clamp(40px,5vw,62px)` / 1.02 / 500 / 衬线 / `-0.02em` | 英雄区核心数字（旧四指标同号，VS-4 后仅用于非主导大数字场景） |
| `--fs-lead` | `clamp(54px,6.4vw,80px)` / 1.02 / 500 / 衬线 / 0 | **L1 唯一主导数字**（QPS 跌幅 41.2%，配 `.metric--drop` + accent 色） |
| `--fs-lead-sub` | `clamp(38px,4.4vw,54px)` / 1.05 / 500 / 衬线 / 0 | L1 次级数字（恢复用时 11.9s，配 `.metric--recovery`，墨色不用绿） |
| `--fs-support` | `clamp(23px,2.3vw,29px)` / 1.1 / 500 / 衬线 / 0 | L1 支撑指标（谷底 906.53、等待 25.97s，配 `.metric--support`） |
| `--fs-h1` | `clamp(25px,2.8vw,33px)` / 1.28 / 600 / sans / `-0.01em` / `text-wrap:balance` | 页面唯一 h1 |
| `--fs-h2` | `20px` / 1.32 / 600 | 小节标题（配 `01 /` 编号 eyebrow） |
| `--fs-h3` | `15.5px` / 1.45 / 600 | 记录内分组标题 |
| `--fs-body-l` | `16px` / 1.7 | 结论导语 |
| `--fs-body` | `14px` / 1.7 | 默认正文、表格 |
| `--fs-caption` | `12.5px` / 1.6 | 注记、口径说明 |
| `--fs-eyebrow` | `11px` / 1.4 / 600 / `letter-spacing:.16em` / 大写 | 小节编号、字段组标签 |
| `--fs-code` | `12.5px` / 1.65 / mono | SQL、JSON、命令、表格内 ID |

标题不用 700+ 粗体（中文 600 即够）；衬线大数字用 500。禁止负字距作用于中文。

**注释三档标度（VS-4，禁止三档混在同一字号/灰度）**：

| 类 | 字号/行高/字重/颜色/字距 | 用途 |
| --- | --- | --- |
| `.t-label` | 11.5px / 1.4 / 600 / `--ink-3` / `.04em` | tier1 区块/字段标签（替代过度拉开的 uppercase 字距） |
| `.t-note` | 12px / 1.65 / 400 / `--ink-3` | tier2 度量单位、口径注记（紧随数字） |
| `.t-foot` | 11.5px / 1.75 / 400 / `--ink-4` | tier3 脚注、证据引用、免责说明；可叠加 `.t-foot--mono` |

数字与单位之间用窄空格或 `.num-unit` / `.num-unit--tight`（单位字号降一档、颜色降一档）；同一屏字号档位与字重各不超过 3 种（大数字阶梯除外，但须由 `--fs-lead*` token 成阶）。

---

## 3. 间距、栅格、圆角、阴影

### 3.1 间距（4px 基准）

`--sp-1:4px; --sp-2:8px; --sp-3:12px; --sp-4:16px; --sp-5:20px; --sp-6:24px; --sp-8:32px; --sp-10:40px; --sp-12:48px; --sp-14:56px; --sp-18:72px; --sp-24:96px;`

- 小节纵向节奏：`padding-block: clamp(56px, 8vh, 96px)`（`.section--tight` 用于连续证据小节）；**VS-4 起 `.section` 不再带 `border-bottom`**，小节之间靠留白分层。整页结构性发丝线控制在 2–3 处（报告头/指标行组分隔、粘性 nav 底线、附录顶线），数据行内部的虚线/实线不属于分区线。
- 同组元素间距 ≤ 12px；组与组 24–32px；小节 56px+。间距必须成阶，禁止 14/18/22 这类即兴值。

### 3.2 栅格与容器

- `.shell`：`max-width:1180px; margin-inline:auto; padding-inline:clamp(18px,4vw,48px)`。
- 内部 12 列栅格，`gap:24px`；阅读型文字块 `max-width:72ch`。
- 图表/证物块允许在 shell 内占满 12 列；英雄区用 8/4 不对称分栏（窄屏堆叠，元信息列沉到下方）。
- 指标行（Stat Rule Row）：桌面 4 列 `minmax(0,1.16fr) minmax(0,1fr) minmax(0,.92fr) minmax(0,1.12fr)`，**无外框、无卡片底、无渐变**；仅第 2/3 列之间保留一根组间竖线（≤640px 全部边线清零、单列堆叠）。VS-4 信息层级：第 1 列 `.metric--drop`（`--fs-lead` + accent）为全页唯一 L1 主导，第 2 列 `.metric--recovery`（`--fs-lead-sub` + ink）次之，第 3/4 列 `.metric--support`（`--fs-support`）为支撑读数；**不要做成四张等高、同字号、同音量的特性卡，也不要让恢复数字用绿色与跌幅抢色**。

### 3.3 圆角

`--r-xs:3px`（inline code、小标签）、`--r-sm:5px`（证物块内元素）、`--r-md:8px`（按钮、输入、证物块、图表 tooltip）、`--r-lg:12px`（大容器，慎用）、`--r-pill:999px`（仅状态胶囊）。

整体偏「仪器」：数据面以直角/3–8px 为主，禁止全站 16–24px 大圆角。

### 3.4 描边与阴影

- 默认结构语言：`1px solid var(--rule)`；强分隔用 `--rule-strong`。
- 阴影只给浮层：
  - `--shadow-pop: 0 1px 2px rgba(29,26,20,.06), 0 10px 28px -14px rgba(29,26,20,.28);`（tooltip/菜单）
  - 页面普通区块**无阴影**。禁止彩色辉光、禁止多层柔阴影卡片海。

---

## 4. 动效 Token 与使用许可

### 4.1 Token

```css
--ease-out: cubic-bezier(.22, 1, .36, 1);   /* 出场 */
--ease-in-out: cubic-bezier(.65, 0, .35, 1);
--d-fast: 140ms;   /* hover、按下 */
--d-base: 260ms;   /* 小区域显隐、分段切换 */
--d-slow: 520ms;   /* 区块入场、条增长 */
--d-draw: 900ms;   /* SVG 曲线描绘 */
```

只动 `transform` / `opacity` / `stroke-dashoffset` / `scaleX`；**禁止 `transition: all`**，显式列出属性。

### 4.2 允许的动效（每条都对应因果/状态）

| 动效 | 触发 | 语义 |
| --- | --- | --- |
| 区块 `translateY(10px)→0 + opacity 0→1`，一次，stagger ≤ 60ms | IntersectionObserver 进入视口 | 报告内容按阅读顺序展开 |
| SVG QPS 路径 `pathLength=1`，dashoffset 1→0，900ms `--ease-out` | 图表进入视口 | 测量曲线被「描绘」出来 |
| 阶段条 `scaleX(0→1)`，transform-origin:left，按序 stagger 80ms | 轨道进入视口 | 各阶段耗时长短的视觉编码 |
| 英雄数字 count-up 800ms，仅一次 | 英雄区进入视口 | 测量值落定（必须用真实值，禁止假计数） |
| 图表 crosshair/tooltip、scrubber 联动 | hover / 键盘方向键 | 精确读数 |
| 目录索引当前节短指示线 scaleX（transform，`--d-fast`） | scroll-spy / 点击 | 当前位置（VS-10 起是书页目录的短指示线，不是 Tab 滑块） |
| 状态切换（如图表 Tab 换序列） | 点击分段控件 | 数据集切换，200ms cross-fade |

### 4.3 禁止与降级

- 禁止：自动循环漂浮、渐变位置动画、无视口触发的整页 stagger 轰炸、视差滚动、无数据意义的骨架微光（加载态除外，且用 `--paper-sunken` 纯色 pulse）。
- `@media (prefers-reduced-motion: reduce)`：所有 transition/animation 时长降到 `0.01ms !important`（或直接不应用动画类）；曲线直接完整绘制、条直接满宽、数字直接显示终值；scroll-behavior:auto。
- 动画可被用户输入打断（不要用不可中断的长动画阻塞 hover/点击反馈）。

---

## 5. 图表语言（自绘轻量 SVG，不引图表库）

组件：`components/ImpactChart.vue`（QPS/TPS/P99 三视图 + DDL 窗口 + 十字线 + 键盘 scrub）、`components/StageTrack.vue`。

### 5.1 通用

- `viewBox="0 0 1000 380"`（MDL 副轨另设 64 高），`width:100%; height:auto`；坐标映射用纯函数 `scale.ts`，不依赖运行时测量。
- 边距：上 18、右 18、下 36、左 56。网格 4–5 条水平线，`stroke:var(--rule)`；轴线用 `--rule-strong`；刻度文字 11px `--font-mono`，fill `--ink-3`。
- 所有 `<svg>` 有 `role="img"` + `aria-label`（一句话说明图表达的结论），详细数据由紧邻的 `<table>`/`<details>` 与键盘 scrubber 提供。

### 5.2 主图（QPS 掉点与恢复）

- 主序列：2px `--ink-1` 折线，**不做面积渐变填充**。
- DDL 窗口：`x(ddlStartOffsetMs)→x(ddlEndOffsetMs)` 矩形，`fill:var(--accent-soft)`；左右边 1px 虚线 `--accent-line`；顶部 eyebrow 标注 `DDL 窗口 25.97 s（客户端等待）`。
- 基线：`baselineQps=1541.88`，1.5px `--ink-3` 虚线（`stroke-dasharray:6 5`）；90% 恢复线（基线×`recoveryThreshold`）用 1px `--ink-4` 点线。**VS-4 起两条参考线的数值（基线 1,541.9 / 90% 恢复线 1,387.7）统一放在图表下方 HTML 图例**（`.chart-legend__num` mono 11.5 tnum），不在 SVG 内贴长文本——viewBox 会整体缩放，窄屏 SVG 文字不可读且易与折线相交。
- 谷底点：`(ddlEnd 附近最低点)`，r=4，`fill:var(--accent)` + 2px `--paper-raised` 描边，注释 `谷底 906.53 · −41.2%`。
- 恢复点：DDL 结束 + `recoverySeconds`，r=4，`fill:var(--ok)`，注释 `11.9 s 恢复至基线 90%`。
- SVG 内短注释统一 `.chart-anno`（11.5px/500），必须带 `paint-order:stroke` + 5px `--paper-raised` 纸色光晕，保证与折线相交时可读；长说明移到 HTML。
- 缺失点（`qps:null` / `complete:false`）：**断线不补零**，路径在该点断开（定义 `defined` 函数），图注说明「1 个采样点不完整，未补零」。
- MDL 副轨：与主图共用 x 比例尺，柱用 `--ochre`；峰值点（`mdlPending=8`）加数值标注；`lockWaits` 峰值 0 也要如实显示「峰值锁等待 0」。
- 三个 Tab（服务端 QPS（Com_* 差分）/ 客户端 QPS（sysbench）/ P99 延迟）是**口径切换**不是装饰：每次切换必须同步切换口径注记（服务端 QPS ≠ sysbench qps，不可互换，原文 caveats 要呈现）。
- 交互：鼠标移动出十字线 + tooltip（offset 秒、QPS、TPS、MDL、running）；图下方提供 `<input type="range" aria-label="图表采样点浏览">`，方向键可逐点浏览，读数区 `aria-live="off"`（频繁变化不要播报），另设视觉隐藏的数据表供屏幕阅读器。

### 5.3 阶段轨道

- 顶部一条按总时长比例的堆叠条（诚实呈现 EXECUTE 82.7 s 占绝大比例）；下方每行一个阶段：名称、毫秒（mono + tnum）、相对最大值的 `scaleX` 横条。
- 必须加脚注：`EXECUTE 82.7 s 含 75 s sysbench 负载窗口（预热+DDL+恢复观察）；语句 #1 客户端等待为 25,971 ms，二者口径不同。`——禁止把两个数字当成同一指标。

---

## 6. 状态与证据的诚实表达（本项目最高优先级 UI 规则）

数据模型见后端 `web/ApiDtos.java` 与 `report/Report.java`；前端只读子集类型写在 `src/types.ts`。

| 数据状态 | 视觉表达 | 文案/字段纪律 |
| --- | --- | --- |
| `SUCCEEDED` / `APPLIED` / `OK` / `recovered=true` / `countMatch=true` | `--ok` 实色描边胶囊 + 文字，可配实心小方块 | 不用 emoji 对勾；可用内联 SVG 12px 线性 check |
| `FAILED` / `errno!=null` | `--fail` 胶囊 + 报文证物块 | errno/SQLSTATE/原始 message 原样等宽呈现，解析结论与原文分区 |
| `SKIPPED` / 无 evidence | `--unknown` 虚线胶囊 | 显示原因码（如 `SKIPPED_NO_EVIDENCE`）与「无执行证据」；耗时 `NULL` 显示「—」，**不显示 0** |
| `judgementStatus=UNAVAILABLE` 或 `rebuilt=UNKNOWN` | 虚线区块 + 空心菱形 + 原因码 + `evidenceRef` | 标题写「判定不可用」，禁止给确定结论；原因 message 原文展示 |
| `actualAlgorithm=UNKNOWN` 但 `rebuilt=YES` 且 `TABLE_ID` 变化 | 拆成两行判决：①是否重建：可判定→YES（TABLE_ID before→after）；②算法细分：**判定不可用**（`STAGE_EVIDENCE_MISSING`） | 遵守 AGENTS H3：TABLE_ID 变化只能写「表被重建了」，**禁止据此写 COPY 或 INPLACE 结论**；只有 probe ladder 的 errno/message 能支撑算法判断 |
| `null` 指标（qps/elapsed/bytes…） | 「未采集」灰色虚线文本或 `—` + caption 解释 | 禁止 `?? 0`；图表断线 |
| 近似/直方图值（如 P95） | 数值后加上标式 caption「近似」 | 口径说明逐条渲染 `workloadImpact.caveats` |
| 性能数字 | 必须同屏带齐六要素指纹：MySQL 版本、buffer_pool、flush_method、io_capacity、磁盘类型/取证、并发度；`missingFields` 非空时显式列出缺失项 | 缺任一要素不得使用「实测完成」的确定性措辞（AGENTS 规则 2） |
| 可逆性/截断结论 | 与完整 `sql_mode` 同区块绑定展示（可折叠 `<details>` 内给全量值） | sql_mode 缺失时不得给「安全失败/可逆」确定结论（AGENTS 规则 4） |
| 报告来源 | API 数据无标记；离线 fixture 数据必须显示「离线快照 · run-j-view.json」条带 | fixture 仅在 API 不可达时使用，禁止把 fixture 伪装成实时响应 |

证据链组件（StatementVerdict）固定顺序：原始 SQL（深色证物块）→ 执行状态与客户端耗时 → 重建判决双行 → TABLE_ID 证据 → 探测阶梯（INSTANT/INPLACE/COPY 的 errno+解析 message，竖向轨道连线）→ binlog 位置与字节 → 可逆性与 sql_mode 绑定。每个结论可回溯到字段名/证据引用。

---

## 7. 页面结构模式（报告页信息架构）

路由：`/runs/:runCode`（History 模式；Spring 已把 `/runs/{runCode}` forward 到 `/report.html`）。

**信息层级（VS-4 确立，改版面时先判定层级再选样式）**：

- **L1 唯一主导区**：报告头结论导语 + 指标行中的 QPS 跌幅（`--fs-lead` accent）。首屏只允许一个最大音量；恢复用时为次级，其余指标为支撑。
- **L2 主证据**：02 六段时间轴、03 掉点曲线与 scrubber、04 语句判决卡。允许保留仪器感表面（图表卡、深色 SQL/证物块、探测阶梯轨道），但时间轴与曲线必须分成两个独立小节，不互相抢音量。
- **L3 附录**：05 环境指纹/克隆校验/报告产物，以及原因码、证据引用、sql_mode、口径脚注。用 `.appendix`（`background:var(--paper-sunken)` + 顶部 1px rule + 更大纵向 padding）通栏退后；内部网格用 `.dgrid--quiet`（无框/无底色/无格线），提示条用 `.callout--quiet`（透明底 + 左 2px 语义色条）或 `.callout--note`（无盒 + 左 2px `--rule-strong` 引导线）。**禁止把 L3 网格做成与 L1 同重量的并排卡片。**

1. **顶栏**（56px，实色 `--paper` + 底部 1px rule）：左侧产品字标 `DB Rehearsal` + 小型 `证据报告 / EVIDENCE REPORT` 眉标；右侧 runCode（mono）+ 来源标记。左侧含「返回新建」链接 `/`（VS-5 起为 Vue `EntryView` 提交入口）。
2. **报告头（不对称 8/4）**：左：eyebrow `REHEARSAL REPORT · RH-20261217-0020`、h1（对象 + 动作的人话标题，如「`orders` 表 `FORCE` 重建」）、结论导语（`workloadImpact.conclusion` 原文）；右：状态组（编排 SUCCEEDED / 结论级别 MEASURED / 判决 AVAILABLE 三枚小胶囊）+ 生成时间（`Intl.DateTimeFormat('zh-CN', …)`）。
3. **英雄指标行（L1）**：无框开放排版的 4 列 Rule Row：QPS 跌幅 `41.2%`（`.metric--drop`，`--fs-lead` 赭橙，全页唯一最大）、恢复 `11.9 s`（`.metric--recovery`，`--fs-lead-sub` 墨色）、谷底 `906.53 QPS` 与 DDL 等待 `25.97 s`（`.metric--support`，`--fs-support`）；每个带 `.t-label` 小标签与 `.t-note` 口径副文；组间仅一根竖发丝线。
4. **粘性报告目录（VS-10：索引语义，不是 Tab 条）**：组件 `components/SectionNav.vue`，结构 `nav.toc[aria-label="报告目录"] > .toc__inner > span.toc__caption（「目录」眉标）+ ol.toc__list > li.toc__item > a.toc__link > span.toc__label`，条目为批次结论 / 阶段轨道 / QPS 影响 / 语句与证据 / 环境指纹。**VS-12 起导航不承载任何序号**：`NavItem` 只有 `{ id, label }`，禁止恢复 `.toc__index` 节点，也禁止给链接加边框/底色/圆角/徽章式装饰（用户明确反馈「数字外还有方框」像步骤条、掉价；缓存排查结论见 §16）。sticky `top:var(--header-h)`、条高 `--toc-h:40px`、实色纸底 + 1px 底边线。视觉语言对齐书页目录：**无等宽底色块**，hover 只变字色（无按钮底/位移/阴影）；当前节 = 字重 600 + `--ink` 墨色 + 与条底边分离（bottom:3px）的 2px 赭橙短指示线（`::after` scaleX）+ `aria-current="location"`，颜色不是唯一信道。小节序号只存在于节标题 eyebrow 内的 `.section-num`（结构与响应式位置见 §8 SectionHeader、变更记录见 §16），不进导航。scroll-spy 判定线 = `.app-header` 与 `.toc` 的**运行时实测高度** + 16px 呼吸间距（不写死魔数）；点击走原生锚点 + CSS 平滑滚动，`.section`/`.appendix` 的 `scroll-margin-top: calc(var(--header-h) + var(--toc-h) + 12px)`。≤640px 隐藏「目录」眉标与其右分隔线，`ol` 横向滚动（滚动条隐藏，边缘裁切提示可滑），链接触摸高度 ≥40px。入口页与报告页共用 `AppHeader`（`App.vue` 全局挂载同一组件），页头天然一致；入口 hero 内的 01/02/03 是静态步骤说明，不是导航组件，不要改成锚点。
5. **01 批次结论**：Stat Rule Row（总计/已生效/失败/跳过，数字来自 `report.batch`）+ 批次 warning/halfApplied 诚实条带 + `longTransactionPrecheck` 状态（CLEAN 也要展示阈值与 warning 原文）。
6. **02 阶段耗时轨道**（§5.3）。
7. **03 QPS 影响测量**：复现参数条（image/threads/duration/warmup/interval/seed/恢复判据，definition 网格）→ 主图 + Tab + scrubber + 峰值指标行（连接/运行/MDL/锁等待）→ 口径 caveats 列表 → 可折叠 sysbench 原始日志（`<details>` + 深色 `<pre>`，最大高 420px 内滚）。
8. **04 语句判决与证据链**（§6），多条语句时按 seq 纵向排列。
9. **05 环境、指纹与产物（L3 附录 `.appendix`）**：本节位于 `<main>` 与 `.shell` 之外，是通栏沉纸底区块（eyebrow 文案为「附录 / Environment & Integrity」）：环境 definition 表（`.dgrid--quiet`，含六要素性能指纹 + 磁盘取证原文，长字符串 mono 换行）；克隆与校验（`.callout--quiet` 通过条）；指纹 sha256（mono + 复制按钮）、复现命令；Markdown 复制/下载（内容直接用 `report.markdown`，不重新生成）。页脚与附录同底衔接，不再单独顶线。
10. **页脚**：数据契约说明（`GET /api/runs/{runCode}` 只读视图）、「一次性容器 · 不触碰真实业务库」、构建版本/时间。

加载/错误/不存在：loading 用纯文字 + 细线进度（不确定态用 `--paper-deep` 脉冲条，不用旋转 emoji）；404/网络错误给出 runCode、下一步（确认后端 `:18080` 或使用 `?fixture=1` 快照）与重试按钮；轮询中的 run（非终态）显示 `stageTrack` 当前阶段，本报告页主要服务终态但不能白屏。

---

## 8. 组件与内容模式

- **SectionHeader**：`<p class="eyebrow"><span class="section-num" aria-hidden="true">03</span><span class="eyebrow__sep" aria-hidden="true">/</span>QPS 影响</p><h2>…</h2>`，可选右侧 aside（口径/单位切换）。VS-12 起编号统一由 `ReportView` 的 `sections` computed 派生（含可选「重复测量」节的 03 插入与后续顺延），禁止模板写死；`.section-num` 为 10.5px IBM Plex Mono 400、`letter-spacing:.08em`、`--ink-index`、tnum、无框无底色。响应式：`≥1200px` 时绝对定位到 eyebrow 左侧页边（`position:absolute; top:50%; right:calc(100% + 18px); width:26px; text-align:right; transform:translateY(-50%)`）并隐藏 `.eyebrow__sep`，形成「页边编号列」；`<1200px` 时行内显示 `03 / LABEL`（分隔斜杠 `margin-inline:8px`、`--rule-strong`）。环境指纹附录 eyebrow 无编号。
- **Definition 网格**：`dl.dgrid`，桌面 2–3 列；`dt` 用 eyebrow 样式，`dd` 14px，长 mono 串 `overflow-wrap:anywhere`。
- **按钮**：`.btn`（8px 圆角、14px/500、padding 9px 18px、`touch-action:manipulation`）；`.btn--primary`（accent 实底白字，hover `--accent-hover`）；`.btn--ghost`（纸底 + `--rule-strong` 1px，hover `--paper-sunken`）。复制成功用按钮内文字切换 + `aria-live="polite"` 小播报，不用弹窗。
- **胶囊**：`.pill`（11.5px、字距 .06em、1px 边、3px 圆角或 pill 形二选一——状态用 3px 方牌更仪器感；仅计数用 pill）。
- **证物块**：`.evidence` 深底（`--code-bg`/`--code-ink`），8px 圆角，头部 12px mono 标签 + 右侧复制；正文 `<pre>` 12.5px；禁止用 mac 三色圆点装饰（模板味）。
- **表格**：表头 11.5px uppercase/字距 .1em/`--ink-3`/600，行底 1px `--rule`，单元格 13.5px，数字右对齐 + tnum；行 hover `background:var(--paper-raised)`。
- **空态**：虚线 1px `--rule-strong`、8px 圆角、内边距 24px、`--ink-3` 文案 + 原因码；不画表情、不放插画。
- **图标**：只用 1.5px 线性内联 SVG（check、copy、download、arrow、external、warning-diamond），`aria-hidden="true"`；**禁止 emoji 充当图标**。
- 文案：中文为主，技术标识保留英文；用「」引号；省略号用 `…`；数字与单位间窄空格（`25.97 ms`、`100 000 行`可用千分位逗号）；错误文案必须带下一步。

---

## 9. 可访问性基线（WCAG 2.2 AA）

- 跳转链接 `.skip-link` 到 `#main`；**所有 `<main>` 分支（报告主体 / loading / error / 非终态）都必须渲染 `id="main" tabindex="-1"`**（VS-4 前只有主体分支有，导致 skip-link 目标缺失）；语义地标 `header/nav/main/footer`；每页恰好一个 h1，标题层级不跳。
- 所有交互元素是原生 `<button>`/`<a>`/`<input type="range">`/`<details>`；图标按钮必须有 `aria-label`；导航用 `<a :href>`（支持中键/Ctrl 新标签），不用 div click。报告目录用有序列表 `ol > li > a` 表达线性阅读顺序，当前节标 `aria-current="location"`（VS-10）；它是页内锚点目录，**不要**加 `role="tablist"/tab/tabpanel`——单页线性报告不存在面板切换，套 Tab 语义会误导屏幕阅读器。
- 焦点：`:focus-visible { outline:2px solid var(--accent-line); outline-offset:2px; border-radius:var(--r-xs); }`；禁止无替代的 `outline:none`。sticky 导航不得遮挡锚点焦点（`scroll-margin-top`）。
- 颜色对比：正文 ≥ 4.5:1，大数字/大标题 ≥ 3:1；状态不靠颜色 alone。
- 图表：键盘可逐点浏览（range 或方向键）、有视觉隐藏数据表、SVG 有标题与描述；动画遵守 §4.3。
- 表单（VS-5 入口页已落地）：label 关联、`name`/`autocomplete`/`spellcheck=false`（SQL 框）、错误 `aria-live`、不阻止粘贴。
- `prefers-reduced-motion` 之外，尊重 `prefers-contrast: more`：把 `--rule` 提升为 `--rule-strong`、虚线改实线趋势（后续迭代）。
- 屏幕阅读器播报：复制结果、加载错误、Tab 切换后的图表摘要用 `aria-live="polite"`；高频 scrubber 读数不播报。

---

## 10. 性能预算

- 不引入图表库/UI 组件库；图表全部内联 SVG + 手写比例尺。
- 首屏 JS（gzip）目标 ≤ 90 KB（vue + vue-router ≈ 45 KB，业务代码 ≈ 30 KB）；CSS ≤ 18 KB；字体仅打包 Newsreader 400/500、Plex Sans 400/500/600、Plex Mono 400/500 的 latin 子集（fontsource 自带 unicode-range 分包）。
- 中文用系统字体，不加载 CJK webfont。
- 长日志（sysbench raw ~10KB 级字符串）放 `<details>`，不进首屏布局；长列表/大表加 `content-visibility:auto`。
- 数据请求一个 `GET /api/runs/{code}`；fixture（98KB）仅在 API 失败且显式/开发模式下按需 `fetch`，不打进主 chunk（放 `public/fixtures/`）。
- 无图片资源（若后续需要截图证据，用 `<img width height loading="lazy">` 并控制单图 ≤ 300KB）。

---

## 11. 工程与构建契约

```text
rehearsal/
  frontend/                 # 本设计体系的唯一前端工程（VS-5 起为双入口 MPA）
    index.html              # Vite 入口：/ → EntryView.vue
    report.html             # Vite 入口：/runs/{runCode} → ReportView.vue
    vite.config.ts          # 双 rollup input；outDir=../src/main/resources/static，emptyOutDir:false
    src/                    # main.ts / App.vue / router / views(EntryView,ReportView) / components / styles / lib
    public/fixtures/        # RH-20261217-0020-view.json（e2e-evidence 真实响应副本）
  src/main/resources/static/
    index.html              # 由 frontend/index.html 构建生成的 Vue 提交入口
    report.html             # 由 frontend/report.html 构建生成的 Vue 报告入口
    report-assets/          # 双入口共享的 hash JS/CSS/字体（Vite 不清空 static 下其他文件）
    fixtures/               # 从 frontend/public/fixtures 回灌
  docs/design-system.md     # 本文件
```

- **API 契约不变**：`/api/runs/{runCode}` 等接口的路径/JSON 结构保持兼容；前端消费 `ApiDtos.RunViewResponse` 只读字段，并在 VS-5 后增加提交入口所需的目标、解析预览与最近运行接口。
- Spring `WebConfig` 的视图转发：`/runs/{runCode}` forward 到 `/report.html`（History 路由直达/硬刷新支持，非 API 契约）；`/` 直接由构建后的 `index.html` 引导 Vue `EntryView`。
- 开发：`cd rehearsal/frontend; npm install; npm run dev`（:5173，`/api` 代理到 :18080；dev 中间件把 `/runs/*` 重写到 `/report.html`，`/` 走 `index.html`）。后端未启动时访问 `http://localhost:5173/runs/RH-20261217-0020` 会自动回退 fixture 并显示快照条带；也可加 `?fixture=1` 强制。
- 构建：`npm run build`（先 `vue-tsc -b` 类型检查再 vite build），双入口产物直接写入 Spring static；随后 `mvn -o -DskipTests package` 打 jar。Maven 不集成 node 插件（避免后端构建强依赖 Node），构建顺序写进 README。
- 验证：`npm run build` 必须零 TS 错误；用浏览器实测键盘、焦点、缩放 200%、reduced-motion；用 `e2e-evidence/run-j-view.json` 作为视觉回归基准数据。
- VS-4 视觉层级批次的证据脚本：`e2e-evidence/vs4-ui-review/evidence.py before|after`（同一脚本产出三视口截图、区域截图、交互/焦点/reduced-motion 截图、10–20s webm 录像与 `checks.json`，目标 after 16/16）；`make_compare.py` 生成改前/改后对照图；结论与遗留见 `e2e-evidence/vs4-ui-review/REVIEW.md`。注意 Chromium 会把 `transition-duration:0.01ms` 序列化为 `1e-05s`，断言两种写法都要接受。

---

## 12. 交付前自检清单（每个页面/组件过一遍）

**一眼露怯项（出现即不合格）**

- [ ] 紫色/蓝色渐变 hero、渐变文字、彩色辉光阴影
- [ ] 三列等宽特性卡、卡内 emoji、整页圆角白卡 + 柔阴影海
- [ ] Inter/Roboto/Arial 当 display 字体（本项目 display 必须是 Newsreader 衬线或 Plex 体系）
- [ ] 无意义漂浮/循环/视差动效；`transition: all`
- [ ] 玻璃拟态（backdrop-blur 半透明叠层）当结构
- [ ] 图表塞整个 ECharts/Chart.js，或用渐变面积 + 圆角柱的默认模板配色
- [ ] 不可用/未知被显示成 0、绿色对勾或「未重建」确定语气
- [ ] TABLE_ID 变化被写成 COPY/INPLACE 判决
- [ ] 性能数字缺少六要素指纹或 caveats
- [ ] 焦点不可见、图标按钮无 label、图表无键盘/表格替代
- [ ] 动效不响应 `prefers-reduced-motion`
- [ ] 中文标题被加负字距、数字不用 tnum 导致跳动
- [ ] 长 hash/SQL 撑破布局（必须可断行/内滚）

**成熟度项**

- [ ] 所有颜色/间距/字号/时长取自 token
- [ ] 状态至少双信道（文字 + 形状/图标）
- [ ] 每个数字可追溯到响应字段或证据文件
- [ ] 空/错/加载/长文本四种边界都有设计
- [ ] 1280 / 768 / 390 三宽度无横向滚动（数据表格允许内部滚动）
- [ ] 键盘走完：导航、Tab、scrubber、details、复制
- [ ] 与 `e2e-evidence/run-j-report.md` 的叙述和数字一致（41.2%、11.9 s、906.53、MDL 8、25971 ms、1071→1078、7103822 B 等）

---

## 13. VS-4 修订记录（2026-12-17，信息层级与交互证据）

本批不改变「暖纸证据仪器」基调，只解决「所有区块音量相同、注释档位混杂、动效无证据」三个反馈：

1. **层级**：确立 §7 的 L1/L2/L3 分层；指标行从四格等权卡片改为单主导开放排版（新增 `--fs-lead` / `--fs-lead-sub` / `--fs-support` 与 `.metric--drop/--recovery/--support`）；05 节改为通栏 `.appendix`。
2. **减框**：`.section` 去下边线，以留白分组；新增 `.dgrid--quiet`、`.callout--quiet`、`.callout--note`；整页结构分区线收敛到 2–3 处（见 §3.1）。
3. **注释三档**：新增 `.t-label` / `.t-note` / `.t-foot` 与 `.num-unit`；eyebrow/字段标签字距收敛（中文混排不再用大写字距打散汉字）；中文标题负字距归零。
4. **图表**：参考线数值移出 SVG 到 HTML 图例；SVG 注释加纸色光晕；修复切口径后 scrubber 索引越界。
5. **无障碍实证修复**：四个 `<main>` 分支补齐 `id="main" tabindex="-1"`（skip-link 目标）；subnav 改实色底防滚动透字。
6. **证据**：Playwright 16 项断言全过 + before/after 录像与对照图，目录 `e2e-evidence/vs4-ui-review/`。
7. **明确未做**：三个 sysbench 深色原始日志块仍平铺（规范要求的 `<details>` 折叠留待 VS-5，见 REVIEW 遗留 1）；未改任何后端 API 契约。

---

## 14. VS-10 修订记录（2026-12-18，顶部导航去 Tab 化：tab 条 → 粘性目录索引）

触发：用户反馈「01 批次结论 / 02 阶段轨道 / … 看起来像 tab，但点击只是同页滚动；数字前缀像编号按钮，不专业」。已定结论：保持单页线性报告与证据链连续，**不拆六个独立页面**，只改导航的视觉语义与组件结构；Logo 重设计另案处理，本轮不动。

1. **语义/结构**：`.subnav` 平铺链接条改为 `nav.toc > span.toc__caption（目录）+ ol.toc__list > li.toc__item > a.toc__link`；`aria-label` 由「报告小节导航」改为「报告目录」，激活态在 `.is-active` 之外补 `aria-current="location"`；明确不使用 `tablist/tab` 角色（无面板切换）。
2. **序号降级为第三层级**：`.toc__index` 从 10.5px / 字距 .08em / 激活变赭橙，改为 10px、`--ink-4`、IBM Plex Mono + tnum、与标签间距收紧到 5px 的「书页页码」；激活时序号也不升级为强调色，强调只给字重/墨色/指示线。
3. **去除 tab 视觉语言**：删掉与目录条底边重合的 2px 激活边框（经典 tab 指示）和 12px 14px 的按钮式 padding；激活 = 字重 600 + `--ink` 墨色 + 距条底边 3px、与文字等宽的 2px 赭橙短指示线（`::after` `scaleX(0→1)`，`--d-fast`）；hover 仅颜色变化，无底色块/位移/阴影。新增「目录」眉标与右侧 1px 发丝分隔（≤640px 隐藏）。
4. **高度与滚动联动**：token `--subnav-h:46px` 由 `--toc-h:40px` 取代；`.section`/`.appendix` 的 `scroll-margin-top` 同步引用新 token；scroll-spy 判定线改为运行时测量 `.app-header` + `.toc` 的 `offsetHeight` + 16px 呼吸间距，替代写死的 132，条改版/换行后不漂移；滚到底部强制收口最后一节。
5. **顺手修复 390 横向滚动（既有缺陷，非目录引入）**：`.chart-card__head` 的文本 flex 子项补 `flex:1 1 240px; min-width:0`、`.chart-subtitle` 加 `overflow-wrap:anywhere`，修复口径说明中 `Com_select+Com_insert+…` 不可断长 token 把头部顶到 452px、文档 scrollWidth=487 的问题；`.data-table` 仍在 `.table-scroll` 内内部滚动，符合 §12「数据表允许内部滚动」例外。
6. **页头一致性核查**：入口页 `/`（`EntryView`）与报告页 `/runs/:code`（`ReportView`）本就由 `App.vue` 全局挂载同一个 `components/AppHeader.vue`，同一 bundle、同一组件实例，无需合并；Playwright 断言两页 `.app-header` 数量/高度/底色/brand href 一致。入口 hero 的 `01 粘贴与解析切分 / 02 克隆并真跑 / 03 证据报告与可逆性判定` 是静态步骤说明，保持非导航。
7. **证据**：`e2e-evidence/vs10-toc-nav/`：`nav_check.py`（before/after 双模式）产出改前/改后同名截图与四张上下拼接对照图（1440/768/390 导航 + 入口页）；after 29/29 通过——五节点击落位 `top≈107.5px`（区间 55–185）、五节 scrollspy 全对、三视口顶/底均无横向滚动、键盘 Tab 可达目录链接且 `:focus-visible` 2px 焦点环可见、Enter 落位、`prefers-reduced-motion: reduce` 下 `scroll-behavior:auto` 且瞬时落位、两页页头一致、console/pageerror 为零。`built_smoke.py` + `serve_built.py` 对 `npm run build` 回灌产物（:8099 模拟 `WebConfig` 的 `/runs/* → report.html` forward）6/6 通过。
8. **明确未做**：不改后端/API 契约、不改报告内容区结构、不铺新页面、不动 Logo；纯前端改动，未跑 MySQL 容器与性能基准（遵守 AGENTS 规则 1/2/5）。

---

## 15. 品牌与 Logo（VS-11，2026-12-18）

### 15.1 命名与语义

- 中文品牌名「**朴数**」，英文「**Purdat**」，中英双名并列；寓意质朴极简、回归数据本质。
- 品牌名只作用于界面文案、浏览器标题、导出报告页眉与 README 首部；**仓库目录名 `rehearsal`、Maven 包名 `com.maz.rehearsal`、API 路径 `/api/**` 一律不改**。
- 标识语义：**卡尺量柱体**——两道平行量爪夹住一根立起的数据库柱体，梁与柱顶之间的负空间悬浮一道刻度。即「改库前先量一遍」：先采集证据，再动变更。

### 15.2 权威资产与单一几何来源

全部品牌资产位于 `frontend/public/`，构建时原样复制到 `src/main/resources/static/`：

| 文件 | 用途 |
|---|---|
| `brand/purdat-mark-current.svg` | **主标 master**，32×32 网格，`stroke=currentColor`，单线 1.9，圆头；几何唯一权威 |
| `brand/purdat-mark-ink.svg` / `purdat-mark-reverse.svg` | 固定墨色 `#1d1a14` / 深底反白 `#ece4d3` 的独立文件版 |
| `components/BrandMark.vue` | 主标的 Vue 内联副本（页头/页脚使用），path 必须与 master 逐 path 一致；改几何先改 master 与本节，再同步组件 |
| `favicon.svg` | **16px 简化变体 G**（16 网格手工对齐：横梁 + 双爪 + 微缩柱），不是主标的等比缩小 |
| `brand/purdat-favicon-full.svg` | favicon 全细节精缩变体 C（主标 0.5 精缩，stroke 1.05），用于 32/48px |
| `favicon-16.png` / `favicon-32.png` / `favicon-48.png` | 由 G / C 导出的真实栅格 |
| `favicon.ico` | 自写 ICO 打包脚本合成的 16/32/48 多尺寸条目（无外部图像库） |
| `apple-touch-icon.png` | 180×180，纸底 + 居中 112px 主标（iOS 不支持透明 favicon） |
| `brand/purdat-lockup-horizontal.svg` / `.png` | 横排锁版：mark + 朴数 + 发丝分隔 + Purdat（@3x PNG 678×192，透明底） |
| `brand/purdat-lockup-horizontal-reverse.svg` / `.png` | 反白横排锁版，用于深色证物块、README `prefers-color-scheme: dark` |
| `brand/purdat-wordmark.svg` | 纯字标（朴数 + 发丝 + Purdat，无 mark） |

**尺寸 → 资产映射契约（强一致性，禁止跨档挪用）**：

1. **16px**（浏览器标签默认档、极小角标）：只用简化变体 G（`/favicon.svg`、`favicon-16.png`、`favicon.ico` 的 16 条目）。禁止把 32 网格主标直接缩到 16——柱体中腰弧与悬浮刻度会糊成噪点（淘汰过程见证据图 07：四笔极简 E 版退化成「π/桌子」被否，G 保住柱体语义）。
2. **32/48px**（高分屏标签、书签、收藏夹）：用精缩全细节 C（`favicon-32.png`/`favicon-48.png` 与 ICO 对应条目）。
3. **≥20px 的页面品牌位**（页头、页脚、报告页眉的屏幕呈现）：用 `BrandMark.vue` 主标，不再使用 favicon 变体；页头桌面盒尺寸 32px（≤640px 收敛为 28px），页脚 20px。曾试验过去中腰弧的 UI 简化档 H（26–32px），@4x 特写中柱体+顶椭圆+悬浮刻度被误读为「挂锁/方框」，语义不如主标的层叠数据库柱，已否决，实验留档 `e2e-evidence/vs11-brand/shots/08–14`。
4. **横排场合**（README、导出物封面、关于页）：用锁版文件，不要用主标 + 自行排版重新发明间距；页头是唯一允许用 HTML/CSS 重排锁版的位置（为了跟随主题色与响应式），结构固定为 `BrandMark + .brand__zh + .brand__sep + .brand__en`。

### 15.3 最小尺寸与留白

- 主标（全细节）：屏幕盒尺寸 **≥20px**（推荐 ≥24px；当前页头 32px / 移动 28px），印刷 **≥7mm**；低于此一律换简化变体 G。
- 简化变体 G：下限 **16px**（favicon 场景已逐像素验证）；它是为极小尺寸设计的，不放大用于 ≥24px 品牌主位。
- 横排锁版：屏幕显示高度 **≥24px**（权威 PNG 为 @3x：678×192，对应 226×64 逻辑盒），印刷高度 **≥10mm**；更窄的位置改用独立 mark。
- 净空：
  - 独立 mark 四周留白 **≥ 0.25 × mark 盒尺寸**，且不小于 1 个主笔画宽度（32 网格上约 2 单位）；净空区内不得出现文字、发丝线或其他图形。
  - 横排锁版外边距 **≥ 0.5 个中文字面高度 H**；mark 与「朴数」的间距约 0.25–0.35H（锁版文件取 mark 盒内边距 1/44，视觉约 0.3H）；中英文字组之间是 1px 发丝分隔线，线高约 0.6H。
  - 页头 `.brand` 的 gap=11px（≤640px 为 8px）、字组内部 gap=9px（≤640px 为 7px）即上述规则的实现值，不要随手改。

### 15.4 颜色、字体与禁用项

- 颜色全部引用既有 token（静态 SVG 资产内允许写死同值 hex，因为要脱离应用独立使用）：墨 `--ink #1d1a14`；纸 `--paper #f6f3ea`；次级文字 `--ink-3 #6e6858`；发丝 `--rule-strong #c7bda2`；深底 `--code-bg #201d17`；反白文字 `--code-ink #ece4d3`；深底发丝 `--code-rule #38332a`。
- 字体：中文「朴数」= IBM Plex Sans 600 + 系统 CJK 栈，字距 0.12–0.14em（中文**不加负字距**）；英文「Purdat」= Newsreader 500 衬线；不另引字体、不打包 CJK webfont（沿用 §2.1）。
- **禁止**：渐变填充、投影/浮雕/立体、旋转与非等比拉伸、改填赭橙 `--accent` 或其他强调色、给 mark 加圆角底板以外的装饰、用 emoji/通用数据库圆柱图标替换本 mark、在同一页面混用主标与 favicon 变体充当同一品牌位。
- 品牌 mark 不属于 `Icon.vue` 的 1.5px 功能图标体系：功能图标保持 1.5px，品牌 mark 保持 1.9/32 网格，两者不得互相替换。

### 15.5 落地接入点（VS-11）

- `components/AppHeader.vue`（入口页与报告页由 `App.vue` 全局挂载的同一组件）：`BrandMark` + 朴数 + 发丝 + Purdat + 原有「变更预演 · 证据报告」tag；`aria-label` 为「朴数 Purdat，返回新建预演页」，mark `aria-hidden`。
- `views/ReportView.vue`：hero kicker 改 `PURDAT REPORT · {runCode}`（`translate="no"` 保留 runCode）；页脚品牌行使用 19px mark + 朴数/Purdat。
- `index.html` / `report.html`：`<title>` 与 description 品牌化；`<head>` 内 link 组为 `favicon.ico`（16/32/48 合一）→ `favicon.svg` → 三档 PNG → `apple-touch-icon.png`。
- `MarkdownRenderer.java`：导出 MD 首行 H1 为 `# 朴数 Purdat · 数据库变更预演报告 {runCode}`（Markdown 不内嵌图片，保证贴 PR/issue 时不产生失效图链）。
- `README.md`：首部居中横排锁版，`<picture>` 在深色系统下切换 reverse PNG；其下 H1 为「朴数 Purdat · DB Rehearsal VS-6」。

### 15.6 资产再生成与验收证据

- 栅格/ICO/证据图可重复生成：`python e2e-evidence/vs11-brand/export_assets.py`（Playwright 驱动本地 SVG，字体从 `frontend/node_modules/@fontsource/newsreader` 读取并以 base64 注入独立截图页；ICO 由脚本 `pack_ico()` 按 `<BBBBHHII>` 目录项打包）。
- 设计过程证据在 `e2e-evidence/vs11-brand/shots/`：`01-mark-contact-sheet.png`（主标多尺寸/深浅底接触印相）、`02-variants.png`–`04-favicon-candidates.png` 与 `07-favicon-final3.png`（方向与 favicon 候选淘汰）、`05-lockup-sheet.png`（横排/反白/纯字标）、`06-favicon-png-proof.png`（真实 16/24/32/48 PNG 像素、模拟深浅浏览器标签页、透明底锁版、apple-touch）。
- 页面实测（页头同框、三视口无横滚、console 零错误、favicon 资源 200、title 断言）输出到 `e2e-evidence/vs11-brand/after/`，由 `verify_brand.py` 生成 `checks.json` / `console.json` / `screenshots/`。浏览器安全限制下 Playwright 无法截取浏览器 chrome 的真实标签栏，标签页实效以「`06` 模拟标签页像素图 + 页面 `<link rel="icon">` 断言 + 各 favicon URL 实测 200」三者组合举证。
- 验收纪律：`npm run build` 零 TS 错误并回灌 `static/`；因改了 `MarkdownRenderer.java`，必须 `mvn -o test` 全绿；不跑 MySQL 性能基准、不起业务容器（遵守 AGENTS 规则 1/2/5）。

---

## 16. VS-12 修订记录（2026-12-18，导航彻底去编号 + P+D 共笔标候选〔仅设计稿，未落地〕）

触发：用户截图反馈「导航项每个数字外还有方框，观感像步骤条/徽章，显得掉价」，要求导航彻底去掉数字与方框，只留标签文字 + 当前节细指示线；编号若要保留则移到节标题左侧页边（极小、无框、mono），不进导航。另要求出 4 版「字母 P 与 D 结合」的单线几何候选标与现行卡尺标同框对比，**只出稿不替换资产**。

1. **导航删除（真删 DOM/CSS，非视觉隐藏）**：`SectionNav.vue` 的 `NavItem` 删掉 `index` 字段（现为 `{ id, label }`），模板删除 `<span class="toc__index">`，链接内只剩 `<span class="toc__label">`；`components.css` 删除整条 `.toc__index` 规则与 `.toc__link` 的 `gap:5px`。scroll-spy、真实锚点、键盘可达、`aria-current="location"`、2px 赭橙 `::after` 指示线与字重差全部不动。
2. **编号迁移到节标题页边**：`ReportView.vue` 保留单一编号源 `sections` computed（结论 01 / 轨道 02 / 可选重复测量 03 / QPS 影响、语句、环境按 `repeatMeasurement` 偏移顺延；导航 `navItems` 由其剥离 `index` 派生，`sectionIndex(id)` 供模板取值，禁止模板写死）。五个业务节 eyebrow 改为 `<span class="section-num" aria-hidden="true">NN</span><span class="eyebrow__sep" aria-hidden="true">/</span>英文眉题`；环境指纹附录无编号。样式见 §8 SectionHeader：≥1200px 页边绝对定位列（无框 mono 10.5px `--ink-index`，隐藏斜杠），<1200px 行内 `NN / LABEL`。取舍：没有把编号全删——报告仍有「引用第 03 节」的真实定位需求，且 eyebrow 编号在 VS-12 之前就存在，本次是把导航里的重复序号收编为标题侧唯一编号源，不是新增信息。
3. **「方框数字」缓存排查（诚实结论）**：排查时运行中的 :18080 实例实测服务 `main-BpF1NoBz.css`/`main-D_06IX5Z.js`，其中 `.toc__index` 规则只有 mono 10px 纯文字（font/color/letter-spacing/tnum），**无 border/background/outline/border-radius/box-shadow**；磁盘上全部历史 hash 包（`B1vXbDc6/BG04BbFq/BpF1NoBz/DmFVInHC/Dn7jajsQ/MfTwqq5d/B0drcpZ1/CYfzGHGt/qbemc2-2`）与 git 史（VS-4 `.subnav__index`、VS-8、VS-10 改 `.toc`、VS-11）均无带框导航序号；入口页 `EntryView.vue` 的 `.entry__flow .num`（01/02/03 步骤说明）同样是无框 mono。即**仓库可追溯的所有版本从未有过「带方框的导航数字」**，用户所见最可能是浏览器启发式缓存的更早 `report.html`（引用已被清理的 hash 包）或把入口步骤序号/其他界面误记为导航。处置：本次构建内容指纹更新为 `main-yM925ue0.js` / `main-BoAztBcK.css`，`report.html` 与入口 `index.html` 均引用新 hash，强刷一次（Ctrl+F5）或 DevTools Disable cache 即可确保新包；长效方案（本轮未改 `WebConfig`，待确认）：对 `/report.html`、`/` 与 `/runs/**` forward 响应加 `Cache-Control: no-cache`（或 `must-revalidate`），对 `/report-assets/**` 加 `public, max-age=31536000, immutable`——指纹资源可长缓存，HTML 入口必须每次校验。
4. **P+D 共笔标候选（未落地）**：设计稿与证据在 `e2e-evidence/pd-mark-candidates/`：`pd-candidates.html`（自包含对比页，唯一几何源为隐藏 SVG `<defs>`，矩阵用 `<use>` 引用）、`pd-candidates-sheet@2x.png`（4 候选 × 16/24/32/48 + 现行卡尺标对照 + 深底反白 + 批评卡/建议的整页大图）、`pd-matrix-light-1x.png` / `pd-matrix-dark-1x.png`（真实 1x 像素矩阵，核对 16px 糊化）、`svg/pd-{1..4}-{ink,reverse}.svg` 与 `mark-current-*.svg`、`render_sheet.py`（Playwright 导出脚本，可重复生成）。约束：32 网格、单线 1.9、圆头、墨色 `currentColor`；核心立意「P 的碗与 D 的竖脊共笔」，并让一横笔兼作刻度（量具语义）。结论（宁可只留能用的，不凑数）：**主推 PD-2「方碗侧连·共脊刻尺」**——共笔脊 x18、P 方碗与 D 弧左右共读，是唯一在 16px 仍可辨「PD + 刻度」的方案，精修方向为 D 弧右放 0.5–1 拉开中宫（防 RD 误读）、刻线对齐像素、补 16px 手工简化档；**备选 PD-1「一碗双字·横切刻度尺」**——概念最强（P/D 共用上下弧 + 横切刻度尺 + 三下垂刻），但 16px 密纹、易被读成 Ð/₫/带杠 O，适合 24px 以上场景，若选需做像素简化档；**PD-3「中脊对碗」仅在去字母化抽象方向考虑**——中脊两侧镜像碗 + 脊左三刻，独特但镜像 P 违背阅读顺序，16px 像蝴蝶/φ；**PD-4「顶梁卡尺·PD 悬挂」淘汰**——笔画最多（顶梁+双刻+双竖+脚尖）、16px 最脏，误读为门框/货架/挂锁，仅顶梁刻线与脚尖元素可反哺 PD-2。
5. **落地红线**：候选稿**未替换** `frontend/public/brand/` 任何资产，**未改** `BrandMark.vue` 与 `AppHeader.vue` 的引用，页头/页脚/favicon 仍是 VS-11 卡尺量柱标；用户选定候选后另开任务，按 §15.2 单一几何来源契约改 master SVG → `BrandMark.vue` 副本 → 导出栅格/ICO → 全入口回归，不得直接把候选稿当正式资产。
6. **验证证据**：`e2e-evidence/vs12-nav-nonumber/verify_nav.py` 对回灌构建包（`serve_built.py` :8099 模拟 `/runs/* → report.html`）**58/58 通过**：1440/1280/768/390 四视口在顶部/导航吸顶/页底三位置 `scrollWidth==clientWidth` 无横滚；`.toc__index` 节点 0、5 个链接均只有 `SPAN.toc__label`、链接与标签四边 border 0/背景透明/无阴影；4 个 `.section-num` 文本恰为 `01/02/03/04`（fixture 无重复测量）且无框无底色，1440/1280 为 `absolute`（left 分别 134/54，均在视口内）、390 为 `static`（left 18）；5 节点击落位 top 107.6 区间 55–185 且 scrollspy 全对；Tab 第 9 站到达首个 `.toc__link`，`:focus-visible` 为 2px solid `rgb(184,73,42)`，Enter 落位 top=107.56；报告页 console error/pageerror 为 0。静态夹具下入口页仅有的 6 条 console error 已分类为 `/api/target`、`/api/runs` 的 404 与 `POST /api/parse-preview` 的 501（`SimpleHTTPRequestHandler` 不支持 POST/无 API），脚本以 `entry-failures-only-missing-api-on-static-harness` 断言固化；`backend_console_check.py` 对真实后端 :18080（`mvn test` 后 `target/classes` 资源刷新，HTTP 实测服务新 hash）复核 **7/7**：入口页与报告页 console/pageerror/≥400 响应全部为 0。截图：`after/screenshots/report-{1440,1280,768,390}-nav.png`、`report-{1440,1280,768,390}-eyebrow-nums.png`、`a11y-nav-focus.png`、`entry-{1440,390}.png`、`backend-{entry,report}-1440.png`；结构化结果 `after/checks.json`、`after/console.json`、`after/nav-computed.json`、`after/backend-console.json`。
7. **测试与提交**：`npm run build`（vue-tsc + vite）零错误并回灌 `static/`（新 hash `main-yM925ue0.js`/`main-BoAztBcK.css`，`report.html` 与入口 `index.html` 同步引用）；`mvn -o test` 22 个测试类 **114 用例全绿**（0 failures/errors/skipped；基线 92 为 VS-12 之前的旧计数，后续 VS-8/VS-9/VS-11 已增补）。本轮纯前端/文档/证据改动，未跑 MySQL 容器与性能基准（遵守 AGENTS 规则 1/2/5），未 push。

---

## 来源（研究阶段参考，非逐字照搬）

- Anthropic 官方技能《frontend-design》（本地 `~/.trae-cn/skills/frontend-design/SKILL.md`）：大胆定调、避免 Inter/Roboto/紫渐变/模板卡片、动效聚焦高价值时刻。
- Claude 设计语言逆向整理《Claude — DESIGN.md》（VoltAgent/awesome-design-md，raw.githubusercontent.com）：cream `#faf9f5`、ink `#141413`、coral `#cc785c/#d97757`、Copernicus/Tiempos 衬线 + Styrene/Inter 无衬线 + JetBrains Mono、圆角/间距/字号阶梯、暖纸与深色证物面的节奏。
- Anthropic《How to create Skills for Claude》（claude.com/blog）：品牌色 `#d97757/#6a9bcc/#788c5d` 与暖灰 `#e8e6dc/#b0aea5` 佐证。
- Vercel《Web Interface Guidelines》（github.com/vercel-labs/web-interface-guidelines）：可访问性、焦点、动效、排版、性能与反模式清单，已吸收进 §8–§10、§12。
- 项目内证据：`rehearsal/e2e-evidence/run-j-report.md`、`run-j-view.json`（RH-20261217-0020 真实 GET 响应）、`AGENTS.md` H1–H4 与报告纪律。
