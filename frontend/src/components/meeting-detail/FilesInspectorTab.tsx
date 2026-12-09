import { useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Eye,
  FileAudio,
  FileText,
  Play,
  Sparkles,
  Tag,
  Trash2,
  UploadCloud,
} from 'lucide-react';
import { toast } from 'sonner';
import { aiApi, computeFileSha256, fileApi } from '@/lib/api';
import { cn } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import { useTaskStore } from '@/stores/useTaskStore';
import {
  AI_RUNNING_STATUSES,
  FILE_PARSE_STATUS_META,
  type BatchPrecheckVO,
  type FileTextVO,
  type FileVO,
  type MeetingVO,
  type UploadDuplicateCheckVO,
} from '@/types/api';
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
import { Skeleton } from '@/components/ui/skeleton';

interface FilesInspectorTabProps {
  meeting: MeetingVO;
  files: FileVO[];
  isLoading: boolean;
  onJumpToTranscriptAudio: (fileId: number) => void;
}

export function FilesInspectorTab({
  meeting,
  files,
  isLoading,
  onJumpToTranscriptAudio,
}: FilesInspectorTabProps) {
  const user = useAuthStore((s) => s.user);
  const trackTask = useTaskStore((s) => s.trackTask);
  const queryClient = useQueryClient();
  const fileInputRef = useRef<HTMLInputElement>(null);

  const [categoryFilter, setCategoryFilter] = useState<'ALL' | 'AUDIO' | 'TEXT'>('ALL');
  const [keyword, setKeyword] = useState('');
  const [selectedIds, setSelectedIds] = useState<number[]>([]);
  const [dragOver, setDragOver] = useState(false);

  const [dupState, setDupState] = useState<{
    files: File[];
    check: UploadDuplicateCheckVO;
  } | null>(null);

  const [tagTarget, setTagTarget] = useState<FileVO | null>(null);
  const [tagInput, setTagInput] = useState('');

  const [previewTarget, setPreviewTarget] = useState<FileVO | null>(null);
  const [previewTextData, setPreviewTextData] = useState<FileTextVO | null>(null);
  const [previewLoading, setPreviewLoading] = useState(false);

  const [parseAudioConfirm, setParseAudioConfirm] = useState<FileVO | null>(null);
  const [batchPrecheck, setBatchPrecheck] = useState<{
    data: BatchPrecheckVO;
    fileIds: number[] | null;
  } | null>(null);

  const { data: aiStatus } = useQuery({
    queryKey: ['ai', 'status'],
    queryFn: aiApi.status,
    staleTime: 30_000,
  });

  const canManage =
    !!user && (user.role === 'ADMIN' || Number(meeting.organizerId) === Number(user.id));

  const filteredFiles = useMemo(() => {
    const kw = keyword.trim().toLowerCase();
    return files.filter((f) => {
      if (categoryFilter !== 'ALL' && f.category !== categoryFilter) return false;
      if (kw && !f.originalName.toLowerCase().includes(kw)) return false;
      return true;
    });
  }, [files, categoryFilter, keyword]);

  const invalidateFiles = () => {
    queryClient.invalidateQueries({ queryKey: ['meeting', meeting.id] });
    queryClient.invalidateQueries({ queryKey: ['meetings'] });
  };

  const uploadMutation = useMutation({
    mutationFn: async ({ targetFiles, force }: { targetFiles: File[]; force: boolean }) => {
      if (!user) throw new Error('请先登录');
      return fileApi.upload(meeting.id, targetFiles, user.id, force);
    },
    onSuccess: (res) => {
      toast.success(`已上传 ${res.count} 个文件`);
      setDupState(null);
      invalidateFiles();
    },
    onError: (err: Error) => toast.error(err.message || '上传失败'),
  });

  const handleFilesSelected = async (incoming: FileList | File[] | null) => {
    if (!incoming || !user) return;
    const list = Array.from(incoming);
    if (list.length === 0) return;

    try {
      const candidates = await Promise.all(
        list.map(async (f) => ({
          originalName: f.name,
          fileSize: f.size,
          contentHash: await computeFileSha256(f),
        })),
      );
      const check = await fileApi.checkDuplicate(meeting.id, candidates, user.id);
      if (check?.hasDuplicates && check.duplicates.length > 0) {
        setDupState({ files: list, check });
        return;
      }
    } catch {
      // 预查重失败不阻塞直接上传，由后端兜底
    }
    uploadMutation.mutate({ targetFiles: list, force: false });
  };

  const parseMutation = useMutation({
    mutationFn: async (fileId: number) => {
      if (!user) throw new Error('请先登录');
      return fileApi.parse(fileId, user.id);
    },
    onSuccess: (task) => {
      toast.success('已启动 AI 整理任务');
      setParseAudioConfirm(null);
      trackTask(task);
      invalidateFiles();
    },
    onError: (err: Error) => toast.error(err.message || '启动解析失败'),
  });

  const batchPrecheckMutation = useMutation({
    mutationFn: async (ids: number[] | null) => {
      if (!user) throw new Error('请先登录');
      const data = await fileApi.batchPrecheck(meeting.id, ids, user.id);
      return { data, fileIds: ids };
    },
    onSuccess: (res) => setBatchPrecheck(res),
    onError: (err: Error) => toast.error(err.message || '批量预检失败'),
  });

  const batchParseMutation = useMutation({
    mutationFn: async () => {
      if (!user || !batchPrecheck) throw new Error('参数缺失');
      return fileApi.batchParse(meeting.id, batchPrecheck.fileIds, user.id);
    },
    onSuccess: (task) => {
      toast.success('已创建批量整理任务');
      setBatchPrecheck(null);
      setSelectedIds([]);
      trackTask(task);
      invalidateFiles();
    },
    onError: (err: Error) => toast.error(err.message || '启动批量任务失败'),
  });

  const deleteMutation = useMutation({
    mutationFn: async (id: number) => fileApi.delete(id, user!.id),
    onSuccess: () => {
      toast.success('文件已删除');
      invalidateFiles();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const batchDeleteMutation = useMutation({
    mutationFn: async () => fileApi.batchDelete(selectedIds, user!.id),
    onSuccess: (res) => {
      toast.success(`已删除 ${res.count} 个文件`);
      setSelectedIds([]);
      invalidateFiles();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const updateTagMutation = useMutation({
    mutationFn: async () => {
      if (!tagTarget || !user) return;
      const tags = tagInput
        .split(/[,，\s]+/)
        .map((s) => s.trim())
        .filter(Boolean)
        .slice(0, 5);
      await fileApi.updateTags(tagTarget.id, tags, user.id);
    },
    onSuccess: () => {
      toast.success('文件标签已更新');
      setTagTarget(null);
      invalidateFiles();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const openPreview = async (f: FileVO) => {
    if (f.category === 'AUDIO') {
      onJumpToTranscriptAudio(f.id);
      return;
    }
    setPreviewTarget(f);
    setPreviewTextData(null);
    setPreviewLoading(true);
    try {
      const res = await fileApi.text(f.id);
      setPreviewTextData(res);
    } catch (ex) {
      toast.error(ex instanceof Error ? ex.message : '读取预览失败');
    } finally {
      setPreviewLoading(false);
    }
  };

  const toggleSelect = (id: number) => {
    setSelectedIds((prev) =>
      prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id],
    );
  };

  const allChecked =
    filteredFiles.length > 0 && filteredFiles.every((f) => selectedIds.includes(f.id));

  const asrEngineLabel = aiStatus?.asrLabel
    ? `${aiStatus.asrLabel}${aiStatus.asrModel ? `（${aiStatus.asrModel}）` : ''}`
    : '当前配置的语音识别引擎';

  return (
    <div className="space-y-4">
      {/* 拖拽上传区 */}
      {canManage && (
        <div
          onDragOver={(e) => {
            e.preventDefault();
            setDragOver(true);
          }}
          onDragLeave={() => setDragOver(false)}
          onDrop={(e) => {
            e.preventDefault();
            setDragOver(false);
            void handleFilesSelected(e.dataTransfer.files);
          }}
          onClick={() => fileInputRef.current?.click()}
          className={cn(
            'rounded-2xl border-2 border-dashed p-4 text-center transition-all cursor-pointer select-none',
            dragOver
              ? 'border-[var(--accent)] bg-[var(--accent-soft)]'
              : 'border-[var(--line-strong)] bg-[var(--surface-subtle)] hover:border-[var(--accent)]',
          )}
        >
          <input
            ref={fileInputRef}
            type="file"
            multiple
            accept=".mp3,.m4a,.wav,.aac,.amr,.txt,.md"
            className="hidden"
            onChange={(e) => {
              void handleFilesSelected(e.target.files);
              e.target.value = '';
            }}
          />
          <UploadCloud className="mx-auto h-5.5 w-5.5 text-[var(--accent)]" />
          <div className="mt-1.5 text-xs font-semibold text-[var(--ink)]">
            {uploadMutation.isPending ? '正在上传…' : '拖拽或点击上传录音 / 文字稿'}
          </div>
          <div className="mt-0.5 text-[11px] text-[var(--muted)]">
            支持 mp3 / m4a / wav / aac / amr / txt / md，上传前自动内容查重
          </div>
        </div>
      )}

      {/* 筛选与批量操作栏 */}
      <div className="space-y-2.5">
        <div className="flex items-center justify-between gap-2 flex-wrap">
          <div className="flex items-center gap-1">
            {(
              [
                ['ALL', '全部'],
                ['AUDIO', '录音'],
                ['TEXT', '文字稿'],
              ] as const
            ).map(([k, label]) => (
              <button
                key={k}
                type="button"
                onClick={() => setCategoryFilter(k)}
                className={cn(
                  'rounded-full px-2.5 py-1 text-[11.5px] font-medium transition-colors cursor-pointer',
                  categoryFilter === k
                    ? 'bg-[var(--accent)] text-white'
                    : 'bg-[var(--surface-subtle)] text-[var(--ink-2)] hover:bg-[var(--surface-hover)]',
                )}
              >
                {label}
              </button>
            ))}
          </div>

          <Input
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            placeholder="筛选文件名…"
            className="h-8 w-36 text-xs rounded-full"
          />
        </div>

        {canManage && files.length > 0 && (
          <div className="flex items-center justify-between gap-2 flex-wrap rounded-xl bg-[var(--surface-subtle)] border border-[var(--line)] px-3 py-2">
            <label className="flex items-center gap-2 text-xs text-[var(--ink-2)] cursor-pointer select-none">
              <input
                type="checkbox"
                checked={allChecked}
                onChange={() =>
                  setSelectedIds(allChecked ? [] : filteredFiles.map((f) => f.id))
                }
                className="h-3.5 w-3.5 accent-[var(--accent)]"
              />
              <span>已选 {selectedIds.length} 个</span>
            </label>
            <div className="flex items-center gap-1.5">
              <Button
                size="sm"
                variant="primary"
                disabled={batchPrecheckMutation.isPending}
                onClick={() =>
                  batchPrecheckMutation.mutate(selectedIds.length > 0 ? selectedIds : null)
                }
              >
                <Sparkles className="h-3 w-3" />
                {selectedIds.length > 0 ? '批量整理选中' : '整理全部'}
              </Button>
              {selectedIds.length > 0 && (
                <Button
                  size="sm"
                  variant="danger"
                  disabled={batchDeleteMutation.isPending}
                  onClick={() => batchDeleteMutation.mutate()}
                >
                  <Trash2 className="h-3 w-3" />
                  删除
                </Button>
              )}
            </div>
          </div>
        )}
      </div>

      {/* 文件列表 */}
      {isLoading ? (
        <div className="space-y-2.5">
          {[1, 2, 3].map((i) => (
            <Skeleton key={i} className="h-20 w-full" />
          ))}
        </div>
      ) : filteredFiles.length === 0 ? (
        <div className="py-8 text-center text-xs text-[var(--muted)]">
          {files.length === 0 ? '暂无会议文件，上传后即可开始转写与整理' : '没有匹配当前筛选条件的文件'}
        </div>
      ) : (
        <div className="space-y-2.5">
          {filteredFiles.map((f) => {
            const st = FILE_PARSE_STATUS_META[f.parseStatus] ?? {
              label: f.parseStatus,
              tone: 'gray' as const,
            };
            const running = AI_RUNNING_STATUSES.has(f.parseStatus);
            const isAudio = f.category === 'AUDIO';
            const checked = selectedIds.includes(f.id);
            const canDelete =
              canManage || (user && Number(f.uploadedBy) === Number(user.id));

            return (
              <div
                key={f.id}
                className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-3 space-y-2"
              >
                <div className="flex items-start gap-2.5">
                  {canManage && (
                    <input
                      type="checkbox"
                      checked={checked}
                      onChange={() => toggleSelect(f.id)}
                      className="mt-1 h-3.5 w-3.5 accent-[var(--accent)] shrink-0"
                    />
                  )}
                  <span className="mt-0.5 inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg bg-[var(--surface)] border border-[var(--line)] text-[var(--accent)]">
                    {isAudio ? <FileAudio className="h-4 w-4" /> : <FileText className="h-4 w-4" />}
                  </span>
                  <div className="min-w-0 flex-1">
                    <div className="text-[13px] font-medium text-[var(--ink)] break-all">
                      {f.originalName}
                    </div>
                    <div className="mt-0.5 flex flex-wrap items-center gap-1.5 text-[11px] text-[var(--muted)]">
                      <span>{f.fileSizeText}</span>
                      <span>·</span>
                      <Badge tone={st.tone}>{st.label}</Badge>
                      {f.asrModel && <span className="truncate max-w-[140px]">{f.asrModel}</span>}
                    </div>
                  </div>
                </div>

                {f.tags && f.tags.length > 0 && (
                  <div className="flex flex-wrap gap-1 pl-6">
                    {f.tags.map((t) => (
                      <span
                        key={t}
                        className="rounded-full bg-[var(--surface)] border border-[var(--line)] px-2 py-0.5 text-[10.5px] text-[var(--ink-2)]"
                      >
                        #{t}
                      </span>
                    ))}
                  </div>
                )}

                {f.errorMsg && (
                  <div className="pl-6 text-[11px] text-[var(--sys-red)]">{f.errorMsg}</div>
                )}

                <div className="flex items-center justify-end gap-1.5 flex-wrap pt-1">
                  <Button size="sm" variant="ghost" onClick={() => void openPreview(f)}>
                    {isAudio ? <Play className="h-3 w-3" /> : <Eye className="h-3 w-3" />}
                    {isAudio ? '播放 / 文本' : '预览'}
                  </Button>
                  {canManage && (
                    <>
                      <Button
                        size="sm"
                        variant={running ? 'subtle' : 'default'}
                        disabled={running || parseMutation.isPending}
                        onClick={() =>
                          isAudio ? setParseAudioConfirm(f) : parseMutation.mutate(f.id)
                        }
                      >
                        <Sparkles className="h-3 w-3" />
                        {running ? '整理中' : '整理'}
                      </Button>
                      <Button
                        size="sm"
                        variant="ghost"
                        title="编辑标签"
                        onClick={() => {
                          setTagTarget(f);
                          setTagInput((f.tags || []).join(', '));
                        }}
                      >
                        <Tag className="h-3 w-3" />
                      </Button>
                    </>
                  )}
                  {canDelete && (
                    <Button
                      size="sm"
                      variant="ghost"
                      title="删除文件"
                      disabled={deleteMutation.isPending}
                      onClick={() => deleteMutation.mutate(f.id)}
                    >
                      <Trash2 className="h-3 w-3 text-[var(--sys-red)]" />
                    </Button>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      )}

      {/* 重复文件上传提醒弹窗 */}
      <Dialog open={!!dupState} onOpenChange={(o) => !o && setDupState(null)}>
        <DialogContent className="w-[min(560px,94vw)]">
          <DialogHeader>
            <DialogTitle>检测到重复文件</DialogTitle>
            <DialogDescription>
              发现 {dupState?.check.duplicateCount ?? 0} 个文件与已有录音或文字稿重复，请确认上传方式
            </DialogDescription>
          </DialogHeader>
          <div className="space-y-2.5 max-h-64 overflow-y-auto">
            {dupState?.check.duplicates.map((d, idx) => (
              <div
                key={idx}
                className="rounded-xl border border-[color-mix(in_srgb,var(--sys-amber)_34%,transparent)] bg-[var(--sys-amber-soft)] p-3 text-xs space-y-1"
              >
                <div className="font-semibold text-[var(--ink)]">{d.fileName}</div>
                <div className="text-[var(--ink-2)]">{d.reason}</div>
                {d.existingCreatedAt && (
                  <div className="text-[var(--muted)]">已有记录时间：{d.existingCreatedAt}</div>
                )}
              </div>
            ))}
          </div>
          <DialogFooter className="flex-wrap">
            <Button variant="ghost" onClick={() => setDupState(null)}>
              取消
            </Button>
            {dupState &&
              (() => {
                const dupIdx = new Set(dupState.check.duplicates.map((x) => x.index));
                const uniqueFiles = dupState.files.filter((_, i) => !dupIdx.has(i));
                return uniqueFiles.length > 0 ? (
                  <Button
                    variant="default"
                    disabled={uploadMutation.isPending}
                    onClick={() => uploadMutation.mutate({ targetFiles: uniqueFiles, force: false })}
                  >
                    仅上传非重复（{uniqueFiles.length}）
                  </Button>
                ) : null;
              })()}
            <Button
              variant="primary"
              disabled={uploadMutation.isPending}
              onClick={() =>
                dupState && uploadMutation.mutate({ targetFiles: dupState.files, force: true })
              }
            >
              仍然强制上传
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 单文件音频转写手动确认弹窗 */}
      <Dialog open={!!parseAudioConfirm} onOpenChange={(o) => !o && setParseAudioConfirm(null)}>
        <DialogContent className="w-[min(460px,94vw)]">
          <DialogHeader>
            <DialogTitle>确认开始语音转写并整理</DialogTitle>
            <DialogDescription>手动确认后将调用识别引擎处理音频</DialogDescription>
          </DialogHeader>
          <div className="space-y-2 text-[13px] text-[var(--ink-2)]">
            <p>
              录音文件：<b className="text-[var(--ink)]">{parseAudioConfirm?.originalName}</b>（
              {parseAudioConfirm?.fileSizeText}）
            </p>
            <p>
              当前转写引擎：<b className="text-[var(--ink)]">{asrEngineLabel}</b>
            </p>
          </div>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setParseAudioConfirm(null)}>
              取消
            </Button>
            <Button
              variant="primary"
              disabled={parseMutation.isPending}
              onClick={() => parseAudioConfirm && parseMutation.mutate(parseAudioConfirm.id)}
            >
              {parseMutation.isPending ? '提交中…' : '确认转写并整理'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 批量整理预检弹窗 */}
      <Dialog open={!!batchPrecheck} onOpenChange={(o) => !o && setBatchPrecheck(null)}>
        <DialogContent className="w-[min(560px,94vw)]">
          <DialogHeader>
            <DialogTitle>批量生成会议纪要预检</DialogTitle>
            <DialogDescription>{batchPrecheck?.data.engineSummary}</DialogDescription>
          </DialogHeader>
          {batchPrecheck && (
            <div className="space-y-3 text-xs">
              <div className="grid grid-cols-2 sm:grid-cols-3 gap-2.5">
                <div className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-2.5">
                  <div className="text-[var(--muted)]">可处理文件</div>
                  <div className="mt-0.5 text-sm font-semibold text-[var(--ink)]">
                    {batchPrecheck.data.eligibleCount} 个（{batchPrecheck.data.totalSizeText}）
                  </div>
                </div>
                <div className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-2.5">
                  <div className="text-[var(--muted)]">语音转写预计</div>
                  <div className="mt-0.5 text-sm font-semibold text-[var(--ink)]">
                    {batchPrecheck.data.estimatedAsrText || '0 秒'}
                  </div>
                </div>
                <div className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-2.5">
                  <div className="text-[var(--muted)]">转待办预计</div>
                  <div className="mt-0.5 text-sm font-semibold text-[var(--ink)]">
                    {batchPrecheck.data.estimatedLlmText || '—'}
                  </div>
                </div>
              </div>

              <div className="rounded-xl bg-[var(--accent-soft)] px-3 py-2 text-[var(--accent)] font-medium">
                预计总耗时：{batchPrecheck.data.estimatedText}
              </div>

              {batchPrecheck.data.warnings?.map((w, i) => (
                <div
                  key={i}
                  className="rounded-xl bg-[var(--sys-amber-soft)] px-3 py-2 text-[var(--sys-amber)]"
                >
                  {w}
                </div>
              ))}

              {batchPrecheck.data.blockReason && (
                <div className="rounded-xl bg-[var(--sys-red-soft)] px-3 py-2 text-[var(--sys-red)]">
                  {batchPrecheck.data.blockReason}
                </div>
              )}
            </div>
          )}
          <DialogFooter>
            <Button variant="ghost" onClick={() => setBatchPrecheck(null)}>
              取消
            </Button>
            <Button
              variant="primary"
              disabled={!batchPrecheck?.data.canStart || batchParseMutation.isPending}
              onClick={() => batchParseMutation.mutate()}
            >
              {batchParseMutation.isPending ? '提交中…' : '开始批量整理'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 编辑标签弹窗 */}
      <Dialog open={!!tagTarget} onOpenChange={(o) => !o && setTagTarget(null)}>
        <DialogContent className="w-[min(420px,92vw)]">
          <DialogHeader>
            <DialogTitle>编辑文件标签</DialogTitle>
            <DialogDescription>{tagTarget?.originalName}</DialogDescription>
          </DialogHeader>
          <div className="space-y-1.5">
            <label className="text-xs font-medium text-[var(--ink-2)]">
              标签（逗号或空格分隔，最多 5 个）
            </label>
            <Input
              value={tagInput}
              onChange={(e) => setTagInput(e.target.value)}
              placeholder="例如：主会场, 方案评审"
              autoFocus
            />
          </div>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setTagTarget(null)}>
              取消
            </Button>
            <Button
              variant="primary"
              disabled={updateTagMutation.isPending}
              onClick={() => updateTagMutation.mutate()}
            >
              保存标签
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 纯文本文件预览弹窗 */}
      <Dialog open={!!previewTarget} onOpenChange={(o) => !o && setPreviewTarget(null)}>
        <DialogContent className="w-[min(660px,94vw)]">
          <DialogHeader>
            <DialogTitle>{previewTarget?.originalName}</DialogTitle>
            <DialogDescription>文字稿内容预览</DialogDescription>
          </DialogHeader>
          <div className="max-h-[58vh] overflow-y-auto rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-4 text-[13px] leading-relaxed text-[var(--ink)] whitespace-pre-wrap">
            {previewLoading
              ? '正在读取文件内容…'
              : previewTextData?.content || '（文件内容为空）'}
          </div>
          <DialogFooter>
            <Button variant="default" onClick={() => setPreviewTarget(null)}>
              关闭
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
