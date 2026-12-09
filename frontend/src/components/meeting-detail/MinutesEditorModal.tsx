import { useEffect, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Plus, Sparkles, Trash2 } from 'lucide-react';
import { toast } from 'sonner';
import { minutesApi } from '@/lib/api';
import { useAuthStore } from '@/stores/useAuthStore';
import type {
  MeetingMinutesVO,
  MinutesDecision,
  MinutesTopic,
} from '@/types/api';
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

function parseJsonArray<T>(raw?: string | null): T[] {
  if (!raw) return [];
  try {
    const parsed = JSON.parse(raw) as unknown;
    return Array.isArray(parsed) ? (parsed as T[]) : [];
  } catch {
    return [];
  }
}

interface MinutesEditorModalProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  meetingId: number;
  mode: 'create' | 'edit' | 'newVersion';
  minutes: MeetingMinutesVO | null;
  canPublish: boolean;
  onSaved?: () => void;
}

export function MinutesEditorModal({
  open,
  onOpenChange,
  meetingId,
  mode,
  minutes,
  canPublish,
  onSaved,
}: MinutesEditorModalProps) {
  const user = useAuthStore((s) => s.user);
  const queryClient = useQueryClient();

  const [summary, setSummary] = useState('');
  const [topics, setTopics] = useState<MinutesTopic[]>([{ title: '', conclusion: '' }]);
  const [decisions, setDecisions] = useState<MinutesDecision[]>([]);
  const [extractedTodosJson, setExtractedTodosJson] = useState<string>('[]');

  useEffect(() => {
    if (!open) return;
    if ((mode === 'edit' || mode === 'newVersion') && minutes) {
      setSummary(minutes.summary || '');
      const parsedTopics = parseJsonArray<MinutesTopic>(minutes.topics);
      setTopics(parsedTopics.length ? parsedTopics : [{ title: '', conclusion: '' }]);
      setDecisions(parseJsonArray<MinutesDecision>(minutes.decisions));
      setExtractedTodosJson('[]');
    } else {
      setSummary('');
      setTopics([{ title: '', conclusion: '' }]);
      setDecisions([]);
      setExtractedTodosJson('[]');
    }
  }, [open, mode, minutes]);

  const extractMutation = useMutation({
    mutationFn: async () => {
      if (!user) throw new Error('请先登录');
      if (!summary.trim()) throw new Error('请先填写纪要摘要或会议要点，再进行 AI 提炼');
      return minutesApi.extract(meetingId, summary.trim(), user.id);
    },
    onSuccess: (res) => {
      if (res.topics?.length) {
        setTopics(res.topics.map((t) => ({ title: t.title || '', conclusion: t.conclusion || '' })));
      }
      if (res.decisions?.length) {
        setDecisions(res.decisions.map((d) => ({ content: d.content || '', quote: d.quote || '' })));
      }
      if (res.todos?.length) {
        setExtractedTodosJson(JSON.stringify(res.todos));
      }
      toast.success(
        `AI 已提炼 ${res.topics?.length ?? 0} 条议题、${res.decisions?.length ?? 0} 条决策`,
      );
    },
    onError: (err: Error) => toast.error(err.message || 'AI 提炼失败'),
  });

  const saveMutation = useMutation({
    mutationFn: async (publishNow: boolean) => {
      if (!user) throw new Error('请先登录');
      const trimmedSummary = summary.trim();
      if (!trimmedSummary) throw new Error('请填写纪要摘要');

      const validTopics = topics
        .map((t) => ({ title: t.title.trim(), conclusion: t.conclusion.trim() }))
        .filter((t) => t.title || t.conclusion);
      const validDecisions = decisions
        .map((d) => ({ content: d.content.trim(), quote: (d.quote || '').trim() }))
        .filter((d) => d.content);

      const payload = {
        meetingId,
        summary: trimmedSummary,
        topics: JSON.stringify(validTopics),
        decisions: JSON.stringify(validDecisions),
        todos: mode === 'edit' ? undefined : extractedTodosJson,
        publishNow,
      };

      if (mode === 'edit' && minutes) {
        await minutesApi.update(minutes.id, payload, user.id);
      } else {
        await minutesApi.create(payload, user.id);
      }
      return publishNow;
    },
    onSuccess: (publishNow) => {
      toast.success(publishNow ? '纪要已保存并发布' : '纪要草稿已保存');
      queryClient.invalidateQueries({ queryKey: ['meeting', meetingId] });
      queryClient.invalidateQueries({ queryKey: ['meetings'] });
      queryClient.invalidateQueries({ queryKey: ['home'] });
      onOpenChange(false);
      onSaved?.();
    },
    onError: (err: Error) => toast.error(err.message || '保存纪要失败'),
  });

  const titleText =
    mode === 'edit'
      ? `编辑纪要（v${minutes?.version ?? 1}）`
      : mode === 'newVersion'
        ? `基于 v${minutes?.version ?? 1} 新建纪要版本`
        : '撰写会议纪要';

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="w-[min(740px,95vw)]">
        <DialogHeader>
          <DialogTitle>{titleText}</DialogTitle>
          <DialogDescription>
            支持先保存为草稿，或由会议组织者/管理员直接确认发布；已发布版本保持只读留档。
          </DialogDescription>
        </DialogHeader>

        <div className="space-y-5 overflow-y-auto px-1.5 -mx-1.5 py-1 max-h-[64vh]">
          {/* 摘要 */}
          <div className="space-y-2">
            <div className="flex items-center justify-between gap-2">
              <label className="text-xs font-medium text-[var(--ink-2)]">会议摘要 / 要点</label>
              <Button
                type="button"
                size="sm"
                variant="subtle"
                disabled={extractMutation.isPending}
                onClick={() => extractMutation.mutate()}
              >
                <Sparkles className="h-3.5 w-3.5 text-[var(--accent)]" />
                {extractMutation.isPending ? '提炼中…' : 'AI 提炼议题与决策'}
              </Button>
            </div>
            <textarea
              rows={4}
              value={summary}
              onChange={(e) => setSummary(e.target.value)}
              maxLength={2000}
              placeholder="概括会议背景、核心讨论与最终对齐方向（2000 字以内）…"
              className="w-full rounded-xl border border-[var(--line-strong)] bg-[var(--surface-subtle)] p-3 text-[13.5px] leading-relaxed text-[var(--ink)] placeholder:text-[var(--muted-2)] transition-all duration-150 focus:border-[var(--accent)] focus:bg-[var(--surface)] focus:shadow-[0_0_0_3px_var(--accent-ring)] focus:outline-none focus-visible:outline-none"
            />
          </div>

          {/* 议题列表 */}
          <div className="space-y-2.5">
            <div className="flex items-center justify-between">
              <label className="text-xs font-medium text-[var(--ink-2)]">
                议题与结论（{topics.length}）
              </label>
              <Button
                type="button"
                size="sm"
                variant="ghost"
                onClick={() => setTopics((prev) => [...prev, { title: '', conclusion: '' }])}
              >
                <Plus className="h-3.5 w-3.5" />
                新增议题
              </Button>
            </div>

            <div className="space-y-2.5">
              {topics.map((t, idx) => (
                <div
                  key={idx}
                  className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-3 space-y-2"
                >
                  <div className="flex items-center gap-2">
                    <Input
                      value={t.title}
                      onChange={(e) =>
                        setTopics((prev) =>
                          prev.map((item, i) => (i === idx ? { ...item, title: e.target.value } : item)),
                        )
                      }
                      placeholder={`议题 ${idx + 1} 标题`}
                    />
                    <Button
                      type="button"
                      size="icon"
                      variant="ghost"
                      title="删除这条议题"
                      onClick={() => setTopics((prev) => prev.filter((_, i) => i !== idx))}
                    >
                      <Trash2 className="h-3.5 w-3.5 text-[var(--sys-red)]" />
                    </Button>
                  </div>
                  <textarea
                    rows={2}
                    value={t.conclusion}
                    onChange={(e) =>
                      setTopics((prev) =>
                        prev.map((item, i) =>
                          i === idx ? { ...item, conclusion: e.target.value } : item,
                        ),
                      )
                    }
                    placeholder="讨论结论与关键论据…"
                    className="w-full rounded-xl border border-[var(--line)] bg-[var(--surface)] p-2.5 text-[13px] text-[var(--ink)] placeholder:text-[var(--muted-2)] transition-all duration-150 focus:border-[var(--accent)] focus:shadow-[0_0_0_3px_var(--accent-ring)] focus:outline-none focus-visible:outline-none"
                  />
                </div>
              ))}
              {topics.length === 0 && (
                <div className="text-xs text-[var(--muted)] px-1">暂无议题，可点击右上角添加。</div>
              )}
            </div>
          </div>

          {/* 决策点 */}
          <div className="space-y-2.5">
            <div className="flex items-center justify-between">
              <label className="text-xs font-medium text-[var(--ink-2)]">
                关键决策（{decisions.length}）
              </label>
              <Button
                type="button"
                size="sm"
                variant="ghost"
                onClick={() => setDecisions((prev) => [...prev, { content: '', quote: '' }])}
              >
                <Plus className="h-3.5 w-3.5" />
                新增决策
              </Button>
            </div>

            <div className="space-y-2.5">
              {decisions.map((d, idx) => (
                <div
                  key={idx}
                  className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-3 space-y-2"
                >
                  <div className="flex items-center gap-2">
                    <Input
                      value={d.content}
                      onChange={(e) =>
                        setDecisions((prev) =>
                          prev.map((item, i) =>
                            i === idx ? { ...item, content: e.target.value } : item,
                          ),
                        )
                      }
                      placeholder={`决策点 ${idx + 1} 内容`}
                    />
                    <Button
                      type="button"
                      size="icon"
                      variant="ghost"
                      title="删除这条决策"
                      onClick={() => setDecisions((prev) => prev.filter((_, i) => i !== idx))}
                    >
                      <Trash2 className="h-3.5 w-3.5 text-[var(--sys-red)]" />
                    </Button>
                  </div>
                  <Input
                    value={d.quote || ''}
                    onChange={(e) =>
                      setDecisions((prev) =>
                        prev.map((item, i) => (i === idx ? { ...item, quote: e.target.value } : item)),
                      )
                    }
                    placeholder="决策依据 / 会议原文引用（可选）"
                  />
                </div>
              ))}
              {decisions.length === 0 && (
                <div className="text-xs text-[var(--muted)] px-1">暂无决策记录。</div>
              )}
            </div>
          </div>
        </div>

        <DialogFooter className="flex-wrap">
          <Button variant="ghost" onClick={() => onOpenChange(false)}>
            取消
          </Button>
          <Button
            variant="default"
            disabled={saveMutation.isPending}
            onClick={() => saveMutation.mutate(false)}
          >
            {saveMutation.isPending ? '保存中…' : '保存草稿'}
          </Button>
          {canPublish && (
            <Button
              variant="primary"
              disabled={saveMutation.isPending}
              onClick={() => saveMutation.mutate(true)}
            >
              保存并发布
            </Button>
          )}
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
