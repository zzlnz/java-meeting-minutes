import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useNavigate } from 'react-router-dom';
import {
  Calendar as CalendarIcon,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Clock,
  ExternalLink,
  Plus,
  Sparkles,
} from 'lucide-react';
import { toast } from 'sonner';
import { meetingApi, orgApi, todoApi } from '@/lib/api';
import { cn, formatDateTimeForApi } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import { TODO_STATUS_META, type TodoVO, type ToneVariant } from '@/types/api';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { Select } from '@/components/ui/select';
import { Skeleton } from '@/components/ui/skeleton';

type CalendarScope = 'all' | 'mine' | 'created' | 'draft';

const WEEKDAYS = ['一', '二', '三', '四', '五', '六', '日'] as const;

const PRIORITY_RANK: Record<string, number> = {
  HIGH: 0,
  NORMAL: 1,
  LOW: 2,
};

function pad2(n: number): string {
  return String(n).padStart(2, '0');
}

function formatYmd(d: Date): string {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
}

/**
 * 直接截取前 10 位 YYYY-MM-DD（兼容 "2026-12-09 18:00:00" 或 "2026-12-09T18:00"），
 * 避免经过 Date/UTC 转换导致跨时区错位。
 */
function extractYmd(dueTime?: string | null): string | null {
  if (!dueTime) return null;
  const trimmed = dueTime.trim();
  const match = trimmed.match(/^(\d{4}-\d{2}-\d{2})/);
  return match ? match[1] : null;
}

function extractTimeHm(dueTime?: string | null): string {
  if (!dueTime) return '';
  const match = dueTime.trim().match(/^\d{4}-\d{2}-\d{2}[T\s](\d{2}:\d{2})/);
  return match ? match[1] : '';
}

function formatDateHeading(ymd: string): string {
  const parts = ymd.split('-').map(Number);
  if (parts.length !== 3 || parts.some(Number.isNaN)) return ymd;
  const d = new Date(parts[0], parts[1] - 1, parts[2]);
  const jsDay = d.getDay(); // 0=Sun..6=Sat
  const wk = WEEKDAYS[jsDay === 0 ? 6 : jsDay - 1];
  return `${parts[1]}月${parts[2]}日 · 周${wk}`;
}

interface CalendarCell {
  ymd: string;
  year: number;
  month: number; // 0-based
  day: number;
  inCurrentMonth: boolean;
  isToday: boolean;
}

function buildMonthGrid(year: number, month: number, todayYmd: string): CalendarCell[] {
  const firstDay = new Date(year, month, 1);
  // 周一=0 .. 周日=6
  const startOffset = (firstDay.getDay() + 6) % 7;
  const startDate = new Date(year, month, 1 - startOffset);

  const cells: CalendarCell[] = [];
  for (let i = 0; i < 42; i++) {
    const d = new Date(startDate.getFullYear(), startDate.getMonth(), startDate.getDate() + i);
    const ymd = formatYmd(d);
    cells.push({
      ymd,
      year: d.getFullYear(),
      month: d.getMonth(),
      day: d.getDate(),
      inCurrentMonth: d.getFullYear() === year && d.getMonth() === month,
      isToday: ymd === todayYmd,
    });
  }
  return cells;
}

function isOverdueTodo(t: TodoVO, todayYmd: string): boolean {
  if (t.status === 'DONE' || t.status === 'CANCELLED') return false;
  if (t.status === 'OVERDUE') return true;
  const ymd = extractYmd(t.dueTime);
  if (!ymd) return false;
  return ymd < todayYmd;
}

function sortDayTodos(list: TodoVO[], todayYmd: string): TodoVO[] {
  return [...list].sort((a, b) => {
    const aDone = a.status === 'DONE' ? 1 : 0;
    const bDone = b.status === 'DONE' ? 1 : 0;
    if (aDone !== bDone) return aDone - bDone;

    const aOver = isOverdueTodo(a, todayYmd) ? 0 : 1;
    const bOver = isOverdueTodo(b, todayYmd) ? 0 : 1;
    if (aOver !== bOver) return aOver - bOver;

    const pa = PRIORITY_RANK[a.priority] ?? 9;
    const pb = PRIORITY_RANK[b.priority] ?? 9;
    if (pa !== pb) return pa - pb;

    return String(a.dueTime || '').localeCompare(String(b.dueTime || ''));
  });
}

function getPreviewChipStyle(t: TodoVO, todayYmd: string): string {
  if (t.status === 'DONE') {
    return 'bg-[var(--sys-green-soft)] text-[var(--sys-green)] line-through opacity-80';
  }
  if (t.dispatchStatus === 'DRAFT') {
    return 'border border-dashed border-[color-mix(in_srgb,var(--sys-amber)_45%,transparent)] bg-[var(--sys-amber-soft)] text-[var(--sys-amber)]';
  }
  if (isOverdueTodo(t, todayYmd) || t.priority === 'HIGH') {
    return 'bg-[var(--sys-red-soft)] text-[var(--sys-red)]';
  }
  return 'bg-[var(--accent-soft)] text-[var(--accent)]';
}

export function CalendarPage() {
  const user = useAuthStore((s) => s.user);
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const today = useMemo(() => new Date(), []);
  const todayYmd = useMemo(() => formatYmd(today), [today]);

  const [cursorYear, setCursorYear] = useState(() => today.getFullYear());
  const [cursorMonth, setCursorMonth] = useState(() => today.getMonth());
  const [selectedYmd, setSelectedYmd] = useState<string>(() => todayYmd);
  const [showUndated, setShowUndated] = useState(false);

  const [scope, setScope] = useState<CalendarScope>('all');
  const [showCompleted, setShowCompleted] = useState(true);

  const [createOpen, setCreateOpen] = useState(false);
  const [newContent, setNewContent] = useState('');
  const [newMeetingId, setNewMeetingId] = useState('');
  const [newAssigneeId, setNewAssigneeId] = useState('');
  const [newPriority, setNewPriority] = useState('NORMAL');
  const [newDue, setNewDue] = useState(() => `${todayYmd}T18:00`);

  const queryParams = useMemo(() => {
    if (!user) return null;
    const base: Parameters<typeof todoApi.page>[0] = {
      page: 1,
      size: 200,
      viewerId: user.id,
    };
    if (scope === 'mine') {
      base.assigneeId = user.id;
      base.dispatchStatus = 'DISPATCHED';
    } else if (scope === 'created') {
      base.creatorId = user.id;
    } else if (scope === 'draft') {
      base.creatorId = user.id;
      base.dispatchStatus = 'DRAFT';
    }
    return base;
  }, [user, scope]);

  const { data: todosPage, isLoading } = useQuery({
    queryKey: ['todos', 'calendar', queryParams],
    queryFn: () => todoApi.page(queryParams!),
    enabled: !!queryParams,
  });

  const { data: usersPage } = useQuery({
    queryKey: ['org', 'users'],
    queryFn: () => orgApi.userPage(1, 200),
    staleTime: 60_000,
  });

  const { data: meetingsPage } = useQuery({
    queryKey: ['meetings', 'forTodo'],
    queryFn: () => meetingApi.page({ page: 1, size: 50 }),
    staleTime: 30_000,
  });

  const users = usersPage?.records ?? [];
  const meetings = meetingsPage?.records ?? [];

  const { dayMap, undatedTodos, monthStats } = useMemo(() => {
    const raw = (todosPage?.records ?? []).filter((t) => {
      if (t.status === 'CANCELLED') return false;
      if (!showCompleted && t.status === 'DONE') return false;
      return true;
    });

    const map = new Map<string, TodoVO[]>();
    const undated: TodoVO[] = [];
    const monthPrefix = `${cursorYear}-${pad2(cursorMonth + 1)}-`;
    let monthTotal = 0;
    let monthPending = 0;
    let monthOverdue = 0;

    for (const item of raw) {
      const ymd = extractYmd(item.dueTime);
      if (!ymd) {
        undated.push(item);
        continue;
      }
      const bucket = map.get(ymd) ?? [];
      bucket.push(item);
      map.set(ymd, bucket);

      if (ymd.startsWith(monthPrefix)) {
        monthTotal += 1;
        if (item.status !== 'DONE') {
          monthPending += 1;
          if (isOverdueTodo(item, todayYmd)) {
            monthOverdue += 1;
          }
        }
      }
    }

    map.forEach((list, key) => {
      map.set(key, sortDayTodos(list, todayYmd));
    });

    return {
      dayMap: map,
      undatedTodos: sortDayTodos(undated, todayYmd),
      monthStats: { total: monthTotal, pending: monthPending, overdue: monthOverdue },
    };
  }, [todosPage?.records, showCompleted, cursorYear, cursorMonth, todayYmd]);

  const cells = useMemo(
    () => buildMonthGrid(cursorYear, cursorMonth, todayYmd),
    [cursorYear, cursorMonth, todayYmd],
  );

  const activeList = useMemo(() => {
    if (showUndated) return undatedTodos;
    return dayMap.get(selectedYmd) ?? [];
  }, [showUndated, undatedTodos, dayMap, selectedYmd]);

  const activeDoneCount = useMemo(
    () => activeList.filter((t) => t.status === 'DONE').length,
    [activeList],
  );

  const invalidateAll = () => {
    queryClient.invalidateQueries({ queryKey: ['todos'] });
    queryClient.invalidateQueries({ queryKey: ['home'] });
  };

  const statusMutation = useMutation({
    mutationFn: ({ id, status }: { id: number; status: string }) =>
      todoApi.changeStatus(id, status, user!.id),
    onSuccess: () => {
      toast.success('待办状态已更新');
      invalidateAll();
    },
    onError: (err: Error) => toast.error(err.message || '更新状态失败'),
  });

  const createMutation = useMutation({
    mutationFn: async () => {
      if (!user) throw new Error('请先登录');
      if (!newContent.trim()) throw new Error('请填写待办内容');
      const assigneeId = newAssigneeId ? Number(newAssigneeId) : null;
      await todoApi.create(
        {
          meetingId: newMeetingId ? Number(newMeetingId) : undefined,
          assigneeId,
          content: newContent.trim(),
          dueTime: newDue ? formatDateTimeForApi(newDue) : null,
          priority: newPriority,
          dispatchNow: !!assigneeId,
        },
        user.id,
      );
    },
    onSuccess: () => {
      toast.success(newAssigneeId ? '待办已创建并派发' : '已存为草稿');
      setCreateOpen(false);
      setNewContent('');
      invalidateAll();
    },
    onError: (err: Error) => toast.error(err.message || '创建失败'),
  });

  const goPrevMonth = () => {
    setShowUndated(false);
    if (cursorMonth === 0) {
      setCursorYear((y) => y - 1);
      setCursorMonth(11);
    } else {
      setCursorMonth((m) => m - 1);
    }
  };

  const goNextMonth = () => {
    setShowUndated(false);
    if (cursorMonth === 11) {
      setCursorYear((y) => y + 1);
      setCursorMonth(0);
    } else {
      setCursorMonth((m) => m + 1);
    }
  };

  const goToday = () => {
    setShowUndated(false);
    setCursorYear(today.getFullYear());
    setCursorMonth(today.getMonth());
    setSelectedYmd(todayYmd);
  };

  const handleSelectCell = (cell: CalendarCell) => {
    setShowUndated(false);
    setSelectedYmd(cell.ymd);
    if (!cell.inCurrentMonth) {
      setCursorYear(cell.year);
      setCursorMonth(cell.month);
    }
  };

  const openCreateForSelectedDate = () => {
    setNewDue(`${selectedYmd}T18:00`);
    setNewAssigneeId(user?.id ? String(user.id) : '');
    setCreateOpen(true);
  };

  const canAdvance = (t: TodoVO) =>
    !!user &&
    t.dispatchStatus !== 'DRAFT' &&
    t.status !== 'DONE' &&
    t.status !== 'CANCELLED' &&
    (Number(t.assigneeId) === Number(user.id) || user.role === 'ADMIN');

  const nextActionFor = (t: TodoVO): { nextStatus: string; label: string } | null => {
    if (t.status === 'PENDING' || t.status === 'OVERDUE') {
      return { nextStatus: 'ACCEPTED', label: '接收' };
    }
    if (t.status === 'ACCEPTED') {
      return { nextStatus: 'DOING', label: '开始' };
    }
    if (t.status === 'DOING') {
      return { nextStatus: 'DONE', label: '完成' };
    }
    return null;
  };

  return (
    <div className="space-y-4">
      {/* 顶部工具栏 */}
      <section className="surface-card rounded-2xl p-4 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2.5 flex-wrap">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-[var(--accent-soft)] text-[var(--accent)]">
              <CalendarIcon className="h-4.5 w-4.5" />
            </div>
            <h1 className="text-[18px] font-semibold tracking-tight text-[var(--ink)]">
              {cursorYear}年 {cursorMonth + 1}月
            </h1>
            <div className="inline-flex items-center rounded-full border border-[var(--line)] bg-[var(--surface-subtle)] p-0.5">
              <button
                type="button"
                aria-label="上一月"
                onClick={goPrevMonth}
                className="inline-flex h-7 w-7 items-center justify-center rounded-full text-[var(--ink-2)] hover:bg-[var(--surface)] cursor-pointer"
              >
                <ChevronLeft className="h-4 w-4" />
              </button>
              <button
                type="button"
                onClick={goToday}
                className="h-7 rounded-full px-2.5 text-xs font-medium text-[var(--ink-2)] hover:bg-[var(--surface)] hover:text-[var(--ink)] cursor-pointer"
              >
                今天
              </button>
              <button
                type="button"
                aria-label="下一月"
                onClick={goNextMonth}
                className="inline-flex h-7 w-7 items-center justify-center rounded-full text-[var(--ink-2)] hover:bg-[var(--surface)] cursor-pointer"
              >
                <ChevronRight className="h-4 w-4" />
              </button>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <div className="inline-flex rounded-full border border-[var(--line)] bg-[var(--surface-subtle)] p-0.5">
              {(
                [
                  ['all', '全部'],
                  ['mine', '指派给我'],
                  ['created', '我创建的'],
                  ['draft', '待确认草稿'],
                ] as const
              ).map(([k, label]) => (
                <button
                  key={k}
                  type="button"
                  onClick={() => setScope(k)}
                  className={cn(
                    'h-7.5 rounded-full px-3 text-xs font-medium transition-all cursor-pointer',
                    scope === k
                      ? 'bg-[var(--surface)] text-[var(--ink)] shadow-xs'
                      : 'text-[var(--muted)] hover:text-[var(--ink)]',
                  )}
                >
                  {label}
                </button>
              ))}
            </div>

            <label className="inline-flex items-center gap-1.5 rounded-full border border-[var(--line)] bg-[var(--surface-subtle)] px-3 h-8.5 text-xs text-[var(--ink-2)] cursor-pointer select-none">
              <input
                type="checkbox"
                checked={showCompleted}
                onChange={(e) => setShowCompleted(e.target.checked)}
                className="h-3.5 w-3.5 accent-[var(--accent)]"
              />
              显示已完成
            </label>

            <Button variant="primary" size="sm" onClick={openCreateForSelectedDate}>
              <Plus className="h-3.5 w-3.5" />
              新增待办
            </Button>
          </div>
        </div>

        {/* 本月概览条 */}
        <div className="flex flex-wrap items-center justify-between gap-2 border-t border-[var(--line)] pt-2.5 text-xs text-[var(--muted)]">
          <div className="flex flex-wrap items-center gap-3">
            <span>
              本月待办：<strong className="font-semibold text-[var(--ink)]">{monthStats.total}</strong>
            </span>
            <span>
              未完成：<strong className="font-semibold text-[var(--accent)]">{monthStats.pending}</strong>
            </span>
            {monthStats.overdue > 0 && (
              <span>
                已逾期：<strong className="font-semibold text-[var(--sys-red)]">{monthStats.overdue}</strong>
              </span>
            )}
          </div>

          {undatedTodos.length > 0 && (
            <button
              type="button"
              onClick={() => setShowUndated((v) => !v)}
              className={cn(
                'inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs transition-colors cursor-pointer',
                showUndated
                  ? 'border-[var(--accent)] bg-[var(--accent-soft)] font-medium text-[var(--accent)]'
                  : 'border-[var(--line)] bg-[var(--surface-subtle)] text-[var(--ink-2)] hover:border-[var(--accent)]',
              )}
            >
              <Clock className="h-3 w-3" />
              未设截止日期（{undatedTodos.length}）
            </button>
          )}
        </div>
      </section>

      {/* 双栏主体：左侧月历网格 + 右侧当日待办列表 */}
      <div className="grid grid-cols-1 xl:grid-cols-[minmax(0,1fr)_360px] gap-4 items-start">
        {/* 月历网格 */}
        <section className="surface-card rounded-2xl p-3 sm:p-4">
          <div className="grid grid-cols-7 gap-1.5 mb-2">
            {WEEKDAYS.map((wk) => (
              <div
                key={wk}
                className="py-1 text-center text-[11.5px] font-medium text-[var(--muted)]"
              >
                周{wk}
              </div>
            ))}
          </div>

          {isLoading ? (
            <div className="grid grid-cols-7 gap-1.5">
              {Array.from({ length: 35 }).map((_, idx) => (
                <Skeleton key={idx} className="h-24 rounded-xl" />
              ))}
            </div>
          ) : (
            <div className="grid grid-cols-7 gap-1.5">
              {cells.map((cell) => {
                const items = dayMap.get(cell.ymd) ?? [];
                const isSelected = !showUndated && selectedYmd === cell.ymd;
                const hasOverdue = items.some((t) => isOverdueTodo(t, todayYmd));
                const visible = items.slice(0, 3);
                const extraCount = items.length - visible.length;

                return (
                  <button
                    key={cell.ymd}
                    type="button"
                    onClick={() => handleSelectCell(cell)}
                    className={cn(
                      'group flex min-h-[96px] flex-col rounded-xl border p-1.5 text-left transition-all cursor-pointer',
                      cell.inCurrentMonth
                        ? 'bg-[var(--surface)] border-[var(--line)] hover:border-[var(--accent)]/60'
                        : 'bg-[var(--surface-subtle)]/65 border-transparent opacity-55 hover:opacity-90',
                      isSelected &&
                        'border-[var(--accent)] ring-2 ring-[var(--accent-ring)] bg-[var(--surface)]',
                    )}
                  >
                    <div className="flex items-center justify-between gap-1 mb-1">
                      <span
                        className={cn(
                          'inline-flex h-6 w-6 items-center justify-center rounded-full text-xs font-semibold tabular-nums',
                          cell.isToday
                            ? 'bg-[var(--accent)] text-white'
                            : isSelected
                              ? 'text-[var(--accent)]'
                              : 'text-[var(--ink)]',
                        )}
                      >
                        {cell.day}
                      </span>
                      {items.length > 0 && (
                        <span className="inline-flex items-center gap-1 rounded-full bg-[var(--surface-subtle)] px-1.5 py-0.5 text-[10px] font-medium text-[var(--muted)]">
                          {hasOverdue && <span className="h-1.5 w-1.5 rounded-full bg-[var(--sys-red)]" />}
                          {items.length}
                        </span>
                      )}
                    </div>

                    <div className="flex-1 space-y-1 overflow-hidden w-full">
                      {visible.map((t) => (
                        <div
                          key={t.id}
                          title={t.content}
                          className={cn(
                            'truncate rounded-md px-1.5 py-0.5 text-[10.5px] leading-tight font-medium',
                            getPreviewChipStyle(t, todayYmd),
                          )}
                        >
                          {t.content}
                        </div>
                      ))}
                      {extraCount > 0 && (
                        <div className="px-1 text-[10px] font-medium text-[var(--muted)]">
                          +{extraCount} 项
                        </div>
                      )}
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </section>

        {/* 右侧当日待办侧栏 */}
        <aside className="surface-card rounded-2xl p-4 space-y-3 xl:sticky xl:top-4">
          <div className="flex items-start justify-between gap-2 border-b border-[var(--line)] pb-3">
            <div className="min-w-0">
              <div className="flex items-center gap-2 flex-wrap">
                <h2 className="text-[15px] font-semibold text-[var(--ink)]">
                  {showUndated ? '未设截止日期' : formatDateHeading(selectedYmd)}
                </h2>
                {!showUndated && selectedYmd === todayYmd && <Badge tone="blue">今天</Badge>}
              </div>
              <p className="mt-0.5 text-xs text-[var(--muted)]">
                共 {activeList.length} 项 · 已完成 {activeDoneCount} 项
              </p>
            </div>
            {!showUndated && (
              <Button size="sm" variant="subtle" onClick={openCreateForSelectedDate}>
                <Plus className="h-3.5 w-3.5" />
                添加
              </Button>
            )}
          </div>

          {activeList.length === 0 ? (
            <div className="rounded-xl border border-dashed border-[var(--line)] bg-[var(--surface-subtle)] px-4 py-8 text-center space-y-2.5">
              <p className="text-xs text-[var(--muted)]">
                {showUndated ? '暂无未设截止日期的待办事项' : '当日暂无待办事项'}
              </p>
              {!showUndated && (
                <Button size="sm" variant="subtle" onClick={openCreateForSelectedDate}>
                  <Plus className="h-3.5 w-3.5" />
                  在当日新增待办
                </Button>
              )}
            </div>
          ) : (
            <div className="space-y-2 max-h-[calc(100vh-260px)] overflow-y-auto pr-0.5">
              {activeList.map((t) => {
                const isDraft = t.dispatchStatus === 'DRAFT';
                const overdue = isOverdueTodo(t, todayYmd);
                const statusMeta = isDraft
                  ? { label: '待确认草稿', tone: 'amber' as ToneVariant }
                  : overdue && t.status !== 'DONE'
                    ? { label: '已逾期', tone: 'red' as ToneVariant }
                    : TODO_STATUS_META[t.status] ?? { label: t.status, tone: 'gray' as ToneVariant };
                const timeHm = extractTimeHm(t.dueTime);
                const nextAct = nextActionFor(t);

                return (
                  <div
                    key={t.id}
                    className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)]/75 p-3 space-y-2"
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div
                        className={cn(
                          'text-[13px] font-medium leading-snug',
                          t.status === 'DONE'
                            ? 'line-through text-[var(--muted)]'
                            : 'text-[var(--ink)]',
                        )}
                      >
                        {t.content}
                      </div>
                      <Badge tone={statusMeta.tone}>{statusMeta.label}</Badge>
                    </div>

                    <div className="flex flex-wrap items-center gap-x-2 gap-y-1 text-[11px] text-[var(--muted)]">
                      <span>负责人：{t.assigneeName || '待指派'}</span>
                      {timeHm && (
                        <>
                          <span>·</span>
                          <span>{timeHm}</span>
                        </>
                      )}
                      {t.priority === 'HIGH' && (
                        <>
                          <span>·</span>
                          <span className="font-medium text-[var(--sys-red)]">高优先级</span>
                        </>
                      )}
                      {t.source === 'AI' && (
                        <>
                          <span>·</span>
                          <span className="inline-flex items-center gap-0.5 text-[var(--accent)]">
                            <Sparkles className="h-2.5 w-2.5" />
                            AI
                          </span>
                        </>
                      )}
                    </div>

                    <div className="flex items-center justify-between gap-2 pt-0.5">
                      {t.meetingId ? (
                        <button
                          type="button"
                          onClick={() => navigate(`/meeting/${t.meetingId}`)}
                          className="inline-flex items-center gap-1 text-[11px] text-[var(--accent)] hover:underline truncate max-w-[190px] cursor-pointer"
                        >
                          <ExternalLink className="h-3 w-3 shrink-0" />
                          <span className="truncate">{t.meetingTitle || `会议 #${t.meetingId}`}</span>
                        </button>
                      ) : (
                        <span className="text-[11px] text-[var(--muted-2)]">独立待办</span>
                      )}

                      <div className="flex items-center gap-1 shrink-0">
                        {canAdvance(t) && nextAct && (
                          <Button
                            size="sm"
                            variant="subtle"
                            disabled={statusMutation.isPending}
                            onClick={() =>
                              statusMutation.mutate({ id: t.id, status: nextAct.nextStatus })
                            }
                          >
                            {nextAct.label}
                          </Button>
                        )}
                        {canAdvance(t) && nextAct?.nextStatus !== 'DONE' && (
                          <Button
                            size="sm"
                            variant="ghost"
                            disabled={statusMutation.isPending}
                            onClick={() => statusMutation.mutate({ id: t.id, status: 'DONE' })}
                            title="直接标记完成"
                            className="text-[var(--sys-green)] hover:bg-[var(--sys-green-soft)]"
                          >
                            <CheckCircle2 className="h-3.5 w-3.5" />
                          </Button>
                        )}
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </aside>
      </div>

      {/* 新增待办弹窗 */}
      <Dialog open={createOpen} onOpenChange={setCreateOpen}>
        <DialogContent className="w-[min(500px,94vw)]">
          <DialogHeader>
            <DialogTitle>新增待办事项</DialogTitle>
            <DialogDescription>默认绑定当前所选日期，可关联会议或直接指派给成员。</DialogDescription>
          </DialogHeader>
          <div className="space-y-3.5">
            <div className="space-y-1.5">
              <label className="text-xs font-medium text-[var(--ink-2)]">待办内容</label>
              <Input
                value={newContent}
                onChange={(e) => setNewContent(e.target.value)}
                placeholder="例如：本周五前完成接口测试用例评审"
                autoFocus
              />
            </div>
            <div className="space-y-1.5">
              <label className="text-xs font-medium text-[var(--ink-2)]">关联会议（可选）</label>
              <Select
                value={newMeetingId}
                onValueChange={setNewMeetingId}
                ariaLabel="关联会议"
                placeholder="不关联会议"
                options={[
                  { value: '', label: '不关联会议' },
                  ...meetings.map((m) => ({
                    value: String(m.id),
                    label: m.title,
                  })),
                ]}
              />
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div className="space-y-1.5">
                <label className="text-xs font-medium text-[var(--ink-2)]">负责人</label>
                <Select
                  value={newAssigneeId}
                  onValueChange={setNewAssigneeId}
                  ariaLabel="负责人"
                  placeholder="暂不指派（草稿）"
                  options={[
                    { value: '', label: '暂不指派（草稿）' },
                    ...users.map((u) => ({
                      value: String(u.id),
                      label: u.name,
                      badge: u.deptName || undefined,
                    })),
                  ]}
                />
              </div>
              <div className="space-y-1.5">
                <label className="text-xs font-medium text-[var(--ink-2)]">优先级</label>
                <Select
                  value={newPriority}
                  onValueChange={setNewPriority}
                  ariaLabel="优先级"
                  options={[
                    { value: 'NORMAL', label: '普通' },
                    { value: 'HIGH', label: '高优先级' },
                    { value: 'LOW', label: '低优先级' },
                  ]}
                />
              </div>
            </div>
            <div className="space-y-1.5">
              <label className="text-xs font-medium text-[var(--ink-2)]">截止时间</label>
              <Input type="datetime-local" value={newDue} onChange={(e) => setNewDue(e.target.value)} />
            </div>
          </div>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setCreateOpen(false)}>
              取消
            </Button>
            <Button
              variant="primary"
              disabled={createMutation.isPending}
              onClick={() => createMutation.mutate()}
            >
              {createMutation.isPending ? '保存中…' : '创建'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
