import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react';
import { createPortal } from 'react-dom';
import { ChevronDown } from 'lucide-react';

export interface DropdownOption {
  value: string;
  label: string;
}

/**
 * 自定义下拉选择（替代原生 <select>）。
 *
 * 为什么不用原生 select：部分 Windows / GPU 环境下浏览器原生下拉弹层的选项文字
 * 不绘制（弹层白底无字、但可键盘选择），属于浏览器弹层渲染缺陷，应用侧无法通过
 * 样式修复。自绘弹层（portal + 绝对定位）在所有环境下渲染一致，且不受弹窗
 * overflow 裁剪影响。
 */
export function DropdownField({
  label,
  value,
  options,
  onChange,
  placeholder = '请选择…',
  hint,
  disabled
}: {
  label: string;
  value: string;
  options: DropdownOption[];
  onChange: (value: string) => void;
  placeholder?: string;
  hint?: string;
  disabled?: boolean;
}) {
  const [open, setOpen] = useState(false);
  const [activeIndex, setActiveIndex] = useState(-1);
  const [menuRect, setMenuRect] = useState<{ left: number; top: number; width: number; maxHeight: number }>();
  const rootRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);
  const listboxId = useId();

  const current = options.find((option) => option.value === value);
  const display = current?.label ?? (value ? value : placeholder);

  useEffect(() => {
    if (!open) return undefined;
    function handlePointerDown(event: PointerEvent) {
      const target = event.target as Node;
      if (rootRef.current?.contains(target) || menuRef.current?.contains(target)) {
        return;
      }
      setOpen(false);
    }
    function handleResize() {
      setOpen(false);
    }
    // 页面/弹窗滚动时菜单会脱离锚点，需收起；但菜单自身滚动（滚轮翻选项）必须放行。
    function handleScroll(event: Event) {
      const target = event.target;
      if (target instanceof Node && (menuRef.current?.contains(target) || rootRef.current?.contains(target))) {
        return;
      }
      setOpen(false);
    }
    document.addEventListener('pointerdown', handlePointerDown);
    window.addEventListener('resize', handleResize);
    window.addEventListener('scroll', handleScroll, true);
    return () => {
      document.removeEventListener('pointerdown', handlePointerDown);
      window.removeEventListener('resize', handleResize);
      window.removeEventListener('scroll', handleScroll, true);
    };
  }, [open]);

  function openMenu() {
    const trigger = triggerRef.current;
    if (disabled || !trigger) return;
    const rect = trigger.getBoundingClientRect();
    const spaceBelow = window.innerHeight - rect.bottom - 12;
    const maxHeight = Math.max(160, Math.min(320, spaceBelow));
    setMenuRect({ left: rect.left, top: rect.bottom + 4, width: rect.width, maxHeight });
    setActiveIndex(Math.max(0, options.findIndex((option) => option.value === value)));
    setOpen(true);
  }

  function choose(option: DropdownOption) {
    onChange(option.value);
    setOpen(false);
  }

  function handleTriggerKeyDown(event: KeyboardEvent<HTMLButtonElement>) {
    if (!open) {
      if (event.key === 'ArrowDown' || event.key === 'ArrowUp' || event.key === 'Enter' || event.key === ' ') {
        event.preventDefault();
        openMenu();
      }
      return;
    }
    switch (event.key) {
      case 'ArrowDown':
        event.preventDefault();
        setActiveIndex((index) => Math.min(options.length - 1, index + 1));
        break;
      case 'ArrowUp':
        event.preventDefault();
        setActiveIndex((index) => Math.max(0, index - 1));
        break;
      case 'Home':
        event.preventDefault();
        setActiveIndex(0);
        break;
      case 'End':
        event.preventDefault();
        setActiveIndex(options.length - 1);
        break;
      case 'Enter':
      case ' ':
        event.preventDefault();
        if (activeIndex >= 0 && options[activeIndex]) {
          choose(options[activeIndex]);
        }
        break;
      case 'Escape':
        event.preventDefault();
        setOpen(false);
        break;
      case 'Tab':
        setOpen(false);
        break;
      default:
        break;
    }
  }

  return (
    <div className="dropdown-field" ref={rootRef}>
      <span className="dropdown-label">{label}</span>
      <button
        ref={triggerRef}
        type="button"
        className="dropdown-trigger"
        role="combobox"
        aria-label={label}
        aria-expanded={open}
        aria-haspopup="listbox"
        aria-controls={open ? listboxId : undefined}
        aria-activedescendant={open && activeIndex >= 0 ? `${listboxId}-option-${activeIndex}` : undefined}
        disabled={disabled}
        onClick={() => (open ? setOpen(false) : openMenu())}
        onKeyDown={handleTriggerKeyDown}
      >
        <span className="dropdown-trigger-label">{display}</span>
        <ChevronDown aria-hidden="true" className="dropdown-trigger-icon" />
      </button>
      {hint && <small className="hint">{hint}</small>}
      {open && menuRect && createPortal(
        <div
          ref={menuRef}
          className="dropdown-menu"
          role="listbox"
          id={listboxId}
          aria-label={label}
          style={{ left: menuRect.left, top: menuRect.top, width: menuRect.width, maxHeight: menuRect.maxHeight }}
        >
          {options.map((option, index) => (
            <button
              key={`${option.value}#${index}`}
              type="button"
              id={`${listboxId}-option-${index}`}
              role="option"
              className="dropdown-option"
              aria-selected={option.value === value}
              data-active={index === activeIndex}
              onClick={() => choose(option)}
              onMouseEnter={() => setActiveIndex(index)}
            >
              {option.label}
            </button>
          ))}
        </div>,
        document.body
      )}
    </div>
  );
}
