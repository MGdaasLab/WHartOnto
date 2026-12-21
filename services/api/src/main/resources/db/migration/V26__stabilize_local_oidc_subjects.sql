UPDATE user_account
SET oidc_subject = CASE username
        WHEN 'admin' THEN '2a2e2161-2ade-4111-a54f-a3646d8daca8'
        WHEN 'designer' THEN '687b43bd-6383-43dc-956d-f9a7328a5fbc'
        WHEN 'viewer' THEN 'ace6b837-ac91-458b-a47a-108bac4ef585'
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE oidc_issuer = 'http://localhost:8081/realms/whartonto'
  AND username IN ('admin', 'designer', 'viewer');
