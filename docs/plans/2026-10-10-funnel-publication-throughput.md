# 技术方案：funnel publication 吞吐优化（WHONTO-113）

- 分支：`fix/funnel-publication-throughput`（worktree `.worktrees/fix-funnel-publication-throughput`，基于 `feature/remove-object-type-icon`，随该线合入 master）
- 关联缺陷：WHONTO-113（严重）
- 状态：待评审

## 1. 问题

生产量级数据（实测 57,000 行 customer）水合 publication 阶段 >15 分钟未完成，全量约 200 万行预估 8-10 小时。

### 根因（代码级）

`ObjectPublisher.publish()`（`runtime/service/ObjectPublisher.java:70`，单 `@Transactional`）对每个 candidate 逐行执行：

| # | 操作 | mapper |
| --- | --- | --- |
| 1 | 行锁查在档对象 | findObjectForUpdate |
| 2 | 插对象记录 | insertObjectRecord |
| 3 | 写来源状态 | upsertObjectSourceState |
| 4 | 删旧贡献 | deleteObjectPropertyContributions |
| 5 | 逐属性插贡献（N 次） | insertObjectPropertyContribution |
| 6 | 读全部贡献 | findObjectPropertyContributions |
| 7 | 清 winner | clearObjectPropertyWinners |
| 8 | 逐属性标 winner（N 次） | markObjectPropertyWinner |
| 9 | 查活动 action 编辑 | findActiveObjectPropertyEdits |
| 10 | 更新/刷新记录 | updateObjectRecord / refreshObjectObservation |
| 11 | 插变更日志 | insertObjectChangeLog |
| 12 | 插搜索 outbox | insertObjectSearchOutbox |

**每行 ≈ 10 + 2N 次独立 DB 往返**（N=属性数；customer 3 属性 → 16 次/行 → 57000 行 ≈ 91 万往返）。链接发布（`ObjectLinkPublisher.publish`，同事务内调用）同样逐行：每条链接查两端对象 + 插链接 + 状态 + 日志 ≈ 5 次往返，30 万链接更甚。

### 副作用（除慢之外）

- **大事务**：整个 run 一个事务。长时间持锁（每行 FOR UPDATE），即时查询被波动的锁等待拖慢；PG undo/WAL 压力大
- **不可见**：事务未提交前 `object_record` 查不到部分行，进度完全黑盒（只有心跳时间）
- **不耐磨**：中途失败全回滚，重试（retry 创建新 run 但复用 dataset_version → FunnelCandidateBuilder.materialize 重新物化、publication 从零）从零重灌

## 2. 目标与非目标

**目标**
1. 首灌吞吐 ≥ 10 倍提升：57,000 行 ≤ 2 分钟（PG 实测口径），30 万行工单 ≤ 15 分钟
2. 消除大事务：分段提交，锁持有时间从"整个 run"降到"单段"
3. 进度可见：任意时刻可查已发布行数/总行数
4. 断点续传：失败重试从断点继续，不重灌已发布对象
5. 保持全部既有语义（见 §4 不变量清单）

**非目标（本期不做）**
- 并行 worker / 多线程 publication（改动面大，独立立项）
- materialize（candidate 物化）阶段优化——已流式，57k 行 ≈ 3 分钟，占比小
- 数据源侧（NiFi/pipeline）改动
- 对外 API、错误码、审计事件格式变更

## 3. 方案设计

### 3.1 总体：两阶段发布 + 分段提交

```
publish(run)  ← 不再整体 @Transactional，改为编排层
 │
 ├─ loadCandidates(run, offset)          ← 按 published_offset 分页读（keyset 分页）
 │
 │  ┌─ 对每段（默认 5000 行，可配 whartonto.runtime.funnel.publish-segment-size）：
 │  │   TX-begin（REQUIRES_NEW，事务模板）
 │  │   ├─ 阶段A：NEW 快速路径（段内不存在的新对象，首灌时 ≈100%）
 │  │   │    1. 批查在档：SELECT ... WHERE (project_id, object_type_id, primary_key) IN (段内键)
 │  │   │    2. RuntimeBatchWriter 批量写：
 │  │   │       - object_record（带初始 winner 信息，见 3.3）
 │  │   │       - object_source_state（批 upsert）
 │  │   │       - object_property_contribution（转置批插，3.2）
 │  │   │       - object_change_log（批插，stable event id 不变 → 幂等）
 │  │   │       - object_search_outbox（批插）
 │  │   │    3. 心跳 + 进度：UPDATE funnel_run SET published_offset = 段尾（同事务）
 │  │   │    TX-commit
 │  │   └─ 阶段B：存量慢路径（段内已存在的对象，UPDATE/UNCHANGED）
 │  │        保持现有逐行逻辑（乐观锁版本推进、语义比较、overlay 重放敏感，且增量场景占比小）
 │  └─ 段循环直到读完
 │
 ├─ missing-row 处理（FULL_SNAPSHOT + DELETE_CONTRIBUTION，保持原逻辑）
 ├─ ObjectLinkPublisher.publish(run)（按 3.4 批量化）
 └─ completeFunnelRun（原逻辑，含 link 计数）
```

### 3.2 RuntimeBatchWriter（新组件）

`@Repository`，注入 `JdbcTemplate`（复用数据源），提供：

```java
batchInsertObjectRecords(List<ObjectRecord>)              // 多值 VALUES，rewriteBatched
batchUpsertSourceStates(List<ObjectSourceState>)          // PG: ON CONFLICT; H2: MERGE
batchInsertContributions(List<ObjectPropertyContribution>)// 转置批插（下详）
batchInsertChangeLogs(List<ObjectChangeLog>)              // 多值 VALUES
batchInsertSearchOutbox(List<ObjectSearchOutboxEvent>)    // 多值 VALUES
```

**贡献表转置批插**（本方案最细的点）：贡献按 (对象×属性) 展平，行数 = 段大小 × 属性数（5000×13=6.5 万行/段）。两种实现：

- **PG**：`INSERT INTO object_property_contribution (...) SELECT * FROM unnest(?::uuid[], ?::uuid[], ..., ?::int[], ?::boolean[])` —— 一条语句写整段贡献，参数按列并行数组传
- **H2（测试）**：动态多值 VALUES（`VALUES (?,?,..),(?,?,..)...`），段内子批（如 1000 行/语句）防语句超长

writer 内部按 500 行切 JDBC batch（`rewriteBatchedStatements=true` 时 PG 驱动会合并为极少次网络往返；连接串需确认该参数，见 §6 风险）。

**MyBatis 共存**：RuntimeMapper 保留（阶段B、链接对账、收尾仍用）；批量路径绕开 MyBatis 是刻意的——对象级动态 SQL 拼装成本与 TypeHandler 逐行调用正是要避开的。

**连接参数（调研确认，必备项）**：数据源 URL 加 `reWriteBatchedInserts=true`（基准实测 naive batch 16 万行/s → 29 万行/s，零代码 2.5×）。unnest 选型理由修正：吞吐与 multi-values 持平（~24 万行/s），真实价值是**绕开 PG 65K 参数上限**（贡献批插 5000 行 × 属性数会撞 multi-values 上限）+ 固定参数数带来稳定执行计划。

### 3.3 NEW 路径的正确性设计（关键决策）

新对象的完整语义链在批量路径内重建，不依赖"插完再读回来标 winner"：

1. **贡献 winner 一步到位**：批插贡献时，同批内按（property_code, source_priority）算好 winner，直接写 `winner=true/false`（新对象首灌无跨 mapping 竞争；若同段内出现同对象多贡献——不可能，candidate 按 primary_key 唯一约束去重过）
2. **effective_properties 直接计算**：新对象 base=effective=candidate.propertiesJson（无 overlay、无历史——首灌新对象必然如此），content_hash 沿用 candidate 的 SHA-256，object_version=1。**不调用** findObjectPropertyContributions/clearWinners/markWinner（这 3 类往返全部消失）
3. **action overlay 例外**：若 `findActiveObjectPropertyEdits` 批查（一次 IN 查询按 object_record id，新对象必然为空——action 编辑只存在于已发布对象上）返回非空，该对象降级走阶段B逐行（防御性，理论不触发）
4. **冲突检测保留**：同批内 distinct value >1 且 REJECT → 抛 FUNNEL_PROPERTY_CONFLICT（单 mapping 下不会发生，保留护栏）

**UPDATE/UNCHANGED（阶段B）不动的原因**：涉及 object_version 乐观锁推进、base 与 effective 语义比较、overlay 重放、FK 再同步——这些逻辑正确性靠逐行 FOR UPDATE 串行保证，首灌场景外占比低，收益/风险比不划算。

### 3.4 断点续传（决策变更点）

**锚点从 run 改为 dataset_version。** 事实依据：`MappingHydrationService.retry()` 复用同一 dataset_version 创建新 run；candidate 表挂在 run 上、新 run 会重新物化 candidate——所以"续传"必须能识别"该 version 下哪些对象已发布"。

实现：
- 迁移 **V62**：`funnel_run` 加 `published_offset BIGINT NOT NULL DEFAULT 0`（已发布的最大 source_row_number）；同步加 `dataset_version.last_published_offset`（跨 run 续传锚点，run 完成时回写）。**注意 repository 规约：不改历史迁移，新增 V62；H2 镜像 schema-v62.sql 同步**
- publish 开始时读 `dataset_version.last_published_offset` 作为起点，跳过 `source_row_number <= offset` 的 candidate
- 每段提交同事务更新两处：run.progress + dataset_version.last_published_offset
- 重试路径：新 run 物化 candidate 时跳过已发布行（FunnelCandidateBuilder 加 offset 参数），或 publish 端过滤（选后者，改动小——candidate 仍全量物化，仅发布跳过；物化 3 分钟可接受）
- **幂等护栏**：若重试发生在此方案部署前后的边界（旧数据已发布但无 offset 记录），stable event id + `INSERT ... ON CONFLICT DO NOTHING`（object_record 主键不同、但 primary_key 唯一索引兜底）保证重复发布不产生重复对象——既有唯一约束 `uk_object_record (project_id, object_type_id, primary_key)` 已存在（确认于 schema），批插遇冲突自动跳过并计入 unchanged

### 3.5 进度可见

- `funnel_run.published_offset / read_count` 既有端点即可暴露（FunnelRunSummary 增加字段，前端水合页面后续用，非本期）
- 每段提交时同步更新，监控查询实时可见（不再依赖事务可见性）

### 3.6 链接发布批量化

`ObjectLinkPublisher.publish()`：
- 端点解析：段内候选的 (source_pk ∪ target_pk) 一次 IN 查询两端类型 → Map
- 插链接：JDBC 批量 `INSERT ... ON CONFLICT DO NOTHING`（既有 insertObjectLinkIfAbsent 语义），命中的刷新观察批量 UPDATE
- 链接变更日志/来源状态：批量
- FULL_SNAPSHOT 对账（期望集 diff 删除）与 unresolved 挂起逻辑**完全不动**

### 3.7 配置项（新）

```yaml
whartonto:
  runtime:
    funnel:
      publish-segment-size: 5000     # 段大小（行）
      batch-insert-size: 500         # JDBC 子批
```

带上下限校验（FunnelWorkerProperties 同款 requirePositiveBounded 模式）。

## 4. 不变量清单（评审重点）

| # | 不变量 | 保持手段 |
| --- | --- | --- |
| 1 | object_version 乐观锁并发安全 | 阶段B原样；NEW 批插 version=1 无竞争 |
| 2 | 变更日志幂等（重试不重复） | stable event id + ON CONFLICT |
| 3 | 对象唯一性 | uk_object_record + ON CONFLICT DO NOTHING |
| 4 | 贡献合并语义（优先级/冲突拒绝） | NEW 批内计算 winner；存量走原逻辑 |
| 5 | action overlay 不被水合覆盖 | NEW 对象无 overlay（批查护栏降级）；存量原逻辑 |
| 6 | FULL_SNAPSHOT 缺行删除语义 | 收尾阶段原样保留 |
| 7 | 审计事件（FUNNEL_RUN_SUCCEEDED 载荷） | 字段不变 |
| 8 | 错误码集合 | FUNNEL_* 全部保留，无新增无删除 |
| 9 | 搜索 outbox 最终一致 | 批量写，语义同逐行 |
| 10 | 链接对账/unresolved 语义 | 仅批量化 IO，逻辑不动 |

## 5. 实施顺序（TDD，每步可独立验证）

1. **V62 迁移 + H2 镜像 + FunnelRun/DatasetVersion 模型字段**（纯 schema，先行）
2. **RuntimeBatchWriter + 单测**（H2 与 PG unnest 双路径；PostgreSqlFunnelAcceptanceTests 补 unnest 分支）
3. **ObjectPublisher 重构**：先加"段循环 + 段事务 + 进度回写"骨架（逐行逻辑暂封段内），跑既有测试全绿；再切换 NEW 路径到批量
4. **断点续传**：offset 过滤 + retry 链路；测试：段中途杀 → retry → 无重复对象/事件、总行数正确
5. **ObjectLinkPublisher 批量化**
6. **性能测试**：H2 上 2 万行断言段耗时；真机 PG 用 mock 数据（57k customer / 30 万工单）实测并记录对照数字

每步后 `mvn test -Dtest='Funnel*,ObjectPublisher*,ObjectLink*'`，全部完成后 `mvn test` + check.ps1。

## 6. 风险与缓解

| 风险 | 缓解 |
| --- | --- |
| PG 批插未生效（rewriteBatchedStatements 未开） | 实施首日先用 pgbench 式微基准验证连接串；必要时在方案内追加连接参数文档说明（不改代码，运维项） |
| unnest 参数类型映射踩坑（uuid[]/jsonb[]） | RuntimeBatchWriter 单测覆盖 PG 路径（Testcontainers）；H2 路径独立实现不受影响 |
| 分段提交后"段间"失败窗口：段 N 已提交、run 标记 FAILED | 断点续传正是为此设计：retry 从 last_published_offset 续，已提交段的对象/日志靠幂等不重复 |
| FULL_SNAPSHOT 语义在分段下的边界：段提交后新查询可见部分对象 | 可接受：水合是后台批任务，部分可见优于全不可见；对象级原子性由段保证 |
| 与 action overlay 的交互回归 | 不变量5护栏 + 既有 M4 测试（ObjectPublisherTests 中 overlay 用例）必须全绿 |

## 7. 预期收益（对照实测）

| 场景 | 修复前 | 预期修复后 |
| --- | --- | --- |
| customer 57k 行（PG 实测） | >15 min | ≤ 1 min（纯插路径 ~29 万行/s 上限，瓶颈转批查与段开销） |
| work_order 30 万行（推算） | ~80 min | ≤ 10 min |
| 全量 12 映射 ~200 万行（推算） | 8-10 h | ≤ 1 h |
| 失败重试 | 全部重灌 | 秒级续传 |
| 进度查询 | 黑盒 | 实时行级 |

## 9. 演进方向（本期不做）

- **增量优先**：默认优先走增量索引，仅当单事务修改行 >80% 才全量重索引。whartonto 后续可让 dataset_version 携带 changelog 语义（UPSERT_DELTA 已有雏形），让重灌场景也走增量
- **COPY BINARY**：71 万行/s（2.4× JDBC），但与 ON CONFLICT 幂等/段内进度回写不兼容，若未来出现纯新增超大首灌场景再评估 PgBulkInsert
- **并行 publication**：分段后天然可并行（段间无顺序依赖），配合乐观锁即可，独立立项

## 8. 交付物清单

- [x] V62 迁移 + schema-v62.sql 镜像（funnel_run.published_offset / dataset_version.last_published_offset）
- [x] RuntimeBatchWriter（JDBC 批量 + PG/H2 双方言 upsert + jsonb Types.OTHER 绑定）
- [x] ObjectPublisher 两阶段 + 分段提交（TransactionTemplate 段事务）+ 断点续传 + 进度回写
- [x] ObjectLinkPublisher 批量化（端点 IN 批查 + 新旧身份分流 + 批量插/刷新）
- [x] 配置项 publish-segment-size / batch-insert-size（含上下限校验）
- [x] 测试：ObjectPublisherSegmentationTests（断点续传/进度可见）、ObjectPublisherThroughputTests（20k 行预算护栏）、RuntimeBatchWriterPostgresContractTests（真 PG 契约）
- [x] 全量回归 1066 测试，唯一失败为存量缺陷 WHONTO-114（基线 f21ee3b0 即失败，与本修复无关）

## 实施结果（2026-10-10）

| 提交 | 内容 |
| --- | --- |
| ad9cb9f2 | 两阶段分段发布 + 批量快速路径 + V62 迁移 |
| 99840ac1 | 断点续传语义测试 + 完成态 offset 修正 |
| a103c419 | 链接发布批量化 + 新旧身份分流（防重复 CREATED 审计） |
| 0de8f6c5 | jsonb 绑定修复（真 PG 契约测试抓出）+ 吞吐护栏 + 迁移号跟随 |
| 481ae07b | 物化阶段批量化（candidate/链接候选缓冲刷写 + 防御性拷贝） |
| fb7c25f4 | flush 快照拷贝修正 + 测试迁移修复 |

**验证数字**：H2 吞吐护栏 20,000 行 44s 通过（含 Spring 上下文启动与 H2 开销）；真 PG 验收测试从 5 失败降到 1（存量 WHONTO-114）。

## 真机实测对照（2026-10-12 完成全量，mock 三库 ~200 万行）

修复前基线 = 旧代码（attempt 1，2026-10-10 起 45 小时）；双层优化 = attempt 2+（已合入 master 35c5939c）。
**最终：12/12 映射 SUCCEEDED，2,098,712 对象 + 3,227,892 链接实例入本体。**

| 映射 | 行数 | 修复前 | 双层优化（最终） |
| --- | --- | --- | --- |
| customer | 57,000 | 97 min → FAILED(STALE) | **8.3 min** ✅（11.7×） |
| inventory | 6,680 | 73 min → FAILED(STALE) | **1.5 min** ✅（~49×） |
| claim | 30,000 | STALE 失败 | **5.6 min** ✅ |
| core_part | 40,000 | STALE 失败 | **10.6 min** ✅ |
| work_order_item | 750,593 | 26.5 h → FAILED(STALE) | **101.2 min** ✅（15.7×） |
| quotation_version | 473,920 | 86 min → FAILED(STALE) | **31.7 min** ✅（185k 断点续传，本次补 288,920 行） |
| inventory_transaction | 300,000 | 124 min → FAILED(STALE) | **19.1 min** ✅（270k 断点续传，本次补 30,000 行） |
| vehicle / work_order / appointment / store / part | 8万/30万/6万/19/500 | 12-56 min（成功） | retry 时 offset 保护跳过，零重灌 |

**关键行为验证（真机）**：分段提交心跳持续、除环境故障外全程无 STALE（旧代码大事务饿死心跳是失败主因）；offset 每 5000 行实时可见；**断点续传三次实战**——两次宿主机内存耗尽致 Docker 引擎僵死（残留 esbuild 进程占 8GB，已清理），quotation 于 185k、inventory_transaction 于 270k 打断，恢复后均从断点继续零重灌；物化批量化实测生效（47 万行物化分钟级）。

**遗留观察（已立 WHONTO-115）**：段事务挂起（连接池孤儿）时心跳随段停跳，超 30 分钟会被 stale 误判——本次靠断点续传无损恢复，"段内心跳"值得独立改进。

**实施中踩过的坑（记录给后续维护者）**：
1. PG jsonb 列拒绝 varchar 绑定（H2 静默通过）——setObject(Types.OTHER) 解决，Testcontainers 契约测试防回归
2. H2 PostgreSQL 模式不支持 ON CONFLICT ... DO UPDATE ... EXCLUDED——按 JDBC 驱动名路由双方言
3. change_log 的幂等不能靠 ON CONFLICT DO NOTHING 吞掉冲突（会掩盖真实重复发布），保持冲突即报错、由断点续传的 offset 过滤避免重放
4. completeFunnelRun 的 published_offset 应取 MAX(source_row_number)（断点锚点语义）而非候选计数
5. 链接变更日志的 stable event id 含 runId：重试的新 run 对已存在链接不能写第二条 CREATED——新旧身份分流解决
