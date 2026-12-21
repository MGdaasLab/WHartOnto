-- Explicit reference-IdP bindings avoid unsafe email or username auto-linking.
INSERT INTO user_identity (
    id,
    user_id,
    identity_type,
    issuer,
    subject,
    source_status,
    created_at,
    updated_at
)
VALUES
    (
        CAST(md5('oidc:00000000-0000-0000-0000-000000000001:http://localhost:8081/realms/whartonto:2a2e2161-2ade-4111-a54f-a3646d8daca8') AS UUID),
        '00000000-0000-0000-0000-000000000001',
        'OIDC',
        'http://localhost:8081/realms/whartonto',
        '2a2e2161-2ade-4111-a54f-a3646d8daca8',
        'ACTIVE',
        CURRENT_TIMESTAMP,
        CURRENT_TIMESTAMP
    ),
    (
        CAST(md5('oidc:00000000-0000-0000-0000-000000000001:http://host.docker.internal:8081/realms/whartonto:2a2e2161-2ade-4111-a54f-a3646d8daca8') AS UUID),
        '00000000-0000-0000-0000-000000000001',
        'OIDC',
        'http://host.docker.internal:8081/realms/whartonto',
        '2a2e2161-2ade-4111-a54f-a3646d8daca8',
        'ACTIVE',
        CURRENT_TIMESTAMP,
        CURRENT_TIMESTAMP
    )
ON CONFLICT (issuer, subject) WHERE identity_type = 'OIDC'
DO UPDATE SET
    user_id = EXCLUDED.user_id,
    source_status = 'ACTIVE',
    updated_at = CURRENT_TIMESTAMP;

INSERT INTO system_role_assignment (
    user_id,
    role_source,
    system_role,
    source_reference,
    synchronized_at,
    updated_at
)
VALUES (
    '00000000-0000-0000-0000-000000000001',
    'OIDC',
    'SYSTEM_ADMIN',
    'whartonto-admin',
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
)
ON CONFLICT (user_id, role_source)
DO UPDATE SET
    system_role = EXCLUDED.system_role,
    source_reference = EXCLUDED.source_reference,
    assignment_version = system_role_assignment.assignment_version + 1,
    synchronized_at = CURRENT_TIMESTAMP,
    updated_at = CURRENT_TIMESTAMP;

UPDATE auth_runtime_state
SET auth_epoch = auth_epoch + 1,
    updated_at = CURRENT_TIMESTAMP
WHERE id = 1;
