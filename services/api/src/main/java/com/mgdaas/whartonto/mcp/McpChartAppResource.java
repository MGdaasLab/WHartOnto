package com.mgdaas.whartonto.mcp;

import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpSchema;

import java.util.List;
import java.util.Map;

/**
 * MCP Apps (SEP-1865, io.modelcontextprotocol/ui) 的 whartonto 图表 UI 资源。
 *
 * <p>单一静态模板资源 {@code ui://whartonto/chart}：宿主按工具
 * {@code _meta.ui.resourceUri} 指过来，resources/read 返回完整自包含 HTML
 * ({@code text/html;profile=mcp-app})。模板不携带数据——聚合结果通过
 * {@code ui/notifications/tool-result} 的 structuredContent 送达（spec 的
 * "模板与数据分离"设计），因此一份模板服务所有聚合形态（KPI/趋势/分组）。
 *
 * <p>HTML 结构（服务端确定性生成，无外部依赖）：
 * <ul>
 *   <li>宿主渲染层：等待 ui/initialize 完成 → 消费 tool-result.structuredContent
 *       → 按 buckets 形态渲染 KPI / 横向条 / 趋势 SVG（与 TEMPLATES.md 参考实现同构）；</li>
 *   <li>通信层：JSON-RPC 2.0 over postMessage（规范示例的最小实现），
 *       握手后上报 ui/notifications/size-changed 自适应高度；</li>
 *   <li>披露纪律：truncated/truncatedEnd/skippedValues/(missing) 桶如实渲染，不静默丢弃。</li>
 * </ul>
 *
 * <p>CSP：默认全面禁外联（connect-src 'none'），_meta.ui.csp 显式给空——
 * 模板完全自包含，不需要任何外部域。
 */
final class McpChartAppResource {

    static final String URI = "ui://whartonto/chart";
    static final String MIME_TYPE = "text/html;profile=mcp-app";

    private McpChartAppResource() {
    }

    static McpServerFeatures.SyncResourceSpecification specification() {
        McpSchema.Resource resource = McpSchema.Resource.builder()
                .uri(URI)
                .name("whartonto_chart")
                .title("WhartOnto Analytics Chart")
                .description("Interactive chart view for run.aggregate_objects results "
                        + "(KPI / trend / breakdown) with disclosure signals rendered.")
                .mimeType(MIME_TYPE)
                .meta(Map.of("ui", Map.of(
                        "csp", Map.of(),
                        "prefersBorder", true)))
                .build();
        return new McpServerFeatures.SyncResourceSpecification(resource, McpChartAppResource::read);
    }

    private static McpSchema.ReadResourceResult read(
            McpSyncServerExchange exchange, McpSchema.ReadResourceRequest request) {
        return new McpSchema.ReadResourceResult(List.of(new McpSchema.TextResourceContents(
                request.uri(), MIME_TYPE, html(), Map.of("ui", Map.of("csp", Map.of())))));
    }

    /** 完整自包含 HTML：无外链、无字体、无库；全部样式/脚本内联。 */
    static String html() {
        return """
                <!DOCTYPE html>
                <html lang="zh-CN">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>WhartOnto Chart</title>
                <style>
                :root { color-scheme: light dark; }
                body { margin: 0; font-family: system-ui, 'Segoe UI', 'Microsoft YaHei', sans-serif;
                       color: #1e293b; background: transparent; }
                .card { padding: 12px 14px; }
                h3 { margin: 0 0 2px; font-size: 14px; }
                .sub { color: #64748b; font-size: 12px; margin-bottom: 10px; }
                .kpis { display: flex; gap: 10px; flex-wrap: wrap; }
                .kpi { flex: 1 1 120px; border: 1px solid #e2e8f0; border-radius: 10px; padding: 10px 12px; }
                .kpi .label { color: #64748b; font-size: 12px; }
                .kpi .value { font-size: 24px; font-weight: 600; margin-top: 2px; }
                .kpi .sub { margin: 2px 0 0; }
                .bar-row { display: flex; align-items: center; gap: 8px; margin: 6px 0; }
                .bar-key { width: 96px; text-align: right; font-size: 12px; flex: none;
                           overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
                .bar-track { flex: 1; background: #eef2f7; border-radius: 6px; height: 24px; position: relative; }
                .bar-fill { height: 24px; border-radius: 6px; background: #2563eb; min-width: 0; }
                .bar-val { font-size: 12px; font-weight: 600; flex: none; }
                .note { background: #fef9c3; border: 1px solid #fde047; color: #854d0e;
                        border-radius: 6px; padding: 4px 8px; font-size: 11px; margin-top: 8px; }
                .empty { color: #64748b; font-size: 13px; padding: 16px 0; }
                svg text { font-family: inherit; }
                </style>
                </head>
                <body>
                <div class="card" id="app">
                  <div class="empty">Waiting for data…</div>
                </div>
                <script>
                (function () {
                  "use strict";
                  var app = document.getElementById("app");
                  var latest = null;

                  function fmt(n) {
                    if (typeof n !== "number" || !isFinite(n)) return String(n);
                    return n.toLocaleString("zh-CN");
                  }

                  function el(tag, cls, text) {
                    var node = document.createElement(tag);
                    if (cls) node.className = cls;
                    if (text !== undefined) node.textContent = text;
                    return node;
                  }

                  // ---- 渲染：structuredContent = AggregationResult ----
                  function render(result) {
                    app.textContent = "";
                    if (!result || !Array.isArray(result.buckets) || result.buckets.length === 0) {
                      app.appendChild(el("div", "empty", "该口径下无数据"));
                      return;
                    }
                    var subtitle = [];
                    if (typeof result.objectCount === "number") subtitle.push(fmt(result.objectCount) + " objects");
                    var head = el("h3", null, titleOf(result));
                    if (subtitle.length) {
                      var wrap = el("div");
                      wrap.appendChild(head);
                      wrap.appendChild(el("div", "sub", subtitle.join(" · ")));
                      app.appendChild(wrap);
                    } else {
                      app.appendChild(head);
                    }
                    var kpi = !result.groupBy || !result.groupBy.type;
                    if (kpi) renderKpis(result); else renderBars(result, !isDateBucket(result));
                    renderNotes(result);
                    reportSize();
                  }

                  function titleOf(result) {
                    var metrics = (result.metrics || []).map(function (m) {
                      return m.type + (m.property ? "(" + m.property + ")" : "");
                    }).join(", ");
                    return metrics ? "Aggregation · " + metrics : "Aggregation";
                  }

                  function isDateBucket(result) {
                    return result.groupBy && result.groupBy.type === "DATE_BUCKET";
                  }

                  function valueKeys(bucket) {
                    return Object.keys(bucket.values || {}).sort();
                  }

                  function renderKpis(result) {
                    var row = el("div", "kpis");
                    result.buckets.forEach(function (bucket) {
                      valueKeys(bucket).forEach(function (key) {
                        if (key === "COUNT") return;
                        var card = el("div", "kpi");
                        card.appendChild(el("div", "label", key));
                        card.appendChild(el("div", "value", fmt(bucket.values[key])));
                        row.appendChild(card);
                      });
                    });
                    if (!row.childNodes.length) {
                      var bucket = result.buckets[0];
                      var card = el("div", "kpi");
                      card.appendChild(el("div", "label", "COUNT"));
                      card.appendChild(el("div", "value", fmt((bucket.values || {}).COUNT || 0)));
                      row.appendChild(card);
                    }
                    app.appendChild(row);
                  }

                  function renderBars(result, isPropertyBucket) {
                    var buckets = result.buckets;
                    var keyOf = function (bucket) {
                      return valueKeys(bucket).filter(function (k) { return k !== "COUNT"; })[0]
                        || "COUNT";
                    };
                    var max = 1;
                    buckets.forEach(function (bucket) {
                      var v = Number((bucket.values || {})[keyOf(bucket)]) || 0;
                      if (v > max) max = v;
                    });
                    var total = 0;
                    buckets.forEach(function (bucket) {
                      total += Number((bucket.values || {})[keyOf(bucket)]) || 0;
                    });
                    buckets.forEach(function (bucket) {
                      var value = Number((bucket.values || {})[keyOf(bucket)]) || 0;
                      var row = el("div", "bar-row");
                      var key = el("div", "bar-key", bucket.key === undefined ? "" : String(bucket.key));
                      if (bucket.key === "(missing)") key.style.color = "#94a3b8";
                      var track = el("div", "bar-track");
                      var fill = el("div", "bar-fill");
                      fill.style.width = (max > 0 ? (value / max) * 100 : 0) + "%";
                      if (bucket.key === "(missing)") fill.style.background = "#94a3b8";
                      track.appendChild(fill);
                      var pct = total > 0 && isPropertyBucket
                        ? " · " + ((value / total) * 100).toFixed(1) + "%" : "";
                      var val = el("div", "bar-val", fmt(value) + pct);
                      row.appendChild(key); row.appendChild(track); row.appendChild(val);
                      app.appendChild(row);
                    });
                  }

                  function renderNotes(result) {
                    if (result.truncated) {
                      var endText = result.truncatedEnd === "LATEST"
                        ? "仅展示最近 N 个数据点（更早的被裁掉）"
                        : "仅展示计数前 N 的分组（长尾被裁掉）";
                      app.appendChild(el("div", "note", "截断：" + endText));
                    }
                    var skipped = result.skippedValues || {};
                    Object.keys(skipped).forEach(function (key) {
                      app.appendChild(el("div", "note",
                        fmt(skipped[key]) + " 条记录因属性缺失/非数值未计入 " + key));
                    });
                  }

                  // ---- 通信：JSON-RPC 2.0 over postMessage（spec 最小宿主客户端）----
                  function send(msg) { window.parent.postMessage(msg, "*"); }
                  var nextId = 1;
                  function request(method, params) {
                    var id = nextId++;
                    return new Promise(function (resolve) {
                      function onMessage(event) {
                        if (event.data && event.data.id === id) {
                          window.removeEventListener("message", onMessage);
                          resolve(event.data);
                        }
                      }
                      window.addEventListener("message", onMessage);
                      send({ jsonrpc: "2.0", id: id, method: method, params: params || {} });
                    });
                  }

                  function reportSize() {
                    send({
                      jsonrpc: "2.0", method: "ui/notifications/size-changed",
                      params: { width: document.documentElement.scrollWidth,
                                height: document.documentElement.scrollHeight }
                    });
                  }

                  window.addEventListener("message", function (event) {
                    var data = event.data;
                    if (!data || data.jsonrpc !== "2.0") return;
                    if (data.method === "ui/notifications/tool-result" && data.params) {
                      latest = data.params.structuredContent || null;
                      render(latest);
                    }
                  });

                  request("ui/initialize", {
                    protocolVersion: "2026-01-26",
                    clientInfo: { name: "whartonto-chart", version: "1.0.0" },
                    capabilities: {}
                  }).then(function () {
                    send({ jsonrpc: "2.0", method: "ui/notifications/initialized" });
                    if (latest) render(latest);
                    reportSize();
                  });

                  window.addEventListener("resize", reportSize);
                })();
                </script>
                </body>
                </html>
                """;
    }
}
