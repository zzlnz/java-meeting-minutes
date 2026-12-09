import * as React from 'react';
import { Slot } from '@radix-ui/react-slot';
import { cva, type VariantProps } from 'class-variance-authority';
import { cn } from '@/lib/utils';

const buttonVariants = cva(
  'inline-flex items-center justify-center gap-1.5 whitespace-nowrap font-medium transition-all duration-150 cursor-pointer select-none active:scale-[0.985] disabled:pointer-events-none disabled:opacity-50',
  {
    variants: {
      variant: {
        primary:
          'bg-[var(--accent)] text-white border border-transparent hover:bg-[var(--accent-hover)] shadow-[0_2px_10px_-2px_rgba(0,113,227,0.38)]',
        default:
          'bg-[var(--surface)] text-[var(--ink)] border border-[var(--line-strong)] hover:bg-[var(--surface-hover)] shadow-[0_1px_2px_rgba(0,0,0,0.04)]',
        glass:
          'glass-pill text-[var(--ink)] hover:bg-[var(--glass-bg-strong)]',
        ghost:
          'bg-transparent text-[var(--ink-2)] border border-transparent hover:bg-[var(--surface-hover)] hover:text-[var(--ink)]',
        subtle:
          'bg-[var(--surface-subtle)] text-[var(--ink-2)] border border-[var(--line)] hover:bg-[var(--surface-hover)] hover:text-[var(--ink)]',
        danger:
          'bg-[var(--surface-subtle)] text-[var(--sys-red)] border border-[color-mix(in_srgb,var(--sys-red)_28%,transparent)] hover:bg-[var(--sys-red-soft)]',
      },
      size: {
        sm: 'h-7.5 px-2.5 text-xs rounded-full',
        md: 'h-9 px-3.5 text-[13px] rounded-full',
        lg: 'h-11 px-5 text-sm rounded-2xl',
        icon: 'h-8.5 w-8.5 rounded-full p-0',
      },
    },
    defaultVariants: {
      variant: 'default',
      size: 'md',
    },
  },
);

export interface ButtonProps
  extends React.ButtonHTMLAttributes<HTMLButtonElement>,
    VariantProps<typeof buttonVariants> {
  asChild?: boolean;
}

export const Button = React.forwardRef<HTMLButtonElement, ButtonProps>(
  ({ className, variant, size, asChild = false, type = 'button', ...props }, ref) => {
    const Comp = asChild ? Slot : 'button';
    return (
      <Comp
        ref={ref}
        type={asChild ? undefined : type}
        className={cn(buttonVariants({ variant, size }), className)}
        {...props}
      />
    );
  },
);
Button.displayName = 'Button';
