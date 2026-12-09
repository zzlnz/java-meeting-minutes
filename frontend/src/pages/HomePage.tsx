import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useNavigate } from 'react-router-dom';
import {
  AlertTriangle,
  ArrowRight,
  CalendarClock,
  CheckCircle2,
  ClipboardList,
  Plus,
  Send,
} from 'lucide-react';
import { toast } from 'sonner';
import { meetingApi, todoApi } from '@/lib/api';
import {
  cn,
  formatChineseDate,
  formatDateTime,
  getGreeting,
  getTodayKey,
  meetingTimeRange,
} from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import { MEETING_STATUS_META, type TodoVO } from '@/types/api';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Skeleton } from '@/components/ui/skeleton';

const TODO_TONE = {
  PENDING: { label: '待接收', tone: 'amber' as const },
  ACCEPTED: { label: '已接单', tone: 'blue' as const },
  DOING: { label: '处理中', tone: 'blue' as const },
  DONE: { label: '已完成', tone: 'green' as const },
  OVERDUE: { label: '已逾期', tone: 'red' as const },
  CANCELLED: { label: '已取消', tone: 'gray' as const },
};

export function HomePage({ onNewMeeting }: { onNewMeeting: () => void }) {
  const user = useAuthStore((s) => s.user);
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const { data: summary, isLoading: loadingSummary } = useQuery({
    queryKey: ['home', 'summary', user?.id],
    queryFn: () => todoApi.summary(user!.id),
    enabled: !!user?.id,
  });

  const { data: myTodosPage, isLoading: loadingMyTodos } = useQuery({
    queryKey: ['home', 'myTodos', user?.id],
    queryFn: () =>
      todoApi.page({
        page: 1,
        size: 50,
        assigneeId: user!.id,
        dispatchStatus: 'DISPATCHED',
        viewerId: user!.id,
      }),
    enabled: !!user?.id,
  });

  const { data: draftsPage, isLoading: loadingDrafts } = useQuery({
    queryKey: ['home', 'drafts', user?.id],
    queryFn: () =>
      todoApi.page({
        page: 1,
        size: 30,
        creatorId: user!.id,
        dispatchStatus: 'DRAFT',
        viewerId: user!.id,
      }),
    enabled: !!user?.id,
  });

  const { data: meetingsPage, isLoading: loadingMeetings } = useQuery({
    queryKey: ['home', 'meetings'],
    queryFn: () => meetingApi.page({ page: 1, size: 30 }),
    enabled: !!user?.id,
  });

  const todoActionMutation = useMutation({
    mutationFn: ({ id, status }: { id: number; status: string }) =>
      todoApi.changeStatus(id, status, user!.id),
    onSuccess: () => {
      toast.success('待办状态已更新');
      queryClient.invalidateQueries({ queryKey: ['home'] });
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const dispatchDraftMutation = useMutation({
    mutationFn: (t: TodoVO) =>
      todoApi.dispatch(
        t.id,
        { assigneeId: t.assigneeId!, dueTime: t.dueTime || null },
        user!.id,
      ),
    onSuccess: () => {
      toast.success('已确认派发并通知负责人');
      queryClient.invalidateQueries({ queryKey: ['home'] });
    },
    onError: (err: Error) => toast.error(err.message),
  });

  if (!user) return null;

  const myTodos = (myTodosPage?.records ?? []).filter((t) =>
    ['PENDING', 'ACCEPTED', 'DOING', 'OVERDUE'].includes(t.status),
  );
  const drafts = (draftsPage?.records ?? []).filter((t) => t.status !== 'CANCELLED');

  const todayKey = getTodayKey();
  const visibleMeetings = (meetingsPage?.records ?? []).filter(
    (m) =>
      m.status !== 'CANCELLED' &&
      (user.role === 'ADMIN' || Number(m.organizerId) === Number(user.id)),
  );
  const sortedMeetings = [...visibleMeetings].sort((a, b) =>
    String(a.startTime).localeCompare(String(b.startTime)),
  );
  const todayMeetings = sortedMeetings.filter(
    (m) => String(m.startTime || '').slice(0, 10) === todayKey,
  );
  const upcomingMeetings = sortedMeetings
    .filter((m) => String(m.startTime || '').slice(0, 10) > todayKey)
    .slice(0, 3);

  const overdueCount = Number(summary?.overdue ?? 0);

  const nextTodoStep = (t: TodoVO): { label: string; next: string } | null => {
    if (t.status === 'PENDING') return { label: '接单', next: 'ACCEPTED' };
    if (t.status === 'ACCEPTED') return { label: '开始处理', next: 'DOING' };
    if (t.status === 'DOING' || t.status === 'OVERDUE') return { label: '标记完成', next: 'DONE' };
    return null;
  };

  return (
    <div className="space-y-6">
      {/* 页头 */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4">
        <div>
          <div className="text-xs font-medium text-[var(--muted)]">{formatChineseDate()}</div>
          <h1 className="mt-0.5 text-[26px] font-semibold tracking-tight text-[var(--ink)]">
            {getGreeting()}，{user.name}
          </h1>
          <p className="mt-1 text-[13.5px] text-[var(--muted)]">
            今天有 {todayMeetings.length} 场会议安排，{myTodos.length} 件待办等待推进
          </p>
        </div>

        <div className="flex items-center gap-2">
          <Button variant="default" onClick={() => navigate('/meetings')}>
            全部会议
          </Button>
          <Button variant="primary" onClick={onNewMeeting}>
            <Plus className="h-4 w-4" />
            新建会议
          </Button>
        </div>
      </div>

      {/* 4 张轻量指标概览卡 */}
      <section className="grid grid-cols-2 lg:grid-cols-4 gap-3.5">
        {[
          {
            label: '今日会议',
            value: todayMeetings.length,
            hint: upcomingMeetings.length ? `近期另有 ${upcomingMeetings.length} 场` : '按时间轴推进',
            icon: CalendarClock,
            tone: 'text-[var(--accent)] bg-[var(--accent-soft)]',
            loading: loadingMeetings,
            onClick: () => navigate('/meetings'),
          },
          {
            label: '待我处理',
            value: myTodos.length,
            hint: '已派发给我执行',
            icon: CheckCircle2,
            tone: 'text-[var(--sys-green)] bg-[var(--sys-green-soft)]',
            loading: loadingMyTodos,
            onClick: () => navigate('/todos'),
          },
          {
            label: '待确认草稿',
            value: drafts.length,
            hint: 'AI 提取待核准派发',
            icon: ClipboardList,
            tone: 'text-[var(--sys-amber)] bg-[var(--sys-amber-soft)]',
            loading: loadingDrafts,
            onClick: () => navigate('/todos'),
          },
          {
            label: '已逾期',
            value: overdueCount,
            hint: overdueCount > 0 ? '建议优先处理' : '当前节奏正常',
            icon: AlertTriangle,
            tone:
              overdueCount > 0
                ? 'text-[var(--sys-red)] bg-[var(--sys-red-soft)]'
                : 'text-[var(--muted)] bg-[var(--surface-subtle)]',
            loading: loadingSummary,
            danger: overdueCount > 0,
            onClick: () => navigate('/todos'),
          },
        ].map((card) => {
          const Icon = card.icon;
          return (
            <button
              key={card.label}
              type="button"
              onClick={card.onClick}
              className="surface-card rounded-2xl p-4 text-left hover:border-[var(--line-strong)] transition-all cursor-pointer group"
            >
              <div className="flex items-center justify-between">
                <span className="text-xs font-medium text-[var(--muted)]">{card.label}</span>
                <span className={cn('inline-flex h-8 w-8 items-center justify-center rounded-xl', card.tone)}>
                  <Icon className="h-4 w-4" />
                </span>
              </div>
              {card.loading ? (
                <Skeleton className="mt-3 h-7 w-14" />
              ) : (
                <div
                  className={cn(
                    'mt-2 text-[26px] font-semibold leading-tight tracking-tight',
                    card.danger ? 'text-[var(--sys-red)]' : 'text-[var(--ink)]',
                  )}
                >
                  {card.value}
                </div>
              )}
              <div className="mt-1 flex items-center justify-between text-[11.5px] text-[var(--muted)]">
                <span>{card.hint}</span>
                <ArrowRight className="h-3.5 w-3.5 opacity-0 -translate-x-1 group-hover:opacity-100 group-hover:translate-x-0 transition-all" />
              </div>
            </button>
          );
        })}
      </section>

      {/* 主体双列：左 今日议程时间轴 | 右 待办行动清单 */}
      <div className="grid grid-cols-1 xl:grid-cols-[1.1fr_0.9fr] gap-5 items-start">
        {/* 左列：今日议程 */}
        <section className="surface-card rounded-2xl overflow-hidden">
          <div className="flex items-center justify-between px-5 py-4 border-b border-[var(--line)]">
            <div>
              <h2 className="text-[15.5px] font-semibold text-[var(--ink)]">今日议程</h2>
              <p className="text-xs text-[var(--muted)] mt-0.5">
                {todayMeetings.length > 0
                  ? `今日共有 ${todayMeetings.length} 场会议`
                  : '今日暂无安排，可随时新建或查看近期会议'}
              </p>
            </div>
            <Button variant="ghost" size="sm" onClick={() => navigate('/meetings')}>
              进入会议管理
            </Button>
          </div>

          <div className="p-4">
            {loadingMeetings ? (
              <div className="space-y-3">
                {[1, 2, 3].map((i) => (
                  <Skeleton key={i} className="h-16 w-full" />
                ))}
              </div>
            ) : (
              <>
                {todayMeetings.length > 0 ? (
                  <div className="space-y-2">
                    {todayMeetings.map((m) => {
                      const meta = MEETING_STATUS_META[m.status] ?? {
                        label: m.status,
                        tone: 'gray' as const,
                      };
                      const isLive = m.status === 'ONGOING';
                      return (
                        <div
                          key={m.id}
                          onClick={() => navigate(`/meeting/${m.id}`)}
                          className={cn(
                            'flex items-center gap-3.5 rounded-xl border px-3.5 py-3 transition-colors cursor-pointer',
                            isLive
                              ? 'border-[color-mix(in_srgb,var(--accent)_35%,transparent)] bg-[var(--accent-soft)]'
                              : 'border-[var(--line)] bg-[var(--surface-subtle)] hover:bg-[var(--surface-hover)]',
                          )}
                        >
                          <div className="w-12 shrink-0 text-xs font-semibold tabular-nums text-[var(--ink-2)]">
                            {String(m.startTime || '').slice(11, 16) || '—'}
                          </div>
                          <div className="flex h-6 w-5 items-center justify-center shrink-0">
                            {isLive ? (
                              <span className="live-wave" aria-label="进行中">
                                <i />
                                <i />
                                <i />
                              </span>
                            ) : (
                              <span className="h-2 w-2 rounded-full bg-[var(--muted-2)]" />
                            )}
                          </div>
                          <div className="min-w-0 flex-1">
                            <div className="text-[13.5px] font-semibold text-[var(--ink)] truncate">
                              {m.title}
                            </div>
                            <div className="text-xs text-[var(--muted)] truncate">
                              {m.deptName || '不限部门'} · {m.location || '线上 / 未填地点'}
                            </div>
                          </div>
                          <Badge tone={meta.tone}>{meta.label}</Badge>
                        </div>
                      );
                    })}
                  </div>
                ) : (
                  <div className="rounded-xl border border-dashed border-[var(--line-strong)] bg-[var(--surface-subtle)] px-4 py-7 text-center">
                    <div className="text-sm font-medium text-[var(--ink-2)]">今天没有会议安排</div>
                    <p className="mt-1 text-xs text-[var(--muted)]">
                      你可以点击右上角「新建会议」，或继续推进下方近期议程。
                    </p>
                  </div>
                )}

                {upcomingMeetings.length > 0 && (
                  <div className="mt-5">
                    <div className="px-1 pb-2 text-xs font-semibold text-[var(--muted)]">
                      即将开始的近期会议
                    </div>
                    <div className="space-y-2">
                      {upcomingMeetings.map((m) => {
                        const meta = MEETING_STATUS_META[m.status] ?? {
                          label: m.status,
                          tone: 'gray' as const,
                        };
                        return (
                          <div
                            key={m.id}
                            onClick={() => navigate(`/meeting/${m.id}`)}
                            className="flex items-center justify-between gap-3 rounded-xl border border-[var(--line)] px-3.5 py-2.5 hover:bg-[var(--surface-hover)] transition-colors cursor-pointer"
                          >
                            <div className="min-w-0">
                              <div className="text-[13.5px] font-medium text-[var(--ink)] truncate">
                                {m.title}
                              </div>
                              <div className="text-xs text-[var(--muted)] truncate">
                                {meetingTimeRange(m.startTime, m.endTime)}
                              </div>
                            </div>
                            <Badge tone={meta.tone}>{meta.label}</Badge>
                          </div>
                        );
                      })}
                    </div>
                  </div>
                )}
              </>
            )}
          </div>
        </section>

        {/* 右列：待我处理 & 待确认草稿 */}
        <div className="space-y-5">
          <section className="surface-card rounded-2xl overflow-hidden">
            <div className="flex items-center justify-between px-5 py-4 border-b border-[var(--line)]">
              <div>
                <h2 className="text-[15.5px] font-semibold text-[var(--ink)]">待我处理</h2>
                <p className="text-xs text-[var(--muted)] mt-0.5">当前指派给你的执行任务</p>
              </div>
              <Button variant="ghost" size="sm" onClick={() => navigate('/todos')}>
                待办中心
              </Button>
            </div>

            <div className="p-4">
              {loadingMyTodos ? (
                <div className="space-y-2.5">
                  {[1, 2, 3].map((i) => (
                    <Skeleton key={i} className="h-14 w-full" />
                  ))}
                </div>
              ) : myTodos.length === 0 ? (
                <div className="py-6 text-center text-xs text-[var(--muted)]">
                  太棒了，当前没有待处理的任务
                </div>
              ) : (
                <div className="space-y-2">
                  {myTodos.slice(0, 6).map((t) => {
                    const st = TODO_TONE[t.status as keyof typeof TODO_TONE] ?? {
                      label: t.status,
                      tone: 'gray' as const,
                    };
                    const step = nextTodoStep(t);
                    return (
                      <div
                        key={t.id}
                        className="flex items-center justify-between gap-3 rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] px-3.5 py-2.5"
                      >
                        <div className="min-w-0 flex-1">
                          <div className="text-[13px] font-medium text-[var(--ink)] truncate">
                            {t.content}
                          </div>
                          <div className="text-[11.5px] text-[var(--muted)] truncate mt-0.5">
                            {t.meetingTitle ? `${t.meetingTitle} · ` : ''}截止 {formatDateTime(t.dueTime)}
                          </div>
                        </div>
                        <div className="flex items-center gap-2 shrink-0">
                          <Badge tone={st.tone}>{st.label}</Badge>
                          {step && (
                            <Button
                              size="sm"
                              variant="default"
                              disabled={todoActionMutation.isPending}
                              onClick={() =>
                                todoActionMutation.mutate({ id: t.id, status: step.next })
                              }
                            >
                              {step.label}
                            </Button>
                          )}
                        </div>
                      </div>
                    );
                  })}
                </div>
              )}
            </div>
          </section>

          <section className="surface-card rounded-2xl overflow-hidden">
            <div className="flex items-center justify-between px-5 py-4 border-b border-[var(--line)]">
              <div>
                <h2 className="text-[15.5px] font-semibold text-[var(--ink)]">待确认的待办草稿</h2>
                <p className="text-xs text-[var(--muted)] mt-0.5">
                  AI 抽取后需组织者确认才会发送站内信
                </p>
              </div>
              {drafts.length > 0 && <Badge tone="amber">{drafts.length} 条</Badge>}
            </div>

            <div className="p-4">
              {loadingDrafts ? (
                <div className="space-y-2.5">
                  {[1, 2].map((i) => (
                    <Skeleton key={i} className="h-14 w-full" />
                  ))}
                </div>
              ) : drafts.length === 0 ? (
                <div className="py-6 text-center text-xs text-[var(--muted)]">
                  没有待确认的草稿
                </div>
              ) : (
                <div className="space-y-2">
                  {drafts.slice(0, 5).map((t) => (
                    <div
                      key={t.id}
                      className="flex items-center justify-between gap-3 rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] px-3.5 py-2.5"
                    >
                      <div className="min-w-0 flex-1">
                        <div className="text-[13px] font-medium text-[var(--ink)] truncate">
                          {t.content}
                        </div>
                        <div className="text-[11.5px] text-[var(--muted)] truncate mt-0.5">
                          建议负责人：{t.assigneeName || '待指派'} · 截止 {formatDateTime(t.dueTime)}
                        </div>
                      </div>
                      <div className="flex items-center gap-2 shrink-0">
                        {t.assigneeId ? (
                          <Button
                            size="sm"
                            variant="primary"
                            disabled={dispatchDraftMutation.isPending}
                            onClick={() => dispatchDraftMutation.mutate(t)}
                          >
                            <Send className="h-3 w-3" />
                            确认派发
                          </Button>
                        ) : (
                          <Button
                            size="sm"
                            variant="subtle"
                            onClick={() =>
                              t.meetingId ? navigate(`/meeting/${t.meetingId}`) : navigate('/todos')
                            }
                          >
                            去指派
                          </Button>
                        )}
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>
          </section>
        </div>
      </div>
    </div>
  );
}
