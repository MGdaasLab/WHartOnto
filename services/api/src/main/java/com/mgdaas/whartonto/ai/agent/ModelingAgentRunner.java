package com.mgdaas.whartonto.ai.agent;

import reactor.core.publisher.Flux;

public interface ModelingAgentRunner {
    TurnResult runTurn(TurnCommand command);

    Flux<ModelingTurnEvent> streamTurn(TurnCommand command);
}
