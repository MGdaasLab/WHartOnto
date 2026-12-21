import {
  Children,
  Fragment,
  isValidElement,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type ChangeEvent,
  type KeyboardEvent,
  type ReactElement,
  type ReactNode,
  type SelectHTMLAttributes
} from 'react';
import { createPortal } from 'react-dom';
import { ChevronDown } from 'lucide-react';

export interface ParsedSelectOption {
  value: string;
  label: string;
  disabled: boolean;
}

function extractNodeText(node: ReactNode): string {
  if (node == null || typeof node === 'boolean') return '';
  if (typeof node === 'string' || typeof node === 'number') return String(node);
  if (Array.isArray(node)) return node.map(extractNodeText).join('');
  if (isValidElement<{ children?: ReactNode }>(node)) {
    return extractNodeText(node.props.children);
  }
  return '';
}

function collectSelectOptions(children: ReactNode): ParsedSelectOption[] {
  const result: ParsedSelectOption[] = [];
  Children.forEach(children, (child) => {
    if (!isValidElement(child)) return;
    if (child.type === Fragment || child.type === 'optgroup') {
      const props = child.props as { children?: ReactNode };
      result.push(...collectSelectOptions(props.children));
      return;
    }
    if (child.type === 'option') {
      const element = child as ReactElement<{
        value?: string | number | readonly string[];
        disabled?: boolean;
        children?: ReactNode;
      }>;
      const label = extractNodeText(element.props.children);
      const value = element.props.value !== undefined ? String(element.props.value) : label;
      result.push({
        value,
        label: label || value,
        disabled: Boolean(element.props.disabled)
      });
    }
  });
  return result;
}

/**
 * 统一样式的自定义下拉选择框：
 * - 视觉与交互弹层对齐顶栏 ProjectPicker / DropdownField（Portal 渲染，不被 overflow 裁剪）；
 * - 保留 1px 隐藏原生 <select>，兼容原生 FormData、label 关联以及 Testing Library selectOptions。
 */
export function Select({
  className,
  children,
  value,
  defaultValue,
  disabled,
  onChange,
  'aria-label': ariaLabel,
  'aria-labelledby': ariaLabelledBy,
  ...rest
}: SelectHTMLAttributes<HTMLSelectElement>) {
  const options = useMemo(() => collectSelectOptions(children), [children]);
  const isControlled = value !== undefined;
  const [uncontrolledValue, setUncontrolledValue] = useState<string>(() => {
    if (defaultValue !== undefined) return String(defaultValue);
    return options[0]?.value ?? '';
  });
  const currentValue = isControlled ? String(value) : uncontrolledValue;

  const [open, setOpen] = useState(false);
  const [activeIndex, setActiveIndex] = useState(-1);
  const [menuPos, setMenuPos] = useState<{
    left: number;
    top?: number;
    bottom?: number;
    minWidth: number;
    maxWidth: number;
    maxHeight: number;
  }>();

  const rootRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const nativeRef = useRef<HTMLSelectElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);
  const listboxId = useId();

  useEffect(() => {
    if (!isControlled && nativeRef.current) {
      setUncontrolledValue(nativeRef.current.value);
    }
  }, [isControlled, options]);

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

  const selectedOption = options.find((option) => option.value === currentValue);
  const displayLabel = selectedOption?.label ?? options[0]?.label ?? '';

  function findNextEnabled(startIndex: number, step: 1 | -1) {
    let idx = startIndex;
    while (idx >= 0 && idx < options.length) {
      if (!options[idx].disabled) return idx;
      idx += step;
    }
    return -1;
  }

  function openMenu() {
    const trigger = triggerRef.current;
    if (disabled || !trigger || !options.length) return;
    const rect = trigger.getBoundingClientRect();
    const spaceBelow = window.innerHeight - rect.bottom - 10;
    const spaceAbove = rect.top - 10;
    const openUpward = spaceBelow < 180 && spaceAbove > spaceBelow;
    const maxHeight = Math.max(140, Math.min(280, openUpward ? spaceAbove : spaceBelow));
    const maxWidth = Math.max(160, Math.min(440, window.innerWidth - 16));
    const minWidth = Math.min(Math.max(rect.width, 140), maxWidth);
    const left = Math.max(8, Math.min(rect.left, window.innerWidth - minWidth - 8));

    setMenuPos({
      left,
      top: openUpward ? undefined : rect.bottom + 6,
      bottom: openUpward ? window.innerHeight - rect.top + 6 : undefined,
      minWidth,
      maxWidth,
      maxHeight
    });

    const selectedIdx = options.findIndex((option) => option.value === currentValue && !option.disabled);
    const firstEnabled = options.findIndex((option) => !option.disabled);
    setActiveIndex(selectedIdx >= 0 ? selectedIdx : firstEnabled);
    setOpen(true);
  }

  function commitSelection(option: ParsedSelectOption) {
    if (option.disabled) return;
    const native = nativeRef.current;
    if (native) {
      const valueSetter = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value')?.set;
      if (valueSetter) {
        valueSetter.call(native, option.value);
      } else {
        native.value = option.value;
      }
      native.dispatchEvent(new Event('change', { bubbles: true }));
    }
    if (!isControlled) {
      setUncontrolledValue(option.value);
    }
    setOpen(false);
    triggerRef.current?.focus();
  }

  function handleNativeChange(event: ChangeEvent<HTMLSelectElement>) {
    if (!isControlled) {
      setUncontrolledValue(event.target.value);
    }
    onChange?.(event);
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
      case 'ArrowDown': {
        event.preventDefault();
        const next = findNextEnabled(Math.min(options.length - 1, activeIndex + 1), 1);
        if (next >= 0) setActiveIndex(next);
        break;
      }
      case 'ArrowUp': {
        event.preventDefault();
        const prev = findNextEnabled(Math.max(0, activeIndex - 1), -1);
        if (prev >= 0) setActiveIndex(prev);
        break;
      }
      case 'Home': {
        event.preventDefault();
        const first = findNextEnabled(0, 1);
        if (first >= 0) setActiveIndex(first);
        break;
      }
      case 'End': {
        event.preventDefault();
        const last = findNextEnabled(options.length - 1, -1);
        if (last >= 0) setActiveIndex(last);
        break;
      }
      case 'Enter':
      case ' ':
        event.preventDefault();
        if (activeIndex >= 0 && options[activeIndex] && !options[activeIndex].disabled) {
          commitSelection(options[activeIndex]);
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
    <div className={['ui-select', className].filter(Boolean).join(' ')} ref={rootRef}>
      <button
        ref={triggerRef}
        type="button"
        className="dropdown-trigger ui-select-trigger"
        aria-label={ariaLabel ? `${ariaLabel}：${displayLabel}` : undefined}
        aria-expanded={open}
        aria-haspopup="listbox"
        aria-controls={open ? listboxId : undefined}
        aria-activedescendant={open && activeIndex >= 0 ? `${listboxId}-option-${activeIndex}` : undefined}
        disabled={disabled}
        onClick={() => (open ? setOpen(false) : openMenu())}
        onKeyDown={handleTriggerKeyDown}
      >
        <span className="dropdown-trigger-label">{displayLabel}</span>
        <ChevronDown aria-hidden="true" className="dropdown-trigger-icon" />
      </button>

      <select
        ref={nativeRef}
        className="ui-select-native"
        tabIndex={-1}
        aria-label={ariaLabel}
        aria-labelledby={ariaLabelledBy}
        value={value}
        defaultValue={defaultValue}
        disabled={disabled}
        onChange={handleNativeChange}
        {...rest}
      >
        {children}
      </select>

      {open && menuPos && createPortal(
        <div
          ref={menuRef}
          className="dropdown-menu"
          role="listbox"
          id={listboxId}
          aria-label={ariaLabel}
          style={{
            left: menuPos.left,
            top: menuPos.top,
            bottom: menuPos.bottom,
            minWidth: menuPos.minWidth,
            maxWidth: menuPos.maxWidth,
            maxHeight: menuPos.maxHeight
          }}
        >
          {options.map((option, index) => (
            <button
              key={`${option.value}#${index}`}
              type="button"
              id={`${listboxId}-option-${index}`}
              role="option"
              className="dropdown-option"
              aria-selected={option.value === currentValue}
              data-active={index === activeIndex}
              disabled={option.disabled}
              onClick={() => commitSelection(option)}
              onMouseEnter={() => {
                if (!option.disabled) setActiveIndex(index);
              }}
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
