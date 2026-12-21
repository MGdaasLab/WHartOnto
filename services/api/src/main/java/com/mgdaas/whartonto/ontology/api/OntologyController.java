package com.mgdaas.whartonto.ontology.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.ontology.model.CanvasLayout;
import com.mgdaas.whartonto.ontology.model.OntologyBranch;
import com.mgdaas.whartonto.ontology.model.OntologyCommit;
import com.mgdaas.whartonto.ontology.model.OntologyLinkType;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.ontology.model.OntologyProposal;
import com.mgdaas.whartonto.ontology.model.OntologyVersion;
import com.mgdaas.whartonto.ontology.service.OntologyProposalService;
import com.mgdaas.whartonto.ontology.service.OntologyService;
import com.mgdaas.whartonto.ontology.service.OntologyWorkflowService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/ontology")
public class OntologyController {
    private final OntologyService ontologyService;
    private final OntologyProposalService proposalService;
    private final OntologyWorkflowService workflowService;

    public OntologyController(OntologyService ontologyService, OntologyProposalService proposalService, OntologyWorkflowService workflowService) {
        this.ontologyService = ontologyService;
        this.proposalService = proposalService;
        this.workflowService = workflowService;
    }

    @GetMapping("/object-types")
    public ApiResponse<List<OntologyObjectType>> listObjectTypes(@PathVariable UUID projectId) {
        return ApiResponse.ok(ontologyService.listObjectTypes(projectId));
    }

    @PostMapping("/object-types")
    public ApiResponse<OntologyObjectType> createObjectType(@PathVariable UUID projectId, @Valid @RequestBody ObjectTypeRequest request) {
        return ApiResponse.ok(ontologyService.createObjectType(projectId, request));
    }

    @GetMapping("/object-types/{objectTypeId}")
    public ApiResponse<OntologyObjectType> getObjectType(@PathVariable UUID projectId, @PathVariable UUID objectTypeId) {
        return ApiResponse.ok(ontologyService.getObjectType(projectId, objectTypeId));
    }

    @PatchMapping("/object-types/{objectTypeId}")
    public ApiResponse<OntologyObjectType> updateObjectType(@PathVariable UUID projectId, @PathVariable UUID objectTypeId, @Valid @RequestBody ObjectTypeRequest request) {
        return ApiResponse.ok(ontologyService.updateObjectType(projectId, objectTypeId, request));
    }

    @DeleteMapping("/object-types/{objectTypeId}")
    public ApiResponse<Void> deleteObjectType(@PathVariable UUID projectId, @PathVariable UUID objectTypeId) {
        ontologyService.deleteObjectType(projectId, objectTypeId);
        return ApiResponse.ok(null);
    }

    @GetMapping("/object-types/{objectTypeId}/properties")
    public ApiResponse<List<OntologyProperty>> listProperties(@PathVariable UUID projectId, @PathVariable UUID objectTypeId) {
        return ApiResponse.ok(ontologyService.listProperties(projectId, objectTypeId));
    }

    @PostMapping("/object-types/{objectTypeId}/properties")
    public ApiResponse<OntologyProperty> createProperty(@PathVariable UUID projectId, @PathVariable UUID objectTypeId, @Valid @RequestBody PropertyRequest request) {
        return ApiResponse.ok(ontologyService.createProperty(projectId, objectTypeId, request));
    }

    @PatchMapping("/properties/{propertyId}")
    public ApiResponse<OntologyProperty> updateProperty(@PathVariable UUID projectId, @PathVariable UUID propertyId, @Valid @RequestBody PropertyRequest request) {
        return ApiResponse.ok(ontologyService.updateProperty(projectId, propertyId, request));
    }

    @DeleteMapping("/properties/{propertyId}")
    public ApiResponse<Void> deleteProperty(@PathVariable UUID projectId, @PathVariable UUID propertyId) {
        ontologyService.deleteProperty(projectId, propertyId);
        return ApiResponse.ok(null);
    }

    @GetMapping("/link-types")
    public ApiResponse<List<OntologyLinkType>> listLinkTypes(@PathVariable UUID projectId) {
        return ApiResponse.ok(ontologyService.listLinkTypes(projectId));
    }

    @PostMapping("/link-types")
    public ApiResponse<OntologyLinkType> createLinkType(@PathVariable UUID projectId, @Valid @RequestBody LinkTypeRequest request) {
        return ApiResponse.ok(ontologyService.createLinkType(projectId, request));
    }

    @PatchMapping("/link-types/{linkTypeId}")
    public ApiResponse<OntologyLinkType> updateLinkType(@PathVariable UUID projectId, @PathVariable UUID linkTypeId, @Valid @RequestBody LinkTypeRequest request) {
        return ApiResponse.ok(ontologyService.updateLinkType(projectId, linkTypeId, request));
    }

    @DeleteMapping("/link-types/{linkTypeId}")
    public ApiResponse<Void> deleteLinkType(@PathVariable UUID projectId, @PathVariable UUID linkTypeId) {
        ontologyService.deleteLinkType(projectId, linkTypeId);
        return ApiResponse.ok(null);
    }

    @GetMapping("/canvas-layout")
    public ApiResponse<CanvasLayout> getCanvasLayout(@PathVariable UUID projectId) {
        return ApiResponse.ok(ontologyService.getCanvasLayout(projectId));
    }

    @PutMapping("/canvas-layout")
    public ApiResponse<CanvasLayout> saveCanvasLayout(@PathVariable UUID projectId, @Valid @RequestBody CanvasLayoutRequest request) {
        return ApiResponse.ok(ontologyService.saveCanvasLayout(projectId, request));
    }

    @GetMapping("/branches")
    public ApiResponse<List<OntologyBranch>> listBranches(@PathVariable UUID projectId) {
        return ApiResponse.ok(workflowService.listBranches(projectId));
    }

    @PostMapping("/branches")
    public ApiResponse<OntologyBranch> createBranch(@PathVariable UUID projectId, @Valid @RequestBody CreateBranchRequest request) {
        return ApiResponse.ok(workflowService.createBranch(projectId, request));
    }

    @GetMapping("/branches/{branchId}")
    public ApiResponse<OntologyBranch> getBranch(@PathVariable UUID projectId, @PathVariable UUID branchId) {
        return ApiResponse.ok(workflowService.getBranch(projectId, branchId));
    }

    @GetMapping("/branches/{branchId}/commits")
    public ApiResponse<List<OntologyCommit>> listCommits(@PathVariable UUID projectId, @PathVariable UUID branchId) {
        return ApiResponse.ok(workflowService.listCommits(projectId, branchId));
    }

    @PostMapping("/branches/{branchId}/commits")
    public ApiResponse<OntologyCommit> createCommit(@PathVariable UUID projectId, @PathVariable UUID branchId, @Valid @RequestBody CreateCommitRequest request) {
        return ApiResponse.ok(workflowService.createCommit(projectId, branchId, request));
    }

    @PostMapping("/branches/{branchId}/proposal")
    public ApiResponse<OntologyProposal> createMergeProposal(@PathVariable UUID projectId, @PathVariable UUID branchId, @Valid @RequestBody CreateBranchProposalRequest request) {
        return ApiResponse.ok(workflowService.createMergeProposal(projectId, branchId, request));
    }

    @GetMapping("/proposals")
    public ApiResponse<List<OntologyProposal>> listProposals(@PathVariable UUID projectId) {
        return ApiResponse.ok(proposalService.listProposals(projectId));
    }

    @PostMapping("/proposals")
    public ApiResponse<OntologyProposal> createProposal(@PathVariable UUID projectId, @Valid @RequestBody CreateProposalRequest request) {
        return ApiResponse.ok(proposalService.createProposal(projectId, request));
    }

    @GetMapping("/proposals/{proposalId}")
    public ApiResponse<OntologyProposal> getProposal(@PathVariable UUID projectId, @PathVariable UUID proposalId) {
        return ApiResponse.ok(proposalService.getProposal(projectId, proposalId));
    }

    @PostMapping("/proposals/{proposalId}/submit")
    public ApiResponse<OntologyProposal> submitProposal(@PathVariable UUID projectId, @PathVariable UUID proposalId) {
        return ApiResponse.ok(proposalService.submitProposal(projectId, proposalId));
    }

    @PostMapping("/proposals/{proposalId}/approve")
    public ApiResponse<OntologyProposal> approveProposal(@PathVariable UUID projectId, @PathVariable UUID proposalId) {
        return ApiResponse.ok(proposalService.approveProposal(projectId, proposalId));
    }

    @PostMapping("/proposals/{proposalId}/reject")
    public ApiResponse<OntologyProposal> rejectProposal(@PathVariable UUID projectId, @PathVariable UUID proposalId) {
        return ApiResponse.ok(proposalService.rejectProposal(projectId, proposalId));
    }

    @PostMapping("/proposals/{proposalId}/publish")
    public ApiResponse<OntologyVersion> publishProposal(@PathVariable UUID projectId, @PathVariable UUID proposalId) {
        return ApiResponse.ok(proposalService.publishProposal(projectId, proposalId));
    }

    @GetMapping("/versions/latest")
    public ApiResponse<OntologyVersion> getLatestVersion(@PathVariable UUID projectId) {
        return ApiResponse.ok(proposalService.getLatestVersion(projectId));
    }
}
