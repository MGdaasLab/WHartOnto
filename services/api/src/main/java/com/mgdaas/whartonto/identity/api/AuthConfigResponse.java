package com.mgdaas.whartonto.identity.api;

import com.mgdaas.whartonto.identity.auth.AuthStrategyType;

public record AuthConfigResponse(
        AuthStrategyType strategy,
        String loginPath,
        String logoutPath,
        String loginMethod
) {
}
