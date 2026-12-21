package com.mgdaas.whartonto.identity.auth;

import com.mgdaas.whartonto.identity.api.LoginRequest;

public interface AuthenticationStrategy {
    AuthStrategyType type();

    AuthenticatedPrincipal authenticate(LoginRequest request);
}
