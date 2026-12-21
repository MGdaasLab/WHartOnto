package com.mgdaas.whartonto.ai.harness.tool;

import com.mgdaas.whartonto.identity.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * 默认实现：按 id 查 user_account 重建发起人。securityVersion 取 0——会话类校验不经过这里，
 * 工具执行只需身份标识；未命中（用户已删除等）返回 fallback。
 */
@Component
public class JdbcPrincipalResolver implements PrincipalResolver {

    private final JdbcTemplate jdbcTemplate;

    public JdbcPrincipalResolver(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public CurrentUser resolve(UUID principalId, CurrentUser fallback) {
        if (principalId == null) {
            return fallback;
        }
        List<CurrentUser> found = jdbcTemplate.query(
                "SELECT id, username, display_name, email FROM user_account WHERE id = ?",
                (resultSet, rowNumber) -> new CurrentUser(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("username"),
                        resultSet.getString("display_name"),
                        resultSet.getString("email"),
                        0),
                principalId);
        return found.isEmpty() ? fallback : found.getFirst();
    }
}
