package com.mgdaas.whartonto.ai.model;

/**
 * 一轮 assistant 回复中的一个时序片段：文本、工具事件或终止错误，按发生顺序排列。
 */
public record AiMessageSegment(
        String type,
        String text,
        AiToolEvent toolEvent,
        String errorCode,
        String message
) {
    public static final String TYPE_TEXT = "text";
    public static final String TYPE_TOOL = "tool";
    public static final String TYPE_ERROR = "error";

    public static AiMessageSegment text(String text) {
        return new AiMessageSegment(TYPE_TEXT, text, null, null, null);
    }

    public static AiMessageSegment tool(AiToolEvent toolEvent) {
        return new AiMessageSegment(TYPE_TOOL, null, toolEvent, null, null);
    }

    public static AiMessageSegment error(String errorCode, String message) {
        return new AiMessageSegment(TYPE_ERROR, null, null, errorCode, message);
    }
}
