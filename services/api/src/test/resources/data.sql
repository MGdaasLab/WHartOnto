INSERT INTO user_account (id, username, display_name, email, status, system_role)
VALUES
    ('00000000-0000-0000-0000-000000000001', 'admin', '平台管理员', 'admin@whartonto.local', 'ACTIVE', 'SYSTEM_ADMIN'),
    ('00000000-0000-0000-0000-000000000002', 'analyst', '业务分析师', 'analyst@whartonto.local', 'ACTIVE', 'USER');

INSERT INTO user_identity (id, user_id, identity_type, login_name, source_status)
VALUES
    ('20000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'LOCAL', 'admin', 'ACTIVE'),
    ('20000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000002', 'LOCAL', 'analyst', 'ACTIVE');

INSERT INTO local_credential (user_identity_id, password_hash, password_algorithm, force_change)
VALUES
    ('20000000-0000-0000-0000-000000000001', '{noop}admin', 'NOOP_LEGACY', false),
    ('20000000-0000-0000-0000-000000000002', '{noop}analyst', 'NOOP_LEGACY', false);

INSERT INTO system_role_assignment (user_id, role_source, system_role)
VALUES
    ('00000000-0000-0000-0000-000000000001', 'LOCAL', 'SYSTEM_ADMIN'),
    ('00000000-0000-0000-0000-000000000002', 'LOCAL', 'USER');

INSERT INTO project (id, code, name, description, status, created_by)
VALUES
    ('10000000-0000-0000-0000-000000000001', 'general-ops', '通用经营项目', '通用经营对象样例。', 'ACTIVE', '00000000-0000-0000-0000-000000000001'),
    ('10000000-0000-0000-0000-000000000002', 'drp-assets', 'DRP 资产穿透项目', 'DRP 样例。', 'ACTIVE', '00000000-0000-0000-0000-000000000001');

INSERT INTO project_member (id, project_id, user_id, role)
VALUES
    ('11000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'PROJECT_ADMIN'),
    ('11000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000002', 'ANALYST'),
    ('11000000-0000-0000-0000-000000000003', '10000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'PROJECT_ADMIN'),
    ('11000000-0000-0000-0000-000000000004', '10000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000002', 'VIEWER');

INSERT INTO system_menu_item (id, item_key, label, path, icon, icon_key, group_key, group_label, group_sort_order, enabled, fixed, sort_order)
VALUES
    ('13000000-0000-0000-0000-000000000001', 'home', '工作台', '/home', 'home', 'home', 'overview', '概览', 10, true, true, 10),
    ('13000000-0000-0000-0000-000000000002', 'canvas', '本体建模', '/ontology/canvas', 'canvas', 'canvas', 'modeling', '建模', 30, true, true, 10),
    ('13000000-0000-0000-0000-000000000003', 'audit-events', '审计日志', '/audit-events', 'shield', 'shield', 'admin', '管理', 50, true, true, 30),
    ('13000000-0000-0000-0000-000000000004', 'action-types', '动作管理', '/action-types', 'action', 'action', 'modeling', '建模', 30, true, false, 40),
    -- V49 seeds the same row into PostgreSQL; keep the H2 mirror in step
    ('13000000-0000-0000-0000-000000000005', 'quiver', '高级分析看板', '/quiver', 'chart', 'chart', 'intelligence', '智能', 40, true, false, 20),
    -- V51 seeds the same row into PostgreSQL; keep the H2 mirror in step
    ('13000000-0000-0000-0000-000000000006', 'ai-workbench', '智能工作台', '/ai/workbench', 'bot', 'bot', 'intelligence', '智能', 40, true, false, 5),
    -- V64 seeds the same row into PostgreSQL; keep the H2 mirror in step
    ('13000000-0000-0000-0000-000000000007', 'data-permissions', '数据权限', '/data-permissions', 'shield', 'shield', 'admin', '管理', 50, true, false, 55);
-- V57 seeded an 'oauth-clients' row into this table; V58 retires it, so this H2 mirror deliberately omits it

-- V57 seed mirror: 文档演示用 public client(PKCE 必须,无 secret)
INSERT INTO oauth_client (id, client_id, client_name, redirect_uris, scopes, grant_types, require_proof_key, require_consent, created_by)
VALUES
    ('60000000-0000-0000-0000-000000000001', 'whartonto-mcp-demo', 'WhartOnto MCP 演示客户端',
     'http://localhost:8765/callback', 'mcp profile project:read project:write ontology:read ontology:write object:read object:write integration:read integration:write ai:read action:execute',
     'authorization_code,refresh_token', TRUE, TRUE, '00000000-0000-0000-0000-000000000001');
