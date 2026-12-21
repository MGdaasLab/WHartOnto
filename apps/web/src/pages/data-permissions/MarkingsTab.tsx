import { useEffect, useMemo, useState } from 'react';
import { LayoutGrid, List, Pencil, Search, Shield, SlidersHorizontal, Tag, Trash2, Users } from 'lucide-react';
import {
  useCreateMarking,
  useDeleteMarking,
  useUpdateMarking
} from '../../api/hooks';
import type { MarkingRule, MemberGrantSummary, SecurityMarking } from '../../api/types';
import {
  Button,
  ConfirmModal,
  EmptyState,
  Modal,
  Table,
  TextAreaField,
  TextField
} from '../../components/ui';

interface MarkingEditorState {
  id?: string;
  code: string;
  name: string;
  description: string;
  color: string;
}

const MARKING_COLOR_PRESETS: Array<{ label: string; hex: string }> = [
  { label: '绝密红', hex: '#e11d48' },
  { label: '机密琥珀', hex: '#f59e0b' },
  { label: '深海蓝', hex: '#0187e2' },
  { label: '薄荷青', hex: '#0dc3a4' },
  { label: '翡翠绿', hex: '#14d071' },
  { label: '罗兰紫', hex: '#8b5cf6' }
];

function emptyMarkingEditor(): MarkingEditorState {
  return { code: '', name: '', description: '', color: '' };
}

export function MarkingBadge({ markingId, markings }: { markingId: string; markings: SecurityMarking[] }) {
  const marking = markings.find((item) => item.id === markingId);
  if (!marking) return <span className="muted mono small">{markingId.slice(0, 8)}</span>;
  return (
    <span className="dp-marking-inline-pill" title={marking.description ?? undefined}>
      <span
        className="dp-marking-inline-dot"
        aria-hidden="true"
        style={{ background: marking.color ?? 'var(--brand-sky)' }}
      />
      <span>{marking.name}</span>
    </span>
  );
}

export function MarkingsTab({
  projectId,
  canManage,
  markings,
  isLoading,
  rules,
  members,
  createOpen,
  onCloseCreate
}: {
  projectId?: string;
  canManage: boolean;
  markings: SecurityMarking[];
  isLoading: boolean;
  rules: MarkingRule[];
  members: MemberGrantSummary[];
  createOpen: boolean;
  onCloseCreate: () => void;
}) {
  const createMarking = useCreateMarking(projectId);
  const updateMarking = useUpdateMarking(projectId);
  const deleteMarking = useDeleteMarking(projectId);

  const [editor, setEditor] = useState<MarkingEditorState>();
  const [formError, setFormError] = useState<string>();
  const [deleting, setDeleting] = useState<SecurityMarking>();
  const [search, setSearch] = useState('');
  const [viewMode, setViewMode] = useState<'cards' | 'table'>('cards');

  useEffect(() => {
    if (createOpen) {
      setEditor(emptyMarkingEditor());
      setFormError(undefined);
    }
  }, [createOpen]);

  const ruleCountByMarking = useMemo(() => {
    const counts: Record<string, number> = {};
    for (const rule of rules) {
      counts[rule.markingId] = (counts[rule.markingId] ?? 0) + 1;
    }
    return counts;
  }, [rules]);

  const filteredMarkings = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return markings;
    return markings.filter((item) =>
      item.name.toLowerCase().includes(q)
      || item.code.toLowerCase().includes(q)
      || (item.description ?? '').toLowerCase().includes(q)
    );
  }, [markings, search]);

  const totalMembersCount = members.length;

  function closeEditor() {
    setEditor(undefined);
    setFormError(undefined);
    if (createOpen) onCloseCreate();
  }

  function submit() {
    if (!editor) return;
    setFormError(undefined);
    if (!editor.name.trim()) {
      setFormError('标记名称必填');
      return;
    }
    if (!editor.id && !editor.code.trim()) {
      setFormError('标记编码必填');
      return;
    }
    const description = editor.description.trim() || undefined;
    const color = editor.color.trim() || undefined;
    if (editor.id) {
      updateMarking.mutate(
        { markingId: editor.id, name: editor.name.trim(), description, color },
        { onSuccess: () => closeEditor() }
      );
    } else {
      createMarking.mutate(
        { code: editor.code.trim(), name: editor.name.trim(), description, color },
        { onSuccess: () => closeEditor() }
      );
    }
  }

  return (
    <div className="surface-card admin-table-card">
      <div className="admin-table-toolbar">
        <div className="query-search-input admin-search-box">
          <Search size={15} aria-hidden="true" />
          <input
            className="input"
            aria-label="搜索安全标记"
            placeholder="搜索标记名称 / 编码 / 描述"
            value={search}
            onChange={(event) => setSearch(event.target.value)}
          />
        </div>
        <div className="admin-filter-pills">
          <span className="pill pill-neutral mono">{filteredMarkings.length} 个标记</span>
          <div className="dp-view-toggle" role="group" aria-label="标记目录视图切换">
            <button
              type="button"
              className={`dp-view-btn${viewMode === 'cards' ? ' is-active' : ''}`}
              aria-pressed={viewMode === 'cards'}
              onClick={() => setViewMode('cards')}
            >
              <LayoutGrid size={13} aria-hidden="true" />
              卡片视图
            </button>
            <button
              type="button"
              className={`dp-view-btn${viewMode === 'table' ? ' is-active' : ''}`}
              aria-pressed={viewMode === 'table'}
              onClick={() => setViewMode('table')}
            >
              <List size={13} aria-hidden="true" />
              列表视图
            </button>
          </div>
        </div>
      </div>

      {isLoading ? (
        <p className="muted admin-empty-inline">正在加载标记目录…</p>
      ) : markings.length === 0 ? (
        <EmptyState
          title="还没有标记"
          description="先定义安全标记，再配置打标规则与成员通行权限。"
        />
      ) : filteredMarkings.length === 0 ? (
        <EmptyState
          compact
          title="没有匹配的安全标记"
          description="尝试更换关键词，或清空搜索查看全部标记。"
          action={<Button variant="ghost" size="sm" onClick={() => setSearch('')}>清空搜索</Button>}
        />
      ) : viewMode === 'cards' ? (
        <div className="dp-marking-grid" aria-label="标记目录卡片视图">
          {filteredMarkings.map((marking) => {
            const swatchColor = marking.color || '#01a8fd';
            const linkedRules = ruleCountByMarking[marking.id] ?? 0;
            return (
              <article key={marking.id} className="dp-marking-card">
                <div className="dp-marking-accent" style={{ background: swatchColor }} aria-hidden="true" />
                <div className="dp-marking-card-head">
                  <div className="dp-marking-identity">
                    <span
                      className="dp-marking-swatch-tile"
                      style={{ background: `color-mix(in srgb, ${swatchColor} 12%, var(--surface))` }}
                    >
                      <span
                        aria-label={`标记 ${marking.name} 的颜色`}
                        className="dp-marking-swatch-dot"
                        style={{ background: swatchColor }}
                      />
                    </span>
                    <div className="dp-marking-title-wrap">
                      <strong>{marking.name}</strong>
                      <code className="code-inline">{marking.code}</code>
                    </div>
                  </div>
                  <span className="pill pill-info mono">
                    <Shield size={11} aria-hidden="true" />
                    CLEARANCE
                  </span>
                </div>

                <p className="dp-marking-desc">
                  {marking.description || '未填写安全分级说明，适用于行级对象访问隔离。'}
                </p>

                <div className="dp-marking-telemetry mono">
                  <span className="dp-ref-chip">
                    <SlidersHorizontal size={11} aria-hidden="true" />
                    {linkedRules} 条打标规则引用
                  </span>
                  <span className="dp-ref-chip">
                    <Users size={11} aria-hidden="true" />
                    {totalMembersCount} 位项目成员可选
                  </span>
                </div>

                <div className="dp-marking-card-foot">
                  <span className="muted small mono">更新于 {marking.updatedAt}</span>
                  {canManage ? (
                    <span className="row-actions">
                      <Button
                        variant="ghost"
                        size="sm"
                        title="编辑"
                        onClick={() => {
                          setEditor({
                            id: marking.id,
                            code: marking.code,
                            name: marking.name,
                            description: marking.description ?? '',
                            color: marking.color ?? ''
                          });
                          setFormError(undefined);
                        }}
                      >
                        <Pencil size={13} aria-hidden="true" />
                        <span className="sr-only">✎</span>
                      </Button>
                      <Button
                        variant="ghost"
                        size="sm"
                        title="删除"
                        onClick={() => setDeleting(marking)}
                      >
                        <Trash2 size={13} aria-hidden="true" />
                        <span className="sr-only">🗑</span>
                      </Button>
                    </span>
                  ) : (
                    <span className="muted small">只读</span>
                  )}
                </div>
              </article>
            );
          })}
        </div>
      ) : (
        <Table aria-label="标记目录">
          <thead>
            <tr>
              <th>颜色</th>
              <th>编码</th>
              <th>名称</th>
              <th>引用规则</th>
              <th>描述</th>
              <th>更新时间</th>
              <th className="col-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            {filteredMarkings.map((marking) => (
              <tr key={marking.id}>
                <td>
                  <span
                    aria-label={`标记 ${marking.name} 的颜色`}
                    className="dp-marking-inline-dot"
                    style={{
                      display: 'inline-block',
                      width: 14,
                      height: 14,
                      background: marking.color ?? '#01a8fd'
                    }}
                  />
                </td>
                <td><code className="code-inline">{marking.code}</code></td>
                <td><strong>{marking.name}</strong></td>
                <td className="mono small">{ruleCountByMarking[marking.id] ?? 0} 条</td>
                <td>{marking.description || <span className="muted">—</span>}</td>
                <td className="muted small mono">{marking.updatedAt}</td>
                <td className="col-actions">
                  {canManage ? (
                    <span className="row-actions">
                      <Button
                        variant="ghost"
                        size="sm"
                        title="编辑"
                        onClick={() => {
                          setEditor({
                            id: marking.id,
                            code: marking.code,
                            name: marking.name,
                            description: marking.description ?? '',
                            color: marking.color ?? ''
                          });
                          setFormError(undefined);
                        }}
                      >
                        <Pencil size={13} aria-hidden="true" />
                        <span className="sr-only">✎</span>
                      </Button>
                      <Button
                        variant="ghost"
                        size="sm"
                        title="删除"
                        onClick={() => setDeleting(marking)}
                      >
                        <Trash2 size={13} aria-hidden="true" />
                        <span className="sr-only">🗑</span>
                      </Button>
                    </span>
                  ) : (
                    <span className="muted">—</span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </Table>
      )}

      {editor && (
        <Modal
          open
          size="md"
          icon={<Tag size={17} />}
          eyebrow="SECURITY MARKING · 行级数据标签"
          title={editor.id ? '编辑标记' : '新建标记'}
          subtitle="定义安全分类标签与识别色，供打标规则与成员通行权限引用。"
          onClose={closeEditor}
          footer={
            <>
              {formError && <span className="form-error">{formError}</span>}
              <Button variant="secondary" onClick={closeEditor}>
                取消
              </Button>
              <Button
                variant="primary"
                disabled={createMarking.isPending || updateMarking.isPending}
                onClick={submit}
              >
                {createMarking.isPending || updateMarking.isPending ? '保存中…' : '保存'}
              </Button>
            </>
          }
        >
          <div className="dp-marking-editor-stack">
            <div className="dp-marking-preview-bar" aria-label="标记效果实时预览">
              <span className="dp-marking-preview-kicker mono">LIVE PREVIEW · 效果预览</span>
              <div className="dp-marking-preview-badge-row">
                <span className="dp-marking-inline-pill">
                  <span
                    className="dp-marking-inline-dot"
                    aria-hidden="true"
                    style={{ background: editor.color.trim() || '#e11d48' }}
                  />
                  <span>{editor.name.trim() || '示例安全标记'}</span>
                </span>
                <code className="code-inline">{editor.code.trim() || 'MARKING_CODE'}</code>
              </div>
            </div>

            <div className="form-grid dp-marking-form">
              <TextField
                label="标记编码 code"
                value={editor.code}
                placeholder="如 SECRET"
                disabled={Boolean(editor.id)}
                hint="项目内唯一，创建后不可改"
                onChange={(event) => setEditor({ ...editor, code: event.target.value })}
              />
              <TextField
                label="标记名称 *"
                value={editor.name}
                placeholder="如 秘密 / 个人隐私"
                hint="用于规则流水线与成员授权展示"
                onChange={(event) => setEditor({ ...editor, name: event.target.value })}
              />
              <div className="dp-color-picker-block">
                <div className="dp-color-input-row">
                  <TextField
                    label="颜色（可选）"
                    value={editor.color}
                    placeholder="#e11d48"
                    onChange={(event) => setEditor({ ...editor, color: event.target.value })}
                  />
                  <input
                    type="color"
                    aria-label="拾取标记颜色"
                    title="打开系统拾色器"
                    className="dp-native-color-picker"
                    value={/^#[0-9a-fA-F]{6}$/.test(editor.color.trim()) ? editor.color.trim() : '#e11d48'}
                    onChange={(event) => setEditor({ ...editor, color: event.target.value })}
                  />
                </div>
                <div className="dp-color-swatches" role="group" aria-label="推荐标记颜色">
                  {MARKING_COLOR_PRESETS.map((preset) => (
                    <button
                      key={preset.hex}
                      type="button"
                      className={`dp-color-swatch-btn${editor.color.toLowerCase() === preset.hex ? ' is-selected' : ''}`}
                      onClick={() => setEditor({ ...editor, color: preset.hex })}
                    >
                      <span className="dp-color-swatch-dot" style={{ background: preset.hex }} aria-hidden="true" />
                      <span>{preset.label}</span>
                    </button>
                  ))}
                </div>
              </div>
              <TextAreaField
                label="描述"
                value={editor.description}
                placeholder="补充该标记适用的数据保密范围或审批说明…"
                onChange={(event) => setEditor({ ...editor, description: event.target.value })}
              />
            </div>
          </div>
        </Modal>
      )}

      <ConfirmModal
        open={Boolean(deleting)}
        tone="danger"
        icon={<Trash2 size={17} />}
        eyebrow="DANGER ACTION · 移除确认"
        title="删除标记"
        subtitle="移除安全标记定义前请确认已解除关联规则与成员通行权。"
        description={deleting ? `确认删除「${deleting.name}」？若被规则或成员通行权限引用，后端会拒绝（409）。` : undefined}
        confirmLabel={deleteMarking.isPending ? '删除中…' : '确认删除'}
        isPending={deleteMarking.isPending}
        onConfirm={() => deleting && deleteMarking.mutate(deleting.id, { onSuccess: () => setDeleting(undefined) })}
        onClose={() => setDeleting(undefined)}
      />
    </div>
  );
}
