package com.mgdaas.whartonto.ai.harness.policy;

import com.mgdaas.whartonto.ai.harness.model.ExecutionMode;
import com.mgdaas.whartonto.ai.harness.model.PolicyDecision;
import com.mgdaas.whartonto.ai.harness.model.ToolRisk;
import org.springframework.stereotype.Component;

@Component
public class DefaultToolExecutionPolicy {

    public PolicyDecision decide(ExecutionMode mode, ToolRisk risk, boolean askEveryCall) {
        return switch (mode) {
            case READ_ONLY -> switch (risk) {
                case READ -> PolicyDecision.allow("read allowed in read-only mode");
                case SENSITIVE_READ, WRITE -> PolicyDecision.deny("risk denied in read-only mode");
            };
            case CONFIRMATION -> switch (risk) {
                case READ -> askEveryCall
                        ? PolicyDecision.requireApproval("ask-every-call enabled")
                        : PolicyDecision.allow("low-risk read auto-approved");
                case SENSITIVE_READ -> PolicyDecision.requireApproval("sensitive read needs approval");
                case WRITE -> PolicyDecision.requireApproval("write needs approval");
            };
            case AUTO_IN_SCOPE -> switch (risk) {
                case READ -> PolicyDecision.allow("read allowed");
                case SENSITIVE_READ -> PolicyDecision.requireApproval("sensitive read still needs approval");
                case WRITE -> PolicyDecision.allow("write auto-approved within authorized scope");
            };
        };
    }
}
