package com.mgdaas.whartonto.ontology.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.api.CreateProposalRequest;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.mapper.OntologyProposalMapper;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProposal;
import com.mgdaas.whartonto.ontology.model.OntologyVersion;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.service.ProjectService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class OntologyProposalService {
    private final OntologyProposalMapper proposalMapper;
    private final OntologyMapper ontologyMapper;
    private final ProjectService projectService;
    private final AuditEventService auditEventService;
    private final ObjectMapper objectMapper;
    private final OntologyDiffApplier diffApplier;
    private final OntologyDeleteGuard deleteGuard;

    public OntologyProposalService(
            OntologyProposalMapper proposalMapper,
            OntologyMapper ontologyMapper,
            ProjectService projectService,
            AuditEventService auditEventService,
            ObjectMapper objectMapper,
            OntologyDiffApplier diffApplier,
            OntologyDeleteGuard deleteGuard
    ) {
        this.proposalMapper = proposalMapper;
        this.ontologyMapper = ontologyMapper;
        this.projectService = projectService;
        this.auditEventService = auditEventService;
        this.objectMapper = objectMapper;
        this.diffApplier = diffApplier;
        this.deleteGuard = deleteGuard;
    }

    public List<OntologyProposal> listProposals(UUID projectId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_READ);
        return proposalMapper.findProposals(projectId);
    }

    public OntologyProposal getProposal(UUID projectId, UUID proposalId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_READ);
        return requireProposal(projectId, proposalId);
    }

    @Transactional
    public OntologyProposal createProposal(UUID projectId, CreateProposalRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_PROPOSAL_SUBMIT);
        LocalDateTime now = LocalDateTime.now();
        OntologyProposal proposal = new OntologyProposal(
                UUID.randomUUID(),
                projectId,
                request.title(),
                request.description(),
                "DRAFT",
                normalizeJson(request.diffJson()),
                actorId,
                null,
                null,
                null,
                now,
                now
        );
        proposalMapper.insertProposal(proposal);
        auditEventService.record(projectId, actorId, "ONTOLOGY_PROPOSAL_CREATED", "ontology_proposal", proposal.getId().toString(), "{\"title\":\"" + escapeJson(proposal.getTitle()) + "\"}");
        return proposal;
    }

    @Transactional
    public OntologyProposal submitProposal(UUID projectId, UUID proposalId) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_PROPOSAL_SUBMIT);
        OntologyProposal proposal = requireProposal(projectId, proposalId);
        requireStatus(proposal, "DRAFT");
        if (proposal.getBranchId() != null) {
            deleteGuard.validateDiffDeletes(projectId, proposal.getDiffJson(), Set.of());
        }
        LocalDateTime now = LocalDateTime.now();
        proposal.setStatus("SUBMITTED");
        proposal.setSubmittedAt(now);
        proposal.setUpdatedAt(now);
        proposalMapper.updateProposalStatus(proposal);
        auditEventService.record(projectId, actorId, "ONTOLOGY_PROPOSAL_SUBMITTED", "ontology_proposal", proposalId.toString(), "{}");
        return requireProposal(projectId, proposalId);
    }

    @Transactional
    public OntologyProposal approveProposal(UUID projectId, UUID proposalId) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_PROPOSAL_REVIEW);
        OntologyProposal proposal = requireProposal(projectId, proposalId);
        requireStatus(proposal, "SUBMITTED");
        LocalDateTime now = LocalDateTime.now();
        proposal.setStatus("APPROVED");
        proposal.setReviewerId(actorId);
        proposal.setReviewedAt(now);
        proposal.setUpdatedAt(now);
        proposalMapper.updateProposalStatus(proposal);
        auditEventService.record(projectId, actorId, "ONTOLOGY_PROPOSAL_APPROVED", "ontology_proposal", proposalId.toString(), "{}");
        return requireProposal(projectId, proposalId);
    }

    @Transactional
    public OntologyProposal rejectProposal(UUID projectId, UUID proposalId) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_PROPOSAL_REVIEW);
        OntologyProposal proposal = requireProposal(projectId, proposalId);
        requireStatus(proposal, "SUBMITTED");
        LocalDateTime now = LocalDateTime.now();
        proposal.setStatus("REJECTED");
        proposal.setReviewerId(actorId);
        proposal.setReviewedAt(now);
        proposal.setUpdatedAt(now);
        proposalMapper.updateProposalStatus(proposal);
        if (proposal.getBranchId() != null) {
            proposalMapper.updateBranchStatus(projectId, proposal.getBranchId(), "OPEN", now);
        }
        auditEventService.record(projectId, actorId, "ONTOLOGY_PROPOSAL_REJECTED", "ontology_proposal", proposalId.toString(), "{}");
        return requireProposal(projectId, proposalId);
    }

    @Transactional
    public OntologyVersion publishProposal(UUID projectId, UUID proposalId) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_PUBLISH);
        OntologyProposal proposal = requireProposal(projectId, proposalId);
        requireStatus(proposal, "APPROVED");
        LocalDateTime now = LocalDateTime.now();
        if (proposal.getBranchId() != null) {
            var branch = proposalMapper.findBranch(projectId, proposal.getBranchId())
                    .orElseThrow(() -> new AppException("ONTOLOGY_BRANCH_NOT_FOUND", "Ontology branch not found"));
            if (!"SUBMITTED".equals(branch.getStatus())) {
                throw new AppException("ONTOLOGY_PROPOSAL_INVALID_STATUS", "Branch must be SUBMITTED");
            }
            int currentMainVersionNo = proposalMapper.findLatestVersion(projectId).map(OntologyVersion::getVersionNo).orElse(0);
            if (branch.getBaseVersionNo() != currentMainVersionNo) {
                throw new AppException("ONTOLOGY_BRANCH_OUTDATED", "Main branch has a newer version");
            }
            diffApplier.apply(projectId, actorId, proposal.getDiffJson());
        }
        OntologyVersion version = new OntologyVersion(
                UUID.randomUUID(),
                projectId,
                proposalMapper.nextVersionNo(projectId),
                buildSchemaSnapshot(projectId, proposal),
                actorId,
                now
        );
        proposalMapper.insertVersion(version);
        proposal.setStatus("PUBLISHED");
        proposal.setUpdatedAt(now);
        proposalMapper.updateProposalStatus(proposal);
        if (proposal.getBranchId() != null) {
            proposalMapper.updateBranchStatus(projectId, proposal.getBranchId(), "MERGED", now);
        }
        auditEventService.record(projectId, actorId, "ONTOLOGY_VERSION_PUBLISHED", "ontology_version", version.getId().toString(), "{\"versionNo\":" + version.getVersionNo() + "}");
        return version;
    }

    public OntologyVersion getLatestVersion(UUID projectId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_READ);
        return proposalMapper.findLatestVersion(projectId)
                .orElseThrow(() -> new AppException("ONTOLOGY_VERSION_NOT_FOUND", "Ontology version not found"));
    }

    private OntologyProposal requireProposal(UUID projectId, UUID proposalId) {
        return proposalMapper.findProposal(projectId, proposalId)
                .orElseThrow(() -> new AppException("ONTOLOGY_PROPOSAL_NOT_FOUND", "Ontology proposal not found"));
    }

    private void requireStatus(OntologyProposal proposal, String expectedStatus) {
        if (!expectedStatus.equals(proposal.getStatus())) {
            throw new AppException("ONTOLOGY_PROPOSAL_INVALID_STATUS", "Proposal status must be " + expectedStatus);
        }
    }

    private String buildSchemaSnapshot(UUID projectId, OntologyProposal proposal) {
        List<OntologyObjectType> objectTypes = ontologyMapper.findObjectTypes(projectId);
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("proposalId", proposal.getId());
        snapshot.put("proposalTitle", proposal.getTitle());
        snapshot.put("objectTypes", objectTypes);
        snapshot.put("linkTypes", ontologyMapper.findLinkTypes(projectId));
        snapshot.put("properties", objectTypes.stream()
                .collect(LinkedHashMap::new,
                        (map, objectType) -> map.put(objectType.getId().toString(), ontologyMapper.findProperties(projectId, objectType.getId())),
                        LinkedHashMap::putAll));
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException exception) {
            throw new AppException("ONTOLOGY_SNAPSHOT_FAILED", "Failed to build schema snapshot");
        }
    }

    private String normalizeJson(String json) {
        return json == null || json.isBlank() ? "{}" : json;
    }

    private String escapeJson(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
