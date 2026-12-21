package com.mgdaas.whartonto.runtime.api;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record CommitDatasetVersionRequest(
        @PositiveOrZero Long reportedRowCount,
        @Size(max = 255) String checksum,
        JsonNode watermark
) {
    public CommitDatasetVersionRequest(Long reportedRowCount, String checksum) {
        this(reportedRowCount, checksum, null);
    }
}
