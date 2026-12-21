# 激活、物化与抽样验证（ACTIVATION）

## 1. 激活不是 MCP 操作

| 场景 | 操作 |
| --- | --- |
| 新建 DRAFT 映射 → ACTIVE | `POST /api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate`（控制台/REST，人工） |
| ACTIVE 映射修改 | prepare draft → save → `POST /{id}/draft/validate` → `POST /{id}/draft/apply`（人工） |
| 归档 | `POST /{id}/archive`（人工；活跃水合时拒绝） |

MCP `intg.save_mapping_draft` 只保存草稿，**不激活、不 apply、不触发物化**。skill 不越权。

## 2. 激活前置

- 映射至少一个 `PRIMARY_KEY`；
- 字段/类型/关系校验通过（见 `MAPPING.md` §5）；
- ACTIVE 映射未被并发修改（`MAPPING_DRAFT_OUTDATED`）；
- 没有活跃水合运行（`MAPPING_UPDATE_ACTIVE_RUN`）。

## 3. 激活后发生什么

- 映射状态变为 ACTIVE，记录审计 `ONTOLOGY_MAPPING_ACTIVATED`；
- **数据物化由 Funnel 水合运行完成**，不是激活本身：按直接映射触发数据集版本与 Funnel 注水写入对象。
- 必须查看运行状态与**写入行数**；状态成功 ≠ 写入成功（可能 0 行/被过滤/主键冲突）。

## 4. 物化后抽样（G3）

1. `run.search_objects` 取样本（size 5-10）；
2. 与源表 count 对比，记录差异；
3. 校验：主键非空唯一、关键字段非空、类型/枚举正确、日期/金额格式；
4. 逐字段比对 3-5 条；
5. 通过后记录 G3 证据（源 count / 对象 count / 样本 ID）。

## 5. 查不到数据：分层排查

| 层 | 检查 | 平台特有 |
| --- | --- | --- |
| 连接 | host/port/db/账号/SELECT 权限 | test_connection 通过 ≠ 数据可查 |
| 数据集 | 表/视图存在、过滤条件、同步模式/水位 | discover 快照是否当前 |
| 映射 | 状态是否 ACTIVE；主键/类型/关系 | **DRAFT 不生效；不是 git 发布** |
| 激活 | 是否已 activate/apply；校验是否通过 | MCP 只存草稿 |
| 物化 | 水合运行状态、写入行数 | 激活≠物化 |
| 对象类型 | 是否已发布到 main | 分支类型运行时不可见 |
| 查询 | 过滤条件、权限、字段空值 | 403 vs 空列表要分开 |

按“源 count → 数据集 → 映射状态 → 水合运行 → 对象 count”二分，不先重跑全量/重建索引。

## 6. 修复顺序

1. 只读定位断点，一次只改一个变量；
2. 映射问题走草稿 → 校验 → apply/activate（人工）；
3. 物化问题先单分区/小批量重跑，确认写入行数；
4. 重建索引/全量重跑最后做，且先确认物化侧数据齐全；
5. 生产操作低峰、限流、记录变更前后 count。

## 7. G3 判定

- [ ] 映射 ACTIVE（或 apply 完成）
- [ ] 水合运行成功且写入行数 >0
- [ ] 抽样对象可查、主键/字段正确
- [ ] 源 count 与对象 count 差异可解释
- [ ] 记录样本与证据

未满足不承诺“数据已接入”。

## 8. 反模式

- 把激活当物化完成；
- 只看任务状态不看写入行数；
- 草稿未 apply 就查数据；
- 数据空就重建索引/全量重跑；
- 越权激活/归档；
- 抽样只看列表条数，不看字段正确性。
