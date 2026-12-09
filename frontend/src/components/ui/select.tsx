import * as SelectPrimitive from '@radix-ui/react-select';
import { Check, ChevronDown, ChevronUp } from 'lucide-react';
import { cn } from '@/lib/utils';

const EMPTY_VALUE = '__SELECT_EMPTY__';

export interface SelectOption {
  value: string;
  label: string;
  description?: string;
  badge?: string;
  indent?: number;
  disabled?: boolean;
}

export interface SelectProps {
  value: string;
  onValueChange: (value: string) => void;
  options: SelectOption[];
  placeholder?: string;
  size?: 'sm' | 'md' | 'pill';
  disabled?: boolean;
  className?: string;
  contentClassName?: string;
  ariaLabel?: string;
}

const SIZE_CLASSES: Record<NonNullable<SelectProps['size']>, string> = {
  md: 'h-9.5 w-full rounded-xl border border-[var(--line-strong)] bg-[var(--surface-subtle)] px-3 text-[13.5px] text-[var(--ink)] hover:border-[var(--ink-2)]/30 hover:bg-[var(--surface)]',
  sm: 'h-7.5 rounded-lg border border-[var(--line-strong)] bg-[var(--surface)] px-2.5 text-xs text-[var(--ink)] hover:border-[var(--ink-2)]/30',
  pill: 'h-8.5 rounded-full border border-[var(--line-strong)] bg-[var(--surface)] px-3.5 text-xs font-medium text-[var(--ink-2)] hover:text-[var(--ink)] hover:border-[var(--ink-2)]/30',
};

export const SelectRoot = SelectPrimitive.Root;
export const SelectGroup = SelectPrimitive.Group;
export const SelectValue = SelectPrimitive.Value;
export const SelectTrigger = SelectPrimitive.Trigger;
export const SelectContent = SelectPrimitive.Content;
export const SelectItem = SelectPrimitive.Item;

export function Select({
  value,
  onValueChange,
  options,
  placeholder = '请选择',
  size = 'md',
  disabled = false,
  className,
  contentClassName,
  ariaLabel,
}: SelectProps) {
  const internalValue = value === '' ? EMPTY_VALUE : value;
  const hasMatch = options.some((opt) => (opt.value === '' ? EMPTY_VALUE : opt.value) === internalValue);

  const handleValueChange = (next: string) => {
    onValueChange(next === EMPTY_VALUE ? '' : next);
  };

  return (
    <SelectPrimitive.Root
      value={hasMatch ? internalValue : undefined}
      onValueChange={handleValueChange}
      disabled={disabled}
    >
      <SelectPrimitive.Trigger
        aria-label={ariaLabel}
        className={cn(
          'group inline-flex items-center justify-between gap-2 text-left leading-none select-none cursor-pointer transition-all duration-150',
          'focus:border-[var(--accent)] focus:bg-[var(--surface)] focus:shadow-[0_0_0_3px_var(--accent-ring)] focus:outline-none focus-visible:outline-none',
          'data-[state=open]:border-[var(--accent)] data-[state=open]:bg-[var(--surface)] data-[state=open]:shadow-[0_0_0_3px_var(--accent-ring)]',
          'data-[placeholder]:text-[var(--muted-2)] disabled:cursor-not-allowed disabled:opacity-50',
          SIZE_CLASSES[size],
          className,
        )}
      >
        <span className="min-w-0 flex-1 truncate leading-normal">
          <SelectPrimitive.Value placeholder={placeholder} />
        </span>
        <SelectPrimitive.Icon asChild>
          <ChevronDown className="h-3.5 w-3.5 shrink-0 text-[var(--muted)] transition-transform duration-150 group-data-[state=open]:rotate-180" />
        </SelectPrimitive.Icon>
      </SelectPrimitive.Trigger>

      <SelectPrimitive.Portal>
        <SelectPrimitive.Content
          position="popper"
          sideOffset={6}
          collisionPadding={10}
          className={cn(
            'z-[60] min-w-[var(--radix-select-trigger-width)] max-w-[min(380px,92vw)] overflow-hidden rounded-2xl glass-modal p-1.5 text-[var(--ink)]',
            contentClassName,
          )}
        >
          <SelectPrimitive.ScrollUpButton className="flex h-5 cursor-default items-center justify-center text-[var(--muted)]">
            <ChevronUp className="h-3.5 w-3.5" />
          </SelectPrimitive.ScrollUpButton>

          <SelectPrimitive.Viewport className="max-h-[min(300px,var(--radix-select-content-available-height))] overflow-y-auto p-0.5">
            {options.map((opt) => {
              const itemVal = opt.value === '' ? EMPTY_VALUE : opt.value;
              const indent = opt.indent ?? 0;
              return (
                <SelectPrimitive.Item
                  key={itemVal}
                  value={itemVal}
                  disabled={opt.disabled}
                  style={indent > 0 ? { paddingLeft: `${12 + indent * 14}px` } : undefined}
                  className={cn(
                    'relative flex w-full cursor-pointer select-none items-center gap-2 rounded-xl py-2 pl-3 pr-8 text-[13px] outline-none transition-colors',
                    'data-[highlighted]:bg-[var(--accent-soft)] data-[highlighted]:text-[var(--ink)]',
                    'data-[state=checked]:font-medium data-[state=checked]:text-[var(--accent)]',
                    'data-[disabled]:pointer-events-none data-[disabled]:opacity-45',
                  )}
                >
                  {indent > 0 && (
                    <span aria-hidden="true" className="shrink-0 text-[11px] text-[var(--muted-2)]">
                      └
                    </span>
                  )}

                  <div className="min-w-0 flex-1">
                    <div className="flex items-center justify-between gap-2">
                      <span className="truncate leading-snug">
                        <SelectPrimitive.ItemText>{opt.label}</SelectPrimitive.ItemText>
                      </span>
                      {opt.badge && (
                        <span className="shrink-0 rounded-md bg-[var(--surface-subtle)] px-1.5 py-0.5 text-[10.5px] font-normal text-[var(--muted)]">
                          {opt.badge}
                        </span>
                      )}
                    </div>
                    {opt.description && (
                      <div className="mt-0.5 truncate text-[11px] font-normal text-[var(--muted)]">
                        {opt.description}
                      </div>
                    )}
                  </div>

                  <SelectPrimitive.ItemIndicator className="absolute right-2.5 flex items-center text-[var(--accent)]">
                    <Check className="h-3.5 w-3.5" />
                  </SelectPrimitive.ItemIndicator>
                </SelectPrimitive.Item>
              );
            })}
          </SelectPrimitive.Viewport>

          <SelectPrimitive.ScrollDownButton className="flex h-5 cursor-default items-center justify-center text-[var(--muted)]">
            <ChevronDown className="h-3.5 w-3.5" />
          </SelectPrimitive.ScrollDownButton>
        </SelectPrimitive.Content>
      </SelectPrimitive.Portal>
    </SelectPrimitive.Root>
  );
}
