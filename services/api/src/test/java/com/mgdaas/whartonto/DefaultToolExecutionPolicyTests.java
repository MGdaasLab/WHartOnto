package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.harness.model.ExecutionMode;
import com.mgdaas.whartonto.ai.harness.model.PolicyDecision;
import com.mgdaas.whartonto.ai.harness.model.ToolRisk;
import com.mgdaas.whartonto.ai.harness.policy.DefaultToolExecutionPolicy;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

// 纯 JUnit：覆盖 decide 全部 3 模式 × 3 风险 = 9 格策略矩阵 + 2 个 askEveryCall 用例（评审 I-2）
class DefaultToolExecutionPolicyTests {

    private final DefaultToolExecutionPolicy policy = new DefaultToolExecutionPolicy();

    @ParameterizedTest
    @CsvSource({
            "READ_ONLY, READ, ALLOW",
            "READ_ONLY, SENSITIVE_READ, DENY",
            "READ_ONLY, WRITE, DENY",
            "CONFIRMATION, READ, ALLOW",
            "CONFIRMATION, SENSITIVE_READ, REQUIRE_APPROVAL",
            "CONFIRMATION, WRITE, REQUIRE_APPROVAL",
            "AUTO_IN_SCOPE, READ, ALLOW",
            "AUTO_IN_SCOPE, SENSITIVE_READ, REQUIRE_APPROVAL",
            "AUTO_IN_SCOPE, WRITE, ALLOW"
    })
    void nineCellMatrixMatchesSpec(String modeName, String riskName, String expectedAction) {
        PolicyDecision decision = policy.decide(
                ExecutionMode.valueOf(modeName), ToolRisk.valueOf(riskName), false);
        assertThat(decision.action()).isEqualTo(PolicyDecision.Action.valueOf(expectedAction));
        assertThat(decision.reason()).isNotBlank();
    }

    @ParameterizedTest
    @CsvSource({
            "CONFIRMATION, READ, REQUIRE_APPROVAL",
            "AUTO_IN_SCOPE, READ, ALLOW"
    })
    void askEveryCallOnlyUpgradesConfirmationRead(String modeName, String riskName, String expectedAction) {
        PolicyDecision decision = policy.decide(
                ExecutionMode.valueOf(modeName), ToolRisk.valueOf(riskName), true);
        assertThat(decision.action()).isEqualTo(PolicyDecision.Action.valueOf(expectedAction));
    }
}
