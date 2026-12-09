import { useMemo, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { CheckCircle2, FileText, Plus, Send, Sparkles, Trash2, UserCheck } from 'lucide-react';
import { toast } from 'sonner';
import { todoApi } from '@/lib/api';
import { cn, formatDateTime, formatDateTimeForApi, toLocalDateTimeInput } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import { TODO_STATUS_META, type MeetingVO, type TodoVO, type UserVO } from '@/types/api';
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

function quickDueValue(kind: 'today' | 'tomorrow' | 'friday' | 'monday'): string {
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

interface MeetingTodosSectionProps {
  meeting: MeetingVO;
  todos: TodoVO[];
  users: UserVO[];
  isLoading: boolean;
  minutesId?: number | null;
}

export function MeetingTodosSection({
  meeting,
  todos,
  users,
  isLoading,
  minutesId,
}: MeetingTodosSectionProps) {
  const user = useAuthStore((s) => s.user);
  const queryClient = useQueryClient();

  const [createOpen, setCreateOpen] = useState(false);
  const [newContent, setNewContent] = useState('');
  const [newAssigneeId, setNewAssigneeId] = useState('');
  const [newDue, setNewDue] = useState(() => quickDueValue('tomorrow'));
  const [newPriority, setNewPriority] = useState('NORMAL');

  const [dispatchTarget, setDispatchTarget] = useState<{ todo: TodoVO; mode: 'dispatch' | 'reassign' } | null>(null);
  const [dispAssigneeId, setDispAssigneeId] = useState('');
  const [dispDue, setDispDue] = useState('');

  const [batchOpen, setBatchOpen] = useState(false);
  const [batchChecked, setBatchChecked] = useState<Record<number, boolean>>({});
  const [batchFallbackAssignee, setBatchFallbackAssignee] = useState('');
  const [draftSort, setDraftSort] = useState<'default' | 'assignee' | 'due' | 'confidence'>('default');

  const drafts = useMemo(() => {
    const list = todos.filter((t) => t.dispatchStatus === 'DRAFT' && t.status !== 'CANCELLED');
    if (draftSort === 'default') return list;
    return [...list].sort((a, b) => {
      if (draftSort === 'assignee') {
        return (a.assigneeName || '待指派').localeCompare(b.assigneeName || '待指派', 'zh-CN');
      }
      if (draftSort === 'due') {
        return String(a.dueTime || '9999-12-31').localeCompare(String(b.dueTime || '9999-12-31'));
      }
      return Number(b.confidence ?? -1) - Number(a.confidence ?? -1);
    });
  }, [todos, draftSort]);
  const dispatched = useMemo(
    () => todos.filter((t) => t.dispatchStatus !== 'DRAFT'),
    [todos],
  );

  const canBatchConfirm =
    !!user && (user.role === 'ADMIN' || Number(meeting.organizerId) === Number(user.id));

  const invalidateAll = () => {
    queryClient.invalidateQueries({ queryKey: ['meeting', meeting.id] });
    queryClient.invalidateQueries({ queryKey: ['home'] });
  };

  const statusMutation = useMutation({
    mutationFn: ({ id, status }: { id: number; status: string }) =>
      todoApi.changeStatus(id, status, user!.id),
    onSuccess: () => {
      toast.success('待办状态已更新');
      invalidateAll();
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
          meetingId: meeting.id,
          minutesId: minutesId ?? undefined,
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
      invalidateAll();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const deleteMutation = useMutation({
    mutationFn: (id: number) => todoApi.delete(id, user!.id),
    onSuccess: () => {
      toast.success('草稿已删除');
      invalidateAll();
      queryClient.invalidateQueries({ queryKey: ['todos'] });
    },
    onError: (err: Error) => toast.error(err.message || '删除草稿失败'),
  });

  const dispatchMutation = useMutation({
    mutationFn: async () => {
      if (!user || !dispatchTarget) return;
      if (!dispAssigneeId) throw new Error('请选择负责人');
      const body = {
        assigneeId: Number(dispAssigneeId),
        dueTime: dispDue ? formatDateTimeForApi(dispDue) : null,
      };
      if (dispatchTarget.mode === 'reassign') {
        await todoApi.reassign(dispatchTarget.todo.id, body, user.id);
      } else {
        await todoApi.dispatch(dispatchTarget.todo.id, body, user.id);
      }
    },
    onSuccess: () => {
      toast.success(dispatchTarget?.mode === 'reassign' ? '已改派并通知新负责人' : '已确认派发并发送站内信');
      setDispatchTarget(null);
      invalidateAll();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const batchMutation = useMutation({
    mutationFn: async () => {
      if (!user) throw new Error('请先登录');
      const fallback = batchFallbackAssignee ? Number(batchFallbackAssignee) : null;
      const forms = drafts
        .filter((d) => {
          const aid = d.assigneeId ?? fallback;
          return aid && batchChecked[d.id] !== false;
        })
        .map((d) => ({
          id: d.id,
          assigneeId: (d.assigneeId ?? fallback)!,
          dueTime: d.dueTime || null,
        }));
      if (forms.length === 0) throw new Error('请至少选择一条已指派负责人的待办');
      return todoApi.dispatchBatch(forms, user.id);
    },
    onSuccess: (res) => {
      toast.success(`已批量派发 ${res.count} 条待办`);
      setBatchOpen(false);
      invalidateAll();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const openDispatchDialog = (todo: TodoVO, mode: 'dispatch' | 'reassign') => {
    setDispatchTarget({ todo, mode });
    setDispAssigneeId(mode === 'dispatch' && todo.assigneeId ? String(todo.assigneeId) : '');
    setDispDue(todo.dueTime ? toLocalDateTimeInput(todo.dueTime) : quickDueValue('tomorrow'));
  };

  const openBatchDialog = () => {
    const initial: Record<number, boolean> = {};
    drafts.forEach((d) => {
      initial[d.id] = !!d.assigneeId;
    });
    setBatchChecked(initial);
    setBatchFallbackAssignee('');
    setBatchOpen(true);
  };

  const canManageTodo = (t: TodoVO) =>
    !!user &&
    (user.role === 'ADMIN' ||
      Number(t.creatorId) === Number(user.id) ||
      Number(meeting.organizerId) === Number(user.id));

  const isAssignee = (t: TodoVO) =>
    !!user && t.assigneeId != null && Number(t.assigneeId) === Number(user.id);

  return (
    <section className="surface-card rounded-2xl overflow-hidden">
      <div className="px-5 py-4 border-b border-[var(--line)] flex items-center justify-between gap-2 flex-wrap">
        <div>
          <h2 className="text-[16px] font-semibold text-[var(--ink)]">
            关联待办 <span className="text-xs font-normal text-[var(--muted)]">（{todos.length}）</span>
          </h2>
          <p className="text-xs text-[var(--muted)] mt-0.5">
            AI 提炼结果先以草稿保存，确认派发后才通知负责人执行
          </p>
        </div>

        <Button
          size="sm"
          variant="default"
          onClick={() => {
            setNewContent('');
            setNewAssigneeId('');
            setNewDue(quickDueValue('tomorrow'));
            setCreateOpen(true);
          }}
        >
          <Plus className="h-3.5 w-3.5" />
          新增待办
        </Button>
      </div>

      <div className="p-5 space-y-5">
        {isLoading ? (
          <div className="space-y-2.5">
            {[1, 2, 3].map((i) => (
              <Skeleton key={i} className="h-14 w-full" />
            ))}
          </div>
        ) : (
          <>
            {/* 待确认草稿区块 */}
            {drafts.length > 0 && (
              <div className="rounded-2xl border border-[color-mix(in_srgb,var(--sys-amber)_34%,transparent)] bg-[var(--sys-amber-soft)] p-4 space-y-3">
                <div className="flex items-center justify-between gap-2 flex-wrap">
                  <div className="flex items-center gap-2">
                    <span className="text-[13.5px] font-semibold text-[var(--sys-amber)]">
                      待确认草稿（{drafts.length}）
                    </span>
                  </div>
                  <div className="flex items-center gap-2">
                    <Select
                      size="sm"
                      value={draftSort}
                      onValueChange={(v) => setDraftSort(v as typeof draftSort)}
                      ariaLabel="草稿排序方式"
                      className="w-[132px]"
                      options={[
                        { value: 'default', label: '默认顺序' },
                        { value: 'assignee', label: '按负责人' },
                        { value: 'due', label: '按截止日期' },
                        { value: 'confidence', label: '按置信度高到低' },
                      ]}
                    />
                    {canBatchConfirm && (
                      <Button size="sm" variant="primary" onClick={openBatchDialog}>
                        <Send className="h-3.5 w-3.5" />
                        全部按建议确认
                      </Button>
                    )}
                  </div>
                </div>

                <div className="space-y-2">
                  {drafts.map((t) => (
                    <div
                      key={t.id}
                      className="flex flex-col sm:flex-row sm:items-center justify-between gap-2.5 rounded-xl bg-[var(--surface)] border border-[var(--line)] px-3.5 py-2.5"
                    >
                      <div className="min-w-0 flex-1 space-y-1">
                        <div className="flex flex-wrap items-center gap-1.5">
                          <span className="text-[13.5px] font-medium text-[var(--ink)]">{t.content}</span>
                          {t.source === 'AI' ? (
                            <span className="inline-flex items-center gap-1 rounded-full bg-[var(--accent-soft)] px-2 py-0.5 text-[10.5px] font-medium text-[var(--accent)]">
                              <Sparkles className="h-2.5 w-2.5" />
                              AI 抽取
                            </span>
                          ) : (
                            <span className="inline-flex items-center rounded-full bg-[var(--surface-subtle)] border border-[var(--line)] px-2 py-0.5 text-[10.5px] text-[var(--muted)]">
                              手动创建
                            </span>
                          )}
                          {t.sourceFile && (
                            <span
                              title={`来源文件：${t.sourceFile}`}
                              className="inline-flex items-center gap-1 rounded-full bg-[var(--surface-subtle)] border border-[var(--line)] px-2 py-0.5 text-[10.5px] text-[var(--muted)] max-w-[200px]"
                            >
                              <FileText className="h-2.5 w-2.5 shrink-0" />
                              <span className="truncate">{t.sourceFile}</span>
                            </span>
                          )}
                        </div>
                        <div className="text-xs text-[var(--muted)] flex flex-wrap items-center gap-2">
                          <span>建议负责人：{t.assigneeName || '待指派'}</span>
                          <span>·</span>
                          <span>截止：{formatDateTime(t.dueTime)}</span>
                          {t.confidence != null && (
                            <>
                              <span>·</span>
                              <span>置信度：{Math.round(Number(t.confidence) * 100)}%</span>
                            </>
                          )}
                        </div>
                        {t.sourceQuote && (
                          <div
                            title={t.sourceQuote}
                            className="rounded-lg bg-[var(--surface-subtle)] border border-[var(--line)] px-2.5 py-1 text-[11.5px] text-[var(--muted)] line-clamp-2"
                          >
                            原文依据：“{t.sourceQuote}”
                          </div>
                        )}
                      </div>
                      {canManageTodo(t) && (
                        <div className="flex items-center gap-1.5 shrink-0">
                          <Button
                            size="sm"
                            variant="subtle"
                            onClick={() => openDispatchDialog(t, 'dispatch')}
                          >
                            <UserCheck className="h-3.5 w-3.5" />
                            确认派发
                          </Button>
                          <Button
                            size="sm"
                            variant="ghost"
                            disabled={deleteMutation.isPending}
                            onClick={() => deleteMutation.mutate(t.id)}
                            title="删除草稿"
                            className="text-[var(--sys-red)] hover:bg-[var(--sys-red-soft)]"
                          >
                            <Trash2 className="h-3.5 w-3.5" />
                            删除
                          </Button>
                        </div>
                      )}
                    </div>
                  ))}
                </div>
              </div>
            )}

            {/* 已派发待办 */}
            {dispatched.length === 0 && drafts.length === 0 ? (
              <div className="py-8 text-center text-xs text-[var(--muted)]">
                当前会议暂无待办任务，可由 AI 整理生成或点击右上角手动添加。
              </div>
            ) : (
              dispatched.length > 0 && (
                <div className="space-y-2">
                  {dispatched.map((t) => {
                    const st = TODO_STATUS_META[t.status] ?? {
                      label: t.status,
                      tone: 'gray' as const,
                    };
                    const active = !['DONE', 'CANCELLED'].includes(t.status);
                    return (
                      <div
                        key={t.id}
                        className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] px-3.5 py-3"
                      >
                        <div className="min-w-0 flex-1">
                          <div className="flex items-center gap-2 flex-wrap">
                            {t.priority === 'HIGH' && <Badge tone="red">高优先级</Badge>}
                            <span className="text-[13.5px] font-medium text-[var(--ink)]">
                              {t.content}
                            </span>
                          </div>
                          <div className="mt-1 text-xs text-[var(--muted)] flex flex-wrap items-center gap-2">
                            <span>负责人：{t.assigneeName || '待指派'}</span>
                            <span>·</span>
                            <span>截止：{formatDateTime(t.dueTime)}</span>
                          </div>
                        </div>

                        <div className="flex items-center gap-1.5 shrink-0 flex-wrap">
                          <Badge tone={st.tone}>{st.label}</Badge>
                          {isAssignee(t) && t.status === 'PENDING' && (
                            <Button
                              size="sm"
                              variant="default"
                              disabled={statusMutation.isPending}
                              onClick={() => statusMutation.mutate({ id: t.id, status: 'ACCEPTED' })}
                            >
                              接单
                            </Button>
                          )}
                          {isAssignee(t) && t.status === 'ACCEPTED' && (
                            <Button
                              size="sm"
                              variant="default"
                              disabled={statusMutation.isPending}
                              onClick={() => statusMutation.mutate({ id: t.id, status: 'DOING' })}
                            >
                              开始
                            </Button>
                          )}
                          {isAssignee(t) && (t.status === 'DOING' || t.status === 'OVERDUE') && (
                            <Button
                              size="sm"
                              variant="primary"
                              disabled={statusMutation.isPending}
                              onClick={() => statusMutation.mutate({ id: t.id, status: 'DONE' })}
                            >
                              <CheckCircle2 className="h-3.5 w-3.5" />
                              完成
                            </Button>
                          )}
                          {canManageTodo(t) && active && (
                            <Button
                              size="sm"
                              variant="ghost"
                              onClick={() => openDispatchDialog(t, 'reassign')}
                            >
                              改派
                            </Button>
                          )}
                        </div>
                      </div>
                    );
                  })}
                </div>
              )
            )}
          </>
        )}
      </div>

      {/* 新增待办弹窗 */}
      <Dialog open={createOpen} onOpenChange={setCreateOpen}>
        <DialogContent className="w-[min(480px,94vw)]">
          <DialogHeader>
            <DialogTitle>新增会议待办</DialogTitle>
            <DialogDescription>选择负责人后将立即派发并发送站内信；留空则暂存为待指派草稿。</DialogDescription>
          </DialogHeader>
          <div className="space-y-3.5">
            <div className="space-y-1.5">
              <label className="text-xs font-medium text-[var(--ink-2)]">待办内容</label>
              <Input
                value={newContent}
                onChange={(e) => setNewContent(e.target.value)}
                placeholder="例如：本周五前完成接口联调验证"
                maxLength={500}
                autoFocus
              />
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div className="space-y-1.5">
                <label className="text-xs font-medium text-[var(--ink-2)]">负责人</label>
                <Select
                  value={newAssigneeId}
                  onValueChange={setNewAssigneeId}
                  ariaLabel="负责人"
                  placeholder="暂不指派（存为草稿）"
                  options={[
                    { value: '', label: '暂不指派（存为草稿）' },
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
              {createMutation.isPending ? '提交中…' : newAssigneeId ? '创建并派发' : '保存草稿'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 单条派发 / 改派弹窗 */}
      <Dialog open={!!dispatchTarget} onOpenChange={(o) => !o && setDispatchTarget(null)}>
        <DialogContent className="w-[min(460px,94vw)]">
          <DialogHeader>
            <DialogTitle>{dispatchTarget?.mode === 'reassign' ? '改派待办' : '确认派发待办'}</DialogTitle>
            <DialogDescription>{dispatchTarget?.todo.content}</DialogDescription>
          </DialogHeader>
          <div className="space-y-3.5">
            <div className="space-y-1.5">
              <label className="text-xs font-medium text-[var(--ink-2)]">负责人</label>
              <Select
                value={dispAssigneeId}
                onValueChange={setDispAssigneeId}
                ariaLabel="负责人"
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
            </div>
            <div className="space-y-1.5">
              <label className="text-xs font-medium text-[var(--ink-2)]">截止时间</label>
              <Input type="datetime-local" value={dispDue} onChange={(e) => setDispDue(e.target.value)} />
              <div className="flex flex-wrap gap-1.5 pt-1">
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
                    onClick={() => setDispDue(quickDueValue(k))}
                    className="rounded-full border border-[var(--line)] bg-[var(--surface-subtle)] px-2.5 py-1 text-[11px] text-[var(--ink-2)] hover:border-[var(--accent)] hover:text-[var(--accent)] cursor-pointer"
                  >
                    {label}
                  </button>
                ))}
              </div>
            </div>
          </div>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setDispatchTarget(null)}>
              取消
            </Button>
            <Button
              variant="primary"
              disabled={dispatchMutation.isPending}
              onClick={() => dispatchMutation.mutate()}
            >
              {dispatchMutation.isPending ? '提交中…' : '确认并通知'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 批量确认派发弹窗 */}
      <Dialog open={batchOpen} onOpenChange={setBatchOpen}>
        <DialogContent className="w-[min(560px,94vw)]">
          <DialogHeader>
            <DialogTitle>批量确认派发助理待办</DialogTitle>
            <DialogDescription>勾选确认后将一次性派发并给负责人发送站内信</DialogDescription>
          </DialogHeader>
          <div className="space-y-3.5">
            <div className="space-y-1.5">
              <label className="text-xs font-medium text-[var(--ink-2)]">未指派条目统一指派给（可选）</label>
              <Select
                value={batchFallbackAssignee}
                onValueChange={(val) => {
                  setBatchFallbackAssignee(val);
                  setBatchChecked((prev) => {
                    const next = { ...prev };
                    drafts.forEach((d) => {
                      if (!d.assigneeId) next[d.id] = !!val;
                    });
                    return next;
                  });
                }}
                ariaLabel="未指派条目统一指派给"
                placeholder="不统一指派"
                options={[
                  { value: '', label: '不统一指派' },
                  ...users.map((u) => ({
                    value: String(u.id),
                    label: u.name,
                    badge: u.deptName || undefined,
                  })),
                ]}
              />
            </div>

            <div className="space-y-1.5 max-h-60 overflow-y-auto">
              {drafts.map((d) => {
                const usable = !!(d.assigneeId || batchFallbackAssignee);
                return (
                  <label
                    key={d.id}
                    className={cn(
                      'flex items-center gap-2.5 rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] px-3 py-2 text-xs',
                      !usable && 'opacity-55',
                    )}
                  >
                    <input
                      type="checkbox"
                      disabled={!usable}
                      checked={usable && batchChecked[d.id] !== false}
                      onChange={(e) =>
                        setBatchChecked((prev) => ({ ...prev, [d.id]: e.target.checked }))
                      }
                      className="h-3.5 w-3.5 accent-[var(--accent)]"
                    />
                    <span className="flex-1 truncate font-medium text-[var(--ink)]">{d.content}</span>
                    <span className="text-[var(--muted)] shrink-0">
                      {d.assigneeName || (batchFallbackAssignee ? '已统一指派' : '待指派')}
                    </span>
                  </label>
                );
              })}
            </div>
          </div>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setBatchOpen(false)}>
              取消
            </Button>
            <Button
              variant="primary"
              disabled={batchMutation.isPending}
              onClick={() => batchMutation.mutate()}
            >
              {batchMutation.isPending ? '派发中…' : '确认批量派发'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </section>
  );
}
