import { create } from 'zustand';
import { toast } from 'sonner';
import { aiTaskApi } from '@/lib/api';
import { queryClient } from '@/lib/queryClient';
import { AI_RUNNING_STATUSES, type AiTaskVO } from '@/types/api';

let pollHandle: number | null = null;

function formatCostMs(ms?: number | null): string {
  if (!ms || ms <= 0) return '—';
  if (ms < 1000) return `${ms}ms`;
  const s = ms / 1000;
  if (s < 60) return `${s.toFixed(1)}s`;
  const m = Math.floor(s / 60);
  const rem = Math.round(s % 60);
  return `${m}分${rem}秒`;
}

function invalidateMeetingCaches(meetingId?: number | null) {
  queryClient.invalidateQueries({ queryKey: ['meetings'] });
  queryClient.invalidateQueries({ queryKey: ['home'] });
  if (meetingId) {
    queryClient.invalidateQueries({ queryKey: ['meeting', meetingId] });
  }
}

interface TaskState {
  tasks: Record<string, AiTaskVO>;
  hydrated: boolean;
  hydrateRunning: () => Promise<void>;
  trackTask: (task: AiTaskVO) => void;
  dismissTask: (taskNo: string) => void;
  removeByMeeting: (meetingId: number) => void;
  retryTask: (taskNo: string, operatorId: number) => Promise<void>;
  cancelTask: (taskNo: string, operatorId: number) => Promise<void>;
  ensurePolling: () => void;
}

export const useTaskStore = create<TaskState>((set, get) => ({
  tasks: {},
  hydrated: false,

  hydrateRunning: async () => {
    try {
      const running = await aiTaskApi.running();
      set((state) => {
        const next = { ...state.tasks };
        for (const t of running || []) {
          next[t.taskNo] = t;
        }
        return { tasks: next, hydrated: true };
      });
      if ((running || []).length > 0) {
        get().ensurePolling();
      }
    } catch {
      set({ hydrated: true });
    }
  },

  trackTask: (task) => {
    set((state) => ({
      tasks: { ...state.tasks, [task.taskNo]: task },
    }));
    if (AI_RUNNING_STATUSES.has(task.status)) {
      get().ensurePolling();
    }
  },

  dismissTask: (taskNo) => {
    set((state) => {
      const next = { ...state.tasks };
      delete next[taskNo];
      return { tasks: next };
    });
  },

  removeByMeeting: (meetingId) => {
    set((state) => {
      const next: Record<string, AiTaskVO> = {};
      for (const [k, v] of Object.entries(state.tasks)) {
        if (Number(v.meetingId) !== Number(meetingId)) {
          next[k] = v;
        }
      }
      return { tasks: next };
    });
  },

  retryTask: async (taskNo, operatorId) => {
    const updated = await aiTaskApi.retry(taskNo, operatorId);
    toast.success('已重新提交 AI 任务');
    get().trackTask(updated);
    invalidateMeetingCaches(updated.meetingId);
  },

  cancelTask: async (taskNo, operatorId) => {
    try {
      const updated = await aiTaskApi.cancel(taskNo, operatorId);
      set((state) => ({
        tasks: { ...state.tasks, [updated.taskNo]: updated },
      }));
      invalidateMeetingCaches(updated.meetingId);
      if (updated.meetingId) {
        queryClient.invalidateQueries({ queryKey: ['meeting', updated.meetingId, 'files'] });
      }
      toast.info('已终止 AI 任务');
    } catch (err) {
      toast.error(err instanceof Error ? err.message : '终止任务失败');
    }
  },

  ensurePolling: () => {
    if (pollHandle !== null) return;

    const tick = async () => {
      const current = Object.values(get().tasks);
      const active = current.filter((t) => AI_RUNNING_STATUSES.has(t.status));
      if (active.length === 0) {
        if (pollHandle !== null) {
          window.clearInterval(pollHandle);
          pollHandle = null;
        }
        return;
      }

      await Promise.all(
        active.map(async (prev) => {
          try {
            const fresh = await aiTaskApi.get(prev.taskNo);
            const stillTracked = !!get().tasks[prev.taskNo];
            if (!stillTracked) return;

            set((state) => ({
              tasks: { ...state.tasks, [fresh.taskNo]: fresh },
            }));

            const wasRunning = AI_RUNNING_STATUSES.has(prev.status);
            const isNowRunning = AI_RUNNING_STATUSES.has(fresh.status);
            if (wasRunning && !isNowRunning) {
              invalidateMeetingCaches(fresh.meetingId);
              if (fresh.status === 'SUCCESS' || fresh.status === 'PARTIAL_SUCCESS') {
                const asrPart = fresh.asrCostMs ? `ASR ${formatCostMs(fresh.asrCostMs)}` : null;
                const llmPart = fresh.llmCostMs ? `转待办 ${formatCostMs(fresh.llmCostMs)}` : null;
                const totalPart = fresh.costMs ? `总用时 ${formatCostMs(fresh.costMs)}` : null;
                const timing = [asrPart, llmPart, totalPart].filter(Boolean).join(' · ');
                toast.success(
                  `${fresh.meetingTitle ? `「${fresh.meetingTitle}」` : ''}纪要整理完成${timing ? `（${timing}）` : ''}`,
                );
              } else if (fresh.status === 'FAILED') {
                toast.error(fresh.errorMsg || 'AI 整理任务失败');
              }
            } else if (
              fresh.stage !== prev.stage ||
              fresh.currentFile !== prev.currentFile ||
              fresh.batchSucceeded !== prev.batchSucceeded
            ) {
              if (fresh.meetingId) {
                queryClient.invalidateQueries({ queryKey: ['meeting', fresh.meetingId, 'files'] });
              }
            }
          } catch {
            // 单次轮询网络波动忽略
          }
        }),
      );
    };

    pollHandle = window.setInterval(() => {
      void tick();
    }, 1500);
  },
}));
