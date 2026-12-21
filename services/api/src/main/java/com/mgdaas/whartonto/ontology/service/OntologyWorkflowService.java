package com.mgdaas.whartonto.ontology.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.api.CreateBranchProposalRequest;
import com.mgdaas.whartonto.ontology.api.CreateBranchRequest;
import com.mgdaas.whartonto.ontology.api.CreateCommitRequest;
import com.mgdaas.whartonto.ontology.mapper.OntologyProposalMapper;
import com.mgdaas.whartonto.ontology.model.OntologyBranch;
import com.mgdaas.whartonto.ontology.model.OntologyCommit;
import com.mgdaas.whartonto.ontology.model.OntologyProposal;
import com.mgdaas.whartonto.ontology.model.OntologyVersion;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.service.ProjectService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class OntologyWorkflowService {
    private final OntologyProposalMapper proposalMapper;
    private final ProjectService projectService;
    private final AuditEventService auditEventService;
    private final ObjectMapper objectMapper;
    private final OntologyDeleteGuard deleteGuard;

    public OntologyWorkflowService(
            OntologyProposalMapper proposalMapper,
            ProjectService projectService,
            AuditEventService auditEventService,
            ObjectMapper objectMapper,
            OntologyDeleteGuard deleteGuard
    ) {
        this.proposalMapper = proposalMapper;
        this.projectService = projectService;
        this.auditEventService = auditEventService;
        this.objectMapper = objectMapper;
        this.deleteGuard = deleteGuard;
    }

    public List<OntologyBranch> listBranches(UUID projectId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_READ);
        return proposalMapper.findBranches(projectId);
    }

    public OntologyBranch getBranch(UUID projectId, UUID branchId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_READ);
        return requireBranch(projectId, branchId);
    }

    @Transactional
    public OntologyBranch createBranch(UUID projectId, CreateBranchRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_BRANCH_WRITE);
        proposalMapper.findOpenBranchByName(projectId, request.name()).ifPresent(branch -> {
            throw new AppException("ONTOLOGY_BRANCH_NAME_EXISTS", "Open branch name already exists");
        });

        OntologyVersion latest = proposalMapper.findLatestVersion(projectId).orElse(null);
        LocalDateTime now = LocalDateTime.now();
        OntologyBranch branch = new OntologyBranch(
                UUID.randomUUID(),
                projectId,
                request.name(),
                request.description(),
                latest == null ? null : latest.getId(),
                latest == null ? 0 : latest.getVersionNo(),
                "OPEN",
                actorId,
                now,
                now
        );
        proposalMapper.insertBranch(branch);
        auditEventService.record(projectId, actorId, "ONTOLOGY_BRANCH_CREATED", "ontology_branch", branch.getId().toString(), "{\"name\":\"" + escapeJson(branch.getName()) + "\"}");
        return branch;
    }

    public List<OntologyCommit> listCommits(UUID projectId, UUID branchId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_READ);
        requireBranch(projectId, branchId);
        return proposalMapper.findCommits(projectId, branchId);
    }

    @Transactional
    public OntologyCommit createCommit(UUID projectId, UUID branchId, CreateCommitRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_BRANCH_WRITE);
        OntologyBranch branch = requireBranch(projectId, branchId);
        if (!"OPEN".equals(branch.getStatus())) {
            throw new AppException("ONTOLOGY_BRANCH_NOT_OPEN", "Branch must be OPEN to receive commits");
        }
        String diffJson = normalizeAndValidateDiff(request.diffJson());
        Set<UUID> priorDeletedLinkTypeIds = deleteGuard.collectDeletedLinkTypeIds(proposalMapper.findCommits(projectId, branchId));
        deleteGuard.validateDiffDeletes(projectId, diffJson, priorDeletedLinkTypeIds);
        LocalDateTime now = LocalDateTime.now();
        OntologyCommit commit = new OntologyCommit(
                UUID.randomUUID(),
                projectId,
                branchId,
                proposalMapper.nextCommitNo(branchId),
                request.title(),
                request.description(),
                diffJson,
                actorId,
                now
        );
        proposalMapper.insertCommit(commit);
        auditEventService.record(projectId, actorId, "ONTOLOGY_COMMIT_CREATED", "ontology_commit", commit.getId().toString(), "{\"branchId\":\"" + branchId + "\",\"commitNo\":" + commit.getCommitNo() + "}");
        return commit;
    }

    @Transactional
    public OntologyProposal createMergeProposal(UUID projectId, UUID branchId, CreateBranchProposalRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_BRANCH_WRITE);
        OntologyBranch branch = requireBranch(projectId, branchId);
        if (!"OPEN".equals(branch.getStatus())) {
            throw new AppException("ONTOLOGY_BRANCH_NOT_OPEN", "Branch must be OPEN to create a proposal");
        }
        List<OntologyCommit> commits = proposalMapper.findCommits(projectId, branchId);
        if (commits.isEmpty()) {
            throw new AppException("ONTOLOGY_BRANCH_EMPTY", "Branch has no commits");
        }
        String aggregatedDiffJson = aggregateDiff(commits);
        deleteGuard.validateDiffDeletes(projectId, aggregatedDiffJson, Set.of());
        LocalDateTime now = LocalDateTime.now();
        OntologyProposal proposal = new OntologyProposal(
                UUID.randomUUID(),
                projectId,
                request.title(),
                request.description(),
                "DRAFT",
                aggregatedDiffJson,
                branchId,
                "main",
                branch.getBaseVersionNo(),
                actorId,
                null,
                null,
                null,
                now,
                now
        );
        proposalMapper.insertProposal(proposal);
        proposalMapper.updateBranchStatus(projectId, branchId, "SUBMITTED", now);
        auditEventService.record(projectId, actorId, "ONTOLOGY_MERGE_PROPOSAL_CREATED", "ontology_proposal", proposal.getId().toString(), "{\"branchId\":\"" + branchId + "\"}");
        return proposal;
    }

    private OntologyBranch requireBranch(UUID projectId, UUID branchId) {
        return proposalMapper.findBranch(projectId, branchId)
                .orElseThrow(() -> new AppException("ONTOLOGY_BRANCH_NOT_FOUND", "Ontology branch not found"));
    }

    private String normalizeAndValidateDiff(String diffJson) {
        try {
            JsonNode root = readDiffTree(diffJson);
            JsonNode changes = root.get("changes");
            if (changes == null || !changes.isArray() || changes.isEmpty()) {
                throw new AppException("ONTOLOGY_COMMIT_DIFF_EMPTY", "Commit diff must include changes");
            }
            return objectMapper.writeValueAsString(root);
        } catch (AppException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Commit diff JSON is invalid");
        }
    }

    private String aggregateDiff(List<OntologyCommit> commits) {
        List<JsonNode> changes = new ArrayList<>();
        try {
            for (OntologyCommit commit : commits) {
                JsonNode root = readDiffTree(commit.getDiffJson());
                root.path("changes").forEach(changes::add);
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("changes", OntologyDiffApplier.dedupeById(objectMapper.valueToTree(changes)));
            payload.put("commitCount", commits.size());
            payload.put("commitIds", commits.stream().map(commit -> commit.getId().toString()).toList());
            return objectMapper.writeValueAsString(payload);
        } catch (Exception exception) {
            throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Failed to aggregate branch commits");
        }
    }

    private JsonNode readDiffTree(String diffJson) throws Exception {
        JsonNode root = objectMapper.readTree(diffJson);
        return root.isTextual() ? objectMapper.readTree(root.asText()) : root;
    }

    private String escapeJson(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
