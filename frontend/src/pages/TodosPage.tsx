import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useNavigate } from 'react-router-dom';
import {
  AlertTriangle,
  CalendarClock,
  CheckCircle2,
  Columns3,
  ExternalLink,
  List,
  Plus,
  Search,
  Send,
  Trash2,
  X,
} from 'lucide-react';
import { toast } from 'sonner';
import { meetingApi, orgApi, todoApi } from '@/lib/api';
import { cn, formatDateTime, formatDateTimeForApi, toLocalDateTimeInput } from '@/lib/utils';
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

type TodoTab = 'mine' | 'draft' | 'created' | 'overdue' | 'all';
type TodoView = 'list' | 'board';
type TodoSortBy = 'due' | 'priority' | 'assignee' | 'created' | 'confidence';

const PRIORITY_META: Record<string, { label: string; tone: 'red' | 'gray' | 'blue'; rank: number }> = {
  HIGH: { label: '高', tone: 'red', rank: 0 },
  NORMAL: { label: '普通', tone: 'gray', rank: 1 },
  LOW: { label: '低', tone: 'blue', rank: 2 },
};

function quickDue(kind: 'today' | 'tomorrow' | 'friday' | 'monday'): string {
  const now = new Date();
  const d = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 18, 0, 0);
  if (kind === 'tomorrow') d.setDate(d.getDate() + 1);
  if (kind === 'friday') {
    const day = d.getDay();
    const diff = day <= 5 ? 5 - day : 5 + 7 - day;
    d.setDate(d.getDate() + (diff === 0 ? 7 : diff));
  }
  if (kind === 'monday') {
    const day = d.getDay();
    const diff = (8 - day) % 7 || 7;
    d.setDate(d.getDate() + diff);
  }
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T18:00`;
}

export function TodosPage() {
  const user = useAuthStore((s) => s.user);
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const [tab, setTab] = useState<TodoTab>('mine');
  const [view, setView] = useState<TodoView>(() =>
    localStorage.getItem('todoView') === 'board' ? 'board' : 'list',
  );
  const [sortBy, setSortBy] = useState<TodoSortBy>('due');
  const [keywordInput, setKeywordInput] = useState('');
  const [debouncedKw, setDebouncedKw] = useState('');

  const [createOpen, setCreateOpen] = useState(false);
  const [newContent, setNewContent] = useState('');
  const [newMeetingId, setNewMeetingId] = useState('');
  const [newAssigneeId, setNewAssigneeId] = useState('');
  const [newDue, setNewDue] = useState(() => quickDue('tomorrow'));
  const [newPriority, setNewPriority] = useState('NORMAL');

  const [inlineEdit, setInlineEdit] = useState<{
    todo: TodoVO;
    field: 'assignee' | 'due' | 'priority';
    value: string;
  } | null>(null);

  const [deleteTarget, setDeleteTarget] = useState<TodoVO | null>(null);
  const [cancelTarget, setCancelTarget] = useState<TodoVO | null>(null);

  useEffect(() => {
    const trimmed = keywordInput.trim();
    if (trimmed === debouncedKw) return;
    const t = window.setTimeout(() => setDebouncedKw(trimmed), 250);
    return () => window.clearTimeout(t);
  }, [keywordInput, debouncedKw]);

  const changeView = (next: TodoView) => {
    localStorage.setItem('todoView', next);
    setView(next);
  };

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

  const queryParams = useMemo(() => {
    if (!user) return null;
    const base: Parameters<typeof todoApi.page>[0] = {
      page: 1,
      size: 100,
      viewerId: user.id,
      keyword: debouncedKw || undefined,
    };
    if (tab === 'mine') {
      base.assigneeId = user.id;
      base.dispatchStatus = 'DISPATCHED';
    } else if (tab === 'draft') {
      base.creatorId = user.id;
      base.dispatchStatus = 'DRAFT';
    } else if (tab === 'created') {
      base.creatorId = user.id;
    } else if (tab === 'overdue') {
      base.status = 'OVERDUE';
    }
    return base;
  }, [user, tab, debouncedKw]);

  const { data: todosPage, isLoading } = useQuery({
    queryKey: ['todos', 'list', queryParams],
    queryFn: () => todoApi.page(queryParams!),
    enabled: !!queryParams,
  });

  const users = usersPage?.records ?? [];
  const meetings = meetingsPage?.records ?? [];

  const sortedRecords = useMemo(() => {
    const raw = (todosPage?.records ?? []).filter((t) =>
      tab === 'draft' ? t.status !== 'CANCELLED' : true,
    );
    return [...raw].sort((a, b) => {
      if (sortBy === 'priority') {
        const ra = PRIORITY_META[a.priority]?.rank ?? 9;
        const rb = PRIORITY_META[b.priority]?.rank ?? 9;
        if (ra !== rb) return ra - rb;
      } else if (sortBy === 'assignee') {
        return (a.assigneeName || '未指派').localeCompare(b.assigneeName || '未指派', 'zh-CN');
      } else if (sortBy === 'created') {
        return String(b.createdAt || '').localeCompare(String(a.createdAt || ''));
      } else if (sortBy === 'confidence') {
        return Number(b.confidence ?? -1) - Number(a.confidence ?? -1);
      }
      const da = a.dueTime || '9999-12-31';
      const db = b.dueTime || '9999-12-31';
      return String(da).localeCompare(String(db));
    });
  }, [todosPage?.records, sortBy, tab]);

  const invalidateTodos = () => {
    queryClient.invalidateQueries({ queryKey: ['todos'] });
    queryClient.invalidateQueries({ queryKey: ['home'] });
    queryClient.invalidateQueries({ queryKey: ['meeting'] });
  };

  const statusMutation = useMutation({
    mutationFn: ({ id, status }: { id: number; status: string }) =>
      todoApi.changeStatus(id, status, user!.id),
    onSuccess: () => {
      toast.success('待办状态已更新');
      setCancelTarget(null);
      invalidateTodos();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const scanMutation = useMutation({
    mutationFn: () => todoApi.scanOverdue(user!.id),
    onSuccess: (res) => {
      toast.success(`逾期扫描完成，共标记 ${res.count} 条已逾期待办`);
      invalidateTodos();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const createMutation = useMutation({
    mutationFn: async () => {
      if (!user) throw new Error('请先登录');
      if (!newContent.trim()) throw new Error('请填写待办内容');
      const assignee = newAssigneeId ? Number(newAssigneeId) : null;
      await todoApi.create(
        {
          meetingId: newMeetingId ? Number(newMeetingId) : undefined,
          assigneeId: assignee,
          content: newContent.trim(),
          dueTime: newDue ? formatDateTimeForApi(newDue) : null,
          priority: newPriority,
          dispatchNow: !!assignee,
        },
        user.id,
      );
    },
    onSuccess: () => {
      toast.success(newAssigneeId ? '待办已创建并派发通知' : '已存为待指派草稿');
      setCreateOpen(false);
      setNewContent('');
      invalidateTodos();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const inlineMutation = useMutation({
    mutationFn: async () => {
      if (!user || !inlineEdit) return;
      const { todo, field, value } = inlineEdit;
      if (field === 'assignee') {
        if (!value) throw new Error('请选择负责人');
        const body = { assigneeId: Number(value), dueTime: todo.dueTime || null };
        if (todo.dispatchStatus === 'DRAFT') {
          await todoApi.dispatch(todo.id, body, user.id);
        } else {
          await todoApi.reassign(todo.id, body, user.id);
        }
        return field;
      }
      await todoApi.update(
        todo.id,
        {
          meetingId: todo.meetingId ?? undefined,
          minutesId: todo.minutesId ?? undefined,
          assigneeId: todo.assigneeId,
          content: todo.content,
          detail: todo.detail ?? undefined,
          dueTime:
            field === 'due' ? (value ? formatDateTimeForApi(value) : null) : todo.dueTime,
          priority: field === 'priority' ? value : todo.priority,
        },
        user.id,
      );
      return field;
    },
    onSuccess: (field) => {
      toast.success(
        field === 'assignee' ? '负责人已更新并通知' : '待办信息已更新',
      );
      setInlineEdit(null);
      invalidateTodos();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const deleteMutation = useMutation({
    mutationFn: async () => {
      if (!user || !deleteTarget) return;
      await todoApi.delete(deleteTarget.id, user.id);
    },
    onSuccess: () => {
      toast.success('待办已删除');
      setDeleteTarget(null);
      invalidateTodos();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  if (!user) return null;

  const canManage = (t: TodoVO) =>
    user.role === 'ADMIN' ||
    Number(t.creatorId) === Number(user.id) ||
    Number(t.dispatcherId) === Number(user.id);
  const isAssignee = (t: TodoVO) =>
    t.assigneeId != null && Number(t.assigneeId) === Number(user.id);

  const displayStatus = (t: TodoVO): { label: string; tone: ToneVariant } => {
    if (t.status === 'CANCELLED') return { label: '已取消', tone: 'gray' };
    if (t.status === 'DONE') return { label: '已完成', tone: 'green' };
    if (t.status === 'OVERDUE') return { label: '已逾期', tone: 'red' };
    if (t.dispatchStatus === 'DRAFT') {
      return { label: t.assigneeId ? '待确认' : '待指派', tone: 'amber' };
    }
    return TODO_STATUS_META[t.status] ?? { label: t.status, tone: 'gray' };
  };

  const renderQuickAction = (t: TodoVO) => {
    if (t.dispatchStatus === 'DRAFT' && t.status !== 'CANCELLED' && canManage(t)) {
      return (
        <Button
          size="sm"
          variant="primary"
          onClick={() =>
            setInlineEdit({
              todo: t,
              field: 'assignee',
              value: t.assigneeId ? String(t.assigneeId) : '',
            })
          }
        >
          <Send className="h-3 w-3" />
          确认派发
        </Button>
      );
    }
    if (isAssignee(t) && t.status === 'PENDING') {
      return (
        <Button
          size="sm"
          variant="default"
          disabled={statusMutation.isPending}
          onClick={() => statusMutation.mutate({ id: t.id, status: 'ACCEPTED' })}
        >
          接单
        </Button>
      );
    }
    if (isAssignee(t) && t.status === 'ACCEPTED') {
      return (
        <Button
          size="sm"
          variant="default"
          disabled={statusMutation.isPending}
          onClick={() => statusMutation.mutate({ id: t.id, status: 'DOING' })}
        >
          开始处理
        </Button>
      );
    }
    if (isAssignee(t) && (t.status === 'DOING' || t.status === 'OVERDUE')) {
      return (
        <Button
          size="sm"
          variant="primary"
          disabled={statusMutation.isPending}
          onClick={() => statusMutation.mutate({ id: t.id, status: 'DONE' })}
        >
          <CheckCircle2 className="h-3 w-3" />
          完成
        </Button>
      );
    }
    return null;
  };

  const boardColumns = useMemo(() => {
    const colTodo: TodoVO[] = [];
    const colDoing: TodoVO[] = [];
    const colDone: TodoVO[] = [];
    for (const t of sortedRecords) {
      if (t.status === 'DONE') colDone.push(t);
      else if (t.status === 'ACCEPTED' || t.status === 'DOING' || t.status === 'OVERDUE') {
        colDoing.push(t);
      } else if (t.status !== 'CANCELLED') {
        colTodo.push(t);
      }
    }
    return [
      { id: 'todo', title: '待接收 / 待确认', items: colTodo, tone: 'amber' as const },
      { id: 'doing', title: '进行中 / 已逾期', items: colDoing, tone: 'blue' as const },
      { id: 'done', title: '已完成', items: colDone, tone: 'green' as const },
    ];
  }, [sortedRecords]);

  return (
    <div className="space-y-5">
      {/* 页头 */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4">
        <div>
          <div className="flex items-center gap-2.5">
            <h1 className="text-[26px] font-semibold tracking-tight text-[var(--ink)]">待办中心</h1>
            <span className="rounded-full border border-[var(--line)] bg-[var(--surface)] px-2.5 py-0.5 text-xs font-medium text-[var(--muted)]">
              {sortedRecords.length} 条
            </span>
          </div>
          <p className="mt-1 text-[13.5px] text-[var(--muted)]">
            支持列表行内编辑负责人/截止时间/优先级，以及看板分列推进任务状态
          </p>
        </div>

        <div className="flex items-center gap-2 flex-wrap">
          {user.role === 'ADMIN' && (
            <Button
              variant="default"
              disabled={scanMutation.isPending}
              onClick={() => scanMutation.mutate()}
            >
              <AlertTriangle className="h-3.5 w-3.5 text-[var(--sys-amber)]" />
              {scanMutation.isPending ? '扫描中…' : '扫描逾期'}
            </Button>
          )}
          <Button
            variant="primary"
            onClick={() => {
              setNewContent('');
              setNewMeetingId('');
              setNewAssigneeId('');
              setNewDue(quickDue('tomorrow'));
              setNewPriority('NORMAL');
              setCreateOpen(true);
            }}
          >
            <Plus className="h-4 w-4" />
            新增待办
          </Button>
        </div>
      </div>

      {/* Liquid Glass 控制栏 */}
      <div className="rounded-2xl glass-panel p-3 flex flex-col xl:flex-row xl:items-center justify-between gap-3">
        <div className="flex items-center gap-1.5 flex-wrap">
          {(
            [
              ['mine', '待我处理'],
              ['draft', '待确认草稿'],
              ['created', '我发起的'],
              ['overdue', '已逾期'],
              ['all', '全部待办'],
            ] as const
          ).map(([k, label]) => (
            <button
              key={k}
              type="button"
              onClick={() => setTab(k)}
              className={cn(
                'h-8 rounded-full px-3.5 text-xs font-medium transition-all cursor-pointer',
                tab === k
                  ? 'bg-[var(--accent)] text-white shadow-[0_2px_10px_-2px_rgba(0,113,227,0.42)]'
                  : 'text-[var(--ink-2)] hover:bg-[var(--surface-hover)] hover:text-[var(--ink)]',
              )}
            >
              {label}
            </button>
          ))}
        </div>

        <div className="flex items-center gap-2 flex-wrap">
          <div className="relative w-48 sm:w-56">
            <Search className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 h-3.5 w-3.5 text-[var(--muted)]" />
            <input
              value={keywordInput}
              onChange={(e) => setKeywordInput(e.target.value)}
              placeholder="搜索待办内容…"
              className="h-8.5 w-full rounded-full border border-[var(--line-strong)] bg-[var(--surface)] pl-8 pr-7 text-xs text-[var(--ink)] placeholder:text-[var(--muted-2)] focus:border-[var(--accent)] focus:outline-none"
            />
            {keywordInput && (
              <button
                type="button"
                onClick={() => setKeywordInput('')}
                className="absolute right-2.5 top-1/2 -translate-y-1/2 text-[var(--muted)] cursor-pointer"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            )}
          </div>

          <Select
            size="pill"
            value={sortBy}
            onValueChange={(v) => setSortBy(v as TodoSortBy)}
            ariaLabel="待办排序方式"
            className="w-[126px]"
            options={[
              { value: 'due', label: '按截止时间' },
              { value: 'priority', label: '按优先级' },
              { value: 'assignee', label: '按负责人' },
              { value: 'created', label: '按创建时间' },
              { value: 'confidence', label: '按置信度' },
            ]}
          />

          <div className="inline-flex rounded-full bg-[var(--surface-subtle)] p-0.5 border border-[var(--line)]">
            <button
              type="button"
              onClick={() => changeView('list')}
              className={cn(
                'inline-flex items-center gap-1 h-7.5 rounded-full px-3 text-xs font-medium transition-all cursor-pointer',
                view === 'list'
                  ? 'bg-[var(--surface)] text-[var(--ink)] shadow-xs'
                  : 'text-[var(--muted)] hover:text-[var(--ink)]',
              )}
            >
              <List className="h-3.5 w-3.5" />
              列表
            </button>
            <button
              type="button"
              onClick={() => changeView('board')}
              className={cn(
                'inline-flex items-center gap-1 h-7.5 rounded-full px-3 text-xs font-medium transition-all cursor-pointer',
                view === 'board'
                  ? 'bg-[var(--surface)] text-[var(--ink)] shadow-xs'
                  : 'text-[var(--muted)] hover:text-[var(--ink)]',
              )}
            >
              <Columns3 className="h-3.5 w-3.5" />
              看板
            </button>
          </div>
        </div>
      </div>

      {/* 主内容区域 */}
      {isLoading ? (
        <div className="surface-card rounded-2xl p-5 space-y-3">
          {[1, 2, 3, 4].map((i) => (
            <Skeleton key={i} className="h-14 w-full" />
          ))}
        </div>
      ) : view === 'list' ? (
        /* 列表视图 */
        <div className="surface-card rounded-2xl overflow-hidden">
          {sortedRecords.length === 0 ? (
            <div className="py-14 text-center text-xs text-[var(--muted)]">
              当前筛选下没有待办任务
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left border-collapse">
                <thead>
                  <tr className="border-b border-[var(--line)] bg-[var(--surface-subtle)] text-[11.5px] font-semibold text-[var(--muted)]">
                    <th className="py-3 pl-4 pr-2.5">待办事项</th>
                    <th className="py-3 px-2.5">负责人</th>
                    <th className="py-3 px-2.5">截止时间</th>
                    <th className="py-3 px-2.5">优先级</th>
                    <th className="py-3 px-2.5">状态</th>
                    <th className="py-3 pl-2.5 pr-4 text-right">操作</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[var(--line)]">
                  {sortedRecords.map((t) => {
                    const editable = canManage(t) && !['DONE', 'CANCELLED'].includes(t.status);
                    const deletable = canManage(t) && ['PENDING', 'CANCELLED'].includes(t.status);
                    const pMeta = PRIORITY_META[t.priority] ?? PRIORITY_META.NORMAL;
                    const st = displayStatus(t);
                    return (
                      <tr key={t.id} className="hover:bg-[var(--surface-hover)] transition-colors">
                        <td className="py-3 pl-4 pr-2.5 min-w-[170px]">
                          <div className="text-[13.5px] font-medium text-[var(--ink)]">
                            {t.content}
                          </div>
                          {t.meetingId && (
                            <button
                              type="button"
                              onClick={() => navigate(`/meeting/${t.meetingId}`)}
                              className="mt-0.5 inline-flex items-center gap-1 text-[11.5px] text-[var(--accent)] hover:underline cursor-pointer"
                            >
                              <span>{t.meetingTitle || `会议 #${t.meetingId}`}</span>
                              <ExternalLink className="h-3 w-3" />
                            </button>
                          )}
                        </td>
                        <td className="py-3.5 px-3 whitespace-nowrap">
                          {editable ? (
                            <button
                              type="button"
                              onClick={() =>
                                setInlineEdit({
                                  todo: t,
                                  field: 'assignee',
                                  value: t.assigneeId ? String(t.assigneeId) : '',
                                })
                              }
                              className="rounded-lg border border-dashed border-[var(--line-strong)] px-2.5 py-1 text-xs text-[var(--ink)] hover:border-[var(--accent)] hover:text-[var(--accent)] cursor-pointer"
                              title="点击修改负责人"
                            >
                              {t.assigneeName || '待指派'}
                            </button>
                          ) : (
                            <span className="text-xs text-[var(--ink-2)]">
                              {t.assigneeName || '待指派'}
                            </span>
                          )}
                        </td>
                        <td className="py-3.5 px-3 whitespace-nowrap">
                          {editable ? (
                            <button
                              type="button"
                              onClick={() =>
                                setInlineEdit({
                                  todo: t,
                                  field: 'due',
                                  value: t.dueTime ? toLocalDateTimeInput(t.dueTime) : quickDue('tomorrow'),
                                })
                              }
                              className="rounded-lg border border-dashed border-[var(--line-strong)] px-2.5 py-1 text-xs text-[var(--ink-2)] hover:border-[var(--accent)] hover:text-[var(--accent)] cursor-pointer"
                              title="点击修改截止时间"
                            >
                              {formatDateTime(t.dueTime)}
                            </button>
                          ) : (
                            <span className="text-xs text-[var(--muted)]">
                              {formatDateTime(t.dueTime)}
                            </span>
                          )}
                        </td>
                        <td className="py-3.5 px-3 whitespace-nowrap">
                          {editable ? (
                            <button
                              type="button"
                              onClick={() =>
                                setInlineEdit({
                                  todo: t,
                                  field: 'priority',
                                  value: t.priority || 'NORMAL',
                                })
                              }
                              className="cursor-pointer"
                              title="点击调整优先级"
                            >
                              <Badge tone={pMeta.tone}>{pMeta.label}</Badge>
                            </button>
                          ) : (
                            <Badge tone={pMeta.tone}>{pMeta.label}</Badge>
                          )}
                        </td>
                        <td className="py-3 px-2.5 whitespace-nowrap">
                          <Badge tone={st.tone}>{st.label}</Badge>
                        </td>
                        <td className="py-3 pl-2.5 pr-4 text-right whitespace-nowrap">
                          <div className="inline-flex items-center gap-1">
                            {renderQuickAction(t)}
                            {editable && (
                              <Button
                                size="sm"
                                variant="ghost"
                                onClick={() => setCancelTarget(t)}
                              >
                                取消
                              </Button>
                            )}
                            {deletable && (
                              <Button
                                size="sm"
                                variant="ghost"
                                title="删除待办"
                                onClick={() => setDeleteTarget(t)}
                              >
                                <Trash2 className="h-3.5 w-3.5 text-[var(--sys-red)]" />
                              </Button>
                            )}
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </div>
      ) : (
        /* 看板视图 */
        <div className="grid grid-cols-1 lg:grid-cols-3 gap-4 items-start">
          {boardColumns.map((col) => (
            <div key={col.id} className="rounded-2xl glass-panel p-3.5 space-y-3">
              <div className="flex items-center justify-between px-1">
                <span className="text-[13.5px] font-semibold text-[var(--ink)]">{col.title}</span>
                <Badge tone={col.tone}>{col.items.length}</Badge>
              </div>

              <div className="space-y-2.5 min-h-[140px]">
                {col.items.length === 0 ? (
                  <div className="rounded-xl border border-dashed border-[var(--line)] py-8 text-center text-xs text-[var(--muted)]">
                    暂无任务
                  </div>
                ) : (
                  col.items.map((t) => {
                    const pMeta = PRIORITY_META[t.priority] ?? PRIORITY_META.NORMAL;
                    const st = displayStatus(t);
                    return (
                      <div
                        key={t.id}
                        className="surface-card rounded-xl p-3.5 space-y-2.5"
                      >
                        <div className="flex items-center justify-between gap-2">
                          <Badge tone={pMeta.tone}>{pMeta.label}优先级</Badge>
                          <Badge tone={st.tone}>{st.label}</Badge>
                        </div>
                        <div className="text-[13.5px] font-medium text-[var(--ink)] leading-snug">
                          {t.content}
                        </div>
                        {t.meetingId && (
                          <button
                            type="button"
                            onClick={() => navigate(`/meeting/${t.meetingId}`)}
                            className="inline-flex items-center gap-1 text-[11.5px] text-[var(--accent)] hover:underline cursor-pointer"
                          >
                            <span>{t.meetingTitle || `会议 #${t.meetingId}`}</span>
                            <ExternalLink className="h-3 w-3" />
                          </button>
                        )}
                        <div className="pt-2 border-t border-[var(--line)] flex items-center justify-between gap-2 text-xs text-[var(--muted)]">
                          <div className="flex items-center gap-1.5 truncate">
                            <span>{t.assigneeName || '待指派'}</span>
                            <span>·</span>
                            <span className="inline-flex items-center gap-1">
                              <CalendarClock className="h-3 w-3" />
                              {formatDateTime(t.dueTime)}
                            </span>
                          </div>
                          {renderQuickAction(t)}
                        </div>
                      </div>
                    );
                  })
                )}
              </div>
            </div>
          ))}
        </div>
      )}

      {/* 新增待办弹窗 */}
      <Dialog open={createOpen} onOpenChange={setCreateOpen}>
        <DialogContent className="w-[min(480px,94vw)]">
          <DialogHeader>
            <DialogTitle>新增待办</DialogTitle>
            <DialogDescription>可关联已有会议或作为独立待办任务创建</DialogDescription>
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

      {/* 行内快捷编辑弹窗 */}
      <Dialog open={!!inlineEdit} onOpenChange={(o) => !o && setInlineEdit(null)}>
        <DialogContent className="w-[min(420px,92vw)]">
          <DialogHeader>
            <DialogTitle>
              {inlineEdit?.field === 'assignee'
                ? '指派 / 改派负责人'
                : inlineEdit?.field === 'due'
                  ? '修改截止时间'
                  : '调整优先级'}
            </DialogTitle>
            <DialogDescription>{inlineEdit?.todo.content}</DialogDescription>
          </DialogHeader>

          {inlineEdit?.field === 'assignee' && (
            <Select
              value={inlineEdit.value}
              onValueChange={(v) => setInlineEdit({ ...inlineEdit, value: v })}
              ariaLabel="指派负责人"
              placeholder="请选择负责人"
              options={[
                { value: '', label: '请选择负责人' },
                ...users.map((u) => ({
                  value: String(u.id),
                  label: u.name,
                  badge: u.deptName || undefined,
                })),
              ]}
            />
          )}

          {inlineEdit?.field === 'due' && (
            <div className="space-y-2.5">
              <Input
                type="datetime-local"
                value={inlineEdit.value}
                onChange={(e) => setInlineEdit({ ...inlineEdit, value: e.target.value })}
              />
              <div className="flex flex-wrap gap-1.5">
                {(
                  [
                    ['today', '今天 18:00'],
                    ['tomorrow', '明天 18:00'],
                    ['friday', '本周五 18:00'],
                    ['monday', '下周一 18:00'],
                  ] as const
                ).map(([k, label]) => (
                  <button
                    key={k}
                    type="button"
                    onClick={() => setInlineEdit({ ...inlineEdit, value: quickDue(k) })}
                    className="rounded-full border border-[var(--line)] bg-[var(--surface-subtle)] px-2.5 py-1 text-[11px] text-[var(--ink-2)] hover:border-[var(--accent)] cursor-pointer"
                  >
                    {label}
                  </button>
                ))}
              </div>
            </div>
          )}

          {inlineEdit?.field === 'priority' && (
            <Select
              value={inlineEdit.value}
              onValueChange={(v) => setInlineEdit({ ...inlineEdit, value: v })}
              ariaLabel="调整优先级"
              options={[
                { value: 'HIGH', label: '高优先级' },
                { value: 'NORMAL', label: '普通' },
                { value: 'LOW', label: '低优先级' },
              ]}
            />
          )}

          <DialogFooter>
            <Button variant="ghost" onClick={() => setInlineEdit(null)}>
              取消
            </Button>
            <Button
              variant="primary"
              disabled={inlineMutation.isPending}
              onClick={() => inlineMutation.mutate()}
            >
              {inlineMutation.isPending ? '保存中…' : '保存'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 取消确认弹窗 */}
      <Dialog open={!!cancelTarget} onOpenChange={(o) => !o && setCancelTarget(null)}>
        <DialogContent className="w-[min(420px,92vw)]">
          <DialogHeader>
            <DialogTitle>取消待办</DialogTitle>
            <DialogDescription>取消后任务将不再推进，之后可执行删除清理</DialogDescription>
          </DialogHeader>
          <p className="text-[13.5px] text-[var(--ink-2)]">
            确认取消待办 <b className="text-[var(--ink)]">「{cancelTarget?.content}」</b>？
          </p>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setCancelTarget(null)}>
              再想想
            </Button>
            <Button
              variant="danger"
              disabled={statusMutation.isPending}
              onClick={() =>
                cancelTarget && statusMutation.mutate({ id: cancelTarget.id, status: 'CANCELLED' })
              }
            >
              确认取消
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 删除确认弹窗 */}
      <Dialog open={!!deleteTarget} onOpenChange={(o) => !o && setDeleteTarget(null)}>
        <DialogContent className="w-[min(420px,92vw)]">
          <DialogHeader>
            <DialogTitle>删除待办</DialogTitle>
            <DialogDescription>删除后不可恢复</DialogDescription>
          </DialogHeader>
          <p className="text-[13.5px] text-[var(--ink-2)]">
            确认删除待办 <b className="text-[var(--ink)]">「{deleteTarget?.content}」</b>？
          </p>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setDeleteTarget(null)}>
              取消
            </Button>
            <Button
              variant="danger"
              disabled={deleteMutation.isPending}
              onClick={() => deleteMutation.mutate()}
            >
              确认删除
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
