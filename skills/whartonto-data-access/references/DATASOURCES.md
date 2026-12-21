# 数据源连接与探测（DATASOURCES）

## 1. 支持类型

`postgresql / mysql / oracle / sqlserver`（MCP `intg.test_connection` 的 type 枚举）。

驱动已随 API 打包；连接配置 JSON 示例（具体字段以控制台/驱动为准）：

```json
{"host":"db.example.com","port":3306,"database":"expense","username":"readonly","password":"***"}
```

## 2. 连接测试

| 场景 | 方式 |
| --- | --- |
| 未注册，先试配置 | `intg.test_connection`（不保存，可反复试错） |
| 已注册 | `POST /api/v1/projects/{projectId}/data-sources/{sourceId}/test-connection` |
| 注册 | `POST /api/v1/projects/{projectId}/data-sources`（人工/控制台） |

**注意**：连接测试只证明网络可达、认证通过、能执行探活语句；**不证明**账号对目标 schema/表有 SELECT、不证明连的是目标库。测试失败先查 host/port/database、账号、网络策略（控制台与 worker 可能不同进程）。

## 3. 探测 schema

`intg.discover_schema`（需已注册数据源，`INTEGRATION_MANAGE`）：

- 返回 `snapshotId` + `datasets[]`（`DatasetSummary`：id/datasetType/externalName/schemaSnapshotId/syncMode）；
- **不返回字段**；字段用 `GET /api/v1/projects/{projectId}/datasets/{datasetId}/fields`；
- 探测会持久化 schema 快照与数据集，字段属于该快照；快照变化后旧字段 ID 失效。

字段示例：

```json
[{"id":"...","datasetId":"...","schemaSnapshotId":"...","code":"claim_no",
  "name":"报销单号","dataType":"string","nullable":false,"ordinal":1,"rawType":"varchar(64)"}]
```

## 4. 数据集

`intg.list_datasets` 返回数据集摘要（无字段）；字段必须走 REST。不要用 `externalName` 猜字段。

## 5. 权限

| 操作 | 权限 |
| --- | --- |
| 列数据源/数据集/映射 | `INTEGRATION_READ` |
| 测试连接、探测 schema | `INTEGRATION_MANAGE` |
| 映射创建/编辑/激活 | `MAPPING_EDIT` |

MCP 工具声明 scope：list 为 `integration:read`；test/discover/save draft 为 `integration:write`；get draft 声明 `integration:read` 但服务端要求 `MAPPING_EDIT`。

## 6. 反模式

- 把连接测试通过当成“数据可查”；
- 用 `externalName`/经验猜表名、字段名；
- 未确认业务数据源就注册/探测；
- 在对话里回显密码或完整连接串；
- 探测后不记录 `snapshotId`，后续映射对不上字段。
