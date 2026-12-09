import { useNavigate } from 'react-router-dom';
import { CheckCircle2, Loader2, RotateCcw, Sparkles, Square, X, AlertCircle } from 'lucide-react';
import { useAuthStore } from '@/stores/useAuthStore';
import { useTaskStore } from '@/stores/useTaskStore';
import { AI_RUNNING_STATUSES, AI_STAGE_LABELS } from '@/types/api';
import { cn } from '@/lib/utils';

export function TaskDock() {
  const tasksMap = useTaskStore((s) => s.tasks);
  const dismissTask = useTaskStore((s) => s.dismissTask);
  const retryTask = useTaskStore((s) => s.retryTask);
  const cancelTask = useTaskStore((s) => s.cancelTask);
  const user = useAuthStore((s) => s.user);
  const navigate = useNavigate();

  const tasks = Object.values(tasksMap);
  if (tasks.length === 0) return null;

  return (
    <div className="fixed right-4 bottom-4 z-40 flex flex-col gap-2.5 w-[min(340px,calc(100vw-2rem))]">
      {tasks.map((t) => {
        const running = AI_RUNNING_STATUSES.has(t.status);
        const failed = t.status === 'FAILED';
        const progress = Math.min(100, Math.max(0, Number(t.progress ?? (running ? 12 : 100))));
        const stageText = AI_STAGE_LABELS[t.stage || t.status] || t.status;
        const isBatch = (t.batchTotal ?? 0) > 0;

        return (
          <div
            key={t.taskNo}
            onClick={() => t.meetingId && navigate(`/meeting/${t.meetingId}`)}
            className="rounded-2xl glass-modal p-3.5 cursor-pointer transition-transform hover:scale-[1.01]"
          >
            <div className="flex items-start justify-between gap-2">
              <div className="flex items-center gap-2 min-w-0">
                {running ? (
                  <Loader2 className="h-4 w-4 text-[var(--accent)] animate-spin shrink-0" />
                ) : failed ? (
                  <AlertCircle className="h-4 w-4 text-[var(--sys-red)] shrink-0" />
                ) : (
                  <CheckCircle2 className="h-4 w-4 text-[var(--sys-green)] shrink-0" />
                )}
                <div className="min-w-0">
                  <div className="text-[13px] font-semibold text-[var(--ink)] truncate">
                    {t.meetingTitle || `会议 #${t.meetingId}`}
                  </div>
                  <div className="text-[11.5px] text-[var(--muted)] truncate">
                    {stageText}
                    {isBatch ? ` · ${t.batchSucceeded ?? 0}/${t.batchTotal}` : ''}
                  </div>
                </div>
              </div>

              <div className="flex items-center gap-1 shrink-0" onClick={(e) => e.stopPropagation()}>
                {running && user && (
                  <button
                    type="button"
                    onClick={() => void cancelTask(t.taskNo, user.id)}
                    title="终止任务"
                    className="inline-flex h-6 w-6 items-center justify-center rounded-full text-[var(--sys-red)] hover:bg-[var(--sys-red-soft)] cursor-pointer"
                  >
                    <Square className="h-3 w-3 fill-current" />
                  </button>
                )}
                {failed && user && (
                  <button
                    type="button"
                    onClick={() => void retryTask(t.taskNo, user.id)}
                    title="重试任务"
                    className="inline-flex h-6 w-6 items-center justify-center rounded-full text-[var(--accent)] hover:bg-[var(--accent-soft)] cursor-pointer"
                  >
                    <RotateCcw className="h-3.5 w-3.5" />
                  </button>
                )}
                <button
                  type="button"
                  onClick={() => dismissTask(t.taskNo)}
                  title="隐藏浮窗"
                  className="inline-flex h-6 w-6 items-center justify-center rounded-full text-[var(--muted)] hover:bg-[var(--surface-hover)] cursor-pointer"
                >
                  <X className="h-3.5 w-3.5" />
                </button>
              </div>
            </div>

            {/* 进度条 */}
            <div className="mt-2.5 flex items-center gap-2">
              <div className="h-1.5 flex-1 rounded-full bg-[var(--surface-subtle)] overflow-hidden">
                <div
                  className={cn(
                    'h-full rounded-full transition-all duration-300',
                    failed
                      ? 'bg-[var(--sys-red)]'
                      : running
                        ? 'bg-[var(--accent)]'
                        : 'bg-[var(--sys-green)]',
                  )}
                  style={{ width: `${progress}%` }}
                />
              </div>
              <span className="text-[11px] font-medium tabular-nums text-[var(--muted)] w-9 text-right">
                {progress}%
              </span>
            </div>

            {t.currentFile && running && (
              <div className="mt-1.5 flex items-center gap-1.5 text-[11px] text-[var(--muted)] truncate">
                <Sparkles className="h-3 w-3 text-[var(--accent)] shrink-0" />
                <span className="truncate">正在处理：{t.currentFile}</span>
              </div>
            )}

            {failed && t.errorMsg && (
              <div className="mt-1.5 text-[11px] text-[var(--sys-red)] line-clamp-2">
                {t.errorMsg}
              </div>
            )}
          </div>
        );
      })}
    </div>
  );
}
