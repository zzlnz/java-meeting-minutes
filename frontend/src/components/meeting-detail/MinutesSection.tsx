import { useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  Download,
  FileText,
  Loader2,
  Pencil,
  Plus,
  RotateCcw,
  Send,
  Sparkles,
} from 'lucide-react';
import { toast } from 'sonner';
import { minutesApi } from '@/lib/api';
import { cn, formatDateTime } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import { useTaskStore } from '@/stores/useTaskStore';
import {
  AI_RUNNING_STATUSES,
  AI_STAGE_LABELS,
  type AiTaskVO,
  type MeetingMinutesVO,
  type MeetingVO,
  type MinutesConflict,
  type MinutesDecision,
  type MinutesGap,
  type MinutesSourceFile,
  type MinutesTopic,
} from '@/types/api';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Skeleton } from '@/components/ui/skeleton';

function parseList<T>(raw?: string | null): T[] {
  if (!raw) return [];
  try {
    const parsed = JSON.parse(raw) as unknown;
    return Array.isArray(parsed) ? (parsed as T[]) : [];
  } catch {
    return [];
  }
}

interface MinutesSectionProps {
  meeting: MeetingVO;
  versions: MeetingMinutesVO[];
  selectedMinutes: MeetingMinutesVO | null;
  selectedId: number | null;
  onSelectVersion: (id: number) => void;
  isLoading: boolean;
  latestTask?: AiTaskVO | null;
  canEditMinutes: boolean;
  canCreateVersion: boolean;
  canPublish: boolean;
  onOpenEditor: (mode: 'create' | 'edit' | 'newVersion') => void;
  onRequestPublish: (minutes: MeetingMinutesVO) => void;
  onRequestAiGenerate: () => void;
}

export function MinutesSection({
  meeting,
  versions,
  selectedMinutes,
  selectedId,
  onSelectVersion,
  isLoading,
  latestTask,
  canEditMinutes,
  canCreateVersion,
  canPublish,
  onOpenEditor,
  onRequestPublish,
  onRequestAiGenerate,
}: MinutesSectionProps) {
  const user = useAuthStore((s) => s.user);
  const retryTask = useTaskStore((s) => s.retryTask);
  const cancelTask = useTaskStore((s) => s.cancelTask);
  const [exporting, setExporting] = useState<'docx' | 'pdf' | null>(null);

  const taskRunning = latestTask ? AI_RUNNING_STATUSES.has(latestTask.status) : false;
  const taskFailed = latestTask?.status === 'FAILED';

  const handleExport = async (format: 'docx' | 'pdf') => {
    if (!selectedMinutes) return;
    setExporting(format);
    try {
      await minutesApi.exportFile(selectedMinutes.id, format, `${meeting.title}_v${selectedMinutes.version}`);
      toast.success(`已导出 ${format.toUpperCase()} 文件`);
    } catch (ex) {
      toast.error(ex instanceof Error ? ex.message : '导出失败');
    } finally {
      setExporting(null);
    }
  };

  const topics = parseList<MinutesTopic>(selectedMinutes?.topics);
  const decisions = parseList<MinutesDecision>(selectedMinutes?.decisions);
  const sourceFiles = parseList<MinutesSourceFile>(selectedMinutes?.sourceFiles);
  const conflicts = parseList<MinutesConflict>(selectedMinutes?.conflicts);
  const gaps = parseList<MinutesGap>(selectedMinutes?.gaps);

  return (
    <section className="surface-card rounded-2xl overflow-hidden">
      {/* 头部标题 + 版本切换 + 操作 */}
      <div className="px-5 py-4 border-b border-[var(--line)] flex flex-col gap-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2.5 flex-wrap">
            <h2 className="text-[16px] font-semibold text-[var(--ink)]">会议纪要</h2>
            {selectedMinutes && (
              <Badge tone={selectedMinutes.confirmStatus === 'PUBLISHED' ? 'green' : 'amber'}>
                {selectedMinutes.confirmStatus === 'PUBLISHED' ? '已发布' : '草稿待确认'}
              </Badge>
            )}
            {selectedMinutes && (
              <span className="text-xs text-[var(--muted)]">
                {selectedMinutes.source === 'AI' ? 'AI 整理' : '手动撰写'} · v{selectedMinutes.version}
              </span>
            )}
          </div>

          <div className="flex flex-wrap items-center gap-1.5">
            {selectedMinutes && selectedMinutes.confirmStatus !== 'PUBLISHED' && canEditMinutes && (
              <Button size="sm" variant="default" onClick={() => onOpenEditor('edit')}>
                <Pencil className="h-3.5 w-3.5" />
                编辑纪要
              </Button>
            )}
            {selectedMinutes && selectedMinutes.confirmStatus !== 'PUBLISHED' && canPublish && (
              <Button
                size="sm"
                variant="primary"
                onClick={() => onRequestPublish(selectedMinutes)}
              >
                <Send className="h-3.5 w-3.5" />
                确认发布
              </Button>
            )}
            {selectedMinutes && selectedMinutes.confirmStatus === 'PUBLISHED' && canCreateVersion && (
              <Button size="sm" variant="default" onClick={() => onOpenEditor('newVersion')}>
                <Plus className="h-3.5 w-3.5" />
                新建版本
              </Button>
            )}
            {selectedMinutes && (
              <>
                <Button
                  size="sm"
                  variant="ghost"
                  disabled={exporting !== null}
                  onClick={() => void handleExport('docx')}
                >
                  <Download className="h-3.5 w-3.5" />
                  {exporting === 'docx' ? '导出中…' : 'Word'}
                </Button>
                <Button
                  size="sm"
                  variant="ghost"
                  disabled={exporting !== null}
                  onClick={() => void handleExport('pdf')}
                >
                  <Download className="h-3.5 w-3.5" />
                  {exporting === 'pdf' ? '导出中…' : 'PDF'}
                </Button>
              </>
            )}
          </div>
        </div>

        {/* 多版本切换胶囊 */}
        {versions.length > 1 && (
          <div className="flex items-center gap-1.5 flex-wrap">
            {versions.map((v) => {
              const active = v.id === selectedId;
              return (
                <button
                  key={v.id}
                  type="button"
                  onClick={() => onSelectVersion(v.id)}
                  className={cn(
                    'rounded-full px-3 py-1 text-xs font-medium transition-colors cursor-pointer border',
                    active
                      ? 'border-[var(--accent)] bg-[var(--accent-soft)] text-[var(--accent)]'
                      : 'border-[var(--line)] bg-[var(--surface-subtle)] text-[var(--ink-2)] hover:bg-[var(--surface-hover)]',
                  )}
                >
                  v{v.version} · {v.confirmStatus === 'PUBLISHED' ? '已发布' : '草稿'}
                </button>
              );
            })}
          </div>
        )}
      </div>

      {/* 嵌入式 AI 任务进度提示条 */}
      {(taskRunning || taskFailed) && latestTask && (
        <div
          className={cn(
            'mx-5 mt-4 rounded-xl border p-3.5',
            taskFailed
              ? 'border-[color-mix(in_srgb,var(--sys-red)_32%,transparent)] bg-[var(--sys-red-soft)]'
              : 'border-[color-mix(in_srgb,var(--accent)_30%,transparent)] bg-[var(--accent-soft)]',
          )}
        >
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-2 text-xs font-semibold text-[var(--ink)]">
              {taskRunning ? (
                <Loader2 className="h-3.5 w-3.5 text-[var(--accent)] animate-spin" />
              ) : (
                <AlertTriangle className="h-3.5 w-3.5 text-[var(--sys-red)]" />
              )}
              <span>
                {AI_STAGE_LABELS[latestTask.stage || latestTask.status] || latestTask.status}
              </span>
              {(latestTask.batchTotal ?? 0) > 0 && (
                <span className="text-[var(--muted)] font-normal">
                  （{latestTask.batchSucceeded ?? 0}/{latestTask.batchTotal} 个文件）
                </span>
              )}
            </div>
            {taskFailed && user ? (
              <Button
                size="sm"
                variant="default"
                onClick={() => void retryTask(latestTask.taskNo, user.id)}
              >
                <RotateCcw className="h-3 w-3" />
                重试
              </Button>
            ) : (
              <div className="flex items-center gap-2">
                <span className="text-xs font-semibold tabular-nums text-[var(--accent)]">
                  {latestTask.progress ?? 0}%
                </span>
                {taskRunning && user && (
                  <Button
                    size="sm"
                    variant="ghost"
                    className="h-6.5 px-2 text-[11px] text-[var(--sys-red)] hover:bg-[var(--sys-red-soft)]"
                    onClick={() => void cancelTask(latestTask.taskNo, user.id)}
                  >
                    终止
                  </Button>
                )}
              </div>
            )}
          </div>
          {taskRunning && (
            <div className="mt-2 h-1.5 rounded-full bg-[var(--surface)] overflow-hidden">
              <div
                className="h-full rounded-full bg-[var(--accent)] transition-all duration-300"
                style={{ width: `${Math.min(100, Math.max(4, latestTask.progress ?? 8))}%` }}
              />
            </div>
          )}
          {latestTask.currentFile && taskRunning && (
            <div className="mt-1.5 text-[11.5px] text-[var(--muted)] truncate">
              当前文件：{latestTask.currentFile}
            </div>
          )}
          {taskFailed && latestTask.errorMsg && (
            <div className="mt-1.5 text-xs text-[var(--sys-red)]">{latestTask.errorMsg}</div>
          )}
        </div>
      )}

      {/* 主体内容 */}
      <div className="p-5">
        {isLoading ? (
          <div className="space-y-3">
            <Skeleton className="h-20 w-full" />
            <Skeleton className="h-28 w-full" />
            <Skeleton className="h-24 w-full" />
          </div>
        ) : !selectedMinutes ? (
          <div className="rounded-2xl border border-dashed border-[var(--line-strong)] bg-[var(--surface-subtle)] px-6 py-10 text-center space-y-3">
            <div className="mx-auto flex h-11 w-11 items-center justify-center rounded-2xl bg-[var(--accent-soft)] text-[var(--accent)]">
              <FileText className="h-5 w-5" />
            </div>
            <div>
              <div className="text-sm font-semibold text-[var(--ink)]">还没有会议纪要</div>
              <p className="mt-1 text-xs text-[var(--muted)]">
                可在右侧上传录音或文字稿后由 AI 一键整理，也可以直接手动撰写纪要。
              </p>
            </div>
            {canCreateVersion && (
              <div className="flex flex-wrap items-center justify-center gap-2 pt-1">
                {(meeting.hasAudio || meeting.hasTranscript) && (
                  <Button size="sm" variant="primary" onClick={onRequestAiGenerate}>
                    <Sparkles className="h-3.5 w-3.5" />
                    AI 整理纪要
                  </Button>
                )}
                <Button size="sm" variant="default" onClick={() => onOpenEditor('create')}>
                  <Pencil className="h-3.5 w-3.5" />
                  手动写纪要
                </Button>
              </div>
            )}
          </div>
        ) : (
          <div className="space-y-6">
            {/* 发布元信息 */}
            {selectedMinutes.publishedAt && (
              <div className="flex items-center gap-2 text-xs text-[var(--sys-green)] bg-[var(--sys-green-soft)] rounded-xl px-3.5 py-2">
                <CheckCircle2 className="h-3.5 w-3.5 shrink-0" />
                <span>已于 {formatDateTime(selectedMinutes.publishedAt)} 确认发布（此版本只读留档）</span>
              </div>
            )}

            {/* 摘要 */}
            <div className="space-y-2">
              <div className="text-xs font-semibold text-[var(--muted)] uppercase tracking-wider">
                会议摘要
              </div>
              <div className="rounded-xl bg-[var(--surface-subtle)] border border-[var(--line)] p-4 text-[14px] leading-relaxed text-[var(--ink)] whitespace-pre-wrap">
                {selectedMinutes.summary || '（暂无摘要）'}
              </div>
            </div>

            {/* 议题与结论 */}
            <div className="space-y-2.5">
              <div className="text-xs font-semibold text-[var(--muted)] uppercase tracking-wider">
                议题与结论（{topics.length}）
              </div>
              {topics.length === 0 ? (
                <div className="text-xs text-[var(--muted)]">暂无结构化议题</div>
              ) : (
                <div className="space-y-2.5">
                  {topics.map((t, idx) => (
                    <div
                      key={idx}
                      className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-3.5 space-y-1.5"
                    >
                      <div className="flex items-start justify-between gap-2">
                        <div className="text-[14px] font-semibold text-[var(--ink)]">
                          {idx + 1}. {t.title || '未命名议题'}
                        </div>
                        {t.sourceFiles && t.sourceFiles.length > 0 && (
                          <span className="rounded-full bg-[var(--surface)] border border-[var(--line)] px-2 py-0.5 text-[10.5px] text-[var(--muted)] shrink-0">
                            {t.sourceFiles.join(' / ')}
                          </span>
                        )}
                      </div>
                      <p className="text-[13.5px] leading-relaxed text-[var(--ink-2)] whitespace-pre-wrap">
                        {t.conclusion || '—'}
                      </p>
                    </div>
                  ))}
                </div>
              )}
            </div>

            {/* 关键决策 */}
            <div className="space-y-2.5">
              <div className="text-xs font-semibold text-[var(--muted)] uppercase tracking-wider">
                决策点与依据（{decisions.length}）
              </div>
              {decisions.length === 0 ? (
                <div className="text-xs text-[var(--muted)]">暂无决策点</div>
              ) : (
                <div className="space-y-2">
                  {decisions.map((d, idx) => (
                    <div
                      key={idx}
                      className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] px-4 py-3 space-y-1.5"
                    >
                      <div className="flex items-start justify-between gap-2">
                        <div className="text-[13.5px] font-medium text-[var(--ink)]">
                          • {d.content}
                        </div>
                        {d.sourceFiles && d.sourceFiles.length > 0 && (
                          <span className="rounded-full bg-[var(--surface)] border border-[var(--line)] px-2 py-0.5 text-[10.5px] text-[var(--muted)] shrink-0">
                            {d.sourceFiles.join(' / ')}
                          </span>
                        )}
                      </div>
                      {d.quote && (
                        <blockquote className="border-l-2 border-[var(--accent)] pl-2.5 text-xs text-[var(--muted)] italic">
                          “{d.quote}”
                        </blockquote>
                      )}
                    </div>
                  ))}
                </div>
              )}
            </div>

            {/* 跨文件冲突提示 */}
            {conflicts.length > 0 && (
              <div className="rounded-xl border border-[color-mix(in_srgb,var(--sys-amber)_35%,transparent)] bg-[var(--sys-amber-soft)] p-3.5 space-y-1.5">
                <div className="text-xs font-semibold text-[var(--sys-amber)]">
                  跨文件表述冲突提醒（{conflicts.length}）
                </div>
                {conflicts.map((c, i) => (
                  <div key={i} className="text-xs text-[var(--ink-2)]">
                    • {c.topic ? `${c.topic}：` : ''}
                    {c.detail || c.description || JSON.stringify(c)}
                  </div>
                ))}
              </div>
            )}

            {/* 分块缺口提醒 */}
            {gaps.length > 0 && (
              <div className="rounded-xl border border-[color-mix(in_srgb,var(--sys-amber)_35%,transparent)] bg-[var(--sys-amber-soft)] p-3.5 text-xs text-[var(--ink-2)]">
                <span className="font-semibold text-[var(--sys-amber)]">未处理片段提醒：</span>
                以下分块抽取失败，未纳入本次纪要：
                {gaps
                  .map((g) => `第 ${g.chunkIndex ?? '?'}/${g.total ?? '?'} 段`)
                  .join('、')}
              </div>
            )}

            {/* 来源文件 */}
            {sourceFiles.length > 0 && (
              <div className="pt-2 border-t border-[var(--line)] flex flex-wrap items-center gap-1.5 text-xs text-[var(--muted)]">
                <span className="font-medium">来源文件：</span>
                {sourceFiles.map((sf, i) => (
                  <Badge key={i} tone={sf.status === 'FAILED' ? 'red' : 'gray'}>
                    {sf.fileName}
                    {sf.status === 'FAILED' ? '（失败）' : ''}
                  </Badge>
                ))}
              </div>
            )}
          </div>
        )}
      </div>
    </section>
  );
}
