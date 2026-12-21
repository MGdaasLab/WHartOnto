package com.mgdaas.whartonto.project.mapper;

import com.mgdaas.whartonto.project.model.Project;
import com.mgdaas.whartonto.project.model.ProjectMember;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Mapper
public interface ProjectMapper {
    List<Project> findProjectsByUserId(@Param("userId") UUID userId);

    Optional<Project> findProjectById(@Param("projectId") UUID projectId);

    Optional<Project> findProjectByCode(@Param("code") String code);

    Optional<Project> findProjectByCodeExcludingId(@Param("code") String code, @Param("projectId") UUID projectId);

    int updateProject(
            @Param("projectId") UUID projectId,
            @Param("code") String code,
            @Param("name") String name,
            @Param("description") String description
    );

    int softDeleteProject(@Param("projectId") UUID projectId);

    void insertProject(Project project);

    List<ProjectMember> findMembersByProjectId(@Param("projectId") UUID projectId);

    Optional<ProjectMember> findMember(@Param("projectId") UUID projectId, @Param("userId") UUID userId);

    Optional<ProjectMember> findMemberById(@Param("projectId") UUID projectId, @Param("memberId") UUID memberId);

    int countMembersByRole(@Param("projectId") UUID projectId, @Param("role") String role);

    void insertMember(@Param("id") UUID id, @Param("projectId") UUID projectId, @Param("userId") UUID userId, @Param("role") String role);

    int updateMemberRole(@Param("projectId") UUID projectId, @Param("memberId") UUID memberId, @Param("role") String role);

    int deleteMember(@Param("projectId") UUID projectId, @Param("memberId") UUID memberId);
}
