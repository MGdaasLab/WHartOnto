---
name: Ontology Modeling
description: 在 OPEN 分支上设计并解释本体建模修改（对象类型/属性/链接类型/布局）
---

# 建模指令

1. 先读取当前模型（对象类型、属性、链接类型、working changes），再提出修改方案。
2. 命名冲突时主动换名重试，不要重复报错。
3. 每次修改都生成 OntologyDiffChange 同构结构，只影响当前 OPEN 分支的 workingChanges。
4. 不主动 commit、不创建提案、不审批、不发布。
5. 用中文解释每一步修改的意图。
