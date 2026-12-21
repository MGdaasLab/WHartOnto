package com.mgdaas.whartonto.identity.mapper;

import com.mgdaas.whartonto.identity.model.UserAccount;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface UserAccountMapper {
    Optional<UserAccount> findActiveByUsername(@Param("username") String username);

    Optional<UserAccount> findActiveById(@Param("userId") UUID userId);

    Optional<UserAccount> findById(@Param("userId") UUID userId);

    Optional<UserAccount> findByUsername(@Param("username") String username);

    List<UserAccount> findByIds(@Param("userIds") List<UUID> userIds);

    List<UserAccount> findAll();

    void insert(UserAccount user);

    void insertProvisionedUser(UserAccount user);

    int updateSystemUser(UserAccount user);

    int updateProfile(UserAccount user);

    int updatePasswordAndTokenVersion(@Param("userId") UUID userId, @Param("passwordHash") String passwordHash);

    int incrementLegacyTokenVersion(@Param("userId") UUID userId);

    int incrementSecurityVersion(@Param("userId") UUID userId);

    Optional<UserAccount> findActiveByEmail(@Param("email") String email);
}
