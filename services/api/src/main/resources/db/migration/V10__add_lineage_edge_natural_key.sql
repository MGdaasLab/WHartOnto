DELETE FROM lineage_edge
WHERE id IN (
    SELECT id
    FROM (
        SELECT
            id,
            row_number() OVER (
                PARTITION BY
                    project_id,
                    source_node_type,
                    source_node_id,
                    target_node_type,
                    target_node_id,
                    edge_type
                ORDER BY created_at ASC, id ASC
            ) AS duplicate_rank
        FROM lineage_edge
    ) ranked_edges
    WHERE duplicate_rank > 1
);

CREATE UNIQUE INDEX uk_lineage_edge_natural
    ON lineage_edge (
        project_id,
        source_node_type,
        source_node_id,
        target_node_type,
        target_node_id,
        edge_type
    );
