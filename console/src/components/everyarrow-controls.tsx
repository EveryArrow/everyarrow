import * as DialogPrimitive from '@radix-ui/react-dialog';
import * as React from 'react';
import {
  Check,
  ChevronLeft,
  ChevronRight,
  Edit3,
  Plus,
  RefreshCw,
  Save,
  Trash2,
  X,
} from 'lucide-react';
import { cn } from '../utils';
import { Button as BaseButton } from './button';
import { Input } from './input';
import { Switch as BaseSwitch } from './switch';
import { Textarea } from './textarea';

export interface ValueChangedEvent<T = unknown> {
  value: T;
  previousValue?: T;
  event?: React.SyntheticEvent;
}

export interface SelectionChangedEvent<T = unknown> {
  selectedItem?: T;
  addedItems: T[];
  removedItems: T[];
}

type Dimension = number | string;

const iconByName = {
  add: Plus,
  check: Check,
  close: X,
  edit: Edit3,
  plus: Plus,
  refresh: RefreshCw,
  save: Save,
  trash: Trash2,
  left: ChevronLeft,
  right: ChevronRight,
} as const;

export interface EveryArrowButtonProps
  extends Omit<React.ButtonHTMLAttributes<HTMLButtonElement>, 'type'> {
  text?: React.ReactNode;
  icon?: keyof typeof iconByName | string;
  hint?: string;
  stylingMode?: 'contained' | 'outlined' | 'text';
  type?: 'normal' | 'default' | 'danger' | 'success' | 'back' | 'button' | 'submit' | 'reset';
  width?: Dimension;
  height?: Dimension;
  visible?: boolean;
  elementAttr?: Record<string, string>;
}

export const EveryArrowButton = React.forwardRef<
  HTMLButtonElement,
  EveryArrowButtonProps
>(function EveryArrowButton(
  {
    text,
    icon,
    hint,
    stylingMode,
    type = 'button',
    width,
    height,
    visible = true,
    elementAttr,
    className,
    children,
    ...props
  },
  ref
) {
  if (!visible) {
    return null;
  }

  const Icon = icon ? iconByName[icon as keyof typeof iconByName] : undefined;
  const variant =
    type === 'danger'
      ? 'destructive'
      : stylingMode === 'outlined'
        ? 'outline'
        : stylingMode === 'text'
          ? 'ghost'
          : 'default';
  const htmlType = type === 'submit' || type === 'reset' ? type : 'button';

  return (
    <BaseButton
      {...props}
      {...elementAttr}
      ref={ref}
      type={htmlType}
      variant={variant}
      title={hint ?? props.title}
      aria-label={props['aria-label'] ?? (typeof text === 'string' ? text : icon)}
      className={cn(className)}
      style={{ width, height, ...props.style }}
    >
      {Icon ? <Icon aria-hidden="true" /> : null}
      {text ?? children}
    </BaseButton>
  );
});

export interface EveryArrowPopupProps {
  visible: boolean;
  onHiding?: () => void;
  onHidden?: () => void;
  children?: React.ReactNode;
  title?: React.ReactNode;
  titleRender?: () => React.ReactNode;
  contentRender?: () => React.ReactNode;
  showTitle?: boolean;
  showCloseButton?: boolean;
  width?: Dimension;
  height?: Dimension;
  maxWidth?: Dimension;
  className?: string;
  wrapperAttr?: { class?: string; className?: string };
  animation?: unknown;
  dragEnabled?: boolean;
  enableBodyScroll?: boolean;
  position?: unknown;
  hideOnOutsideClick?: boolean;
  closeOnOutsideClick?: boolean;
}

export function EveryArrowPopup({
  visible,
  onHiding,
  onHidden,
  children,
  title,
  titleRender,
  contentRender,
  showTitle = true,
  showCloseButton = true,
  width,
  height,
  maxWidth,
  className,
  wrapperAttr,
}: EveryArrowPopupProps) {
  return (
    <DialogPrimitive.Root
      open={visible}
      onOpenChange={(open) => {
        if (!open) {
          onHiding?.();
          onHidden?.();
        }
      }}
    >
      <DialogPrimitive.Portal>
        <DialogPrimitive.Overlay className="fixed inset-0 z-50 bg-black/70" />
        <DialogPrimitive.Content
          aria-describedby={undefined}
          className={cn(
            'fixed left-1/2 top-1/2 z-50 flex max-h-[calc(100vh-2rem)] w-[calc(100vw-2rem)] -translate-x-1/2 -translate-y-1/2 flex-col overflow-hidden rounded-lg border bg-white shadow-xl',
            wrapperAttr?.class,
            wrapperAttr?.className,
            className
          )}
          style={{ width, height, maxWidth }}
        >
          {showTitle && (titleRender || title) ? (
            <DialogPrimitive.Title asChild>
              <div>{titleRender ? titleRender() : title}</div>
            </DialogPrimitive.Title>
          ) : (
            <DialogPrimitive.Title className="sr-only">Dialog</DialogPrimitive.Title>
          )}
          {showCloseButton ? (
            <DialogPrimitive.Close
              className="absolute right-4 top-4 rounded p-1 text-slate-600 hover:bg-slate-100 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-orange-500"
              aria-label="Close"
            >
              <X aria-hidden="true" className="h-4 w-4" />
            </DialogPrimitive.Close>
          ) : null}
          <div className="min-h-0 flex-1 overflow-auto">
            {contentRender ? contentRender() : children}
          </div>
        </DialogPrimitive.Content>
      </DialogPrimitive.Portal>
    </DialogPrimitive.Root>
  );
}

interface EveryArrowTextBoxProps
  extends Omit<
    React.InputHTMLAttributes<HTMLInputElement>,
    'onChange' | 'onInput' | 'value' | 'width' | 'height'
  > {
  value?: unknown;
  label?: string;
  mode?: React.HTMLInputTypeAttribute;
  width?: Dimension;
  height?: Dimension;
  onValueChanged?: (event: ValueChangedEvent<string>) => void;
  onValueChange?: (value: string) => void;
  onEnterKey?: (event: React.KeyboardEvent<HTMLInputElement>) => void;
  stylingMode?: 'outlined' | 'filled' | 'underlined';
  valueChangeEvent?: string;
  onInput?: (event: { event: React.FormEvent<HTMLInputElement>; value: string }) => void;
}

export const EveryArrowTextBox = React.forwardRef<HTMLInputElement, EveryArrowTextBoxProps>(
  function EveryArrowTextBox(
    {
      value,
      label,
      mode,
      width,
      height,
      onValueChanged,
      onValueChange,
      onEnterKey,
      onInput,
      className,
      ...props
    },
    ref
  ) {
    const input = (
      <Input
        {...props}
        ref={ref}
        type={mode ?? props.type}
        value={value == null ? '' : String(value)}
        className={className}
        style={{ width, height, ...props.style }}
        onChange={(event) => {
          onValueChanged?.({ value: event.currentTarget.value, event });
          onValueChange?.(event.currentTarget.value);
        }}
        onInput={(event) =>
          onInput?.({ event, value: event.currentTarget.value })
        }
        onKeyDown={(event) => {
          props.onKeyDown?.(event);
          if (event.key === 'Enter') onEnterKey?.(event);
        }}
      />
    );

    return label ? (
      <label className="grid gap-1 text-sm font-medium text-slate-700">
        <span>{label}</span>
        {input}
      </label>
    ) : (
      input
    );
  }
);

interface EveryArrowTextAreaProps
  extends Omit<React.TextareaHTMLAttributes<HTMLTextAreaElement>, 'onChange' | 'value'> {
  value?: unknown;
  label?: string;
  onValueChanged?: (event: ValueChangedEvent<string>) => void;
  onValueChange?: (value: string) => void;
}

export const EveryArrowTextArea = React.forwardRef<
  HTMLTextAreaElement,
  EveryArrowTextAreaProps
>(function EveryArrowTextArea(
  { value, label, onValueChanged, onValueChange, ...props },
  ref
) {
  const textarea = (
    <Textarea
      {...props}
      ref={ref}
      value={value == null ? '' : String(value)}
      onChange={(event) => {
        onValueChanged?.({ value: event.currentTarget.value, event });
        onValueChange?.(event.currentTarget.value);
      }}
    />
  );

  return label ? (
    <label className="grid gap-1 text-sm font-medium text-slate-700">
      <span>{label}</span>
      {textarea}
    </label>
  ) : (
    textarea
  );
});

interface EveryArrowDateBoxProps {
  value?: Date | string | number | null;
  type?: 'date' | 'datetime' | 'time';
  disabled?: boolean;
  className?: string;
  placeholder?: string;
  min?: Date | string | number;
  max?: Date | string | number;
  onValueChanged?: (event: ValueChangedEvent<Date | ''>) => void;
}

function dateInputValue(
  value: Date | string | number | null | undefined,
  includeTime: boolean
): string {
  if (value == null || value === '') {
    return '';
  }

  const date = value instanceof Date ? value : new Date(value);
  if (Number.isNaN(date.getTime())) {
    return '';
  }

  const offsetDate = new Date(date.getTime() - date.getTimezoneOffset() * 60_000);
  return offsetDate.toISOString().slice(0, includeTime ? 16 : 10);
}

export function EveryArrowDateBox({
  value,
  type = 'date',
  disabled,
  className,
  placeholder,
  min,
  max,
  onValueChanged,
}: EveryArrowDateBoxProps) {
  const includeTime = type === 'datetime';

  return (
    <Input
      type={includeTime ? 'datetime-local' : type}
      value={dateInputValue(value, includeTime)}
      min={dateInputValue(min, includeTime)}
      max={dateInputValue(max, includeTime)}
      disabled={disabled}
      className={className}
      placeholder={placeholder}
      onChange={(event) => {
        const next = event.currentTarget.value;
        onValueChanged?.({
          value: next ? new Date(next) : '',
          event,
        });
      }}
    />
  );
}

interface EveryArrowSelectBoxProps<T = unknown, TValue = unknown> {
  items?: readonly T[] | null | undefined;
  dataSource?: readonly T[] | null | undefined;
  value?: unknown;
  valueExpr?: keyof T | string | undefined;
  displayExpr?: keyof T | string | ((item: T) => React.ReactNode) | undefined;
  placeholder?: string | undefined;
  label?: string | undefined;
  disabled?: boolean | undefined;
  className?: string | undefined;
  showClearButton?: boolean | undefined;
  stylingMode?: 'outlined' | 'filled' | 'underlined' | undefined;
  searchEnabled?: boolean | undefined;
  searchMode?: 'contains' | 'startswith' | undefined;
  itemRender?: ((item: T) => React.ReactNode) | undefined;
  onValueChanged?: ((event: ValueChangedEvent<TValue>) => void) | undefined;
  onValueChange?: ((value: TValue) => void) | undefined;
  onEnterKey?: ((event: React.KeyboardEvent<HTMLSelectElement>) => void) | undefined;
  onSelectionChanged?: ((event: SelectionChangedEvent<T>) => void) | undefined;
}

function selectItemValue<T>(
  item: T,
  valueExpr: keyof T | string | undefined
): unknown {
  return valueExpr && typeof item === 'object' && item !== null
    ? (item as Record<string, unknown>)[String(valueExpr)]
    : item;
}

function selectItemLabel<T>(
  item: T,
  displayExpr: EveryArrowSelectBoxProps<T>['displayExpr']
): React.ReactNode {
  if (typeof displayExpr === 'function') {
    return displayExpr(item);
  }
  if (displayExpr) {
    return typeof item === 'object' && item !== null
      ? String((item as Record<string, unknown>)[String(displayExpr)] ?? '')
      : String(item ?? '');
  }
  return String(item);
}

export function EveryArrowSelectBox<T, TValue = unknown>({
  items,
  dataSource,
  value,
  valueExpr,
  displayExpr,
  placeholder,
  label,
  disabled,
  className,
  showClearButton,
  itemRender,
  onValueChanged,
  onValueChange,
  onEnterKey,
  onSelectionChanged,
}: EveryArrowSelectBoxProps<T, TValue>) {
  const options = items ?? dataSource ?? [];
  const selectedIndex = options.findIndex(
    (item) => selectItemValue(item, valueExpr) === value
  );

  const select = (
    <select
      value={selectedIndex < 0 ? '' : String(selectedIndex)}
      disabled={disabled}
      className={cn(
        'flex h-10 w-full rounded-md border border-input bg-white px-3 py-2 text-sm ring-offset-background focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-orange-500 disabled:cursor-not-allowed disabled:opacity-50',
        className
      )}
      onChange={(event) => {
        const previous = selectedIndex < 0 ? undefined : options[selectedIndex];
        const nextIndex = event.currentTarget.value
          ? Number(event.currentTarget.value)
          : -1;
        const selected = nextIndex < 0 ? undefined : options[nextIndex];
        const nextValue = (selected
          ? selectItemValue(selected, valueExpr)
          : undefined) as TValue;
        onValueChanged?.({
          value: nextValue,
          previousValue: value as TValue,
          event,
        });
        onValueChange?.(nextValue);
        onSelectionChanged?.({
          ...(selected === undefined ? {} : { selectedItem: selected }),
          addedItems: selected ? [selected] : [],
          removedItems: previous ? [previous] : [],
        });
      }}
      onKeyDown={(event) => {
        if (event.key === 'Enter') onEnterKey?.(event);
      }}
    >
      {placeholder || showClearButton ? <option value="">{placeholder ?? ''}</option> : null}
      {options.map((item, index) => (
        <option key={`${String(selectItemValue(item, valueExpr))}-${index}`} value={index}>
          {itemRender ? itemRender(item) : selectItemLabel(item, displayExpr)}
        </option>
      ))}
    </select>
  );

  return label ? (
    <label className="grid gap-1 text-sm font-medium text-slate-700">
      <span>{label}</span>
      {select}
    </label>
  ) : (
    select
  );
}

export interface EveryArrowSwitchProps {
  value?: boolean;
  defaultValue?: boolean;
  disabled?: boolean;
  className?: string;
  onValueChanged?: (event: ValueChangedEvent<boolean>) => void;
  switchedOffText?: string;
  switchedOnText?: string;
}

export function EveryArrowSwitch({
  value,
  defaultValue,
  disabled,
  className,
  onValueChanged,
  switchedOffText,
  switchedOnText,
}: EveryArrowSwitchProps) {
  return (
    <div className="inline-flex items-center gap-2">
      {switchedOffText ? <span>{switchedOffText}</span> : null}
      <BaseSwitch
        {...(value === undefined ? {} : { checked: value })}
        {...(defaultValue === undefined ? {} : { defaultChecked: defaultValue })}
        {...(disabled === undefined ? {} : { disabled })}
        {...(className === undefined ? {} : { className })}
        onCheckedChange={(checked) => onValueChanged?.({ value: checked })}
      />
      {switchedOnText ? <span>{switchedOnText}</span> : null}
    </div>
  );
}

export function EveryArrowScrollView({
  children,
  className,
  width,
  height,
  direction = 'vertical',
  style,
}: {
  children?: React.ReactNode;
  className?: string;
  width?: Dimension;
  height?: Dimension;
  direction?: 'vertical' | 'horizontal' | 'both';
  showScrollbar?: string;
  style?: React.CSSProperties;
}) {
  return (
    <div
      className={cn(
        direction === 'horizontal'
          ? 'overflow-x-auto overflow-y-hidden'
          : direction === 'both'
            ? 'overflow-auto'
            : 'overflow-y-auto overflow-x-hidden',
        className
      )}
      style={{ width, height, ...style }}
    >
      {children}
    </div>
  );
}

export function EveryArrowLoadIndicator({
  visible = true,
  className,
  id,
}: {
  visible?: boolean;
  className?: string;
  id?: string;
  height?: Dimension;
  width?: Dimension;
}) {
  if (!visible) {
    return null;
  }

  return (
    <RefreshCw
      id={id}
      role="status"
      aria-label="Loading"
      className={cn('h-5 w-5 animate-spin text-orange-500', className)}
    />
  );
}

export function PopupToolbarItem({
  options,
}: {
  widget?: string;
  toolbar?: string;
  location?: string;
  options?: EveryArrowButtonProps;
}) {
  return options ? (
    <div className="inline-flex p-2">
      <EveryArrowButton {...options} />
    </div>
  ) : null;
}

export {
  EveryArrowButton as Button,
  EveryArrowDateBox as DateBox,
  EveryArrowLoadIndicator as LoadIndicator,
  EveryArrowPopup as Popup,
  EveryArrowSelectBox as SelectBox,
  EveryArrowScrollView as ScrollView,
  EveryArrowSwitch as Switch,
  EveryArrowTextArea as TextArea,
  EveryArrowTextBox as TextBox,
  PopupToolbarItem as ToolbarItem,
};
