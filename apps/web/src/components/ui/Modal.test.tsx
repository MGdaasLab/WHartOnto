import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { ConfirmModal, Modal, ModalNotice } from './Modal';

describe('Modal', () => {
  afterEach(() => cleanup());

  it('renders centered by default', () => {
    render(
      <Modal open title="测试弹窗" onClose={() => { }}>
        <p>内容</p>
      </Modal>
    );
    const dialog = screen.getByRole('dialog', { name: '测试弹窗' });
    expect(dialog).toBeInTheDocument();
    expect(dialog.className).toContain('modal');
    expect(dialog.className).not.toContain('modal-right');
  });

  it('renders a right-side drawer when placement is right', () => {
    render(
      <Modal open title="抽屉" placement="right" onClose={() => { }}>
        <p>抽屉内容</p>
      </Modal>
    );
    const dialog = screen.getByRole('dialog', { name: '抽屉' });
    expect(dialog.className).toContain('modal-right');
    const overlay = dialog.parentElement as HTMLElement;
    expect(overlay.className).toContain('modal-overlay-right');
  });

  it('renders nothing when closed', () => {
    render(
      <Modal open={false} title="关闭态" onClose={() => { }}>
        <p>不可见</p>
      </Modal>
    );
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('renders default size without modal-lg class', () => {
    render(
      <Modal open title="普通弹窗" onClose={() => { }}>
        <p>内容</p>
      </Modal>
    );
    expect(screen.getByRole('dialog', { name: '普通弹窗' }).className).not.toContain('modal-lg');
  });

  it('renders large size with modal-lg class', () => {
    render(
      <Modal open size="lg" title="对象 360°" onClose={() => { }}>
        <p>内容</p>
      </Modal>
    );
    expect(screen.getByRole('dialog', { name: '对象 360°' }).className).toContain('modal-lg');
  });

  it('renders rich header with eyebrow, subtitle, icon and closes on Escape', () => {
    const onClose = vi.fn();
    render(
      <Modal
        open
        eyebrow="SECURITY MARKING"
        subtitle="定义安全分类标签"
        icon={<span data-testid="modal-icon">*</span>}
        title="新建标记"
        onClose={onClose}
      >
        <p>内容</p>
      </Modal>
    );
    const dialog = screen.getByRole('dialog', { name: '新建标记' });
    expect(dialog).toBeInTheDocument();
    expect(screen.getByText('SECURITY MARKING')).toBeInTheDocument();
    expect(screen.getByText('定义安全分类标签')).toBeInTheDocument();
    expect(screen.getByTestId('modal-icon')).toBeInTheDocument();
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('applies semantic tone and small prompt size classes on Modal', () => {
    render(
      <Modal open size="sm" tone="warning" title="警告提示" onClose={() => { }}>
        <ModalNotice tone="warning" title="注意" badge="WARN">
          确认操作前请核对上下文。
        </ModalNotice>
      </Modal>
    );
    const dialog = screen.getByRole('dialog', { name: '警告提示' });
    expect(dialog).toHaveClass('modal', 'modal-sm', 'modal-tone-warning');
    expect(screen.getByText('注意')).toBeInTheDocument();
    expect(screen.getByText('WARN')).toBeInTheDocument();
    expect(screen.getByText('确认操作前请核对上下文。')).toBeInTheDocument();
  });

  it('renders ConfirmModal with danger styling and triggers confirm and cancel handlers', () => {
    const onConfirm = vi.fn();
    const onClose = vi.fn();
    render(
      <ConfirmModal
        open
        title="删除对象集"
        description="确认删除当前对象集？"
        warning="删除后不可恢复。"
        onConfirm={onConfirm}
        onClose={onClose}
      />
    );

    const dialog = screen.getByRole('dialog', { name: '删除对象集' });
    expect(dialog).toHaveClass('modal-sm', 'modal-tone-danger');
    expect(screen.getByText('DANGER ACTION · 移除确认')).toBeInTheDocument();
    expect(screen.getByText('确认删除当前对象集？')).toBeInTheDocument();
    expect(screen.getByText('删除后不可恢复。')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '确认删除' }));
    expect(onConfirm).toHaveBeenCalledTimes(1);

    fireEvent.click(screen.getByRole('button', { name: '取消' }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });
});
