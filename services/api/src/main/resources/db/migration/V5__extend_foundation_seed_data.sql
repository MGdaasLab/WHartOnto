INSERT INTO ontology_object_type (id, project_id, code, name, description, icon, primary_key_property, status, created_by)
VALUES
    ('20000000-0000-0000-0000-000000000004', '10000000-0000-0000-0000-000000000001', 'equipment', '设备', '客户现场运行设备。', 'server', 'equipment_id', 'PUBLISHED', '00000000-0000-0000-0000-000000000001'),
    ('20000000-0000-0000-0000-000000000005', '10000000-0000-0000-0000-000000000001', 'supplier', '供应商', '供应产品和服务的外部主体。', 'truck', 'supplier_id', 'PUBLISHED', '00000000-0000-0000-0000-000000000001')
ON CONFLICT (project_id, code) DO NOTHING;

INSERT INTO ontology_property (project_id, object_type_id, code, name, data_type, required, sort_order)
VALUES
    ('10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000004', 'equipment_id', '设备编号', 'string', true, 10),
    ('10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000004', 'equipment_status', '设备状态', 'enum', false, 20),
    ('10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000005', 'supplier_id', '供应商编号', 'string', true, 10),
    ('10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000005', 'supplier_level', '供应商等级', 'enum', false, 20)
ON CONFLICT (object_type_id, code) DO NOTHING;

INSERT INTO ontology_link_type (project_id, code, name, description, source_object_type_id, target_object_type_id, cardinality)
VALUES
    ('10000000-0000-0000-0000-000000000001', 'equipment_belongs_customer', '设备归属客户', '设备与客户之间的归属关系。', '20000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000001', 'MANY_TO_ONE'),
    ('10000000-0000-0000-0000-000000000001', 'supplier_supplies_product', '供应商供应产品', '供应商到产品目录的供给关系。', '20000000-0000-0000-0000-000000000005', '20000000-0000-0000-0000-000000000003', 'ONE_TO_MANY')
ON CONFLICT (project_id, code) DO NOTHING;

INSERT INTO ontology_object_type (id, project_id, code, name, description, icon, primary_key_property, status, created_by)
VALUES
    ('30000000-0000-0000-0000-000000000006', '10000000-0000-0000-0000-000000000002', 'project', '项目', '投资建设与经营管理项目。', 'folder-kanban', 'project_code', 'PUBLISHED', '00000000-0000-0000-0000-000000000001'),
    ('30000000-0000-0000-0000-000000000007', '10000000-0000-0000-0000-000000000002', 'fund_payment', '资金支付', '合同履约过程中的资金支付记录。', 'banknote', 'payment_no', 'PUBLISHED', '00000000-0000-0000-0000-000000000001'),
    ('30000000-0000-0000-0000-000000000008', '10000000-0000-0000-0000-000000000002', 'supplier', '供应商', '合同相对方和供应服务主体。', 'truck', 'supplier_id', 'PUBLISHED', '00000000-0000-0000-0000-000000000001'),
    ('30000000-0000-0000-0000-000000000009', '10000000-0000-0000-0000-000000000002', 'risk_issue', '风险事项', '关联项目、合同、资金的风险线索。', 'triangle-alert', 'risk_code', 'PUBLISHED', '00000000-0000-0000-0000-000000000001')
ON CONFLICT (project_id, code) DO NOTHING;

INSERT INTO ontology_property (project_id, object_type_id, code, name, data_type, required, sort_order)
VALUES
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000006', 'project_code', '项目编码', 'string', true, 10),
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000006', 'project_stage', '项目阶段', 'enum', false, 20),
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000007', 'payment_no', '支付编号', 'string', true, 10),
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000007', 'payment_amount', '支付金额', 'number', true, 20),
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000008', 'supplier_id', '供应商编号', 'string', true, 10),
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000009', 'risk_code', '风险编码', 'string', true, 10),
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000009', 'risk_level', '风险等级', 'enum', false, 20)
ON CONFLICT (object_type_id, code) DO NOTHING;

INSERT INTO ontology_link_type (project_id, code, name, description, source_object_type_id, target_object_type_id, cardinality)
VALUES
    ('10000000-0000-0000-0000-000000000002', 'project_has_contract', '项目关联合同', '项目与合同之间的业务承载关系。', '30000000-0000-0000-0000-000000000006', '30000000-0000-0000-0000-000000000003', 'ONE_TO_MANY'),
    ('10000000-0000-0000-0000-000000000002', 'contract_triggers_payment', '合同触发支付', '合同履约节点触发资金支付。', '30000000-0000-0000-0000-000000000003', '30000000-0000-0000-0000-000000000007', 'ONE_TO_MANY'),
    ('10000000-0000-0000-0000-000000000002', 'payment_forms_asset', '支付形成资产', '资金支付到资产形成的穿透链路。', '30000000-0000-0000-0000-000000000007', '30000000-0000-0000-0000-000000000005', 'MANY_TO_ONE'),
    ('10000000-0000-0000-0000-000000000002', 'risk_relates_project', '风险事项关联项目', '风险事项与项目的关联关系。', '30000000-0000-0000-0000-000000000009', '30000000-0000-0000-0000-000000000006', 'MANY_TO_ONE'),
    ('10000000-0000-0000-0000-000000000002', 'risk_relates_contract', '风险事项关联合同', '风险事项与合同的关联关系。', '30000000-0000-0000-0000-000000000009', '30000000-0000-0000-0000-000000000003', 'MANY_TO_ONE'),
    ('10000000-0000-0000-0000-000000000002', 'risk_relates_payment', '风险事项关联资金', '风险事项与资金支付的关联关系。', '30000000-0000-0000-0000-000000000009', '30000000-0000-0000-0000-000000000007', 'MANY_TO_ONE')
ON CONFLICT (project_id, code) DO NOTHING;

INSERT INTO audit_event (project_id, actor_id, event_type, resource_type, resource_id, payload_json)
VALUES
    ('10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'PROJECT_SEED_EXTENDED', 'project', 'general-ops', '{"source":"flyway","version":"V5"}'::jsonb),
    ('10000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'PROJECT_SEED_EXTENDED', 'project', 'drp-assets', '{"source":"flyway","version":"V5"}'::jsonb);
