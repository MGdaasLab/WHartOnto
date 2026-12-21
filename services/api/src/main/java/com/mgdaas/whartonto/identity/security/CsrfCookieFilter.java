package com.mgdaas.whartonto.identity.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.DeferredCsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

/** Forces the deferred CSRF token to be generated so the SPA receives XSRF-TOKEN. */
public class CsrfCookieFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        DeferredCsrfToken deferredToken =
                (DeferredCsrfToken) request.getAttribute(DeferredCsrfToken.class.getName());
        if (deferredToken != null) {
            deferredToken.get().getToken();
        } else {
            CsrfToken csrfToken = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
            if (csrfToken != null) {
                csrfToken.getToken();
            }
        }
        filterChain.doFilter(request, response);
    }
}
