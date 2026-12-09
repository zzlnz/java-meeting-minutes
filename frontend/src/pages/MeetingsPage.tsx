import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { Pencil, Plus, Search, Trash2, X } from 'lucide-react';
import { meetingApi } from '@/lib/api';
import { cn, meetingTimeRange } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import { MEETING_STATUS_META, type MeetingVO } from '@/types/api';
import { DeleteMeetingDialog } from '@/components/meetings/DeleteMeetingDialog';
import { MeetingFormModal } from '@/components/meetings/MeetingFormModal';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Skeleton } from '@/components/ui/skeleton';

const STATUS_FILTERS = [
  { value: '', label: '全部' },
  { value: 'DRAFT', label: '草稿' },
  { value: 'ONGOING', label: '进行中' },
  { value: 'FINISHED', label: '已结束' },
  { value: 'MINUTES_PENDING', label: '待纪要' },
  { value: 'PUBLISHED', label: '已发布' },
  { value: 'CANCELLED', label: '已取消' },
] as const;

export function MeetingsPage({ onNewMeeting }: { onNewMeeting: () => void }) {
  const user = useAuthStore((s) => s.user);
  const navigate = useNavigate();

  const [statusFilter, setStatusFilter] = useState('');
  const [keywordInput, setKeywordInput] = useState('');
  const [debouncedKeyword, setDebouncedKeyword] = useState('');
  const [editingMeeting, setEditingMeeting] = useState<MeetingVO | null>(null);
  const [deletingMeeting, setDeletingMeeting] = useState<MeetingVO | null>(null);

  useEffect(() => {
    const trimmed = keywordInput.trim();
    if (trimmed === debouncedKeyword) return;
    const timer = window.setTimeout(() => {
      setDebouncedKeyword(trimmed);
    }, 260);
    return () => window.clearTimeout(timer);
  }, [keywordInput, debouncedKeyword]);

  const { data, isLoading, isFetching } = useQuery({
    queryKey: ['meetings', 'list', statusFilter, debouncedKeyword],
    queryFn: () =>
      meetingApi.page({
        page: 1,
        size: 50,
        status: statusFilter || undefined,
        keyword: debouncedKeyword || undefined,
      }),
    enabled: !!user,
  });

  if (!user) return null;

  const canManage = (m: MeetingVO) =>
    user.role === 'ADMIN' || Number(m.organizerId) === Number(user.id);
  const canEdit = (m: MeetingVO) => canManage(m) && m.status !== 'PUBLISHED';

  const records = data?.records ?? [];
  const total = data?.total ?? 0;

  return (
    <div className="space-y-5">
      {/* 页头 */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4">
        <div>
          <div className="flex items-center gap-2.5">
            <h1 className="text-[26px] font-semibold tracking-tight text-[var(--ink)]">会议管理</h1>
            <span className="rounded-full border border-[var(--line)] bg-[var(--surface)] px-2.5 py-0.5 text-xs font-medium text-[var(--muted)]">
              共 {total} 场
            </span>
          </div>
          <p className="mt-1 text-[13.5px] text-[var(--muted)]">
            点击任意一行进入双栏会议详情，或直接编辑与管理会议生命周期
          </p>
        </div>

        <Button variant="primary" onClick={onNewMeeting}>
          <Plus className="h-4 w-4" />
          新建会议
        </Button>
      </div>

      {/* Liquid Glass 筛选条 */}
      <div className="rounded-2xl glass-panel p-3 flex flex-col lg:flex-row lg:items-center justify-between gap-3">
        <div className="flex items-center gap-1.5 flex-wrap">
          {STATUS_FILTERS.map((item) => {
            const active = statusFilter === item.value;
            return (
              <button
                key={item.value || 'ALL'}
                type="button"
                onClick={() => setStatusFilter(item.value)}
                className={cn(
                  'h-8 rounded-full px-3.5 text-xs font-medium transition-all cursor-pointer',
                  active
                    ? 'bg-[var(--accent)] text-white shadow-[0_2px_10px_-2px_rgba(0,113,227,0.42)]'
                    : 'text-[var(--ink-2)] hover:bg-[var(--surface-hover)] hover:text-[var(--ink)]',
                )}
              >
                {item.label}
              </button>
            );
          })}
        </div>

        <div className="relative w-full lg:w-72 shrink-0">
          <Search className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 h-3.5 w-3.5 text-[var(--muted)]" />
          <input
            value={keywordInput}
            onChange={(e) => setKeywordInput(e.target.value)}
            placeholder="搜索会议标题…"
            className="h-9 w-full rounded-full border border-[var(--line-strong)] bg-[var(--surface)] pl-8.5 pr-8 text-[13px] text-[var(--ink)] placeholder:text-[var(--muted-2)] focus:border-[var(--accent)] focus:outline-none"
          />
          {keywordInput && (
            <button
              type="button"
              aria-label="清空搜索"
              onClick={() => setKeywordInput('')}
              className="absolute right-2.5 top-1/2 -translate-y-1/2 text-[var(--muted)] hover:text-[var(--ink)] cursor-pointer"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          )}
        </div>
      </div>

      {/* 高对比阅读表面表格 */}
      <div className="surface-card rounded-2xl overflow-hidden">
        {isLoading ? (
          <div className="p-5 space-y-3">
            {[1, 2, 3, 4, 5].map((i) => (
              <Skeleton key={i} className="h-13 w-full" />
            ))}
          </div>
        ) : records.length === 0 ? (
          <div className="py-14 px-6 text-center">
            <div className="text-sm font-medium text-[var(--ink-2)]">没有符合条件的会议</div>
            <p className="mt-1 text-xs text-[var(--muted)]">
              尝试切换状态筛选条件、清空搜索关键词，或点击右上角新建一场会议。
            </p>
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left border-collapse">
              <thead>
                <tr className="border-b border-[var(--line)] bg-[var(--surface-subtle)] text-[11.5px] font-semibold text-[var(--muted)]">
                  <th className="py-3 pl-5 pr-3">会议</th>
                  <th className="py-3 px-3">发起人</th>
                  <th className="py-3 px-3">参会人</th>
                  <th className="py-3 px-3">状态</th>
                  <th className="py-3 px-3">转写</th>
                  <th className="py-3 pl-3 pr-5 text-right">操作</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--line)]">
                {records.map((m) => {
                  const meta = MEETING_STATUS_META[m.status] ?? {
                    label: m.status,
                    tone: 'gray' as const,
                  };
                  const names = m.participantNames ?? [];
                  const shownNames = names.slice(0, 3).join('、');
                  const extraNames = names.length > 3 ? ` +${names.length - 3}` : '';
                  return (
                    <tr
                      key={m.id}
                      onClick={() => navigate(`/meeting/${m.id}`)}
                      className={cn(
                        'hover:bg-[var(--surface-hover)] transition-colors cursor-pointer',
                        isFetching && 'opacity-80',
                      )}
                    >
                      <td className="py-3.5 pl-5 pr-3 min-w-[240px]">
                        <div className="text-[13.5px] font-semibold text-[var(--ink)]">
                          {m.title}
                        </div>
                        <div className="text-xs text-[var(--muted)] mt-0.5">
                          {m.deptName || '不限部门'} · {meetingTimeRange(m.startTime, m.endTime)}
                        </div>
                      </td>
                      <td className="py-3.5 px-3 text-[13px] text-[var(--ink-2)] whitespace-nowrap">
                        {m.organizerName || '—'}
                      </td>
                      <td className="py-3.5 px-3 text-[12.5px] text-[var(--muted)] max-w-[200px] truncate">
                        {names.length ? `${shownNames}${extraNames}` : '—'}
                      </td>
                      <td className="py-3.5 px-3 whitespace-nowrap">
                        <Badge tone={meta.tone}>{meta.label}</Badge>
                      </td>
                      <td className="py-3.5 px-3 whitespace-nowrap">
                        {m.hasTranscript ? (
                          <span
                            title={m.transcriptModel ? `转写模型：${m.transcriptModel}` : '已有转写文本'}
                            className="inline-flex items-center rounded-full border border-[var(--line)] bg-[var(--surface-subtle)] px-2.5 py-0.5 text-[11.5px] font-medium text-[var(--ink-2)]"
                          >
                            已转写
                          </span>
                        ) : (
                          <span className="inline-flex items-center rounded-full px-2 py-0.5 text-[11.5px] text-[var(--muted-2)]">
                            无转写
                          </span>
                        )}
                      </td>
                      <td
                        className="py-3.5 pl-3 pr-5 text-right whitespace-nowrap"
                        onClick={(e) => e.stopPropagation()}
                      >
                        {canManage(m) ? (
                          <div className="inline-flex items-center gap-1.5">
                            {canEdit(m) && (
                              <Button
                                size="sm"
                                variant="ghost"
                                onClick={() => setEditingMeeting(m)}
                                title="编辑会议信息"
                              >
                                <Pencil className="h-3.5 w-3.5" />
                                编辑
                              </Button>
                            )}
                            <Button
                              size="sm"
                              variant="danger"
                              onClick={() => setDeletingMeeting(m)}
                              title="删除会议"
                            >
                              <Trash2 className="h-3.5 w-3.5" />
                              删除
                            </Button>
                          </div>
                        ) : (
                          <span className="text-xs text-[var(--muted-2)]">—</span>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <MeetingFormModal
        open={!!editingMeeting}
        onOpenChange={(open) => !open && setEditingMeeting(null)}
        meeting={editingMeeting}
      />

      <DeleteMeetingDialog
        meeting={deletingMeeting}
        onOpenChange={(open) => !open && setDeletingMeeting(null)}
      />
    </div>
  );
}
