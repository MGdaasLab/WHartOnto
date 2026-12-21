// 端到端验证：whartonto catalog + A2UI v0.9.1 消息载荷
// 1) catalog.json 本身是合法 JSON Schema（结构自检）
// 2) 五组件的示例载荷通过 Ajv 2020-12 校验（含披露 props 必填行为）
// 3) 模拟 skill 输出的完整围栏内容（createSurface + updateComponents JSONL）
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";
import Ajv2020 from "ajv/dist/2020.js";

const here = dirname(fileURLToPath(import.meta.url));
const catalog = JSON.parse(readFileSync(join(here, "whartonto-catalog.json"), "utf8"));

const ajv = new Ajv2020({ allErrors: true, strict: false });
// 外部 $ref（common_types.json 的 ComponentCommon）在本验证中以宽松模式加载：
// 联网拉取官方 common_types 或空实现均可，这里注册一个最小桩以聚焦目录自身 props 校验。
ajv.addSchema(
  {
    $schema: "https://json-schema.org/draft/2020-12/schema",
    $id: "https://a2ui.org/specification/v0_9/common_types.json",
    $defs: { ComponentCommon: { type: "object" } },
  },
);
const validateKpi = ajv.compile(catalog.components["whartonto.kpi"]);
const validateTrend = ajv.compile(catalog.components["whartonto.trend"]);
const validateBreakdown = ajv.compile(catalog.components["whartonto.breakdown"]);
const validateDonut = ajv.compile(catalog.components["whartonto.donut"]);
const validateFunnel = ajv.compile(catalog.components["whartonto.funnel"]);

let failed = 0;
const check = (name, fn, payload, shouldPass = true) => {
  const ok = fn(payload) === shouldPass;
  if (!ok) {
    failed++;
    console.error(`FAIL ${name}: expected ${shouldPass ? "valid" : "invalid"}`);
    console.error(JSON.stringify(fn.errors, null, 2));
  } else {
    console.log(`ok   ${name}`);
  }
};

// kpi：合法（含状态灯、副注、环比 delta）
check(
  "kpi valid with status/sub/delta",
  validateKpi,
  { component: "whartonto.kpi", cards: [
    { label: "总金额", value: 37500, format: "currency", status: "normal", sub: "14 笔" },
    { label: "逾期金额", value: 9500, format: "currency", status: "danger", sub: "⚠ 高于警戒线" },
    { label: "订单数", value: 410, format: "number", delta: { value: 0.052, direction: "up", good: true } },
  ] },
);
// kpi：缺 value 必须被拒
check("kpi missing value rejected", validateKpi, { component: "whartonto.kpi", cards: [{ label: "x" }] }, false);
// kpi：非法 status 必须被拒
check("kpi bad status rejected", validateKpi, { component: "whartonto.kpi", cards: [{ label: "x", value: 1, status: "critical" }] }, false);
// kpi：delta 缺 direction 必须被拒
check("kpi delta missing direction rejected", validateKpi, { component: "whartonto.kpi", cards: [{ label: "x", value: 1, delta: { value: 0.05 } }] }, false);
// kpi：多余 prop 被拒（unevaluatedProperties false）
check("kpi extra prop rejected", validateKpi, { component: "whartonto.kpi", cards: [{ label: "x", value: 1 }], bogus: 1 }, false);

// trend：合法 + 阈值线 + 披露
check(
  "trend valid with threshold+truncatedEnd",
  validateTrend,
  { component: "whartonto.trend", title: "订单金额趋势", subtitle: "近30天 · 按日 · SUM(amount)",
    points: [{ x: "2026-09-01", y: 12000 }, { x: "2026-09-02", y: 18000 }],
    threshold: { value: 30000, label: "警戒线" }, objectCount: 410, truncatedEnd: "LATEST" },
);
// trend：多序列 series 合法
check(
  "trend multi-series valid",
  validateTrend,
  { component: "whartonto.trend", title: "对公 vs 个人趋势",
    series: [
      { name: "对公", points: [{ x: "2026-09-01", y: 100 }, { x: "2026-09-08", y: 120 }] },
      { name: "个人", points: [{ x: "2026-09-01", y: 40 }, { x: "2026-09-08", y: 35 }] },
    ] },
);
// trend：单序列 + series 同给被拒（互斥由 agent 保证，schema 层不强制，仅验证两者皆缺被拒）
check("trend missing points and series rejected", validateTrend, { component: "whartonto.trend", title: "t" }, false);
// trend：空 points 被拒（minItems 1）
check("trend empty points rejected", validateTrend, { component: "whartonto.trend", title: "t", points: [] }, false);
// trend：truncatedEnd 只允许 LATEST
check("trend bad truncatedEnd rejected", validateTrend, { component: "whartonto.trend", title: "t", points: [{ x: "a", y: 1 }], truncatedEnd: "TOP" }, false);

// breakdown：合法 + (missing) 桶 + 披露 + objectCount
check(
  "breakdown valid with (missing)+skippedNote+objectCount",
  validateBreakdown,
  { component: "whartonto.breakdown", title: "各等级客户订单金额", subtitle: "SUM(amount) 按客户等级",
    bars: [{ key: "VIP", value: 28000 }, { key: "普通", value: 9500 }, { key: "(missing)", value: 0 }],
    total: 37500, objectCount: 15, truncatedEnd: "TOP", skippedNote: "1 条记录 amount 缺失未计入" },
);
// breakdown：truncatedEnd 只允许 TOP
check("breakdown bad truncatedEnd rejected", validateBreakdown,
  { component: "whartonto.breakdown", title: "t", bars: [{ key: "a", value: 1 }], truncatedEnd: "LATEST" }, false);

// donut：合法 + 环心 + 披露
check(
  "donut valid with center+skippedNote",
  validateDonut,
  { component: "whartonto.donut", title: "客户类型构成", subtitle: "COUNT 按 customer_type",
    slices: [{ key: "对公", value: 7506 }, { key: "个人", value: 2494 }, { key: "(missing)", value: 0 }],
    centerValue: "10,000", centerLabel: "客户总数", total: 10000, truncatedEnd: "TOP", skippedNote: "2 条记录缺失未计入" },
);
// donut：单切片被拒（minItems 2——占比至少两片）
check("donut single slice rejected", validateDonut, { component: "whartonto.donut", title: "t", slices: [{ key: "a", value: 1 }] }, false);

// funnel：合法 + objectCount
check(
  "funnel valid with objectCount",
  validateFunnel,
  { component: "whartonto.funnel", title: "订单流转漏斗", subtitle: "订单 · 各级=状态 COUNT",
    steps: [{ label: "下单", value: 10000 }, { label: "支付", value: 8000 }, { label: "完成", value: 6500 }],
    objectCount: 10000 },
);
// funnel：单级被拒（minItems 2——漏斗至少两级）
check("funnel single step rejected", validateFunnel, { component: "whartonto.funnel", title: "t", steps: [{ label: "a", value: 1 }] }, false);

// 围栏载荷：模拟 skill 输出的完整 JSONL（每行一条 A2UI v0.9.1 消息，逐行可 JSON.parse）
// 协议纪律：消息键是 createSurface / updateComponents（不是 surfaceUpdate）；createSurface 无 root 字段。
const fence = `{"version":"v0.9.1","createSurface":{"surfaceId":"whartonto-1","catalogId":"${catalog.catalogId}"}}
{"version":"v0.9.1","updateComponents":{"surfaceId":"whartonto-1","components":[{"id":"bd-1","component":"whartonto.breakdown","title":"各等级客户订单金额","subtitle":"SUM(amount) 按客户等级","bars":[{"key":"VIP","value":28000},{"key":"普通","value":9500},{"key":"(missing)","value":0}],"total":37500,"objectCount":15,"truncatedEnd":"TOP","skippedNote":"1 条记录 amount 缺失未计入"}]}}`;
const lines = fence.split("\n").filter(Boolean);
let fenceOk = lines.length === 2;
for (const line of lines) {
  try {
    JSON.parse(line);
  } catch {
    fenceOk = false;
  }
}
const updateMsg = JSON.parse(lines[1]);
if (updateMsg.updateComponents?.surfaceId !== "whartonto-1") fenceOk = false;
if (updateMsg.surfaceUpdate !== undefined) fenceOk = false;
const comp = updateMsg.updateComponents.components[0];
fenceOk = fenceOk && validateBreakdown(comp);
console.log("fence component errors:", JSON.stringify(validateBreakdown.errors));
check("fence payload parses as JSONL and validates", () => fenceOk, true);

if (failed > 0) {
  console.error(`\n${failed} check(s) failed`);
  process.exit(1);
}
console.log("\nall checks passed");
