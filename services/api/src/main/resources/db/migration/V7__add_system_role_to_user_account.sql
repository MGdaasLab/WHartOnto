ALTER TABLE user_account
    ADD COLUMN system_role VARCHAR(64) NOT NULL DEFAULT 'USER';

ALTER TABLE user_account
    ADD CONSTRAINT ck_user_account_system_role CHECK (system_role IN ('SYSTEM_ADMIN', 'SYSTEM_AUDITOR', 'USER'));

UPDATE user_account
SET system_role = 'SYSTEM_ADMIN'
WHERE username = 'admin';
