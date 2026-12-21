package com.mgdaas.whartonto.runtime.search;

import java.util.List;
import java.util.UUID;

public record SearchCandidates(List<UUID> objectIds, long total) {
}
