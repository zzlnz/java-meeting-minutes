import { useEffect, useState } from 'react';
import { NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  Bell,
  Calendar,
  CalendarDays,
  CheckSquare,
  LayoutGrid,
  LogOut,
  Moon,
  PanelLeftClose,
  PanelLeftOpen,
  Search,
  Sparkles,
  Sun,
  Users,
} from 'lucide-react';
import { aiApi, notifyApi } from '@/lib/api';
import { cn } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import { useUiStore } from '@/stores/useUiStore';
import { ROLE_LABELS } from '@/types/api';
import { RecordingBar } from '@/components/global/RecordingBar';
import { TaskDock } from '@/components/global/TaskDock';
import { AiSettingsModal } from '@/components/settings/AiSettingsModal';
import { useTaskStore } from '@/stores/useTaskStore';
import { CommandPalette } from './CommandPalette';
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip';

const NAV_ITEMS = [
  { to: '/home', label: '工作台', icon: LayoutGrid },
  { to: '/meetings', label: '会议管理', icon: CalendarDays },
  { to: '/todos', label: '待办中心', icon: CheckSquare },
  { to: '/calendar', label: '日历', icon: Calendar },
  { to: '/org', label: '组织架构', icon: Users },
  { to: '/notify', label: '消息中心', icon: Bell },
] as const;

export function AppShell({ onNewMeeting }: { onNewMeeting: () => void }) {
  const user = useAuthStore((s) => s.user);
  const logout = useAuthStore((s) => s.logout);
  const { theme, toggleTheme, sidebarCollapsed, toggleSidebar, setCommandOpen } = useUiStore();
  const hydrateRunning = useTaskStore((s) => s.hydrateRunning);
  const navigate = useNavigate();
  const location = useLocation();
  const [mobileOpen, setMobileOpen] = useState(false);
  const [aiSettingsOpen, setAiSettingsOpen] = useState(false);

  useEffect(() => {
    if (user?.id) {
      void hydrateRunning();
    }
  }, [user?.id, hydrateRunning]);

  const { data: aiStatus } = useQuery({
    queryKey: ['ai', 'status'],
    queryFn: aiApi.status,
    staleTime: 30_000,
  });

  const { data: unreadData } = useQuery({
    queryKey: ['notify', 'unread', user?.id],
    queryFn: () => notifyApi.unreadCount(user!.id),
    enabled: !!user?.id,
    refetchInterval: 30_000,
  });

  const unreadCount = Number(unreadData?.count ?? unreadData?.unread ?? 0);

  useEffect(() => {
    document.title = '会议智记 · 工作台';
  }, []);

  useEffect(() => {
    setMobileOpen(false);
  }, [location.pathname]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setCommandOpen(true);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [setCommandOpen]);

  if (!user) return null;

  const aiLabel = !aiStatus
    ? 'AI 检测中'
    : !aiStatus.enabled
      ? 'AI 已停用'
      : aiStatus.cloud
        ? `云端 · ${aiStatus.model || 'API'}`
        : `本地 · ${aiStatus.model || 'Ollama'}`;

  const handleLogout = () => {
    logout();
    navigate('/login', { replace: true });
  };

  return (
    <div className="min-h-screen flex">
      {/* 移动端侧栏遮罩 */}
      {mobileOpen && (
        <div
          className="fixed inset-0 z-40 bg-black/25 backdrop-blur-xs lg:hidden"
          onClick={() => setMobileOpen(false)}
        />
      )}

      {/* 悬浮式 Liquid Glass 左侧栏 */}
      <aside
        className={cn(
          'fixed left-3 top-3 bottom-3 z-40 flex flex-col overflow-hidden rounded-[22px] glass-panel transition-[width,padding,transform] duration-200 ease-out',
          sidebarCollapsed ? 'w-[72px] px-2.5 py-3.5' : 'w-[232px] p-3.5',
          mobileOpen ? 'translate-x-0' : '-translate-x-[120%] lg:translate-x-0',
        )}
      >
        {/* 品牌头 & 折叠按钮 */}
        <div
          className={cn(
            'flex items-center mb-3.5 shrink-0',
            sidebarCollapsed ? 'flex-col gap-2.5' : 'justify-between gap-2 px-1',
          )}
        >
          <div className="flex items-center gap-2.5 min-w-0">
            <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-[var(--accent)] shadow-[0_4px_12px_rgba(0,113,227,0.28)]">
              <img src="/brand.svg" alt="会议智记" className="h-5 w-5" />
            </div>
            {!sidebarCollapsed && (
              <div className="min-w-0 whitespace-nowrap">
                <div className="text-[14.5px] font-semibold tracking-tight text-[var(--ink)] truncate">
                  会议智记
                </div>
                <div className="text-[10px] font-medium tracking-[0.08em] text-[var(--muted)] uppercase">
                  Liquid Workspace
                </div>
              </div>
            )}
          </div>
          <Tooltip>
            <TooltipTrigger asChild>
              <button
                type="button"
                onClick={toggleSidebar}
                aria-label={sidebarCollapsed ? '展开侧边栏' : '折叠侧边栏'}
                className="inline-flex h-7.5 w-7.5 shrink-0 items-center justify-center rounded-full text-[var(--muted)] hover:bg-[var(--surface-hover)] hover:text-[var(--ink)] transition-colors cursor-pointer"
              >
                {sidebarCollapsed ? (
                  <PanelLeftOpen className="h-4 w-4" />
                ) : (
                  <PanelLeftClose className="h-4 w-4" />
                )}
              </button>
            </TooltipTrigger>
            <TooltipContent side="right">
              {sidebarCollapsed ? '展开侧边栏' : '折叠侧边栏'}
            </TooltipContent>
          </Tooltip>
        </div>

        {/* 用户轻卡 */}
        <div
          className={cn(
            'mb-3 rounded-2xl border border-[var(--line)] bg-[var(--glass-bg-subtle)] transition-all',
            sidebarCollapsed ? 'p-1.5 flex justify-center' : 'px-3 py-2.5 flex items-center gap-2.5',
          )}
        >
          <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-[var(--accent-soft)] text-[13px] font-semibold text-[var(--accent)]">
            {user.name.slice(0, 1)}
          </div>
          {!sidebarCollapsed && (
            <div className="min-w-0 flex-1">
              <div className="text-[13px] font-semibold text-[var(--ink)] truncate">{user.name}</div>
              <div className="text-[11px] text-[var(--muted)] truncate">
                {ROLE_LABELS[user.role] || user.role}
                {user.deptName ? ` · ${user.deptName}` : ''}
              </div>
            </div>
          )}
        </div>

        {/* 主导航 */}
        <nav className="flex-1 flex flex-col gap-1 overflow-y-auto" aria-label="主导航">
          {NAV_ITEMS.map(({ to, label, icon: Icon }) => {
            const isNotify = to === '/notify';
            const isActive =
              location.pathname === to ||
              (to === '/meetings' && location.pathname.startsWith('/meeting/'));
            const linkEl = (
              <NavLink
                key={to}
                to={to}
                className={cn(
                  'group relative flex items-center rounded-full whitespace-nowrap transition-colors duration-150 select-none',
                  sidebarCollapsed ? 'justify-center h-10 w-10 mx-auto' : 'gap-2.5 px-3.5 h-10',
                  isActive
                    ? 'bg-[var(--accent)] text-white shadow-[0_4px_14px_-2px_rgba(0,113,227,0.42)] font-medium'
                    : 'text-[var(--ink-2)] hover:bg-[var(--surface-hover)] hover:text-[var(--ink)]',
                )}
              >
                <Icon className="h-4.5 w-4.5 shrink-0" />
                {!sidebarCollapsed && <span className="text-[13.5px] truncate">{label}</span>}
                {isNotify && unreadCount > 0 && (
                  <span
                    className={cn(
                      'inline-flex items-center justify-center rounded-full bg-[var(--sys-red)] text-white font-semibold',
                      sidebarCollapsed
                        ? 'absolute -top-0.5 -right-0.5 h-4 min-w-4 px-1 text-[10px]'
                        : 'ml-auto h-4.5 min-w-4.5 px-1.5 text-[10.5px]',
                    )}
                  >
                    {unreadCount > 99 ? '99+' : unreadCount}
                  </span>
                )}
              </NavLink>
            );

            if (!sidebarCollapsed) return linkEl;
            return (
              <Tooltip key={to}>
                <TooltipTrigger asChild>{linkEl}</TooltipTrigger>
                <TooltipContent side="right">{label}</TooltipContent>
              </Tooltip>
            );
          })}
        </nav>

        {/* 底部退出 */}
        <div className="pt-3 mt-2 border-t border-[var(--line)] shrink-0">
          <Tooltip>
            <TooltipTrigger asChild>
              <button
                type="button"
                onClick={handleLogout}
                className={cn(
                  'w-full flex items-center rounded-full whitespace-nowrap text-[var(--muted)] hover:bg-[var(--sys-red-soft)] hover:text-[var(--sys-red)] transition-colors cursor-pointer',
                  sidebarCollapsed ? 'justify-center h-10' : 'gap-2.5 px-3.5 h-9.5 text-[13px]',
                )}
              >
                <LogOut className="h-4 w-4 shrink-0" />
                {!sidebarCollapsed && <span>退出登录</span>}
              </button>
            </TooltipTrigger>
            {sidebarCollapsed && <TooltipContent side="right">退出登录</TooltipContent>}
          </Tooltip>
        </div>
      </aside>

      {/* 主内容区域 */}
      <div
        className={cn(
          'flex-1 min-w-0 transition-all duration-200 ease-out',
          sidebarCollapsed ? 'lg:pl-[96px]' : 'lg:pl-[256px]',
        )}
      >
        {/* 精简顶部浮动操作区 */}
        <header className="sticky top-3 z-30 px-4 sm:px-7 pt-3 pointer-events-none flex items-center justify-between gap-3">
          <button
            type="button"
            onClick={() => setMobileOpen(true)}
            className="pointer-events-auto lg:hidden inline-flex h-9 items-center gap-2 rounded-full glass-pill px-3.5 text-xs font-medium text-[var(--ink)] cursor-pointer"
          >
            <PanelLeftOpen className="h-4 w-4" />
            菜单
          </button>

          <div className="pointer-events-auto ml-auto flex items-center gap-2 flex-wrap justify-end">
            {/* ⌘K 命令面板入口 */}
            <button
              type="button"
              onClick={() => setCommandOpen(true)}
              className="inline-flex h-9 items-center gap-2 rounded-full glass-pill px-3.5 text-[12.5px] text-[var(--ink-2)] hover:text-[var(--ink)] transition-colors cursor-pointer"
              title="全局搜索与快捷指令"
            >
              <Search className="h-3.5 w-3.5" />
              <span className="hidden sm:inline">搜索或跳转</span>
              <kbd className="rounded-md border border-[var(--line-strong)] bg-[var(--surface-subtle)] px-1.5 py-0.5 text-[10.5px] font-medium text-[var(--muted)]">
                ⌘K
              </kbd>
            </button>

            {/* AI 引擎状态胶囊（点击打开 AI & ASR 设置） */}
            <button
              type="button"
              onClick={() => setAiSettingsOpen(true)}
              className="inline-flex h-9 items-center gap-2 rounded-full glass-pill px-3.5 text-[12.5px] text-[var(--ink-2)] hover:text-[var(--ink)] transition-colors cursor-pointer"
              title={
                aiStatus
                  ? `纪要引擎：${aiStatus.provider} / ${aiStatus.model}${aiStatus.asrLabel ? ` · 语音转写：${aiStatus.asrLabel}` : ''}（点击配置）`
                  : '点击配置 AI 与语音转写引擎'
              }
            >
              <span
                className={cn(
                  'h-2 w-2 rounded-full',
                  aiStatus?.enabled
                    ? 'bg-[var(--sys-green)] shadow-[0_0_8px_var(--sys-green)]'
                    : 'bg-[var(--muted-2)]',
                )}
              />
              <Sparkles className="h-3.5 w-3.5 text-[var(--accent)] hidden sm:block" />
              <span className="max-w-[190px] truncate font-medium">{aiLabel}</span>
            </button>

            {/* 浅/深主题切换 */}
            <Tooltip>
              <TooltipTrigger asChild>
                <button
                  type="button"
                  onClick={toggleTheme}
                  aria-label={theme === 'dark' ? '切换浅色模式' : '切换深色模式'}
                  className="inline-flex h-9 w-9 items-center justify-center rounded-full glass-pill text-[var(--ink-2)] hover:text-[var(--ink)] transition-colors cursor-pointer"
                >
                  {theme === 'dark' ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
                </button>
              </TooltipTrigger>
              <TooltipContent>
                {theme === 'dark' ? '切换浅色外观' : '切换 Liquid Glass 深色外观'}
              </TooltipContent>
            </Tooltip>

            {/* 通知铃铛 */}
            <Tooltip>
              <TooltipTrigger asChild>
                <button
                  type="button"
                  onClick={() => navigate('/notify')}
                  aria-label="消息中心"
                  className="relative inline-flex h-9 w-9 items-center justify-center rounded-full glass-pill text-[var(--ink-2)] hover:text-[var(--ink)] transition-colors cursor-pointer"
                >
                  <Bell className="h-4 w-4" />
                  {unreadCount > 0 && (
                    <span className="absolute top-1.5 right-1.5 h-2 w-2 rounded-full bg-[var(--sys-red)] ring-2 ring-[var(--surface)]" />
                  )}
                </button>
              </TooltipTrigger>
              <TooltipContent>
                {unreadCount > 0 ? `${unreadCount} 条未读消息` : '消息中心'}
              </TooltipContent>
            </Tooltip>
          </div>
        </header>

        {/* 页面视图主体 */}
        <main className="px-4 sm:px-7 pt-4 pb-10 max-w-[1440px] mx-auto">
          <Outlet />
        </main>
      </div>

      <CommandPalette
        onNewMeeting={onNewMeeting}
        onOpenAiSettings={() => setAiSettingsOpen(true)}
      />
      <AiSettingsModal open={aiSettingsOpen} onOpenChange={setAiSettingsOpen} />
      <TaskDock />
      <RecordingBar />
    </div>
  );
}
