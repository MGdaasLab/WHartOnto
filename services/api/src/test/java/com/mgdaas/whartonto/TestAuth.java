package com.mgdaas.whartonto;

import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

final class TestAuth {
    private TestAuth() {
    }

    static Cookie adminSession(MockMvc mockMvc) throws Exception {
        return session(mockMvc, "admin", "admin");
    }

    static Cookie session(MockMvc mockMvc, String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("WHARTONTO_SESSION"))
                .andReturn();
        return result.getResponse().getCookie("WHARTONTO_SESSION");
    }

    static void setLocalPassword(JdbcTemplate jdbcTemplate, String username, String rawPassword) {
        var user = jdbcTemplate.queryForMap(
                "SELECT id, system_role FROM user_account WHERE username = ?", username);
        UUID userId = UUID.fromString(user.get("id").toString());
        String systemRole = user.get("system_role").toString();
        var identityIds = jdbcTemplate.query(
                "SELECT id FROM user_identity WHERE user_id = ? AND identity_type = 'LOCAL'",
                (resultSet, rowNum) -> resultSet.getObject("id", UUID.class),
                userId);
        UUID identityId;
        if (identityIds.isEmpty()) {
            identityId = UUID.nameUUIDFromBytes(
                    ("test-local:" + userId).getBytes(StandardCharsets.UTF_8));
            jdbcTemplate.update("""
                    INSERT INTO user_identity (id, user_id, identity_type, login_name, source_status)
                    VALUES (?, ?, 'LOCAL', ?, 'ACTIVE')
                    """, identityId, userId, username);
        } else {
            identityId = identityIds.getFirst();
            jdbcTemplate.update("""
                    UPDATE user_identity
                    SET login_name = ?, source_status = 'ACTIVE'
                    WHERE id = ?
                    """, username, identityId);
        }

        int credentials = jdbcTemplate.update("""
                UPDATE local_credential
                SET password_hash = ?, password_algorithm = 'NOOP_LEGACY', force_change = false
                WHERE user_identity_id = ?
                """, "{noop}" + rawPassword, identityId);
        if (credentials == 0) {
            jdbcTemplate.update("""
                    INSERT INTO local_credential (
                        user_identity_id, password_hash, password_algorithm, force_change
                    ) VALUES (?, ?, 'NOOP_LEGACY', false)
                    """, identityId, "{noop}" + rawPassword);
        }

        int roles = jdbcTemplate.update("""
                UPDATE system_role_assignment
                SET system_role = ?
                WHERE user_id = ? AND role_source = 'LOCAL'
                """, systemRole, userId);
        if (roles == 0) {
            jdbcTemplate.update("""
                    INSERT INTO system_role_assignment (user_id, role_source, system_role)
                    VALUES (?, 'LOCAL', ?)
                    """, userId, systemRole);
        }
    }

    static void resetSeededLocalPasswords(JdbcTemplate jdbcTemplate) {
        resetSeededLocalPassword(jdbcTemplate, "admin", "admin");
        resetSeededLocalPassword(jdbcTemplate, "analyst", "analyst");
    }

    private static void resetSeededLocalPassword(JdbcTemplate jdbcTemplate, String username, String rawPassword) {
        jdbcTemplate.update("""
                UPDATE local_credential
                SET password_hash = ?,
                    password_algorithm = 'NOOP_LEGACY',
                    credential_version = 0,
                    force_change = false
                WHERE user_identity_id = (
                    SELECT id
                    FROM user_identity
                    WHERE login_name = ?
                      AND identity_type = 'LOCAL'
                )
                """, "{noop}" + rawPassword, username);
        jdbcTemplate.update("UPDATE user_account SET password_hash = NULL WHERE username = ?", username);
    }

}
