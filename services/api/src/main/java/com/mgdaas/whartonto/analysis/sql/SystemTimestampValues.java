package com.mgdaas.whartonto.analysis.sql;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * 系统时间戳谓词的取值解析。
 *
 * <p>内存实现把 {@code createdAt/updatedAt} 格式化成 ISO 本地时间字符串后比较，SQL 实现
 * 把同样的文本解析成 {@link LocalDateTime}（仅日期按当天 00:00）再绑定成时间点；解析失败
 * 说明该谓词无法在不改变语义的前提下下推，由 {@link AggregationSqlEligibility} 回落内存引擎。
 */
final class SystemTimestampValues {
    private static final DateTimeFormatter ISO_LOCAL_DATE = DateTimeFormatter.ISO_LOCAL_DATE;

    private SystemTimestampValues() {
    }

    static Optional<LocalDateTime> parse(JsonNode value) {
        if (value == null || !value.isTextual()) {
            return Optional.empty();
        }
        String text = value.asText().trim();
        try {
            if (text.length() == 10) {
                return Optional.of(LocalDate.parse(text, ISO_LOCAL_DATE).atStartOfDay());
            }
            return Optional.of(LocalDateTime.parse(text));
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
    }
}
