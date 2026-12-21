package com.mgdaas.whartonto.identity.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.common.api.ApiResponse;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;

import java.io.IOException;

/**
 * CSRF 拒绝的封套化 403:带 errorCode=CSRF_TOKEN_REQUIRED 与处置指引,
 * 取代 Spring 默认裸 403 body(WHONTO 缺陷:REST 写接口裸 403 无任何提示)。
 *
 * 仅 CSRF 异常走此提示;其余 AccessDeniedException 交回默认 handler,
 * 保持原有语义(scope 门禁等 403 均由过滤器/GlobalExceptionHandler 封套)。
 */
public final class CsrfHintAccessDeniedHandler implements AccessDeniedHandler {

    private final AccessDeniedHandler delegate;
    private final ObjectMapper objectMapper;

    public CsrfHintAccessDeniedHandler(AccessDeniedHandler delegate, ObjectMapper objectMapper) {
        this.delegate = delegate;
        this.objectMapper = objectMapper;
    }

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException
    ) throws IOException, ServletException {
        if (!(accessDeniedException instanceof CsrfException)) {
            delegate.handle(request, response, accessDeniedException);
            return;
        }
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), ApiResponse.error(
                "CSRF_TOKEN_REQUIRED",
                "Blocked by CSRF protection: non-browser clients should call REST APIs with a valid "
                        + "Bearer PAT (Authorization: Bearer whonto_...), which is CSRF-exempt; "
                        + "browser session calls must send the XSRF-TOKEN cookie value in the "
                        + "X-XSRF-TOKEN header (double submit)."));
    }
}
