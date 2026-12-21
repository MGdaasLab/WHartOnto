package com.mgdaas.whartonto.ai.harness.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.model.ToolRisk;
import com.mgdaas.whartonto.identity.security.CurrentUser;

public interface HarnessTool {

    String name();

    ToolRisk risk();

    String execute(AgentRun run, JsonNode args, CurrentUser principal);
}
