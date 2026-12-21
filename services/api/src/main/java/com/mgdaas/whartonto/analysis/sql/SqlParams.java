package com.mgdaas.whartonto.analysis.sql;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一次下推聚合的命名参数累加器。
 *
 * <p>参数名 = 前缀 + 自增序号，避免同一条 SQL 里不同谓词互相覆盖；每次调用生成新参数；
 * 同一处表达式中复用同一占位符字符串即引用同一参数（见 propertyPredicate 中 path 的用法）。
 */
final class SqlParams {
    private final Map<String, Object> values = new LinkedHashMap<>();
    private int sequence;

    /** 生成唯一参数名(前缀 + 自增序号),用于同一条 SQL 中多个谓词/指标的绑定。 */
    String bind(String prefix, Object value) {
        String name = prefix + "_" + sequence++;
        values.put(name, value);
        return ":" + name;
    }

    /** 固定参数名,用于 project_id / object_type_id 这类在 SQL 中可读且只出现一次的绑定。 */
    String fixed(String name, Object value) {
        if (values.putIfAbsent(name, value) != null) {
            throw new IllegalStateException("Duplicate SQL parameter: " + name);
        }
        return ":" + name;
    }

    Map<String, Object> values() {
        return values;
    }
}
