import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  ArrowRight,
  Bell,
  Calendar,
  CalendarDays,
  CheckSquare,
  FileAudio,
  FileText,
  LayoutGrid,
  Moon,
  Plus,
  Search,
  SlidersHorizontal,
  Sun,
  Users,
} from 'lucide-react';
import { meetingApi, searchApi } from '@/lib/api';
import { meetingTimeRange } from '@/lib/utils';
import { useUiStore } from '@/stores/useUiStore';
import { MEETING_STATUS_META } from '@/types/api';
import { Badge } from '@/components/ui/badge';
import { Dialog, DialogContent, DialogTitle } from '@/components/ui/dialog';

export function CommandPalette({
  onNewMeeting,
  onOpenAiSettings,
}: {
  onNewMeeting: () => void;
  onOpenAiSettings: () => void;
}) {
  const { commandOpen, setCommandOpen, theme, toggleTheme } = useUiStore();
  const [keyword, setKeyword] = useState('');
  const [debouncedKw, setDebouncedKw] = useState('');
  const navigate = useNavigate();

  useEffect(() => {
    if (!commandOpen) {
      setKeyword('');
      setDebouncedKw('');
      return;
    }
    const timer = window.setTimeout(() => setDebouncedKw(keyword.trim()), 200);
    return () => window.clearTimeout(timer);
  }, [commandOpen, keyword]);

  const { data: recentMeetingsPage } = useQuery({
    queryKey: ['meetings', 'command', 'recent'],
    queryFn: () => meetingApi.page({ page: 1, size: 6 }),
    enabled: commandOpen && !debouncedKw,
  });

  const { data: globalSearch, isFetching } = useQuery({
    queryKey: ['search', 'command', debouncedKw],
    queryFn: () => searchApi.search(debouncedKw, 5),
    enabled: commandOpen && !!debouncedKw,
  });

  const go = (path: string) => {
    setCommandOpen(false);
    navigate(path);
  };

  const quickNav = [
    { label: '工作台', icon: LayoutGrid, action: () => go('/home') },
    { label: '会议管理', icon: CalendarDays, action: () => go('/meetings') },
    { label: '待办中心', icon: CheckSquare, action: () => go('/todos') },
    { label: '待办日历', icon: Calendar, action: () => go('/calendar') },
    { label: '组织架构', icon: Users, action: () => go('/org') },
    { label: '消息中心', icon: Bell, action: () => go('/notify') },
  ];

  const recentMeetings = recentMeetingsPage?.records ?? [];
  const hasSearchHits =
    !!globalSearch &&
    (globalSearch.meetings.length > 0 ||
      globalSearch.minutes.length > 0 ||
      globalSearch.todos.length > 0 ||
      globalSearch.files.length > 0);

  return (
    <Dialog open={commandOpen} onOpenChange={setCommandOpen}>
      <DialogContent showClose={false} className="p-0 overflow-hidden w-[min(640px,92vw)]">
        <DialogTitle className="sr-only">全局搜索与快捷指令</DialogTitle>
        <div className="flex items-center gap-3 px-4 py-3.5 border-b border-[var(--line)]">
          <Search className="h-4.5 w-4.5 text-[var(--muted)] shrink-0" />
          <input
            autoFocus
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            placeholder="跨会议检索标题、纪要摘要、待办内容、转写全文…"
            className="w-full bg-transparent text-[14.5px] text-[var(--ink)] placeholder:text-[var(--muted-2)] focus:outline-none"
          />
          <kbd className="rounded-md border border-[var(--line-strong)] px-1.5 py-0.5 text-[10.5px] text-[var(--muted)] shrink-0">
            ESC
          </kbd>
        </div>

        <div className="max-h-[440px] overflow-y-auto p-3 space-y-4">
          {/* 快捷动作 */}
          <div>
            <div className="px-2 pb-1.5 text-[11px] font-semibold text-[var(--muted)] uppercase tracking-wider">
              快捷指令
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-1.5">
              <button
                type="button"
                onClick={() => {
                  setCommandOpen(false);
                  onNewMeeting();
                }}
                className="flex items-center gap-2 rounded-xl px-3 py-2 text-left text-[13px] font-medium text-[var(--ink)] hover:bg-[var(--accent-soft)] hover:text-[var(--accent)] transition-colors cursor-pointer"
              >
                <Plus className="h-4 w-4 text-[var(--accent)]" />
                <span>新建会议</span>
              </button>
              <button
                type="button"
                onClick={() => {
                  setCommandOpen(false);
                  onOpenAiSettings();
                }}
                className="flex items-center gap-2 rounded-xl px-3 py-2 text-left text-[13px] font-medium text-[var(--ink)] hover:bg-[var(--surface-hover)] transition-colors cursor-pointer"
              >
                <SlidersHorizontal className="h-4 w-4 text-[var(--accent)]" />
                <span>AI 引擎设置</span>
              </button>
              <button
                type="button"
                onClick={() => {
                  toggleTheme();
                  setCommandOpen(false);
                }}
                className="flex items-center gap-2 rounded-xl px-3 py-2 text-left text-[13px] font-medium text-[var(--ink)] hover:bg-[var(--surface-hover)] transition-colors cursor-pointer"
              >
                {theme === 'dark' ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
                <span>{theme === 'dark' ? '浅色模式' : '深色模式'}</span>
              </button>
            </div>
          </div>

          {/* 跨模块检索或最近会议 */}
          {debouncedKw ? (
            isFetching && !globalSearch ? (
              <div className="px-3 py-4 text-xs text-[var(--muted)]">正在跨模块检索…</div>
            ) : !hasSearchHits ? (
              <div className="px-3 py-4 text-xs text-[var(--muted)]">
                没有匹配「{debouncedKw}」的会议、纪要、待办或转写内容
              </div>
            ) : (
              <div className="space-y-3">
                {globalSearch!.meetings.length > 0 && (
                  <div className="space-y-1">
                    <div className="px-2 text-[11px] font-semibold text-[var(--muted)]">会议</div>
                    {globalSearch!.meetings.map((m) => {
                      const meta = MEETING_STATUS_META[m.status] ?? {
                        label: m.status,
                        tone: 'gray' as const,
                      };
                      return (
                        <button
                          key={`m-${m.id}`}
                          type="button"
                          onClick={() => go(`/meeting/${m.meetingId}`)}
                          className="w-full flex items-center justify-between gap-3 rounded-xl px-3 py-2 text-left hover:bg-[var(--surface-hover)] cursor-pointer"
                        >
                          <div className="flex items-center gap-2.5 min-w-0">
                            <CalendarDays className="h-4 w-4 text-[var(--accent)] shrink-0" />
                            <span className="text-[13px] font-medium text-[var(--ink)] truncate">
                              {m.title}
                            </span>
                          </div>
                          <Badge tone={meta.tone}>{meta.label}</Badge>
                        </button>
                      );
                    })}
                  </div>
                )}

                {globalSearch!.minutes.length > 0 && (
                  <div className="space-y-1">
                    <div className="px-2 text-[11px] font-semibold text-[var(--muted)]">纪要内容</div>
                    {globalSearch!.minutes.map((mm) => (
                      <button
                        key={`mm-${mm.id}`}
                        type="button"
                        onClick={() => go(`/meeting/${mm.meetingId}`)}
                        className="w-full flex items-start gap-2.5 rounded-xl px-3 py-2 text-left hover:bg-[var(--surface-hover)] cursor-pointer"
                      >
                        <FileText className="h-4 w-4 text-[var(--sys-purple)] mt-0.5 shrink-0" />
                        <div className="min-w-0">
                          <div className="text-[13px] font-medium text-[var(--ink)] truncate">
                            {mm.title}
                          </div>
                          <div className="text-xs text-[var(--muted)] line-clamp-1">{mm.snippet}</div>
                        </div>
                      </button>
                    ))}
                  </div>
                )}

                {globalSearch!.todos.length > 0 && (
                  <div className="space-y-1">
                    <div className="px-2 text-[11px] font-semibold text-[var(--muted)]">待办事项</div>
                    {globalSearch!.todos.map((t) => (
                      <button
                        key={`t-${t.id}`}
                        type="button"
                        onClick={() => go(t.meetingId ? `/meeting/${t.meetingId}` : '/todos')}
                        className="w-full flex items-start gap-2.5 rounded-xl px-3 py-2 text-left hover:bg-[var(--surface-hover)] cursor-pointer"
                      >
                        <CheckSquare className="h-4 w-4 text-[var(--sys-green)] mt-0.5 shrink-0" />
                        <div className="min-w-0">
                          <div className="text-[13px] font-medium text-[var(--ink)] truncate">
                            {t.snippet}
                          </div>
                          {t.title && (
                            <div className="text-xs text-[var(--muted)] truncate">
                              来自会议：{t.title}
                            </div>
                          )}
                        </div>
                      </button>
                    ))}
                  </div>
                )}

                {globalSearch!.files.length > 0 && (
                  <div className="space-y-1">
                    <div className="px-2 text-[11px] font-semibold text-[var(--muted)]">转写 / 文件正文</div>
                    {globalSearch!.files.map((f) => (
                      <button
                        key={`f-${f.id}`}
                        type="button"
                        onClick={() => go(`/meeting/${f.meetingId}`)}
                        className="w-full flex items-start gap-2.5 rounded-xl px-3 py-2 text-left hover:bg-[var(--surface-hover)] cursor-pointer"
                      >
                        <FileAudio className="h-4 w-4 text-[var(--sys-amber)] mt-0.5 shrink-0" />
                        <div className="min-w-0">
                          <div className="text-[13px] font-medium text-[var(--ink)] truncate">
                            {f.title} · {f.meetingTitle}
                          </div>
                          <div className="text-xs text-[var(--muted)] line-clamp-1">{f.snippet}</div>
                        </div>
                      </button>
                    ))}
                  </div>
                )}
              </div>
            )
          ) : (
            <div>
              <div className="px-2 pb-1.5 text-[11px] font-semibold text-[var(--muted)] uppercase tracking-wider">
                最近会议
              </div>
              {recentMeetings.length === 0 ? (
                <div className="px-3 py-3 text-xs text-[var(--muted)]">暂无会议记录</div>
              ) : (
                <div className="space-y-1">
                  {recentMeetings.map((m) => {
                    const meta = MEETING_STATUS_META[m.status] ?? {
                      label: m.status,
                      tone: 'gray' as const,
                    };
                    return (
                      <button
                        key={m.id}
                        type="button"
                        onClick={() => go(`/meeting/${m.id}`)}
                        className="w-full flex items-center justify-between gap-3 rounded-xl px-3 py-2 text-left hover:bg-[var(--surface-hover)] transition-colors cursor-pointer group"
                      >
                        <div className="min-w-0">
                          <div className="text-[13.5px] font-medium text-[var(--ink)] truncate">
                            {m.title}
                          </div>
                          <div className="text-[11.5px] text-[var(--muted)] truncate">
                            {m.deptName || '未分部门'} · {meetingTimeRange(m.startTime, m.endTime)}
                          </div>
                        </div>
                        <div className="flex items-center gap-2 shrink-0">
                          <Badge tone={meta.tone}>{meta.label}</Badge>
                          <ArrowRight className="h-3.5 w-3.5 text-[var(--muted-2)] opacity-0 group-hover:opacity-100 transition-opacity" />
                        </div>
                      </button>
                    );
                  })}
                </div>
              )}
            </div>
          )}

          {/* 页面跳转 */}
          <div>
            <div className="px-2 pb-1.5 text-[11px] font-semibold text-[var(--muted)] uppercase tracking-wider">
              页面导航
            </div>
            <div className="flex flex-wrap gap-1.5 px-1">
              {quickNav.map(({ label, icon: Icon, action }) => (
                <button
                  key={label}
                  type="button"
                  onClick={action}
                  className="inline-flex items-center gap-1.5 rounded-full border border-[var(--line)] bg-[var(--surface-subtle)] px-3 py-1.5 text-xs font-medium text-[var(--ink-2)] hover:border-[var(--accent)] hover:text-[var(--accent)] transition-colors cursor-pointer"
                >
                  <Icon className="h-3.5 w-3.5" />
                  {label}
                </button>
              ))}
            </div>
          </div>
        </div>
      </DialogContent>
    </Dialog>
  );
}
