package com.mgdaas.whartonto.project.model;

public enum ProjectRole {
    PROJECT_ADMIN,
    ONTOLOGY_EDITOR,
    ANALYST,
    VIEWER;

    public boolean canManageMembers() {
        return this == PROJECT_ADMIN;
    }

    public boolean canEditOntology() {
        return this == PROJECT_ADMIN || this == ONTOLOGY_EDITOR;
    }

    public boolean canApproveOntology() {
        return this == PROJECT_ADMIN;
    }
}