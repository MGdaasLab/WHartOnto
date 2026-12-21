INSERT INTO user_account (id, username, display_name, email, status)
VALUES
    ('00000000-0000-0000-0000-000000000001', 'admin', '平台管理员', 'admin@whartonto.local', 'ACTIVE'),
    ('00000000-0000-0000-0000-000000000002', 'analyst', '业务分析师', 'analyst@whartonto.local', 'ACTIVE');

INSERT INTO project (id, code, name, description, scenario, created_by)
VALUES
    ('10000000-0000-0000-0000-000000000001', 'general-ops', '通用经营项目', '客户、订单、产品、设备、供应商等通用经营对象样例。', 'GENERAL', '00000000-0000-0000-0000-000000000001'),
    ('10000000-0000-0000-0000-000000000002', 'drp-assets', 'DRP 资产穿透项目', '面向全级次、全链条、全过程、全要素穿透管理的 DRP 样例。', 'DRP', '00000000-0000-0000-0000-000000000001');

INSERT INTO project_member (project_id, user_id, role)
VALUES
    ('10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'PROJECT_ADMIN'),
    ('10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000002', 'ANALYST'),
    ('10000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'PROJECT_ADMIN'),
    ('10000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000002', 'VIEWER');

INSERT INTO menu_item (project_id, item_key, label, path, icon, enabled, fixed, sort_order)
SELECT p.id, item_key, label, path, icon, enabled, fixed, sort_order
FROM project p
CROSS JOIN (VALUES
    ('home', '工作台', '/home', 'home', true, true, 10),
    ('canvas', '本体画布', '/ontology/canvas', 'canvas', true, true, 20),
    ('members', '成员管理', '/members', 'member', true, true, 30),
    ('menu-settings', '菜单配置', '/menu-settings', 'menu', true, true, 40),
    ('data-sources', '数据源', '/data-sources', 'database', true, false, 50),
    ('pipelines', '管道', '/pipelines', 'pipeline', true, false, 60),
    ('mapping', '映射', '/mapping', 'mapping', true, false, 70),
    ('lineage', '数据血缘', '/lineage', 'lineage', true, false, 80),
    ('object-sets', '对象集合', '/object-sets', 'set', true, false, 90),
    ('actions', '动作类型', '/actions', 'action', true, false, 100),
    ('ai-platform', 'AI 平台', '/ai-platform', 'ai', true, false, 110)
) AS m(item_key, label, path, icon, enabled, fixed, sort_order);

WITH general_objects AS (
    INSERT INTO ontology_object_type (id, project_id, code, name, description, icon, primary_key_property, status, created_by)
    VALUES
        ('20000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', 'customer', '客户', '企业客户主数据。', '👤', 'customer_id', 'PUBLISHED', '00000000-0000-0000-0000-000000000001'),
        ('20000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000001', 'order', '订单', '销售订单实体。', '🛒', 'order_id', 'PUBLISHED', '00000000-0000-0000-0000-000000000001'),
        ('20000000-0000-0000-0000-000000000003', '10000000-0000-0000-0000-000000000001', 'product', '产品', '产品目录主数据。', '📦', 'sku', 'PUBLISHED', '00000000-0000-0000-0000-000000000001')
    RETURNING id
)
INSERT INTO ontology_property (project_id, object_type_id, code, name, data_type, required, sort_order)
VALUES
    ('10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000001', 'customer_id', '客户编号', 'string', true, 10),
    ('10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000001', 'customer_level', '客户等级', 'enum', false, 20),
    ('10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000002', 'order_id', '订单编号', 'string', true, 10),
    ('10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000002', 'amount', '订单金额', 'number', true, 20),
    ('10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000003', 'sku', 'SKU', 'string', true, 10);

INSERT INTO ontology_link_type (project_id, code, name, description, source_object_type_id, target_object_type_id, cardinality)
VALUES
    ('10000000-0000-0000-0000-000000000001', 'customer_places_order', '客户下单订单', '客户与订单之间的交易关系。', '20000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000002', 'ONE_TO_MANY'),
    ('10000000-0000-0000-0000-000000000001', 'order_contains_product', '订单包含产品', '订单明细到产品目录的关系。', '20000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000003', 'MANY_TO_MANY');

INSERT INTO ontology_object_type (id, project_id, code, name, description, icon, primary_key_property, status, created_by)
VALUES
    ('30000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000002', 'group_company', '集团', '国资集团根组织。', '🏢', 'group_code', 'PUBLISHED', '00000000-0000-0000-0000-000000000001'),
    ('30000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000002', 'subsidiary', '子企业', '各级子企业组织。', '🏬', 'org_code', 'PUBLISHED', '00000000-0000-0000-0000-000000000001'),
    ('30000000-0000-0000-0000-000000000003', '10000000-0000-0000-0000-000000000002', 'contract', '合同', '采购、建设、服务等合同对象。', '📄', 'contract_no', 'PUBLISHED', '00000000-0000-0000-0000-000000000001'),
    ('30000000-0000-0000-0000-000000000004', '10000000-0000-0000-0000-000000000002', 'budget', '预算', '预算指标与控制额度。', '💰', 'budget_code', 'PUBLISHED', '00000000-0000-0000-0000-000000000001'),
    ('30000000-0000-0000-0000-000000000005', '10000000-0000-0000-0000-000000000002', 'fixed_asset', '固定资产', '资产形成和运营管理对象。', '🧾', 'asset_code', 'PUBLISHED', '00000000-0000-0000-0000-000000000001');

INSERT INTO ontology_property (project_id, object_type_id, code, name, data_type, required, sort_order)
VALUES
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000001', 'group_code', '集团编码', 'string', true, 10),
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000002', 'org_code', '组织编码', 'string', true, 10),
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000003', 'contract_no', '合同编号', 'string', true, 10),
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000003', 'contract_amount', '合同金额', 'number', true, 20),
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000004', 'budget_code', '预算编码', 'string', true, 10),
    ('10000000-0000-0000-0000-000000000002', '30000000-0000-0000-0000-000000000005', 'asset_code', '资产编码', 'string', true, 10);

INSERT INTO ontology_link_type (project_id, code, name, description, source_object_type_id, target_object_type_id, cardinality)
VALUES
    ('10000000-0000-0000-0000-000000000002', 'group_controls_subsidiary', '集团控股子企业', '组织级次穿透关系。', '30000000-0000-0000-0000-000000000001', '30000000-0000-0000-0000-000000000002', 'ONE_TO_MANY'),
    ('10000000-0000-0000-0000-000000000002', 'budget_controls_contract', '预算约束合同', '预算到合同的链条关系。', '30000000-0000-0000-0000-000000000004', '30000000-0000-0000-0000-000000000003', 'ONE_TO_MANY'),
    ('10000000-0000-0000-0000-000000000002', 'contract_forms_asset', '合同形成资产', '合同履约与资产形成关系。', '30000000-0000-0000-0000-000000000003', '30000000-0000-0000-0000-000000000005', 'ONE_TO_MANY');

INSERT INTO canvas_layout (project_id, layout_json)
VALUES
    ('10000000-0000-0000-0000-000000000001', '{"nodes":[],"edges":[],"viewport":{"x":0,"y":0,"zoom":1}}'::jsonb),
    ('10000000-0000-0000-0000-000000000002', '{"nodes":[],"edges":[],"viewport":{"x":0,"y":0,"zoom":1}}'::jsonb);

INSERT INTO audit_event (project_id, actor_id, event_type, resource_type, resource_id, payload_json)
VALUES
    ('10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'PROJECT_SEEDED', 'project', 'general-ops', '{"source":"flyway"}'::jsonb),
    ('10000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'PROJECT_SEEDED', 'project', 'drp-assets', '{"source":"flyway"}'::jsonb);
