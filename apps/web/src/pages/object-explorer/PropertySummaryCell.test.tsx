import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { PropertySummaryCell } from './PropertySummaryCell';

describe('PropertySummaryCell', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('renders up to three chips plus +N for the rest', () => {
    render(<PropertySummaryCell properties={{ a: '1', b: '2', c: '3', d: '4', e: '5' }} />);
    expect(screen.getByText('a')).toBeInTheDocument();
    expect(screen.getByText('b')).toBeInTheDocument();
    expect(screen.getByText('c')).toBeInTheDocument();
    expect(screen.queryByText('d')).not.toBeInTheDocument();
    expect(screen.getByText('+2')).toBeInTheDocument();
  });

  it('shows all properties in the hover popover rendered via portal', async () => {
    render(<PropertySummaryCell properties={{ a: '1', b: '2', c: '3', d: '4' }} />);
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument();
    await userEvent.hover(screen.getByText('+1'));
    await waitFor(() => expect(screen.getByRole('tooltip')).toBeInTheDocument());
    const popover = screen.getByRole('tooltip');
    // portal 挂在 body 下,不受表格滚动容器裁剪
    expect(popover.closest('body')).not.toBeNull();
    expect(popover.parentElement).toBe(document.body);
    expect(popover.textContent).toContain('d');
    expect(popover.textContent).toContain('4');
  });

  it('flips the popover upward when space below the viewport is scarce', async () => {
    // 视口 800px 高,单元格 bottom 在 750px:下方只剩 44px,应向上翻
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockReturnValue({
      x: 100, y: 726, top: 726, bottom: 750, left: 100, right: 200,
      width: 100, height: 24, toJSON: () => ({})
    } as DOMRect);
    Object.defineProperty(window, 'innerHeight', { value: 800, configurable: true });
    Object.defineProperty(window, 'innerWidth', { value: 1200, configurable: true });

    render(<PropertySummaryCell properties={{ a: '1', b: '2', c: '3', d: '4' }} />);
    await userEvent.hover(screen.getByText('a'));
    const popover = await screen.findByRole('tooltip');
    expect(popover.style.bottom).not.toBe('');
    expect(popover.style.top).toBe('');
  });

  it('closes the popover on scroll', async () => {
    render(<PropertySummaryCell properties={{ a: '1', b: '2', c: '3', d: '4' }} />);
    await userEvent.hover(screen.getByText('+1'));
    await screen.findByRole('tooltip');
    window.dispatchEvent(new Event('scroll'));
    await waitFor(() => expect(screen.queryByRole('tooltip')).not.toBeInTheDocument());
  });

  it('renders a dash for empty properties', () => {
    render(<PropertySummaryCell properties={{}} />);
    expect(screen.getByText('—')).toBeInTheDocument();
  });

  it('renders the *** sentinel plus a restricted badge for masked values', () => {
    render(<PropertySummaryCell properties={{ salary: '***', name: '张三' }} />);
    expect(screen.getByText('张三')).toBeInTheDocument();
    expect(screen.getByText('***')).toBeInTheDocument();
    expect(screen.getByText('受限')).toBeInTheDocument();
  });
});
