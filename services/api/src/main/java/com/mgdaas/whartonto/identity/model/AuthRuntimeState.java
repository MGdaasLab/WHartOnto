package com.mgdaas.whartonto.identity.model;

public record AuthRuntimeState(
        int id,
        String activeStrategy,
        long authEpoch
) {
    public AuthRuntimeState(Integer id, String activeStrategy, Long authEpoch) {
        this(id.intValue(), activeStrategy, authEpoch.longValue());
    }
}
