package com.mgdaas.whartonto.ai.harness.model;

public record PolicyDecision(Action action, String reason) {

    public enum Action {
        ALLOW,
        REQUIRE_APPROVAL,
        DENY
    }

    public static PolicyDecision allow(String reason) {
        return new PolicyDecision(Action.ALLOW, reason);
    }

    public static PolicyDecision requireApproval(String reason) {
        return new PolicyDecision(Action.REQUIRE_APPROVAL, reason);
    }

    public static PolicyDecision deny(String reason) {
        return new PolicyDecision(Action.DENY, reason);
    }
}
