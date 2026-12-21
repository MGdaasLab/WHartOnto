import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const appCss = readFileSync(join(process.cwd(), 'src/styles/app.css'), 'utf8');

function zIndexFor(selector: string) {
  const escapedSelector = selector.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const match = appCss.match(new RegExp(`${escapedSelector}\\s*\\{[^}]*z-index:\\s*(\\d+)`, 's'));
  return match ? Number(match[1]) : undefined;
}

function projectTriggerDeclarations() {
  const match = appCss.match(/\.project-trigger\s*\{(?<declarations>[^}]*)\}/s);
  return match?.groups?.declarations ?? '';
}

function projectNativeSelectDeclarations() {
  const match = appCss.match(/\.project-native-select\s*\{(?<declarations>[^}]*)\}/s);
  return match?.groups?.declarations ?? '';
}

function declarationsFor(selector: string) {
  const escapedSelector = selector.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const match = appCss.match(new RegExp(`${escapedSelector}\\s*\\{(?<declarations>[^}]*)\\}`, 's'));
  return match?.groups?.declarations ?? '';
}

function projectMenuDeclarations() {
  return declarationsFor('.project-menu');
}

function userDropdownItemDeclarations() {
  return declarationsFor('.user-dropdown-item');
}

function defaultButtonSelector() {
  const match = appCss.match(/(button:not\([^{}]+)\s*\{/s);
  return match?.[1] ?? '';
}

describe('button styling entry point', () => {
  // 回归：以前任何原生 <button> 默认就是蓝色主按钮，靿 30 多个 :not() 排除项打补丁。
  // 现在 .btn 是唯一的按钮样式入口，语义化元素（tab/option/menuitem/列表行）各自定义外观。
  it('does not style raw buttons through a global exclusion selector', () => {
    expect(defaultButtonSelector()).toBe('');
    expect(appCss).not.toMatch(/\nbutton:not\(/);
  });

  it('keeps the reset for raw buttons neutral', () => {
    expect(appCss).toMatch(/\nbutton\s*\{\s*border:\s*none;\s*background:\s*none;\s*cursor:\s*pointer;\s*\}/);
  });

  it('styles .btn as a standalone rule', () => {
    const styles = declarationsFor('.btn');

    expect(styles).toContain('display: inline-flex');
    expect(styles).toContain('background: var(--brand-grad)');
  });
});

describe('canvas overlay layers', () => {
  it('keeps the workflow button on the workflow dock layer below the node info panel', () => {
    const workflowButtonLayer = zIndexFor('.canvas-workflow-cta');
    const workflowDockLayer = zIndexFor('.canvas-workflow-dock');
    const nodeInfoPanelLayer = zIndexFor('.canvas-prop-panel');

    expect(workflowButtonLayer).toBe(workflowDockLayer);
    expect(workflowButtonLayer).toBeLessThan(nodeInfoPanelLayer!);
  });

  it('keeps the AI assistant button below the node info panel', () => {
    const aiAssistantButtonLayer = zIndexFor('.canvas-ai-fab');
    const nodeInfoPanelLayer = zIndexFor('.canvas-prop-panel');

    expect(aiAssistantButtonLayer).toBeLessThan(nodeInfoPanelLayer!);
  });

  it('marks deleted properties with the danger color', () => {
    const deletedPropertyStyles = declarationsFor('.property-deleted');

    expect(deletedPropertyStyles).toContain('color: var(--danger)');
  });

  it('styles the canvas HUD, frosted prop panel, and connected edge highlights', () => {
    expect(declarationsFor('.canvas-hud')).toContain('position: absolute');
    expect(declarationsFor('.canvas-prop-panel')).toContain('width: min(340px, 92vw)');
    expect(declarationsFor('.edge-connected path.react-flow__edge-path')).toContain('stroke: var(--link-color, var(--accent))');
    expect(declarationsFor('.node-card-pk')).toContain('font-weight: 700');
  });
});

describe('project picker styles', () => {
  it('uses a custom trigger while keeping the native select visually hidden', () => {
    const triggerStyles = projectTriggerDeclarations();
    const nativeSelectStyles = projectNativeSelectDeclarations();

    expect(triggerStyles).toContain('appearance: none');
    expect(triggerStyles).toContain('-webkit-appearance: none');
    expect(nativeSelectStyles).toContain('width: 1px');
    expect(nativeSelectStyles).toContain('opacity: 0');
  });

  it('matches the shell menu surface style', () => {
    const menuStyles = projectMenuDeclarations();

    expect(menuStyles).toContain('border: 1px solid var(--border)');
    expect(menuStyles).toContain('border-radius: var(--radius-md)');
    expect(menuStyles).toContain('background: var(--surface)');
  });

  it('keeps menu options self-styled instead of relying on a global button exclusion', () => {
    const optionStyles = declarationsFor('.project-option');

    expect(optionStyles).toContain('background: transparent');
    expect(optionStyles).toContain('text-align: left');
  });
});

describe('Object Explorer styles', () => {
  it('removes shell gutters for the edge-to-edge explorer', () => {
    const explorerBodyStyles = declarationsFor('.main-body:has(> .object-explorer-page:not(.page-stack))');

    expect(explorerBodyStyles).toContain('padding: 0');
    expect(explorerBodyStyles).toContain('margin: 0');
    expect(explorerBodyStyles).toContain('overflow: hidden');
  });

  it('keeps the explorer viewport bounded through the first narrow breakpoint', () => {
    expect(appCss).toMatch(
      /@media \(max-width: 920px\)[\s\S]*?\.app:has\(\.object-explorer-page:not\(\.page-stack\)\)\s*\{[^}]*height:\s*100vh[^}]*min-height:\s*0[^}]*overflow:\s*hidden[^}]*\}/
    );
    expect(appCss).toMatch(
      /@media \(max-width: 920px\)[\s\S]*?\.main:has\(\.object-explorer-page:not\(\.page-stack\)\)\s*\{[^}]*min-height:\s*0[^}]*overflow:\s*hidden[^}]*\}/
    );
    expect(appCss).toMatch(
      /@media \(max-width: 820px\)[\s\S]*?\.app:has\(\.object-explorer-page:not\(\.page-stack\)\)\s*\{[^}]*height:\s*auto[^}]*min-height:\s*100vh[^}]*overflow:\s*visible[^}]*\}/
    );
  });

  it('uses the result toolbar hook at desktop and stacked breakpoints', () => {
    const toolbarStyles = declarationsFor('.object-result-toolbar');

    expect(toolbarStyles).toContain('display: flex');
    expect(toolbarStyles).toContain('justify-content: flex-end');
    expect(appCss).toMatch(
      /@media \(max-width: 820px\)[\s\S]*?\.object-result-toolbar\s*\{[^}]*align-items:\s*stretch[^}]*flex-direction:\s*column[^}]*\}/
    );
    expect(appCss).not.toContain('.object-set-bar');
  });

  it('keeps keyboard focus visible and fits the explorer at 1280px', () => {
    expect(declarationsFor('.object-result-row:focus-visible')).toContain('outline: 2px solid var(--accent)');
    expect(declarationsFor('.object-set-shell')).toContain('grid-template-columns: minmax(0, 1fr) 300px');
  });

  it('keeps the collapsed context rail neutral and makes context content scrollable', () => {
    expect(declarationsFor('.object-set-shell.detail-pane-collapsed .object-set-right')).toContain('background: var(--surface)');
    expect(declarationsFor('.object-context-content')).toContain('overflow-y: auto');
    expect(appCss).toMatch(/\.object-lineage \.table-wrap[\s\S]*?overflow-x: auto/);
  });

  it('renders the expanded context as grouped cards without an explorer title bar', () => {
    expect(appCss).not.toContain('.object-explorer-header');
    expect(declarationsFor('.object-context-content')).toContain('padding: 14px');
    expect(declarationsFor('.context-card')).toContain('border: 1px solid var(--border)');
    expect(declarationsFor('.context-card')).toContain('border-radius: 8px');
    expect(declarationsFor('.context-card')).toContain('background: var(--hover)');
  });

  it('styles the 360 detail modal grid and graph nodes', () => {
    expect(declarationsFor('.object-detail-grid')).toContain('grid-template-columns: minmax(320px, 38%) minmax(0, 1fr)');
    // 节点从圆形改为胶囊：横向排布才放得下人可读的名称
    expect(declarationsFor('.object-graph-node')).toContain('border-radius: 8px');
    expect(declarationsFor('.object-graph-node-text b')).toContain('font-size: 12px');
    expect(declarationsFor('.modal-lg')).toContain('width: 92vw');
  });

  it('styles the runtime launcher cards and compact command strip', () => {
    expect(declarationsFor('.object-launcher-grid')).toContain('display: grid');
    expect(declarationsFor('.object-explorer-command-strip')).toContain('border-radius: var(--radius-md)');
    expect(declarationsFor('.object-pk-pill')).toContain('font-weight: 600');
    expect(declarationsFor('.object-detail-grid.is-graph-expanded')).toContain('grid-template-columns: minmax(0, 1fr)');
    expect(declarationsFor('.object-depth-segmented')).toContain('display: inline-flex');
    expect(declarationsFor('.action-engine-badge')).toContain('display: inline-flex');
    expect(declarationsFor('.action-pipeline-strip')).toContain('display: flex');
  });
});

describe('drawer styles', () => {
  it('keeps the right-side drawer body scrollable', () => {
    expect(appCss).toMatch(/\.modal-right \.modal-body\s*\{[^}]*overflow-y:\s*auto/);
  });
});

describe('popup animation', () => {
  it('fades the overlay and slides the drawer instead of popping in', () => {
    expect(appCss).toMatch(/\.modal-overlay\s*\{[^}]*opacity:\s*0/);
    expect(appCss).toMatch(/\.modal-overlay\.open\s*\{[^}]*opacity:\s*1/);
    expect(appCss).toMatch(/\.modal-overlay-right \.modal\s*\{[^}]*transform:\s*translateX\(32px\)/);
    expect(appCss).toMatch(/@keyframes pop-in\s*\{/);
    expect(appCss).toMatch(/@media \(prefers-reduced-motion: reduce\)/);
  });
});

describe('table page layout', () => {
  it('keeps the page fixed and scrolls only the table body', () => {
    expect(appCss).toMatch(/\.main-body:has\(> \.fixed-table-page\)\s*\{[^}]*overflow:\s*hidden/);
    expect(appCss).toMatch(/\.fixed-table-page \.table-wrap\s*\{[^}]*overflow:\s*auto/);
    expect(appCss).toMatch(/\.fixed-table-page \.table thead th\s*\{[^}]*position:\s*sticky/);
    expect(appCss).toMatch(
      /@media \(max-width: 920px\)[\s\S]*?\.main-body:has\(> \.fixed-table-page\)\s*\{[^}]*overflow-y:\s*auto/
    );
  });
});

describe('table header styling', () => {
  it('keeps the header on the soft surface tint instead of a strong gray band', () => {
    // 页签/工具栏是白底，表头如果太重会在接缝处形成硬灰带
    expect(appCss).toMatch(/\.table thead th,\s*th\s*\{[^}]*background:\s*var\(--hover\)/);
    expect(appCss).not.toMatch(/\.table thead th,\s*th\s*\{[^}]*background:\s*var\(--sunken\)/);
  });
});

describe('content card tabs', () => {
  it('keeps page tabs attached to the card header and the underline on the divider', () => {
    const headStyles = declarationsFor('.content-card-head');

    expect(headStyles).toContain('border-bottom: 1px solid var(--border)');
    expect(appCss).toMatch(/\.content-card-tabs \.tab-row\s*\{[^}]*border-bottom:\s*0/);
    expect(appCss).toMatch(/\.content-card-tabs \.tab::after\s*\{[^}]*bottom:\s*-1px/);
  });

  it('renders pagination as a footer row inside the card', () => {
    expect(appCss).toMatch(/\.content-card\s*>\s*\.object-pagination\s*\{[^}]*border-top:\s*1px solid var\(--border\)/);
  });
});

describe('form layout styles', () => {
  it('keeps aligned inputs from stretching when siblings have hints', () => {
    // 回归：两列表单里带 hint 的字段会多占一行，曾把相邻输入框纵向拉伸
    expect(appCss).toMatch(/\.form-group,\s*label\s*\{[^}]*align-content:\s*start/);
    expect(appCss).toMatch(/\.form-grid\s*\{[^}]*align-items:\s*start/);
    expect(appCss).toMatch(/\.dropdown-field\s*\{[^}]*align-content:\s*start/);
  });
});

describe('user menu styles', () => {
  it('keeps dropdown actions self-styled instead of relying on a global button exclusion', () => {
    const itemStyles = userDropdownItemDeclarations();

    expect(itemStyles).toContain('background: transparent');
    expect(itemStyles).toContain('justify-content: flex-start');
  });
});

describe('mapping workspace layout', () => {
  it('stacks the mapping studio page cleanly and aligns content to start', () => {
    const pageStyles = declarationsFor('.mapping-page');

    expect(pageStyles).toContain('display: grid');
    expect(pageStyles).toContain('align-content: start');
  });

  it('uses a three-column semantic mapping grid with a narrow stacked breakpoint', () => {
    expect(declarationsFor('.mapping-studio-grid')).toContain('grid-template-columns: repeat(3, minmax(0, 1fr))');
    expect(appCss).toMatch(
      /@media \(max-width: 1140px\)[\s\S]*?\.mapping-studio-grid\s*\{[^}]*grid-template-columns:\s*minmax\(0, 1fr\)/
    );
  });

  it('keeps semantic column header icons aligned with ontology semantic colors', () => {
    expect(declarationsFor('.mapping-studio-col-title .is-source-icon')).toContain('color: var(--brand-sky)');
    expect(declarationsFor('.mapping-studio-col-title .is-link-icon')).toContain('color: var(--brand-teal)');
    expect(declarationsFor('.mapping-studio-col-title .is-target-icon')).toContain('color: var(--brand-emerald)');
  });

  it('pins the validation result to the top of the scrolling editor', () => {
    // 校验按钮在页头，结果必须吸顶可见，不能随编辑区滚动藏到底部。
    const resultStyles = declarationsFor('.mapping-validation-result');

    expect(resultStyles).toContain('position: sticky');
    expect(resultStyles).toContain('top: 0');
    expect(appCss).toMatch(
      /\.mapping-validation-result \.mapping-validation-head\s*\{[^}]*justify-content:\s*space-between/
    );
  });

  it('styles the mapping hero banner and responsive scope grid', () => {
    expect(declarationsFor('.mapping-hero')).toContain('border-radius: var(--radius-lg)');
    expect(declarationsFor('.mapping-scope')).toContain('display: grid');
    expect(declarationsFor('.mapping-studio-col')).toContain('flex-direction: column');
  });
});

describe('mapping hydration styles', () => {
  it('uses a stable unframed section without a fixed width', () => {
    const panelStyles = declarationsFor('.mapping-hydration-panel');

    expect(panelStyles).toContain('display: grid');
    expect(panelStyles).toContain('min-height:');
    expect(panelStyles).toContain('border-block: 1px solid var(--border)');
    expect(panelStyles).not.toContain('width:');
    expect(panelStyles).not.toContain('background:');
  });

  it('stacks history metadata on narrow screens', () => {
    expect(appCss).toMatch(
      /@media \(max-width: 720px\)[\s\S]*?\.mapping-hydration-history-row\s*\{[^}]*grid-template-columns:\s*1fr[^}]*\}/
    );
  });
});

describe('AI conversation workspace styles', () => {
  it('uses the approved panel width and desktop conversation track', () => {
    const panelStyles = declarationsFor('.canvas-ai-panel');
    const workspaceStyles = declarationsFor('.canvas-ai-workspace');

    expect(panelStyles).toContain('width: min(720px, calc(100% - 48px))');
    expect(workspaceStyles).toContain('display: grid');
    expect(workspaceStyles).toContain('grid-template-columns: 220px minmax(0, 1fr)');
    expect(workspaceStyles).toContain('min-height: 0');
  });

  it('ellipsizes conversation titles and keeps row actions stable', () => {
    const titleStyles = declarationsFor('.canvas-ai-conversation-title');
    const actionStyles = declarationsFor('.canvas-ai-conversation-actions .btn');

    expect(titleStyles).toContain('overflow: hidden');
    expect(titleStyles).toContain('text-overflow: ellipsis');
    expect(titleStyles).toContain('white-space: nowrap');
    expect(actionStyles).toContain('width: 28px');
    expect(actionStyles).toContain('height: 28px');
    expect(actionStyles).toContain('min-height: 28px');
  });

  it('stacks the workspace and scrolls conversations horizontally on narrow screens', () => {
    expect(appCss).toMatch(
      /@media \(max-width: 640px\)[\s\S]*?\.canvas-ai-workspace\s*\{[^}]*grid-template-columns:\s*1fr[^}]*\}/
    );
    expect(appCss).toMatch(
      /@media \(max-width: 640px\)[\s\S]*?\.canvas-ai-conversation-list\s*\{[^}]*overflow-x:\s*auto[^}]*\}/
    );
    expect(appCss).toMatch(
      /@media \(max-width: 640px\)[\s\S]*?\.canvas-ai-conversation-actions \.btn\s*\{[^}]*width:\s*44px[^}]*height:\s*44px[^}]*min-height:\s*44px[^}]*\}/
    );
  });

  it('keeps conversation controls self-styled instead of relying on a global button exclusion', () => {
    expect(declarationsFor('.canvas-ai-conversation-select')).toContain('display: grid');
    // "new conversation" carries .btn itself, so it inherits layout from .btn and only overrides color here
    expect(declarationsFor('.canvas-ai-conversation-new.btn')).toContain('background: var(--surface)');
  });
});

describe('data source workspace styles', () => {
  it('keeps sidebar filters and list items self-styled instead of relying on a global button exclusion', () => {
    expect(declarationsFor('.data-source-filter')).toContain('display: inline-flex');
    expect(appCss).toMatch(/\.ai-provider-list-item,\s*\.mapping-list-item\s*\{[^}]*display:\s*grid/);
  });

  it('pins the filter toolbar and the source list together while the page scrolls', () => {
    // 回归：工具条吸顶 top:0，左侧列表吸在工具条正下方（高度由 --ds-toolbar-h 同步，窄屏折行也跟得上）；
    // 两者 z-index 必须是 工具条 > 列表，否则列表卡片会盖住工具条
    const toolbarStyles = declarationsFor('.ds-toolbar');
    const sidebarStyles = declarationsFor('.data-source-sidebar');

    expect(toolbarStyles).toContain('position: sticky');
    // 工具条向上偏移一个 gutter 吸顶，盖住 .main-body 的 padding，否则右侧内容会从上方间隙透出
    expect(toolbarStyles).toContain('top: calc(-1 * var(--ds-gutter))');
    // 默认和原型一样裸露（透明无背景），只有吸顶后才显示毛玻璃底和下边线
    expect(toolbarStyles).toContain('background: transparent');
    expect(toolbarStyles).not.toContain('backdrop-filter');
    const stuckStyles = declarationsFor('.ds-toolbar.is-stuck');
    expect(stuckStyles).toContain('backdrop-filter: blur(12px)');
    expect(stuckStyles).toContain('border-bottom-color: var(--border)');
    expect(sidebarStyles).toContain('position: sticky');
    // 列表吸在工具条可视底边：top = 工具条实际高度 − 向上偏移的 24px
    expect(sidebarStyles).toContain('top: var(--ds-toolbar-offset');
    expect(sidebarStyles).toMatch(/max-height:\s*calc\(100vh - 56px - var\(--ds-toolbar-offset/);
    expect(appCss).toContain('--ds-toolbar-offset: calc(var(--ds-toolbar-h, 48px) - 24px)');
    expect(sidebarStyles).toContain('overflow-y: auto');
    const toolbarZ = Number(toolbarStyles.match(/z-index:\s*(\d+)/)?.[1]);
    const sidebarZ = Number(sidebarStyles.match(/z-index:\s*(\d+)/)?.[1]);
    expect(toolbarZ).toBeGreaterThan(sidebarZ);
    // 单栏堆叠时列表不再吸顶
    expect(appCss).toMatch(
      /@media \(max-width: 1080px\)[\s\S]*?\.data-source-sidebar\s*\{[^}]*position:\s*static[^}]*max-height:\s*none/
    );
  });

  it('bounds the detail column so wide content cannot stretch the workspace', () => {
    const detailStyles = declarationsFor('.data-source-detail');
    const scrollStyles = declarationsFor('.ds-dataset-scroll');
    const gridStyles = declarationsFor('.ds-dataset-grid');

    expect(detailStyles).toContain('grid-template-columns: minmax(0, 1fr)');
    // 数据集瓦片区：容器限高 + 纵向滚动（滚轮才能在区域内滚动），且禁止横向溢出；
    // 列最小宽用 min(200px, 100%) 兜底，窄容器只减列数、不会撑出横向滚动条
    expect(scrollStyles).toContain('max-height: 300px');
    expect(scrollStyles).toContain('overflow-y: auto');
    expect(scrollStyles).toContain('overflow-x: hidden');
    expect(gridStyles).toContain('repeat(auto-fill, minmax(min(200px, 100%), 1fr))');
  });

  it('ellipsizes long dataset metadata instead of widening the table', () => {
    const metaStyles = declarationsFor('.data-source-dataset-meta');

    expect(metaStyles).toContain('text-overflow: ellipsis');
    expect(metaStyles).toContain('overflow: hidden');
    expect(metaStyles).toContain('white-space: nowrap');
  });
});

describe('action studio master-detail styles', () => {
  it('lays out action list and pipeline workbench in a 5:7 split and stacks on narrow viewports', () => {
    const gridStyles = declarationsFor('.action-studio-grid');
    expect(gridStyles).toContain('display: grid');
    expect(gridStyles).toContain('grid-template-columns: minmax(340px, 5fr) minmax(0, 7fr)');
    expect(appCss).toMatch(
      /@media \(max-width: 1060px\)[\s\S]*?\.action-studio-grid\s*\{[^}]*grid-template-columns:\s*1fr[^}]*\}/
    );
  });

  it('keeps home workbench full-width like other workspace pages', () => {
    const homeStyles = declarationsFor('.home-page');
    expect(homeStyles).toContain('width: 100%');
    expect(homeStyles).not.toContain('max-width:');
  });

  it('bounds AI provider sidebar width so the editor keeps primary workspace area', () => {
    const layoutStyles = declarationsFor('.ai-provider-layout');
    expect(layoutStyles).toContain('grid-template-columns: minmax(280px, 320px) minmax(0, 1fr)');
  });

  it('lays out audit log table and payload inspector side by side on wide screens', () => {
    const auditGrid = declarationsFor('.audit-workspace-grid');
    expect(auditGrid).toContain('grid-template-columns: minmax(0, 7fr) minmax(340px, 5fr)');
    expect(appCss).toMatch(
      /@media \(max-width: 1140px\)[\s\S]*?\.audit-workspace-grid\s*\{[^}]*grid-template-columns:\s*1fr[^}]*\}/
    );
  });

  it('keeps base input exclusion wrapped in :where() so icon-padded inputs keep their left padding', () => {
    expect(appCss).toContain(':where(input:not([type="checkbox"], [type="color"])),');
    expect(declarationsFor('.login-input-wrap .login-input')).toContain('padding: 0 12px 0 38px');
    expect(declarationsFor('.query-search-input .input')).toContain('padding-left: 34px');
  });
});
