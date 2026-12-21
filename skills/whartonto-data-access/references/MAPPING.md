# 映射推断与草稿（MAPPING）

## 1. 生命周期（关键：不是 git 发布）

| 状态 | 含义 | 操作 |
| --- | --- | --- |
| `DRAFT` | 新建/待激活的映射 | 校验后 `activate` |
| `ACTIVE` | 生效映射，可被水合使用 | 修改走 shadow draft → apply |
| `ARCHIVED` | 归档，不可再激活 | 只读/追溯 |

- 新建映射：`POST /ontology-mappings`（REST/控制台；MCP 无创建工具）→ DRAFT → `POST /{id}/activate`（人工）→ ACTIVE。
- 修改 ACTIVE：`POST /{id}/draft`（prepare）→ 读/存草稿 → `POST /{id}/draft/validate` → `POST /{id}/draft/apply`（人工）。
- MCP 只能读/存草稿；**validate/apply/activate 必须人工**。

## 2. MCP 读者注意

- `intg.get_mapping_draft` / `intg.save_mapping_draft` 面向数据集字段映射（绑定 `datasetId` + `schemaSnapshotId`）。
- `save` 必须传回 `get` 返回的 `baseMappingUpdatedAt` 原值；ACTIVE 映射变过会 `MAPPING_DRAFT_OUTDATED`。
- 草稿字段结构：`{sourceFieldId, targetPropertyId, fieldRole, transformExpression}`。
- 关系映射结构：`{linkTypeId, sourceFieldId, direction, orphanPolicy}`。

## 3. 字段角色与方向（MCP 描述有漂移）

| 概念 | 实际值 | MCP 描述 |
| --- | --- | --- |
| fieldRole | `PRIMARY_KEY` / `PROPERTY` / `REFERENCE_KEY` / `EVENT_TIMESTAMP` | `KEY/VALUE`（错误） |
| link direction | `OUTGOING` / `INCOMING` | `FORWARD/REVERSE`（错误） |
| orphanPolicy | 仅 `DEFER` | 未写 |

以实际值为准；传错会 `INVALID_MAPPING_FIELD_ROLE` / `INVALID_MAPPING_REQUEST`。

## 4. 映射推断

1. 取对象类型属性（`ontology.get_object_type`）：code、type、required、主键属性；
2. 取字段（REST `/datasets/{id}/fields` 或用户给的结构）；
3. 候选打分：
   - 高：code 完全一致 / 主键属性 ↔ 主键字段；
   - 中：名称同义、类型兼容（string↔varchar、number↔decimal、date↔date/datetime）；
   - 低：仅名称相似/需要 transform；列入待确认；
4. 输出候选表，**用户确认后才写草稿**；
5. 主键必须且只能映射一个 `PRIMARY_KEY`；
6. 同一目标属性不能重复映射；
7. 必填属性无来源时列缺口（回建模或补默认值），不要留空蒙混。

## 5. 校验规则（激活/apply 会执行）

- 至少一个 `PRIMARY_KEY`；
- 同一本体属性不能重复映射；
- 源字段必须属于映射 dataset + 当前 schemaSnapshot；
- 目标属性必须属于映射 objectType；
- 字段类型与属性类型兼容；
- 关系映射：方向与端点匹配、引用对象类型的身份属性匹配、引用字段必须是标量、类型兼容、孤儿策略 `DEFER`；
- 有活跃水合运行时禁止更新（`MAPPING_UPDATE_ACTIVE_RUN`）。

## 6. 常见错误码

| 错误 | 处置 |
| --- | --- |
| `MAPPING_DRAFT_NOT_FOUND` | 先 `POST /{id}/draft` prepare |
| `MAPPING_DRAFT_OUTDATED` | 重新 get draft；不要沿用旧 `baseMappingUpdatedAt` |
| `MAPPING_VALIDATION_FAILED` | 按校验返回逐条修（主键/重复/类型/关系） |
| `INVALID_MAPPING_FIELD_ROLE` | 用实际 fieldRole 值 |
| `INVALID_MAPPING_REQUEST` | 检查方向/策略/必填字段 |
| `MAPPING_STATUS_INVALID` | 查状态（ARCHIVED 不可激活；非 DRAFT 不可直接改） |

## 7. 权限

读草稿要求 `MAPPING_EDIT`（不是只读权限）；保存草稿 `MAPPING_EDIT`。不要假设 `INTEGRATION_READ` 能读写草稿。

## 8. 反模式

- 把 DRAFT 当生效；
- 用 MCP 描述里的 `KEY/VALUE`、`FORWARD/REVERSE`；
- 未拿字段清单就推断映射；
- 主键映射为空/重复/可空；
- 忽略 rebase warnings；
- 在 ACTIVE 映射上直接改（必须走 shadow draft）。
