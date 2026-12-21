# 查询工具契约（MCP 优先，REST 等效）

分析只读四工具 + REST 等价通道。认证/scope/envelope 与建模 skill 的 REST-API.md 相同（PAT `whonto_` 前缀，`object:read` 覆盖本文件全部操作）。

## MCP 工具 ↔ REST 对照

| MCP 工具 | REST 端点 |
| --- | --- |
| `run.search_objects` | `POST /api/v1/projects/{projectId}/object-query/search` |
| `run.get_object` | `GET /api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}` |
| `run.aggregate_objects` | `POST /api/v1/projects/{projectId}/object-query/aggregate` |
| `run.traverse_objects` | `POST /api/v1/projects/{projectId}/object-query/traverse` |
| （对象关联分页） | `GET /api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}/links` |
| `ontology.list_object_types` / `get_object_type` | `GET .../ontology/object-types`（REST 无 includeProperties，属性单独查） |

## run.search_objects

```
filters: [{property, operator, value}]          // AND 平铺
where:   {kind, operator, property, value, children}  // 嵌套（GROUP: AND/OR/NOT; PREDICATE: 见下），与 filters 互斥
operator（谓词）: EQ NE GT GTE LT LTE CONTAINS IN EXISTS   // IN 传数组; EXISTS 省略 value; 比较类仅数值/日期
text:    关键词（primaryKey 与属性全文包含）
sortBy/sortDirection: 属性 code 或 createdAt/updatedAt/primaryKey; ASC|DESC
page/size: 0 起 / 1-200（窗口上限 10000）
```

where 示例（"VIP 客户或名叫 Alpha 的客户"）：

```json
{"kind":"GROUP","operator":"OR","children":[
  {"kind":"PREDICATE","operator":"EQ","property":"level","value":"VIP"},
  {"kind":"PREDICATE","operator":"EQ","property":"name","value":"Alpha Customer"}]}
```

REST body（同语义）：`{"objectTypeId":"...","where":<同上>,"sort":[{"field":"createdAt","direction":"DESC"}],"page":0,"size":50}`

## run.aggregate_objects

```
metrics: [{type: COUNT|SUM|AVG|CONDITIONAL_COUNT, property, operator?, value?}]   // 1-10 个
  - COUNT 无需 property; SUM/AVG 需数值属性; CONDITIONAL_COUNT 需 operator(EQ..LTE)+value，仅数值比较
filters: 与 search 相同的 AND 平铺
timeWindow: {property: createdAt|updatedAt|日期属性, interval: DAY|WEEK|MONTH, range: 7d|30d|90d|qtd}
groupBy: {type: PROPERTY(维度属性)|DATE_BUCKET(日期属性, interval 必填)}
maxBuckets: 1-200（默认 60）
```

返回（REST 与 MCP 同构）：

```json
{"buckets":[{"key":"VIP","values":{"COUNT":12,"SUM_amount":300}}],
 "objectCount":14, "truncated":false, "truncatedEnd":null, "skippedValues":{"SUM_amount":1}}
```

- 桶排序：PROPERTY 按计数降序（`(missing)` 恒排最后）；DATE_BUCKET 按时间升序。
- 截断：PROPERTY 超 maxBuckets 保留计数最高前缀（truncatedEnd=TOP）；DATE_BUCKET 保留最近后缀（LATEST）。
- 时间桶 key 为桶起点 ISO 日期（`2026-09-01`）。
- 容量：PostgreSQL 部署下聚合下推为 SQL，无 10k 候选上限；`OBJECT_QUERY_TOO_BROAD` 只会在内存兜底引擎
  （非 PostgreSQL 或 `whartonto.analysis.aggregation.pushdown-enabled=false`）出现。

## run.traverse_objects

```
objectTypeId + objectKey（search/get 结果里的 opaque key，URL-safe base64）
direction: BOTH|OUTGOING|INCOMING（默认 BOTH）
linkTypeIds?: 跟随的链接类型（默认全部）
maxDepth: 1-3（默认 1）; maxNodes: 1-500（默认 100）
```

返回 `{nodes:[{depth, object...}], edges:[{linkTypeId, direction, depth}], truncated, reachedDepth}`；`truncated=true` 时说明影响面超出节点上限，建议缩小 direction/depth 或加 linkTypeIds 过滤。

## 桶下钻（aggregate → search 反查）

聚合桶 key 不是对象 id；下钻 = 用同样 filters + 桶属性 EQ 桶 key 的 search：

```
aggregate: groupBy=PROPERTY(level), filters=[status EQ 已支付]
  └─ 桶 key "VIP" 下钻:
search: filters=[status EQ 已支付, level EQ "VIP"], sortBy=updatedAt DESC
```

DATE_BUCKET 桶 key（如 `2026-09-01`）下钻用 GTE 桶起点 + LT 下一桶起点（间隔按 interval 推进；WEEK 为周一）。

## 权限与错误

- 权限：ANALYTICS_READ 或 OBJECT_EXPLORE（项目级）；PAT scope `object:read`。
- 错误码两通道一致，自纠错表见 SKILL.md；REST 响应 envelope `{"success","data","errorCode","message"}`。
- 审计：MCP 调用全量入 audit_event（resource_type=MCP_TOOL）。
