ALTER TABLE project_member
    ADD CONSTRAINT ck_project_member_role CHECK (
        role IN ('PROJECT_ADMIN', 'ONTOLOGY_EDITOR', 'ANALYST', 'VIEWER')
    );
