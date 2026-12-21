package com.mgdaas.whartonto.ontology.mapper;

import com.mgdaas.whartonto.ontology.model.OntologyBranch;
import com.mgdaas.whartonto.ontology.model.OntologyCommit;
import com.mgdaas.whartonto.ontology.model.OntologyProposal;
import com.mgdaas.whartonto.ontology.model.OntologyVersion;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Mapper
public interface OntologyProposalMapper {
    List<OntologyProposal> findProposals(@Param("projectId") UUID projectId);

    Optional<OntologyProposal> findProposal(@Param("projectId") UUID projectId, @Param("proposalId") UUID proposalId);

    List<OntologyBranch> findBranches(@Param("projectId") UUID projectId);

    Optional<OntologyBranch> findBranch(@Param("projectId") UUID projectId, @Param("branchId") UUID branchId);

    Optional<OntologyBranch> findOpenBranchByName(@Param("projectId") UUID projectId, @Param("name") String name);

    void insertBranch(OntologyBranch branch);

    void insertProposal(OntologyProposal proposal);

    int updateProposalStatus(OntologyProposal proposal);

    int updateBranchStatus(@Param("projectId") UUID projectId, @Param("branchId") UUID branchId, @Param("status") String status, @Param("updatedAt") java.time.LocalDateTime updatedAt);

    int nextCommitNo(@Param("branchId") UUID branchId);

    void insertCommit(OntologyCommit commit);

    List<OntologyCommit> findCommits(@Param("projectId") UUID projectId, @Param("branchId") UUID branchId);

    int countCommits(@Param("projectId") UUID projectId, @Param("branchId") UUID branchId);

    int nextVersionNo(@Param("projectId") UUID projectId);

    void insertVersion(OntologyVersion version);

    Optional<OntologyVersion> findLatestVersion(@Param("projectId") UUID projectId);

    Optional<OntologyVersion> findVersion(@Param("projectId") UUID projectId, @Param("versionId") UUID versionId);
}
