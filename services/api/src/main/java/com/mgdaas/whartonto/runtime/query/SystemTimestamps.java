package com.mgdaas.whartonto.runtime.query;

import com.mgdaas.whartonto.runtime.model.ObjectRecord;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * 系统时间戳({@code updatedAt} / {@code createdAt})存在 object_record 的列上,不在 properties JSON 里。
 *
 * <p>聚合分桶、时间窗口候选集过滤与钻取谓词必须读同一个来源、用同一种格式,否则桶的成员与钻取结果会分叉
 * (桶里 2 个对象,点进去 0 个或整份结果集)。格式为 {@code ISO_LOCAL_DATE + "T" + localTime},
 * 与前端桶 key(如 {@code 2026-09-01})按字典序比较时,日期串是合法前缀:
 * {@code GTE 2026-09-01} 含当天任意时刻,{@code LT 2026-09-02} 排除次日零点。
 */
public final class SystemTimestamps {
    public static final String UPDATED_AT = "updatedAt";
    public static final String CREATED_AT = "createdAt";
    private static final DateTimeFormatter ISO_LOCAL_DATE = DateTimeFormatter.ISO_LOCAL_DATE;

    private SystemTimestamps() {
    }

    /** 属性名不是系统时间戳时返回 empty(调用方继续按声明属性处理)。 */
    public static Optional<String> key(String property, ObjectRecord record) {
        if (!UPDATED_AT.equals(property) && !CREATED_AT.equals(property)) {
            return Optional.empty();
        }
        LocalDateTime timestamp = CREATED_AT.equals(property) ? record.getCreatedAt() : record.getUpdatedAt();
        return timestamp == null ? Optional.empty() : Optional.of(format(timestamp));
    }

    public static String format(LocalDateTime timestamp) {
        return timestamp.format(ISO_LOCAL_DATE) + "T" + timestamp.toLocalTime();
    }
}
