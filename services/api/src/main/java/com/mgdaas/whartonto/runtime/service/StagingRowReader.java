package com.mgdaas.whartonto.runtime.service;

import java.util.Map;
import java.util.function.Consumer;

public interface StagingRowReader {
    void read(FunnelPreflight preflight, Consumer<StagingRow> consumer);

    record StagingRow(long rowNumber, Map<String, Object> values) {
    }
}
