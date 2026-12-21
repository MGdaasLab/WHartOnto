import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { CanvasToolbar } from './CanvasToolbar';

describe('CanvasToolbar', () => {
  afterEach(() => cleanup());

  it('runs viewport actions from the zoom toolbar buttons', async () => {
    const onZoomIn = vi.fn();
    const onZoomOut = vi.fn();
    const onFitView = vi.fn();
    const onAddObjectType = vi.fn();

    render(
      <CanvasToolbar
        canEdit
        linkMode={false}
        zoomPercent={115}
        onZoomIn={onZoomIn}
        onZoomOut={onZoomOut}
        onFitView={onFitView}
        onAutoLayout={vi.fn()}
        onAddObjectType={onAddObjectType}
        onToggleLinkMode={vi.fn()}
        onDeleteSelected={vi.fn()}
      />
    );

    expect(screen.getByLabelText('缩放比例 115%')).toHaveTextContent('115%');
    await userEvent.click(screen.getByRole('button', { name: '放大' }));
    await userEvent.click(screen.getByRole('button', { name: '缩小' }));
    await userEvent.click(screen.getByRole('button', { name: '适应画布' }));

    expect(onZoomIn).toHaveBeenCalledTimes(1);
    expect(onZoomOut).toHaveBeenCalledTimes(1);
    expect(onFitView).toHaveBeenCalledTimes(1);

    await userEvent.click(screen.getByRole('button', { name: '对象类型' }));

    expect(onAddObjectType).toHaveBeenCalledTimes(1);
  });
});
