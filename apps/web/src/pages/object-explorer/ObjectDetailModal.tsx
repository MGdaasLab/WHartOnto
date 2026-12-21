import { Fragment, useState } from 'react';
import { Box, ChevronRight, Maximize2, Minimize2, RefreshCw } from 'lucide-react';
import type {
  ObjectLinkPage,
  ObjectPropertyLineageSummary,
  ObjectRecordSummary,
  ObjectTraversalResult,
  OntologyLinkType,
  OntologyObjectType
} from '../../api/types';
import { Button, Modal, Table } from '../../components/ui';
import { displayValue, MASKED_PROPERTY_VALUE, RestrictedValueBadge } from './ObjectResultTable';
import { ObjectRelationGraph } from './ObjectRelationGraph';
import { PropertySummaryCell } from './PropertySummaryCell';
import { buildPropertyLineageRows } from './objectDetailModel';

export interface DetailNavEntry {
  objectTypeId: string;
  objectKey: string;
  label: string;
}

const NO_SOURCE = '—';

export function ObjectDetailModal({
  open,
  navStack,
  selectedTypeName,
  detail,
  detailLoading,
  lineage,
  lineageLoading,
  links,
  linksLoading,
  linkTypes,
  objectTypes,
  relationPage,
  traversalDepth,
  traversalResult,
  traversalPending,
  graphMode,
  onGraphModeChange,
  onRelationPageChange,
  onTraversalDepthChange,
  onTraverse,
  onNavigate,
  onNavBack,
  onClose,
  projectId
}: {
  open: boolean;
  navStack: DetailNavEntry[];
  selectedTypeName?: string;
  detail?: ObjectRecordSummary;
  detailLoading: boolean;
  lineage?: ObjectPropertyLineageSummary[];
  lineageLoading: boolean;
  links?: ObjectLinkPage;
  linksLoading: boolean;
  linkTypes: OntologyLinkType[];
  objectTypes: OntologyObjectType[];
  relationPage: number;
  traversalDepth: number;
  traversalResult: ObjectTraversalResult | null;
  traversalPending: boolean;
  graphMode: boolean;
  onGraphModeChange: (graphMode: boolean) => void;
  onRelationPageChange: (page: number) => void;
  onTraversalDepthChange: (depth: number) => void;
  onTraverse: () => void;
  onNavigate: (objectTypeId: string, objectKey: string) => void;
  onNavBack: (index: number) => void;
  onClose: () => void;
  projectId?: string;
}) {
  const [expandedProperties, setExpandedProperties] = useState<Set<string>>(new Set());
  const [graphExpanded, setGraphExpanded] = useState(false);

  if (!open) return null;

  const rows = detail ? buildPropertyLineageRows(detail.properties, lineage ?? []) : [];
  const traversalNodes = traversalResult?.nodes ?? [];

  function toggleExpanded(propertyCode: string) {
    setExpandedProperties((current) => {
      const next = new Set(current);
      if (next.has(propertyCode)) next.delete(propertyCode);
      else next.add(propertyCode);
      return next;
    });
  }

  return (
    <Modal open={open} size="lg" title="对象 360°" onClose={onClose}>
      <div className="object-detail-modal">
        {detailLoading ? <p className="muted">正在加载对象详情...</p> : detail ? (
          <>
            <header className="object-detail-header">
              <div className="object-detail-hero-glow" aria-hidden="true" />
              {navStack.length > 0 && (
                <nav className="object-detail-breadcrumb" aria-label="对象导航历史">
                  {navStack.map((entry, index) => (
                    <Fragment key={`${entry.objectTypeId}:${entry.objectKey}`}>
                      {index > 0 && <ChevronRight className="object-detail-breadcrumb-sep" size={12} aria-hidden="true" />}
                      {index === navStack.length - 1 ? (
                        <span className="object-detail-breadcrumb-current">{entry.label}</span>
                      ) : (
                        <Button
                          type="button" variant="ghost" size="sm"
                          aria-label={`返回 ${entry.label}`}
                          onClick={() => onNavBack(index)}
                        >
                          {entry.label}
                        </Button>
                      )}
                    </Fragment>
                  ))}
                </nav>
              )}
              <div className="object-detail-hero-main">
                <div className="object-detail-identity">
                  <span className="object-detail-avatar" aria-hidden="true">
                    <Box size={18} />
                  </span>
                  <div className="object-detail-title-stack">
                    <div className="object-detail-title-row">
                      <h3>{displayValue(detail.properties.name ?? detail.primaryKey)}</h3>
                      <span className="pill pill-info">{selectedTypeName ?? detail.objectTypeId}</span>
                      <code className="object-pk-pill mono">{detail.primaryKey}</code>
                    </div>
                  </div>
                </div>
                <div className="object-detail-versions">
                  <span className="pill pill-neutral mono">对象版本 {detail.objectVersion}</span>
                  <code className="object-detail-source-tag mono">{detail.sourceVersion}</code>
                </div>
              </div>
            </header>

            <div className={`object-detail-grid${graphMode && graphExpanded ? ' is-graph-expanded' : ''}`}>
              <section className="object-detail-properties surface-card" aria-label="属性与来源区域">
                <div className="object-card-head">
                  <div className="object-card-head-title">
                    <h3>属性与来源</h3>
                    {lineage && <span className="pill pill-info">{lineage.length} 条来源</span>}
                  </div>
                </div>
                {lineageLoading ? <p className="muted object-card-empty">正在加载属性来源...</p> : !rows.length ? <p className="muted object-card-empty">暂无属性</p> : (
                  <div className="table-wrap object-detail-lineage-wrap">
                    <Table aria-label="属性与来源">
                      <thead><tr><th>属性</th><th>值</th><th>来源映射</th><th>优先级</th><th>状态</th><th aria-label="展开" /></tr></thead>
                      <tbody>
                        {rows.map((row) => {
                          const expanded = expandedProperties.has(row.propertyCode);
                          const visibleSources = expanded ? row.sources : row.sources.filter((source) => source.winner);
                          const head = visibleSources[0];
                          return (
                            <Fragment key={row.propertyCode}>
                              <tr>
                                <td><code className="object-lineage-prop">{row.propertyCode}</code></td>
                                <td className="object-lineage-value">
                                  {displayValue(row.value)}
                                  {row.value === MASKED_PROPERTY_VALUE && <RestrictedValueBadge />}
                                </td>
                                <td>{head ? <code className="object-lineage-mapping">{head.mappingId}</code> : <span className="object-lineage-dash">{NO_SOURCE}</span>}</td>
                                <td className="mono">{head ? head.sourcePriority : <span className="object-lineage-dash">{NO_SOURCE}</span>}</td>
                                <td>{head
                                  ? <span className={`pill ${head.winner ? 'pill-success' : 'pill-neutral'}`}>{head.winner ? '胜出' : '候选'}</span>
                                  : <span className="object-lineage-dash">{NO_SOURCE}</span>}</td>
                                <td>
                                  {row.sources.length > 1 && (
                                    <Button
                                      type="button" variant="ghost" size="sm"
                                      aria-label={`${expanded ? '收起' : '展开'}属性 ${row.propertyCode} 的候选来源`}
                                      onClick={() => toggleExpanded(row.propertyCode)}
                                    >
                                      {expanded ? `▾ ${row.sources.length} 来源` : `▸ ${row.sources.length} 来源`}
                                    </Button>
                                  )}
                                </td>
                              </tr>
                              {expanded && row.sources.slice(1).map((source) => (
                                <tr key={`${row.propertyCode}:${source.mappingId}`} className="object-property-candidate-row">
                                  <td />
                                  <td className="muted">
                                    {displayValue(source.value)}
                                    {source.value === MASKED_PROPERTY_VALUE && <RestrictedValueBadge />}
                                  </td>
                                  <td><code className="object-lineage-mapping">{source.mappingId}</code></td>
                                  <td className="mono">{source.sourcePriority}</td>
                                  <td><span className={`pill ${source.winner ? 'pill-success' : 'pill-neutral'}`}>{source.winner ? '胜出' : '候选'}</span></td>
                                  <td />
                                </tr>
                              ))}
                            </Fragment>
                          );
                        })}
                      </tbody>
                    </Table>
                  </div>
                )}
              </section>

              <section className="object-detail-graph surface-card" aria-label="关系区域">
                <div className="object-card-head object-relations-header">
                  <div className="object-relations-title-group">
                    <h3>关系{graphMode ? '图谱' : '列表'}</h3>
                    {traversalDepth > 1 && <span className="pill pill-warn object-traversal-cap-pill">2 跳起可能触发上限</span>}
                  </div>
                  <div className="object-relations-actions">
                    <div className="object-depth-segmented" role="group" aria-label="遍历深度">
                      {[1, 2, 3].map((depth) => (
                        <button
                          key={depth}
                          type="button"
                          className={`object-depth-option${traversalDepth === depth ? ' is-active' : ''}`}
                          aria-pressed={traversalDepth === depth}
                          onClick={() => onTraversalDepthChange(depth)}
                        >
                          {depth} 跳
                        </button>
                      ))}
                    </div>
                    <Button size="sm" variant="secondary" onClick={onTraverse} disabled={traversalPending}>
                      <RefreshCw size={13} />{traversalPending ? '搜索中...' : '刷新'}
                    </Button>
                    <div className="object-graph-mode-toggle" role="group" aria-label="关系视图切换">
                      <Button type="button" variant={graphMode ? 'secondary' : 'ghost'} size="sm" aria-pressed={graphMode} onClick={() => onGraphModeChange(true)}>图谱</Button>
                      <Button type="button" variant={graphMode ? 'ghost' : 'secondary'} size="sm" aria-pressed={!graphMode} aria-label="切换到列表视图" onClick={() => onGraphModeChange(false)}>列表</Button>
                    </div>
                    {graphMode && (
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        aria-label={graphExpanded ? '还原双栏视图' : '全宽展开图谱'}
                        title={graphExpanded ? '还原双栏视图' : '全宽展开图谱'}
                        onClick={() => setGraphExpanded((current) => !current)}
                      >
                        {graphExpanded ? <Minimize2 size={14} /> : <Maximize2 size={14} />}
                      </Button>
                    )}
                  </div>
                </div>

                {graphMode ? (
                  <ObjectRelationGraph
                    result={traversalResult ?? undefined}
                    objectTypes={objectTypes}
                    linkTypes={linkTypes}
                    pending={traversalPending}
                    onNodeOpen={onNavigate}
                    projectId={projectId}
                  />
                ) : (
                  <>
                    {linksLoading ? <p className="muted">正在加载关系...</p> : !links?.items?.length ? <p className="muted">暂无一跳关系</p> : (
                      <>
                        <div className="table-wrap">
                          <Table aria-label="对象关系列表">
                            <thead><tr><th>关系</th><th>方向</th><th>关联对象</th><th>属性摘要</th><th>操作</th></tr></thead>
                            <tbody>
                              {links.items.map((link) => {
                                const neighborType = objectTypes.find((type) => type.id === link.neighbor.objectTypeId);
                                const linkType = linkTypes.find((type) => type.id === link.linkTypeId);
                                return (
                                  <tr key={link.id}>
                                    <td>{linkType?.name ?? link.linkTypeId}</td>
                                    <td>{link.direction === 'OUTGOING' ? '出向' : '入向'}</td>
                                    <td><strong>{neighborType?.name ?? link.neighbor.objectTypeId}</strong><div><code>{link.neighbor.primaryKey}</code></div></td>
                                    <td><PropertySummaryCell properties={link.neighbor.properties} /></td>
                                    <td><Button type="button" variant="ghost" size="sm" aria-label={`查看 ${link.neighbor.primaryKey}`} onClick={() => onNavigate(link.neighbor.objectTypeId, link.neighbor.objectKey)}>查看</Button></td>
                                  </tr>
                                );
                              })}
                            </tbody>
                          </Table>
                        </div>
                        <div className="object-pagination" aria-label="关系分页">
                          <Button variant="secondary" disabled={relationPage === 0} onClick={() => onRelationPageChange(relationPage - 1)}>上一页</Button>
                          <span>第 {relationPage + 1} / {Math.max(links.totalPages, 1)} 页</span>
                          <Button variant="secondary" disabled={relationPage + 1 >= links.totalPages} onClick={() => onRelationPageChange(relationPage + 1)}>下一页</Button>
                        </div>
                      </>
                    )}
                    {traversalNodes.length > 0 && (
                      <div className="table-wrap">
                        <Table aria-label="周边对象列表">
                          <thead><tr><th>深度</th><th>对象类型</th><th>主键</th><th>属性摘要</th></tr></thead>
                          <tbody>
                            {traversalNodes.map((node) => (
                              <tr key={node.object.id}>
                                <td>{node.depth}</td>
                                <td>{objectTypes.find((type) => type.id === node.object.objectTypeId)?.name ?? node.object.objectTypeId}</td>
                                <td><code>{node.object.primaryKey}</code></td>
                                <td><PropertySummaryCell properties={node.object.properties} /></td>
                              </tr>
                            ))}
                          </tbody>
                        </Table>
                      </div>
                    )}
                  </>
                )}
              </section>
            </div>
          </>
        ) : null}
      </div>
    </Modal>
  );
}
