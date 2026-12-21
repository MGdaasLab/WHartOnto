---
name: whartonto-data-access
description: >-
  Use when connecting data sources and mapping ontology object types to
  datasets/fields on WhartOnto — 数据源接入、连接测试、表结构探测、
  字段映射草稿、映射推断与校验、对象查不到数据.
  Not for ontology modeling (whartonto-domain-modeling), action design, or querying.
compatibility: >-
  MCP（whartonto server）或 REST 直连；需 INTEGRATION_READ / INTEGRATION_MANAGE /
  MAPPING_EDIT；映射激活与 apply 必须控制台/REST 人工完成
metadata:
  author: mgdaas
  version: "1.0.0-draft"
---

# WhartOnto 数据接入

把“已确认的业务数据源 + 已发布对象类型”接成“可查询的真实对象”。**MCP 只到映射草稿**；激活与物化是人工步骤。

## 0. 定位与产出

- **输入**：建模方案表中的“对象类型 ↔ 业务数据源/表”；已发布对象类型；数据源连接信息。
- **产出**：数据源 → 数据集/字段 → 映射草稿（可推断）→ 激活指引 → 物化后抽样验证。
- **不做**：本体建模、动作设计、查询分析；不代替人工激活；不编造表名/字段名。

## 1. 前置检查（缺一不接）

| 检查 | 缺失时 |
| --- | --- |
| 对象类型已发布到 main | 回建模包，G1 后再接 |
| 业务数据源已确认（哪张表/接口） | 回发现/建模阶段确认 |
| 连接信息与账号权限 | 找管理员/数据 owner |
| 主键属性已定义 | 回建模补主键 |
| 数据量、同步方式、脱敏要求 | 先确认再动 |

## 2. 能力边界（MCP vs REST/控制台）

| 操作 | MCP | REST / 控制台 |
| --- | --- | --- |
| 列数据源 | ✅ `intg.list_datasources` | ✅ |
| 测试未保存的连接配置 | ✅ `intg.test_connection` | ✅ |
| 注册数据源 | ❌ | ✅ `POST /data-sources` |
| 测试已注册数据源 | ❌ | ✅ `POST /data-sources/{id}/test-connection` |
| 探测 schema（已注册） | ✅ `intg.discover_schema`（**只返回数据集，不含字段**） | ✅ |
| 列数据集 | ✅ `intg.list_datasets`（无字段） | ✅ |
| 列字段 | ❌ | ✅ `GET /datasets/{id}/fields` |
| 创建/修改映射定义 | ❌ | ✅ `POST/PUT /ontology-mappings` |
| 读/存映射草稿 | ✅ `intg.get_mapping_draft` / `save_mapping_draft` | ✅ |
| 校验/apply 草稿、激活、归档 | ❌ | ✅ 控制台/REST 人工 |
| 物化/水合 | ❌ | 控制台（映射详情页触发） |
| 抽样查询对象 | ✅ `run.search_objects` | ✅ |

权限：读 `INTEGRATION_READ`；测试/探测 `INTEGRATION_MANAGE`；映射创建/编辑/激活 `MAPPING_EDIT`；对象查询 `OBJECT_EXPLORE`。

## 3. 数据源（`DATASOURCES.md`）

支持 `postgresql / mysql / oracle / sqlserver`。

1. `intg.list_datasources` 看是否已注册；
2. 未注册：`intg.test_connection` 用未保存配置先试（host/port/database/username/password），通过后由人工在控制台/REST 注册；
3. 已注册：`POST /data-sources/{id}/test-connection` 验证；
4. `intg.discover_schema` 探测表结构（持久化快照 + 数据集；**不返回字段**）；
5. 字段用 `GET /datasets/{id}/fields` 获取。

不要记录/回显明文密码；连接测试通过 ≠ 账号对目标表有 SELECT 权限。

## 4. 映射推断与草稿（`MAPPING.md`）

映射状态：`DRAFT / ACTIVE / ARCHIVED`。新建映射为 DRAFT；激活后 ACTIVE；修改 ACTIVE 映射走 shadow draft（prepare → save → validate → apply）。

推断步骤：

1. 取对象类型属性（`ontology.get_object_type`：code/type/required/主键）；
2. 取数据字段（REST `/datasets/{id}/fields`；或用用户给的表结构）；
3. 生成候选映射表：属性 ↔ 字段、置信度（高/中/低）、理由；
4. 用户确认；主键必须映射为 `PRIMARY_KEY`；
5. `intg.save_mapping_draft` 保存草稿（传回 `baseMappingUpdatedAt` 原值）；
6. 人工在控制台/REST 校验、apply/激活。

**字段角色实际值**：`PRIMARY_KEY / PROPERTY / REFERENCE_KEY / EVENT_TIMESTAMP`（MCP 描述里的 `KEY/VALUE` 是过时说明）。
**关系方向实际值**：`OUTGOING / INCOMING`（MCP 描述里的 `FORWARD/REVERSE` 是过时说明）；孤儿策略只支持 `DEFER`。

## 5. 激活与物化（`ACTIVATION.md`）

- MCP 只保存草稿；**激活/apply 必须人工**（控制台或 `POST /ontology-mappings/{id}/activate`、`POST /{id}/draft/apply`）。
- 激活会做映射校验：至少一个 `PRIMARY_KEY`、同一属性不重复、源字段属于数据集快照、目标属性属于对象类型、类型兼容、关系映射方向/端点/身份属性匹配。
- 激活只改变状态；**数据物化由 Funnel 水合运行完成**，必须查看运行状态与写入行数，不能承诺“激活即有数据”。

## 6. 抽样验证（G3）

物化后用 `run.search_objects` 抽样：

- 对象 count 与源表 count 对齐（允许可解释差异）；
- 主键非空且唯一；
- 关键字段非空、类型/枚举正确；
- 抽样 3-5 条与源数据逐字段比对；
- 记录“源 count / 对象 count / 抽样结果”。

查不到数据时按 `ACTIVATION.md` §排查表：连接 → 数据集 → 映射状态（DRAFT vs ACTIVE）→ 水合运行 → 对象类型发布 → 过滤/权限。

## 7. 错误自纠错

| 错误码 | 原因 | 处置 |
| --- | --- | --- |
| `DATA_SOURCE_NOT_FOUND` | 数据源不存在/无权限 | 重新 list，确认项目 |
| `SCHEMA_DISCOVERY_FAILED` | 连接/权限/驱动 | 先 test_connection，查账号/schema |
| `DATASET_NOT_FOUND` | 数据集不存在 | 重新 discover/list |
| `DATA_FIELD_NOT_FOUND` | 字段不属于该数据集/快照 | 重新取字段，刷新快照 |
| `INVALID_MAPPING_FIELD_ROLE` | 角色值不对 | 用 PRIMARY_KEY/PROPERTY/REFERENCE_KEY/EVENT_TIMESTAMP |
| `INVALID_MAPPING_REQUEST` | 字段缺失/方向/策略不支持 | 按 §4 实际值修正 |
| `ONTOLOGY_PROPERTY_NOT_FOUND` | 属性不属于目标类型 | 回建模补属性/换属性 |
| `MAPPING_DRAFT_NOT_FOUND` | 未 prepare 草稿 | 先 `POST /{id}/draft` |
| `MAPPING_DRAFT_OUTDATED` | ACTIVE 映射已变/快照过期 | 重新 get draft，重做候选 |
| `MAPPING_VALIDATION_FAILED` | 主键/类型/重复/关系不合法 | 按校验错误逐条修 |
| `MAPPING_STATUS_INVALID` | 状态不允许（已归档/非 DRAFT） | 查状态，必要时新建 |
| `MAPPING_UPDATE_ACTIVE_RUN` | 水合运行中 | 等运行结束再改 |

## 8. 汇报模板

```
数据源：名称/类型/注册状态/连接测试结果
数据集：dataset code / schemaSnapshotId / 字段数
映射：mappingId/状态（DRAFT/ACTIVE）/字段数/关系数/校验结果
激活：谁激活/何时/是否 apply
物化：水合运行状态/写入行数
抽样：源 count vs 对象 count / 3-5 条样例 / 未解决问题
```

## 9. 红牌

| 想法/行为 | 纠正 |
| --- | --- |
| “先接上再说，业务数据源后面确认” | 先确认对象↔表，再接入 |
| 猜表名/字段名 | 探测或让用户给结构；不猜 |
| 把 DRAFT 映射当生效 | 只有 ACTIVE 才可能物化 |
| “激活了数据就有了” | 激活≠物化；查水合写入行数 |
| 用 MCP 描述里的 KEY/VALUE、FORWARD/REVERSE | 实际是 PRIMARY_KEY/…、OUTGOING/INCOMING |
| 没抽样就承诺可查 | 先 G3 抽样 |
| 越权激活/归档 | 交人工控制台/REST |
| 记录明文密码 | 只存引用/密钥，不回显 |

## 10. references 索引

`DATASOURCES`（连接/探测/注册/字段获取）/ `MAPPING`（映射推断/草稿/校验/漂移）/ `ACTIVATION`（激活/物化/抽样/排查）
