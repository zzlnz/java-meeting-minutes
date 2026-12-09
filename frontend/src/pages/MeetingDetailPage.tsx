import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useNavigate, useParams } from 'react-router-dom';
import {
  ArrowLeft,
  Ban,
  FileAudio,
  FileText,
  Info,
  Mic,
  MoreHorizontal,
  Pencil,
  Play,
  Sparkles,
  Square,
  Trash2,
} from 'lucide-react';
import { toast } from 'sonner';
import { aiApi, aiTaskApi, fileApi, meetingApi, minutesApi, orgApi, todoApi } from '@/lib/api';
import { cn, formatDateTime } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import { useRecorderStore } from '@/stores/useRecorderStore';
import { useTaskStore } from '@/stores/useTaskStore';
import {
  MEETING_STATUS_META,
  type MeetingMinutesVO,
  type MeetingVO,
} from '@/types/api';
import { FilesInspectorTab } from '@/components/meeting-detail/FilesInspectorTab';
import { InfoInspectorTab } from '@/components/meeting-detail/InfoInspectorTab';
import { MeetingTodosSection } from '@/components/meeting-detail/MeetingTodosSection';
import { MinutesEditorModal } from '@/components/meeting-detail/MinutesEditorModal';
import { MinutesSection } from '@/components/meeting-detail/MinutesSection';
import { TranscriptInspectorTab } from '@/components/meeting-detail/TranscriptInspectorTab';
import { DeleteMeetingDialog } from '@/components/meetings/DeleteMeetingDialog';
import { MeetingFormModal } from '@/components/meetings/MeetingFormModal';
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
import { Skeleton } from '@/components/ui/skeleton';

type InspectorTab = 'files' | 'transcript' | 'info';

export function MeetingDetailPage() {
  const { id } = useParams();
  const meetingId = Number(id);
  const navigate = useNavigate();
  const user = useAuthStore((s) => s.user);
  const queryClient = useQueryClient();

  const tasksMap = useTaskStore((s) => s.tasks);
  const trackTask = useTaskStore((s) => s.trackTask);

  const recActive = useRecorderStore((s) => s.active);
  const recMeetingId = useRecorderStore((s) => s.meetingId);
  const startRecording = useRecorderStore((s) => s.start);
  const stopRecording = useRecorderStore((s) => s.stop);

  const [inspectorTab, setInspectorTab] = useState<InspectorTab>('files');
  const [selectedAudioFileId, setSelectedAudioFileId] = useState<number | null>(null);
  const [selectedVersionId, setSelectedVersionId] = useState<number | null>(null);
  const [moreOpen, setMoreOpen] = useState(false);

  const [editModalOpen, setEditModalOpen] = useState(false);
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [editorState, setEditorState] = useState<{
    open: boolean;
    mode: 'create' | 'edit' | 'newVersion';
  }>({ open: false, mode: 'create' });

  const [confirmAction, setConfirmAction] = useState<
    | { type: 'finish' }
    | { type: 'cancel' }
    | { type: 'askRecord' }
    | { type: 'publish'; minutes: MeetingMinutesVO }
    | { type: 'aiConfirm' }
    | null
  >(null);

  const {
    data: meeting,
    isLoading: loadingMeeting,
    error: meetingError,
  } = useQuery({
    queryKey: ['meeting', meetingId],
    queryFn: () => meetingApi.detail(meetingId),
    enabled: Number.isFinite(meetingId) && meetingId > 0,
  });

  const { data: versions = [], isLoading: loadingMinutes } = useQuery({
    queryKey: ['meeting', meetingId, 'minutesVersions'],
    queryFn: () => minutesApi.versions(meetingId),
    enabled: !!meeting,
  });

  const { data: todosPage, isLoading: loadingTodos } = useQuery({
    queryKey: ['meeting', meetingId, 'todos'],
    queryFn: () => todoApi.page({ page: 1, size: 100, meetingId }),
    enabled: !!meeting,
  });

  const { data: filesPage, isLoading: loadingFiles } = useQuery({
    queryKey: ['meeting', meetingId, 'files'],
    queryFn: () => fileApi.page({ meetingId, page: 1, size: 100 }),
    enabled: !!meeting,
  });

  const { data: usersPage } = useQuery({
    queryKey: ['org', 'users'],
    queryFn: () => orgApi.userPage(1, 200),
    staleTime: 60_000,
  });

  const { data: latestTaskData } = useQuery({
    queryKey: ['meeting', meetingId, 'latestTask'],
    queryFn: () => aiTaskApi.latest(meetingId),
    enabled: !!meeting,
  });

  const { data: aiStatus } = useQuery({
    queryKey: ['ai', 'status'],
    queryFn: aiApi.status,
    staleTime: 30_000,
  });

  useEffect(() => {
    if (versions.length > 0) {
      if (!selectedVersionId || !versions.some((v) => v.id === selectedVersionId)) {
        setSelectedVersionId(versions[0].id);
      }
    } else {
      setSelectedVersionId(null);
    }
  }, [versions, selectedVersionId]);

  useEffect(() => {
    if (latestTaskData && !tasksMap[latestTaskData.taskNo]) {
      // 如果服务端有活跃任务，自动接入全局轮询
      if (['QUEUED', 'TRANSCRIBING', 'SEGMENTING', 'EXTRACTING', 'MERGING', 'NORMALIZING'].includes(latestTaskData.status)) {
        trackTask(latestTaskData);
      }
    }
  }, [latestTaskData, tasksMap, trackTask]);

  const statusMutation = useMutation({
    mutationFn: async (target: 'ONGOING' | 'FINISHED' | 'CANCELLED') => {
      if (!user || !meeting) return target;
      if ((target === 'FINISHED' || target === 'CANCELLED') && recActive && recMeetingId === meeting.id) {
        await stopRecording(target === 'FINISHED', user.id);
      }
      await meetingApi.changeStatus(meeting.id, target, user.id);
      return target;
    },
    onSuccess: (target) => {
      setConfirmAction(null);
      toast.success(target === 'CANCELLED' ? '会议已取消' : '会议状态已更新');
      queryClient.invalidateQueries({ queryKey: ['meeting', meetingId] });
      queryClient.invalidateQueries({ queryKey: ['meetings'] });
      queryClient.invalidateQueries({ queryKey: ['home'] });
      if (target === 'ONGOING') {
        setConfirmAction({ type: 'askRecord' });
      }
    },
    onError: (err: Error) => toast.error(err.message || '状态更新失败'),
  });

  const publishMutation = useMutation({
    mutationFn: async (minutesId: number) => minutesApi.publish(minutesId, user!.id),
    onSuccess: () => {
      setConfirmAction(null);
      toast.success('纪要已确认发布并通知参会人');
      queryClient.invalidateQueries({ queryKey: ['meeting', meetingId] });
      queryClient.invalidateQueries({ queryKey: ['meetings'] });
      queryClient.invalidateQueries({ queryKey: ['home'] });
    },
    onError: (err: Error) => toast.error(err.message || '发布失败'),
  });

  const aiCreateMutation = useMutation({
    mutationFn: async () => aiTaskApi.create(meetingId, user!.id),
    onSuccess: (task) => {
      setConfirmAction(null);
      toast.success('已启动 AI 纪要整理任务');
      trackTask(task);
      queryClient.invalidateQueries({ queryKey: ['meeting', meetingId] });
    },
    onError: (err: Error) => toast.error(err.message || '无法启动整理'),
  });

  if (!user) return null;

  if (meetingError) {
    return (
      <div className="max-w-2xl mx-auto py-12">
        <div className="surface-card rounded-2xl p-8 text-center space-y-4">
          <div className="text-base font-semibold text-[var(--ink)]">会议不存在或已被删除</div>
          <Button variant="primary" onClick={() => navigate('/meetings')}>
            <ArrowLeft className="h-4 w-4" />
            返回会议管理
          </Button>
        </div>
      </div>
    );
  }

  if (loadingMeeting || !meeting) {
    return (
      <div className="space-y-5">
        <Skeleton className="h-16 w-full" />
        <div className="grid grid-cols-1 xl:grid-cols-[1.28fr_0.88fr] gap-5">
          <div className="space-y-5">
            <Skeleton className="h-72 w-full" />
            <Skeleton className="h-56 w-full" />
          </div>
          <Skeleton className="h-96 w-full" />
        </div>
      </div>
    );
  }

  const files = filesPage?.records ?? [];
  const todos = todosPage?.records ?? [];
  const users = usersPage?.records ?? [];
  const selectedMinutes = versions.find((v) => v.id === selectedVersionId) ?? versions[0] ?? null;

  // 若 TaskStore 中已有该会议最新进度，优先展示实时状态
  const trackedForMeeting = Object.values(tasksMap)
    .filter((t) => Number(t.meetingId) === meeting.id)
    .at(-1);
  const activeTask = trackedForMeeting ?? latestTaskData ?? null;

  const isAdminOrOrg = user.role === 'ADMIN' || Number(meeting.organizerId) === Number(user.id);
  const canEditMeeting = isAdminOrOrg && meeting.status !== 'PUBLISHED';
  const canCreateMinutes = isAdminOrOrg;
  const canEditCurrentMinutes =
    !!selectedMinutes &&
    selectedMinutes.confirmStatus !== 'PUBLISHED' &&
    (isAdminOrOrg || Number(selectedMinutes.createdBy) === Number(user.id));

  const statusMeta = MEETING_STATUS_META[meeting.status] ?? {
    label: meeting.status,
    tone: 'gray' as const,
  };

  const recordingThis = recActive && recMeetingId === meeting.id;

  const triggerAiGenerate = () => {
    if (!meeting.hasTranscript && meeting.hasAudio) {
      setConfirmAction({ type: 'aiConfirm' });
    } else {
      aiCreateMutation.mutate();
    }
  };

  const renderPrimaryAction = (m: MeetingVO) => {
    if (m.status === 'CANCELLED') return null;
    if (m.status === 'DRAFT' && canEditMeeting) {
      return (
        <Button
          variant="primary"
          disabled={statusMutation.isPending}
          onClick={() => statusMutation.mutate('ONGOING')}
        >
          <Play className="h-3.5 w-3.5" />
          开始会议
        </Button>
      );
    }
    if (m.status === 'ONGOING' && canEditMeeting) {
      return (
        <Button
          variant="primary"
          disabled={statusMutation.isPending}
          onClick={() => setConfirmAction({ type: 'finish' })}
        >
          <Square className="h-3.5 w-3.5" />
          结束会议
        </Button>
      );
    }
    if (m.status === 'FINISHED' || m.status === 'MINUTES_PENDING') {
      if (!selectedMinutes && canEditMeeting) {
        if (m.hasAudio || m.hasTranscript) {
          return (
            <Button variant="primary" onClick={triggerAiGenerate}>
              <Sparkles className="h-3.5 w-3.5" />
              整理纪要
            </Button>
          );
        }
        return (
          <Button variant="primary" onClick={() => setInspectorTab('files')}>
            去右侧上传录音/文字稿
          </Button>
        );
      }
      if (selectedMinutes && selectedMinutes.confirmStatus === 'DRAFT' && canEditCurrentMinutes) {
        return (
          <Button
            variant="primary"
            onClick={() => setConfirmAction({ type: 'publish', minutes: selectedMinutes })}
          >
            确认并发布纪要
          </Button>
        );
      }
    }
    return null;
  };

  return (
    <div className="space-y-5">
      {/* 顶部控制头 */}
      <div className="surface-card rounded-2xl px-5 py-4 flex flex-col md:flex-row md:items-center justify-between gap-4">
        <div className="min-w-0 space-y-1">
          <div className="flex items-center gap-2.5 flex-wrap">
            <button
              type="button"
              onClick={() => navigate('/meetings')}
              className="inline-flex items-center gap-1 rounded-full border border-[var(--line)] bg-[var(--surface-subtle)] px-2.5 py-1 text-xs font-medium text-[var(--ink-2)] hover:bg-[var(--surface-hover)] cursor-pointer"
            >
              <ArrowLeft className="h-3.5 w-3.5" />
              目录
            </button>
            <h1 className="text-[20px] sm:text-[22px] font-semibold tracking-tight text-[var(--ink)] truncate">
              {meeting.title}
            </h1>
            <Badge tone={statusMeta.tone}>{statusMeta.label}</Badge>
          </div>
          <div className="text-xs text-[var(--muted)] flex flex-wrap items-center gap-2">
            <span>{meeting.deptName || '不限部门'}</span>
            <span>·</span>
            <span>发起人 {meeting.organizerName || '—'}</span>
            <span>·</span>
            <span>开始 {formatDateTime(meeting.startTime)}</span>
            {meeting.endTime && (
              <>
                <span>·</span>
                <span>结束 {formatDateTime(meeting.endTime)}</span>
              </>
            )}
          </div>
        </div>

        {/* 右侧操作按钮组 */}
        <div className="flex items-center gap-2 flex-wrap shrink-0 relative">
          {renderPrimaryAction(meeting)}

          {meeting.status === 'ONGOING' && canEditMeeting && (
            <Button
              variant={recordingThis ? 'danger' : 'default'}
              onClick={() => {
                if (recordingThis) {
                  void stopRecording(true, user.id);
                } else {
                  void startRecording(meeting.id, meeting.title);
                }
              }}
            >
              <Mic className="h-3.5 w-3.5" />
              {recordingThis ? '停止并保存录音' : '开始录音'}
            </Button>
          )}

          {/* 更多操作下拉 */}
          {isAdminOrOrg && (
            <div className="relative">
              <Button
                variant="glass"
                onClick={() => setMoreOpen((o) => !o)}
                aria-label="更多操作"
              >
                <MoreHorizontal className="h-4 w-4" />
                更多
              </Button>
              {moreOpen && (
                <>
                  <div className="fixed inset-0 z-30" onClick={() => setMoreOpen(false)} />
                  <div className="absolute right-0 top-[calc(100%+8px)] z-40 w-44 rounded-2xl glass-modal p-1.5 space-y-0.5">
                    {canEditMeeting && (
                      <button
                        type="button"
                        onClick={() => {
                          setMoreOpen(false);
                          setEditModalOpen(true);
                        }}
                        className="w-full flex items-center gap-2 rounded-xl px-3 py-2 text-xs font-medium text-[var(--ink)] hover:bg-[var(--surface-hover)] cursor-pointer"
                      >
                        <Pencil className="h-3.5 w-3.5" />
                        编辑会议信息
                      </button>
                    )}
                    {!selectedMinutes &&
                      canCreateMinutes &&
                      ['FINISHED', 'MINUTES_PENDING', 'PUBLISHED'].includes(meeting.status) && (
                        <button
                          type="button"
                          onClick={() => {
                            setMoreOpen(false);
                            setEditorState({ open: true, mode: 'create' });
                          }}
                          className="w-full flex items-center gap-2 rounded-xl px-3 py-2 text-xs font-medium text-[var(--ink)] hover:bg-[var(--surface-hover)] cursor-pointer"
                        >
                          <FileText className="h-3.5 w-3.5" />
                          手动写纪要
                        </button>
                      )}
                    {canCreateMinutes &&
                      ['FINISHED', 'MINUTES_PENDING'].includes(meeting.status) &&
                      (meeting.hasAudio || meeting.hasTranscript) && (
                        <button
                          type="button"
                          onClick={() => {
                            setMoreOpen(false);
                            triggerAiGenerate();
                          }}
                          className="w-full flex items-center gap-2 rounded-xl px-3 py-2 text-xs font-medium text-[var(--ink)] hover:bg-[var(--surface-hover)] cursor-pointer"
                        >
                          <Sparkles className="h-3.5 w-3.5 text-[var(--accent)]" />
                          重新整理纪要
                        </button>
                      )}
                    {canEditMeeting && ['DRAFT', 'ONGOING'].includes(meeting.status) && (
                      <button
                        type="button"
                        onClick={() => {
                          setMoreOpen(false);
                          setConfirmAction({ type: 'cancel' });
                        }}
                        className="w-full flex items-center gap-2 rounded-xl px-3 py-2 text-xs font-medium text-[var(--sys-amber)] hover:bg-[var(--sys-amber-soft)] cursor-pointer"
                      >
                        <Ban className="h-3.5 w-3.5" />
                        取消会议
                      </button>
                    )}
                    <button
                      type="button"
                      onClick={() => {
                        setMoreOpen(false);
                        setDeleteOpen(true);
                      }}
                      className="w-full flex items-center gap-2 rounded-xl px-3 py-2 text-xs font-medium text-[var(--sys-red)] hover:bg-[var(--sys-red-soft)] cursor-pointer"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                      删除会议
                    </button>
                  </div>
                </>
              )}
            </div>
          )}
        </div>
      </div>

      {/* 左右双栏固定对照主体 */}
      <div className="grid grid-cols-1 xl:grid-cols-[minmax(0,1.28fr)_minmax(380px,0.88fr)] gap-5 items-start">
        {/* 左主栏：会议纪要 + 关联待办 */}
        <div className="space-y-5 min-w-0">
          <MinutesSection
            meeting={meeting}
            versions={versions}
            selectedMinutes={selectedMinutes}
            selectedId={selectedVersionId}
            onSelectVersion={setSelectedVersionId}
            isLoading={loadingMinutes}
            latestTask={activeTask}
            canEditMinutes={canEditCurrentMinutes}
            canCreateVersion={canCreateMinutes}
            canPublish={isAdminOrOrg}
            onOpenEditor={(mode) => setEditorState({ open: true, mode })}
            onRequestPublish={(minutes) => setConfirmAction({ type: 'publish', minutes })}
            onRequestAiGenerate={triggerAiGenerate}
          />

          <MeetingTodosSection
            meeting={meeting}
            todos={todos}
            users={users}
            isLoading={loadingTodos}
            minutesId={selectedMinutes?.id}
          />
        </div>

        {/* 右侧固定对照 Inspector 面板 */}
        <aside className="xl:sticky xl:top-16 xl:max-h-[calc(100vh-5.25rem)] flex flex-col overflow-hidden rounded-2xl surface-card">
          {/* Liquid Glass 胶囊分段栏 */}
          <div className="p-3 border-b border-[var(--line)] bg-[var(--glass-bg-subtle)] backdrop-blur-md shrink-0">
            <div className="grid grid-cols-3 gap-1 rounded-full bg-[var(--surface-subtle)] p-1 border border-[var(--line)]">
              {(
                [
                  { id: 'files', label: `文件 (${files.length})`, icon: FileAudio },
                  { id: 'transcript', label: '转写全文', icon: FileText },
                  { id: 'info', label: '会议信息', icon: Info },
                ] as const
              ).map(({ id: tabId, label, icon: Icon }) => {
                const active = inspectorTab === tabId;
                return (
                  <button
                    key={tabId}
                    type="button"
                    onClick={() => setInspectorTab(tabId)}
                    className={cn(
                      'flex items-center justify-center gap-1.5 h-8 rounded-full text-xs font-medium transition-all cursor-pointer',
                      active
                        ? 'bg-[var(--surface)] text-[var(--ink)] shadow-[0_1px_4px_rgba(0,0,0,0.08)]'
                        : 'text-[var(--muted)] hover:text-[var(--ink)]',
                    )}
                  >
                    <Icon className="h-3.5 w-3.5 shrink-0" />
                    <span className="truncate">{label}</span>
                  </button>
                );
              })}
            </div>
          </div>

          {/* 独立滚动内容区 */}
          <div className="p-4 overflow-y-auto flex-1">
            {inspectorTab === 'files' && (
              <FilesInspectorTab
                meeting={meeting}
                files={files}
                isLoading={loadingFiles}
                onJumpToTranscriptAudio={(fid) => {
                  setSelectedAudioFileId(fid);
                  setInspectorTab('transcript');
                }}
              />
            )}
            {inspectorTab === 'transcript' && (
              <TranscriptInspectorTab
                meeting={meeting}
                files={files}
                selectedAudioFileId={selectedAudioFileId}
                onSelectAudioFileId={setSelectedAudioFileId}
              />
            )}
            {inspectorTab === 'info' && (
              <InfoInspectorTab
                meeting={meeting}
                canEdit={canEditMeeting}
                canDelete={isAdminOrOrg}
                onEdit={() => setEditModalOpen(true)}
                onDelete={() => setDeleteOpen(true)}
              />
            )}
          </div>
        </aside>
      </div>

      {/* 纪要编辑器 */}
      <MinutesEditorModal
        open={editorState.open}
        onOpenChange={(o) => setEditorState((s) => ({ ...s, open: o }))}
        meetingId={meeting.id}
        mode={editorState.mode}
        minutes={selectedMinutes}
        canPublish={isAdminOrOrg}
      />

      {/* 编辑会议弹窗 */}
      <MeetingFormModal
        open={editModalOpen}
        onOpenChange={setEditModalOpen}
        meeting={meeting}
      />

      {/* 删除会议确认弹窗 */}
      <DeleteMeetingDialog
        meeting={deleteOpen ? meeting : null}
        onOpenChange={setDeleteOpen}
        onDeleted={() => navigate('/meetings', { replace: true })}
      />

      {/* 各类流程确认弹窗 */}
      <Dialog open={!!confirmAction} onOpenChange={(o) => !o && setConfirmAction(null)}>
        <DialogContent className="w-[min(450px,92vw)]">
          {confirmAction?.type === 'finish' && (
            <>
              <DialogHeader>
                <DialogTitle>结束会议</DialogTitle>
                <DialogDescription>结束后将自动记录实际结束时间且不可修改</DialogDescription>
              </DialogHeader>
              <p className="text-[13.5px] text-[var(--ink-2)]">
                若当前已有纪要草稿，会议将直接进入「纪要待确认」状态。确认现在结束会议？
              </p>
              <DialogFooter>
                <Button variant="ghost" onClick={() => setConfirmAction(null)}>
                  取消
                </Button>
                <Button
                  variant="primary"
                  disabled={statusMutation.isPending}
                  onClick={() => statusMutation.mutate('FINISHED')}
                >
                  确认结束
                </Button>
              </DialogFooter>
            </>
          )}

          {confirmAction?.type === 'cancel' && (
            <>
              <DialogHeader>
                <DialogTitle>取消会议</DialogTitle>
                <DialogDescription>取消后会议不再推进，已生成内容会保留</DialogDescription>
              </DialogHeader>
              <p className="text-[13.5px] text-[var(--ink-2)]">
                确认将会议 <b className="text-[var(--ink)]">「{meeting.title}」</b> 标记为已取消？
              </p>
              <DialogFooter>
                <Button variant="ghost" onClick={() => setConfirmAction(null)}>
                  暂不取消
                </Button>
                <Button
                  variant="danger"
                  disabled={statusMutation.isPending}
                  onClick={() => statusMutation.mutate('CANCELLED')}
                >
                  确认取消
                </Button>
              </DialogFooter>
            </>
          )}

          {confirmAction?.type === 'askRecord' && (
            <>
              <DialogHeader>
                <DialogTitle>会议已开始</DialogTitle>
                <DialogDescription>是否同时开启网页录音？</DialogDescription>
              </DialogHeader>
              <p className="text-[13.5px] text-[var(--ink-2)]">
                开启后将通过浏览器麦克风录制本次会议，停止后自动上传到会议文件列表。
              </p>
              <DialogFooter>
                <Button variant="ghost" onClick={() => setConfirmAction(null)}>
                  暂不录音
                </Button>
                <Button
                  variant="primary"
                  onClick={() => {
                    setConfirmAction(null);
                    void startRecording(meeting.id, meeting.title);
                  }}
                >
                  <Mic className="h-3.5 w-3.5" />
                  开始录音
                </Button>
              </DialogFooter>
            </>
          )}

          {confirmAction?.type === 'publish' && (
            <>
              <DialogHeader>
                <DialogTitle>确认并发布纪要</DialogTitle>
                <DialogDescription>发布后将站内通知参会人，且该版本变为只读</DialogDescription>
              </DialogHeader>
              <p className="text-[13.5px] text-[var(--ink-2)]">
                确认发布 <b className="text-[var(--ink)]">v{confirmAction.minutes.version}</b> 会议纪要？
              </p>
              <DialogFooter>
                <Button variant="ghost" onClick={() => setConfirmAction(null)}>
                  再检查下
                </Button>
                <Button
                  variant="primary"
                  disabled={publishMutation.isPending}
                  onClick={() => publishMutation.mutate(confirmAction.minutes.id)}
                >
                  {publishMutation.isPending ? '发布中…' : '确认发布'}
                </Button>
              </DialogFooter>
            </>
          )}

          {confirmAction?.type === 'aiConfirm' && (
            <>
              <DialogHeader>
                <DialogTitle>确认语音转写并整理纪要</DialogTitle>
                <DialogDescription>当前会议尚无转写文本，将调用 ASR 识别录音</DialogDescription>
              </DialogHeader>
              <p className="text-[13.5px] text-[var(--ink-2)]">
                将使用 <b className="text-[var(--ink)]">{aiStatus?.asrLabel || '语音转写引擎'}</b>{' '}
                转写录音「{meeting.audioName || '会议录音'}」并自动提炼纪要与待办草稿。
              </p>
              <DialogFooter>
                <Button variant="ghost" onClick={() => setConfirmAction(null)}>
                  取消
                </Button>
                <Button
                  variant="primary"
                  disabled={aiCreateMutation.isPending}
                  onClick={() => aiCreateMutation.mutate()}
                >
                  确认开始
                </Button>
              </DialogFooter>
            </>
          )}
        </DialogContent>
      </Dialog>
    </div>
  );
}
