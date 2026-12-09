import * as React from 'react';
import { cva, type VariantProps } from 'class-variance-authority';
import { cn } from '@/lib/utils';
import type { ToneVariant } from '@/types/api';

const badgeVariants = cva(
  'inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-[11.5px] font-medium leading-5 whitespace-nowrap',
  {
    variants: {
      tone: {
        gray: 'bg-[color-mix(in_srgb,var(--muted-2)_14%,transparent)] text-[var(--muted)]',
        blue: 'bg-[var(--accent-soft)] text-[var(--accent)]',
        green: 'bg-[var(--sys-green-soft)] text-[var(--sys-green)]',
        amber: 'bg-[var(--sys-amber-soft)] text-[var(--sys-amber)]',
        red: 'bg-[var(--sys-red-soft)] text-[var(--sys-red)]',
        purple: 'bg-[var(--sys-purple-soft)] text-[var(--sys-purple)]',
      },
    },
    defaultVariants: {
      tone: 'gray',
    },
  },
);

export interface BadgeProps
  extends React.HTMLAttributes<HTMLSpanElement>,
    VariantProps<typeof badgeVariants> {
  tone?: ToneVariant;
}

export function Badge({ className, tone, ...props }: BadgeProps) {
  return <span className={cn(badgeVariants({ tone }), className)} {...props} />;
}
