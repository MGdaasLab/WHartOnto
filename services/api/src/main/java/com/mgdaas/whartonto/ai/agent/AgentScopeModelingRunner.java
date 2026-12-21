package com.mgdaas.whartonto.ai.agent;

import com.mgdaas.whartonto.ai.agent.tool.ContextQueryTools;
import com.mgdaas.whartonto.ai.agent.tool.LayoutTools;
import com.mgdaas.whartonto.ai.agent.tool.LinkTypeTools;
import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.agent.tool.ObjectTypeTools;
import com.mgdaas.whartonto.ai.agent.tool.PropertyTools;
import com.mgdaas.whartonto.ai.config.AiProviderTypes;
import com.mgdaas.whartonto.ai.model.AiMessageSegment;
import com.mgdaas.whartonto.ai.model.AiToolEvent;
import com.mgdaas.whartonto.common.error.AppException;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.model.Model;
import io.agentscope.core.tool.Toolkit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeoutException;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Component
public class AgentScopeModelingRunner implements ModelingAgentRunner {
    private static final int MAX_ITERS = 50;

    private final AgentModelFactory modelFactory;
    private final ModelingPrompts prompts;
    private final Duration defaultTimeout;

    @Autowired
    public AgentScopeModelingRunner(AgentModelFactory modelFactory, ModelingPrompts prompts) {
        this(modelFactory, prompts, null);
    }

    public AgentScopeModelingRunner(AgentModelFactory modelFactory, ModelingPrompts prompts, Duration defaultTimeout) {
        this.modelFactory = modelFactory;
        this.prompts = prompts;
        this.defaultTimeout = defaultTimeout;
    }

    @Override
    public TurnResult runTurn(TurnCommand command) {
        if (command.config().enabled() && !command.config().hasUsableCredentials()) {
            throw new AppException("AI_MODEL_NOT_CONFIGURED", "AI model gateway is not configured");
        }
        ModelingToolContext toolContext = new ModelingToolContext(command.context());
        if (!AiProviderTypes.supportsNativeToolCalls(command.config().provider())) {
            return runFallbackTurn(command, toolContext);
        }
        return runNativeTurn(command, toolContext);
    }

    private TurnResult runNativeTurn(TurnCommand command, ModelingToolContext toolContext) {
        try {
            Model model = modelFactory.create(command.config());
            ReActAgent agent = ReActAgent.builder()
                    .name("whartonto-modeling")
                    .sysPrompt(prompts.systemPrompt(command.context(), true))
                    .model(model)
                    .toolkit(toolkit(toolContext))
                    .maxIters(MAX_ITERS)
                    .build();
            Msg reply = agent.call(userMessage(command)).block(timeout(command));
            return new TurnResult(
                    reply == null ? "" : reply.getTextContent(),
                    toolContext.events(),
                    warningsFor(reply),
                    Map.of("toolEventCount", toolContext.events().size())
            );
        } catch (AppException exception) {
            throw exception;
        } catch (Exception exception) {
            throw modelException(exception);
        }
    }

    @Override
    public Flux<ModelingTurnEvent> streamTurn(TurnCommand command) {
        return Flux.defer(() -> {
            if (command.config().enabled() && !command.config().hasUsableCredentials()) {
                throw new AppException("AI_MODEL_NOT_CONFIGURED", "AI model gateway is not configured");
            }
            ModelingToolContext toolContext = new ModelingToolContext(command.context());
            if (!AiProviderTypes.supportsNativeToolCalls(command.config().provider())) {
                return Flux.defer(() -> Flux.just(ModelingTurnEvent.completed(runFallbackTurn(command, toolContext))))
                        .onErrorResume(throwable -> {
                            AppException exception = modelException(throwable);
                            return Flux.just(ModelingTurnEvent.error(exception.getErrorCode(), exception.getMessage()));
                        });
            }

            Sinks.Many<ModelingTurnEvent> toolSink = Sinks.many().unicast().onBackpressureBuffer();
            SegmentCollector segmentCollector = new SegmentCollector();
            toolContext.setToolEventListener(event -> {
                segmentCollector.appendTool(event);
                toolSink.tryEmitNext(ModelingTurnEvent.toolResult(event));
            });

            ReActAgent agent = ReActAgent.builder()
                    .name("whartonto-modeling")
                    .sysPrompt(prompts.systemPrompt(command.context(), true))
                    .model(modelFactory.create(command.config(), true))
                    .toolkit(toolkit(toolContext))
                    .maxIters(MAX_ITERS)
                    .build();
            StringBuilder assistantText = new StringBuilder();
            Flux<ModelingTurnEvent> agentEvents = agent.streamEvents(List.of(userMessage(command)), RuntimeContext.empty())
                    .flatMap(event -> streamEvent(event, assistantText, segmentCollector))
                    .timeout(timeout(command))
                    .doFinally(signal -> toolSink.tryEmitComplete());

            return Flux.merge(agentEvents, toolSink.asFlux())
                    .concatWith(Flux.defer(() -> Flux.just(ModelingTurnEvent.completed(new TurnResult(
                            assistantText.toString(),
                            toolContext.events(),
                            List.of(),
                            Map.of("toolEventCount", toolContext.events().size()),
                            segmentCollector.segments()
                    )))))
                    .onErrorResume(throwable -> {
                        AppException exception = modelException(throwable);
                        segmentCollector.appendError(exception.getErrorCode(), exception.getMessage());
                        TurnResult partialResult = new TurnResult(
                                assistantText.toString(),
                                toolContext.events(),
                                List.of(),
                                Map.of("toolEventCount", toolContext.events().size()),
                                segmentCollector.segments()
                        );
                        return Flux.just(ModelingTurnEvent.error(
                                exception.getErrorCode(), exception.getMessage(), partialResult));
                    });
        }).onErrorResume(throwable -> {
            AppException exception = modelException(throwable);
            return Flux.just(ModelingTurnEvent.error(exception.getErrorCode(), exception.getMessage()));
        });
    }

    private TurnResult runFallbackTurn(TurnCommand command, ModelingToolContext toolContext) {
        try {
            ReActAgent agent = ReActAgent.builder()
                    .name("whartonto-modeling")
                    .sysPrompt(prompts.systemPrompt(command.context()))
                    .model(modelFactory.create(command.config()))
                    .maxIters(MAX_ITERS)
                    .build();
            Msg reply = agent.call(List.of(userMessage(command)), FallbackToolPlan.class, RuntimeContext.empty())
                    .block(timeout(command));
            FallbackToolPlan plan = reply == null ? null : reply.getStructuredData(FallbackToolPlan.class);
            if (plan == null) {
                throw new AppException("AI_TOOL_OUTPUT_INVALID", "AI tool plan is missing");
            }
            new FallbackToolDispatcher().dispatch(plan, toolContext);
            return new TurnResult(
                    reply.getTextContent(),
                    toolContext.events(),
                    warningsFor(reply),
                    Map.of("toolEventCount", toolContext.events().size())
            );
        } catch (AppException exception) {
            throw exception;
        } catch (Exception exception) {
            throw modelException(exception);
        }
    }

    private Toolkit toolkit(ModelingToolContext toolContext) {
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new ObjectTypeTools(toolContext));
        toolkit.registerTool(new PropertyTools(toolContext));
        toolkit.registerTool(new LinkTypeTools(toolContext));
        toolkit.registerTool(new LayoutTools(toolContext));
        toolkit.registerTool(new ContextQueryTools(toolContext));
        return toolkit;
    }

    private Flux<ModelingTurnEvent> streamEvent(AgentEvent event, StringBuilder assistantText, SegmentCollector segmentCollector) {
        if (event instanceof TextBlockDeltaEvent deltaEvent) {
            String delta = deltaEvent.getDelta();
            assistantText.append(delta);
            segmentCollector.appendText(delta);
            return Flux.just(ModelingTurnEvent.assistantDelta(delta));
        }
        if (event instanceof ToolCallStartEvent toolCallStartEvent) {
            return Flux.just(ModelingTurnEvent.toolCall(toolCallStartEvent.getToolCallName()));
        }
        return Flux.empty();
    }

    // 文本增量与工具事件可能来自不同的响应线程，用同步保证片段顺序与内容一致。
    private static final class SegmentCollector {
        private final List<AiMessageSegment> segments = new java.util.ArrayList<>();

        synchronized void appendText(String delta) {
            if (delta == null || delta.isEmpty()) {
                return;
            }
            AiMessageSegment last = segments.isEmpty() ? null : segments.getLast();
            if (last != null && AiMessageSegment.TYPE_TEXT.equals(last.type())) {
                segments.set(segments.size() - 1, AiMessageSegment.text(last.text() + delta));
            } else {
                segments.add(AiMessageSegment.text(delta));
            }
        }

        synchronized void appendTool(AiToolEvent event) {
            segments.add(AiMessageSegment.tool(event));
        }

        synchronized void appendError(String errorCode, String message) {
            segments.add(AiMessageSegment.error(errorCode, message));
        }

        synchronized List<AiMessageSegment> segments() {
            return List.copyOf(segments);
        }
    }

    private AppException modelException(Throwable throwable) {
        if (throwable instanceof AppException appException) {
            return appException;
        }
        if (isTimeout(throwable)) {
            return new AppException("AI_MODEL_TIMEOUT", "AI model call timed out");
        }
        return new AppException("AI_MODEL_CALL_FAILED", UpstreamModelErrorMessage.from(throwable));
    }

    private Msg userMessage(TurnCommand command) {
        StringBuilder content = new StringBuilder();
        if (!command.history().isEmpty()) {
            content.append("Conversation history:\n");
            command.history().forEach(message -> content
                    .append(message.role())
                    .append(": ")
                    .append(message.content())
                    .append("\n"));
            content.append("\nCurrent request:\n");
        }
        content.append(command.userMessage());
        return Msg.builder()
                .role(MsgRole.USER)
                .content(TextBlock.builder().text(content.toString()).build())
                .build();
    }

    private Duration timeout(TurnCommand command) {
        if (defaultTimeout != null) {
            return defaultTimeout;
        }
        return Duration.ofSeconds(Math.max(1, command.config().timeoutSeconds()));
    }

    private List<String> warningsFor(Msg reply) {
        if (reply == null) {
            return List.of("AI model returned no assistant message.");
        }
        return List.of();
    }

    private boolean isTimeout(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof TimeoutException) {
                return true;
            }
            String message = current.getMessage();
            if (message != null) {
                String normalized = message.toLowerCase(Locale.ROOT);
                if (normalized.contains("timeout") || normalized.contains("timed out")) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }
}
