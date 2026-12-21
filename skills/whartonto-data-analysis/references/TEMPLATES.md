# 服务端图表 HTML 生成模板（参考实现，agent 不使用）

> **定位**：WhartOnto **服务端图表引擎的参考实现**——L2（MCP Apps `ui://` 资源）落地时（`run.aggregate_objects` 挂 `_meta.ui.resourceUri`，resources/read 返回 `text/html;profile=mcp-app` 资源），服务端按本模板在 Java 侧确定性生成同一套 SVG。数据不落 agent 磁盘、每次 read 实时校验权限。

宿主在沙箱 iframe 中渲染（禁网 CSP：仅内联 CSS/JS、图片仅 data:），模板必须**完全自包含**，全部 SVG 内联，无任何外链、字体、库。单卡 ≤512KB（聚合 ≤200 桶，天然够）。

## 通用约束

- 配色：主色 `#2563eb`，文字 `#1e293b`，辅助 `#64748b`，网格 `#e2e8f0`，警戒线 `#dc2626`，警示注 `#854d0e/#fde047`。
- 标题 = 业务洞察（"VIP 贡献 74% 订单金额"），副标题 = 取数口径（对象 · 过滤 · 窗口 · 粒度）。
- 图注区渲染 CHART-SPECS.md 的披露信号（truncated/skipped/(missing)）。
- 空结果渲染显式空态（"该口径下无数据"），不渲染空坐标系。

## KPI 卡（n 个指标横排）

```html
<div style="display:flex;gap:12px;font-family:system-ui">
  <div style="flex:1;border:1px solid #e2e8f0;border-radius:10px;padding:14px">
    <div style="color:#64748b;font-size:12px">总金额</div>
    <div style="font-size:26px;font-weight:600;color:#1e293b">¥37,500</div>
    <div style="color:#2563eb;font-size:12px">14 笔 · 客单价 ¥2,679</div>
  </div>
  <!-- 同构重复每个指标;触达阈值时数值色改 #dc2626 并附 ⚠ 行 -->
</div>
```

## TREND 折线卡（viewBox 560x300，数据点 ≤60）

```html
<svg viewBox="0 0 560 300" width="100%" role="img" aria-label="趋势图">
  <!-- 网格:5 条水平线 + 左侧刻度值(千分位) -->
  <polyline fill="none" stroke="#2563eb" stroke-width="2.5" points="50,200 210,150 370,120 510,60"/>
  <circle cx="50" cy="200" r="3.5" fill="#2563eb"/><!-- 每点一个 -->
  <text x="50" y="282" font-size="10" text-anchor="middle" fill="#64748b">09-01</text><!-- x 轴标签 -->
  <text x="50" y="190" font-size="10" text-anchor="middle" fill="#334155">12,000</text><!-- 点上数值 -->
  <!-- 可选警戒线: <line x1="50" y1="90" x2="510" y2="90" stroke="#dc2626" stroke-dasharray="4 3"/> + 右端标签 -->
</svg>
```

y 轴刻度从 0 到 max(值)×1.1 均分 5 档；x 标签最多 12 个（超出隔 N 取 1）。

## BREAKDOWN 柱状卡（≤12 组；更多组取 TOP N + 披露）

```html
<svg viewBox="0 0 560 300" width="100%" role="img" aria-label="分组对比">
  <!-- 每组: rect rx=3 + 顶数值 + 底标签;(missing) 组标签灰显 -->
</svg>
```

占比变体：条尾追加 `74.7%` 标注（分母=objectCount 或总 COUNT，图注写明）。

## 桶 key → 下钻联动

不要求模板内置交互；卡内每组的 SVG `<g>` 上可加 `data-drill="<property>=<key>"`，宿主若支持点击转发则利用之（不支持时无副作用）。同时在正文表格旁给一行：*"要下钻某分组，直接说'看 VIP 组的明细'"*。

## 组装完整文档

```html
<!DOCTYPE html><html><head><meta charset="utf-8"><style>
body{margin:0;font-family:system-ui,'Segoe UI','Microsoft YaHei',sans-serif;background:#fff;color:#1e293b}
.card{padding:14px 16px}h3{margin:0 0 2px;font-size:14px}.sub{color:#64748b;font-size:12px;margin-bottom:8px}
.note{background:#fef9c3;border:1px solid #fde047;color:#854d0e;border-radius:6px;padding:4px 8px;font-size:11px;margin-top:6px}
</style></head><body><div class="card">
<h3><!-- 业务洞察标题 --></h3>
<div class="sub"><!-- 取数口径副标题 --> · 共 <b>N</b> 个对象</div>
<!-- 图表 SVG -->
<!-- 披露 note,每条信号一个 div -->
</div></body></html>
```

## 服务端实现自检（服务端引擎落地时必过）

- [ ] 无任何 `http(s)://` 外链、无 `fetch/XHR`、无外部字体
- [ ] 单文件 ≤512KB；空数据走空态分支
- [ ] 披露信号全部呈现（对照 CHART-SPECS.md 表）
- [ ] 数字与聚合返回一致（不四舍五入进图表再口头报另一个数）
- [ ] **真实浏览器目检**（DOM 计数会骗人：lit `html` 上下文里内嵌 SVG 动态子树会因命名空间错误静默不绘制——lit 宿主组件里 SVG 片段必须用 `svg` 标签函数；避免渐变 `url(#id)` 引用与 SVG 内 `<tspan>` 插值这类易碎构造）
