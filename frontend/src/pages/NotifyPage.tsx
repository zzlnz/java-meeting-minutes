import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useNavigate } from 'react-router-dom';
import { Bell, CheckCheck, ExternalLink } from 'lucide-react';
import { toast } from 'sonner';
import { notifyApi } from '@/lib/api';
import { cn, formatDateTime } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import type { NotifyMessageVO } from '@/types/api';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Skeleton } from '@/components/ui/skeleton';

const NOTIFY_TYPE_META: Record<string, { label: string; tone: 'blue' | 'red' | 'green' | 'amber' | 'purple' | 'gray' }> = {
  TODO_ASSIGNED: { label: '任务派发', tone: 'blue' },
  TODO_REASSIGNED: { label: '任务改派', tone: 'amber' },
  TODO_OVERDUE: { label: '待办逾期', tone: 'red' },
  MINUTES_PUBLISHED: { label: '纪要发布', tone: 'green' },
  MEETING_FINISHED: { label: '会议结束', tone: 'purple' },
  MEETING_INVITE: { label: '会议邀请', tone: 'blue' },
};

export function NotifyPage() {
  const user = useAuthStore((s) => s.user);
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [unreadOnly, setUnreadOnly] = useState(false);

  const { data: list = [], isLoading } = useQuery({
    queryKey: ['notify', 'list', user?.id, unreadOnly],
    queryFn: () => notifyApi.list(user!.id, unreadOnly ? 0 : null, 50),
    enabled: !!user?.id,
  });

  const invalidateNotify = () => {
    queryClient.invalidateQueries({ queryKey: ['notify'] });
  };

  const readOneMutation = useMutation({
    mutationFn: (id: number) => notifyApi.markRead(id, user!.id),
    onSuccess: invalidateNotify,
  });

  const readAllMutation = useMutation({
    mutationFn: () => notifyApi.readAll(user!.id),
    onSuccess: () => {
      toast.success('已全部标为已读');
      invalidateNotify();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  if (!user) return null;

  const unreadCount = list.filter((m) => m.readFlag === 0).length;

  const handleOpenMessage = async (m: NotifyMessageVO) => {
    if (m.readFlag === 0) {
      readOneMutation.mutate(m.id);
    }
    if ((m.bizType === 'MEETING' || m.bizType === 'MINUTES') && m.bizId) {
      navigate(`/meeting/${m.bizId}`);
    } else if (m.bizType === 'TODO') {
      navigate('/todos');
    }
  };

  return (
    <div className="space-y-5 max-w-4xl">
      {/* 页头 */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4">
        <div>
          <div className="flex items-center gap-2.5">
            <h1 className="text-[26px] font-semibold tracking-tight text-[var(--ink)]">消息中心</h1>
            {unreadCount > 0 && <Badge tone="red">{unreadCount} 条未读</Badge>}
          </div>
          <p className="mt-1 text-[13.5px] text-[var(--muted)]">
            会议结束、纪要发布与待办派发提醒将实时推送到这里
          </p>
        </div>

        <div className="flex items-center gap-2 flex-wrap">
          <div className="inline-flex rounded-full glass-pill p-0.5">
            <button
              type="button"
              onClick={() => setUnreadOnly(false)}
              className={cn(
                'h-8 rounded-full px-3.5 text-xs font-medium cursor-pointer transition-colors',
                !unreadOnly
                  ? 'bg-[var(--accent)] text-white'
                  : 'text-[var(--ink-2)] hover:text-[var(--ink)]',
              )}
            >
              全部消息
            </button>
            <button
              type="button"
              onClick={() => setUnreadOnly(true)}
              className={cn(
                'h-8 rounded-full px-3.5 text-xs font-medium cursor-pointer transition-colors',
                unreadOnly
                  ? 'bg-[var(--accent)] text-white'
                  : 'text-[var(--ink-2)] hover:text-[var(--ink)]',
              )}
            >
              仅看未读
            </button>
          </div>

          <Button
            variant="default"
            disabled={readAllMutation.isPending || unreadCount === 0}
            onClick={() => readAllMutation.mutate()}
          >
            <CheckCheck className="h-4 w-4" />
            全部已读
          </Button>
        </div>
      </div>

      {/* 消息列表 */}
      {isLoading ? (
        <div className="space-y-2.5">
          {[1, 2, 3, 4].map((i) => (
            <Skeleton key={i} className="h-20 w-full" />
          ))}
        </div>
      ) : list.length === 0 ? (
        <div className="surface-card rounded-2xl py-16 text-center space-y-2">
          <Bell className="mx-auto h-7 w-7 text-[var(--muted-2)]" />
          <div className="text-sm font-medium text-[var(--ink-2)]">
            {unreadOnly ? '没有未读消息' : '暂无站内通知'}
          </div>
        </div>
      ) : (
        <div className="space-y-2.5">
          {list.map((m) => {
            const unread = m.readFlag === 0;
            const meta = NOTIFY_TYPE_META[m.type] ?? { label: m.type, tone: 'gray' as const };
            const hasJump =
              ((m.bizType === 'MEETING' || m.bizType === 'MINUTES') && !!m.bizId) ||
              m.bizType === 'TODO';

            return (
              <div
                key={m.id}
                onClick={() => void handleOpenMessage(m)}
                className={cn(
                  'surface-card rounded-2xl p-4 flex items-start justify-between gap-4 transition-all cursor-pointer hover:border-[var(--line-strong)]',
                  unread &&
                    'border-[color-mix(in_srgb,var(--accent)_34%,transparent)] bg-[color-mix(in_srgb,var(--accent-soft)_38%,var(--surface))]',
                )}
              >
                <div className="flex items-start gap-3 min-w-0 flex-1">
                  <span
                    className={cn(
                      'mt-1.5 h-2.5 w-2.5 rounded-full shrink-0',
                      unread ? 'bg-[var(--accent)]' : 'bg-transparent border border-[var(--line-strong)]',
                    )}
                  />
                  <div className="min-w-0 flex-1 space-y-1">
                    <div className="flex items-center gap-2 flex-wrap">
                      <Badge tone={meta.tone}>{meta.label}</Badge>
                      <span className="text-[14px] font-semibold text-[var(--ink)]">{m.title}</span>
                    </div>
                    {m.content && (
                      <p className="text-[13px] text-[var(--ink-2)] leading-relaxed">{m.content}</p>
                    )}
                    <div className="text-[11.5px] text-[var(--muted)]">
                      {formatDateTime(m.createdAt)}
                      {unread ? ' · 未读' : ' · 已读'}
                    </div>
                  </div>
                </div>

                {hasJump && (
                  <span className="inline-flex items-center gap-1 text-xs text-[var(--accent)] shrink-0 mt-1">
                    查看
                    <ExternalLink className="h-3.5 w-3.5" />
                  </span>
                )}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
