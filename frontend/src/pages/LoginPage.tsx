import { useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { CheckCircle2, Moon, Sparkles, Sun } from 'lucide-react';
import { toast } from 'sonner';
import { authApi } from '@/lib/api';
import { useAuthStore } from '@/stores/useAuthStore';
import { useUiStore } from '@/stores/useUiStore';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';

export function LoginPage({ autoDemo = false }: { autoDemo?: boolean }) {
  const [account, setAccount] = useState('chen');
  const [password, setPassword] = useState('123456');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  const setUser = useAuthStore((s) => s.setUser);
  const { theme, toggleTheme } = useUiStore();
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();

  const performLogin = async (acc: string, pwd: string, silent = false) => {
    setError('');
    setLoading(true);
    try {
      const user = await authApi.login(acc.trim(), pwd);
      setUser(user);
      if (!silent) toast.success(`欢迎回来，${user.name}`);
      navigate('/home', { replace: true });
    } catch (ex) {
      const msg = ex instanceof Error ? ex.message : '登录失败';
      setError(msg);
      setLoading(false);
    }
  };

  useEffect(() => {
    if (!autoDemo) return;
    const demoAccount = searchParams.get('account') || 'chen';
    setAccount(demoAccount);
    void performLogin(demoAccount, '123456', true);
  }, [autoDemo]);

  return (
    <div className="min-h-screen relative flex items-center justify-center px-5 py-10">
      <button
        type="button"
        onClick={toggleTheme}
        aria-label="切换主题"
        className="fixed right-5 top-5 inline-flex h-9 w-9 items-center justify-center rounded-full glass-pill text-[var(--ink-2)] hover:text-[var(--ink)] cursor-pointer"
      >
        {theme === 'dark' ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
      </button>

      <div className="w-full max-w-[960px] grid grid-cols-1 lg:grid-cols-[1.05fr_0.95fr] gap-10 items-center">
        <div className="rounded-[26px] glass-panel p-8 sm:p-10">
          <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-[var(--accent)] shadow-[0_6px_18px_rgba(0,113,227,0.32)] mb-5">
            <img src="/brand.svg" alt="会议智记" className="h-6.5 w-6.5" />
          </div>

          <h1 className="text-[26px] font-semibold tracking-tight text-[var(--ink)]">会议智记</h1>
          <p className="mt-1.5 text-[13.5px] text-[var(--muted)]">
            把每次讨论，整理成清晰可执行的待办
          </p>

          <form
            className="mt-7 space-y-4"
            onSubmit={(e) => {
              e.preventDefault();
              void performLogin(account, password);
            }}
          >
            <div className="space-y-1.5">
              <label className="text-xs font-medium text-[var(--ink-2)]">账号</label>
              <Input
                value={account}
                onChange={(e) => setAccount(e.target.value)}
                autoComplete="username"
                placeholder="请输入账号"
                className="h-11"
              />
            </div>

            <div className="space-y-1.5">
              <label className="text-xs font-medium text-[var(--ink-2)]">密码</label>
              <Input
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                autoComplete="current-password"
                placeholder="请输入密码"
                className="h-11"
              />
            </div>

            {error && (
              <div className="rounded-xl bg-[var(--sys-red-soft)] px-3.5 py-2 text-xs text-[var(--sys-red)]">
                {error}
              </div>
            )}

            <div className="pt-1 flex flex-col sm:flex-row gap-2.5">
              <Button type="submit" variant="primary" size="lg" className="flex-1" disabled={loading}>
                {loading ? '正在登录…' : '登 录'}
              </Button>
              <Button
                type="button"
                variant="glass"
                size="lg"
                disabled={loading}
                onClick={() => void performLogin('chen', '123456')}
              >
                <Sparkles className="h-4 w-4 text-[var(--accent)]" />
                一键演示登录
              </Button>
            </div>
          </form>

          <div className="mt-6 rounded-2xl border border-dashed border-[var(--line-strong)] bg-[var(--surface-subtle)] p-3.5 text-xs leading-relaxed text-[var(--muted)]">
            <div className="font-medium text-[var(--ink-2)] mb-1">快捷演示账号（密码均为 123456）：</div>
            <div className="flex flex-wrap gap-2 mt-1.5">
              {[
                { acc: 'chen', label: 'chen · 管理员' },
                { acc: 'zhangsan', label: 'zhangsan · 部门经理' },
                { acc: 'lisi', label: 'lisi · 部门经理' },
              ].map((item) => (
                <button
                  key={item.acc}
                  type="button"
                  disabled={loading}
                  onClick={() => {
                    setAccount(item.acc);
                    setPassword('123456');
                    void performLogin(item.acc, '123456');
                  }}
                  className="rounded-full border border-[var(--line)] bg-[var(--surface)] px-2.5 py-1 text-[11.5px] font-medium text-[var(--ink-2)] hover:border-[var(--accent)] hover:text-[var(--accent)] transition-colors cursor-pointer"
                >
                  {item.label}
                </button>
              ))}
            </div>
          </div>
        </div>

        <div className="hidden lg:block px-4 space-y-5">
          <div className="inline-flex items-center gap-1.5 rounded-full glass-pill px-3 py-1 text-xs font-medium text-[var(--accent)]">
            <Sparkles className="h-3.5 w-3.5" />
            iOS 27 / macOS 27 Liquid Glass Workspace
          </div>
          <h2 className="text-[28px] font-semibold leading-snug tracking-tight text-[var(--ink)]">
            开完会，事情已经在推进
          </h2>
          <ul className="space-y-3 text-[14px] text-[var(--ink-2)]">
            {[
              '会议、录音转写、纪要版本与待办派发一条线闭环',
              '云端高精度与本地 Ollama 离线引擎自由切换',
              '所有 AI 产物先入草稿，人工确认后再发布与派发',
              '清晰高对比阅读表面与轻盈液态玻璃控制层',
            ].map((line) => (
              <li key={line} className="flex items-start gap-2.5">
                <CheckCircle2 className="h-4.5 w-4.5 text-[var(--sys-green)] shrink-0 mt-0.5" />
                <span>{line}</span>
              </li>
            ))}
          </ul>
        </div>
      </div>
    </div>
  );
}
