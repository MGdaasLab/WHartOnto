import { useQuery } from '@tanstack/react-query';
import { api } from '../../api/client';

/** 多数据源矩阵卡:按映射记录聚合展示所属数据集、字段覆盖数与源优先级（纯展示）。 */
export function SourceMatrixCard({ projectId, objectTypeId }: { projectId?: string; objectTypeId: string }) {
  const mappings = useQuery({
    queryKey: ['ontology-mappings', projectId],
    queryFn: () => api.mappings(projectId!),
    enabled: Boolean(projectId)
  });
  const datasets = useQuery({
    queryKey: ['datasets', projectId],
    queryFn: () => api.datasets(projectId!),
    enabled: Boolean(projectId)
  });

  const rows = (mappings.data ?? [])
    .filter((mapping) => mapping.objectTypeId === objectTypeId)
    .sort((left, right) => left.sourcePriority - right.sourcePriority)
    .map((mapping) => ({
      key: mapping.id,
      mappingName: mapping.name,
      status: mapping.status,
      priority: mapping.sourcePriority,
      fieldCount: mapping.fields.length,
      datasetName: datasets.data?.find((dataset) => dataset.id === mapping.datasetId)?.name ?? mapping.datasetId ?? '—'
    }))
    .slice(0, 9);

  if (mappings.isLoading) {
    return <div className="quiver-empty">正在加载映射信息…</div>;
  }
  if (!rows.length) {
    return <div className="quiver-empty">当前对象类型还没有可追溯的数据源映射。</div>;
  }
  return (
    <div className="quiver-source-matrix">
      {rows.map((row) => (
        <div className="quiver-matrix-cell" key={row.key}>
          <div className="quiver-matrix-cell-top">
            <strong>{row.mappingName}</strong>
            <span className={`pill ${row.status === 'ACTIVE' ? 'pill-success' : 'pill-neutral'} mono`}>
              {row.status}
            </span>
          </div>
          <span>数据集：{row.datasetName}</span>
          <div className="quiver-matrix-foot mono">
            <span>{row.fieldCount} 个映射字段</span>
            <span>优先级 {row.priority}</span>
          </div>
        </div>
      ))}
    </div>
  );
}
