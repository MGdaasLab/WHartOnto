package com.mgdaas.whartonto.runtime.search;

import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;

import java.util.List;
import java.util.UUID;

public interface ObjectSearchGateway {
    SearchCandidates search(ValidatedObjectQuery query);

    void bulk(List<ObjectSearchDocument> documents, List<UUID> deletes);
}
