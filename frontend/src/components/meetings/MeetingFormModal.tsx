import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { flattenDeptTree, meetingApi, orgApi } from '@/lib/api';
import { formatDateTimeForApi, nowLocalDateTimeInput, toLocalDateTimeInput } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import {
  MEETING_TEMPLATES,
  type MeetingTemplateType,
  type MeetingVO,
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
import { Select } from '@/components/ui/select';
import { ParticipantPicker } from './ParticipantPicker';

interface MeetingFormModalProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  meeting?: MeetingVO | null;
  onSuccess?: (meetingId: number, isEdit: boolean) => void;
}

export function MeetingFormModal({ open, onOpenChange, meeting, onSuccess }: MeetingFormModalProps) {
  const user = useAuthStore((s) => s.user);
  const queryClient = useQueryClient();
  const isEditing = !!meeting;

  const { data: deptTree } = useQuery({
    queryKey: ['org', 'deptTree'],
    queryFn: orgApi.deptTree,
    enabled: open,
    staleTime: 60_000,
  });

  const { data: usersPage } = useQuery({
    queryKey: ['org', 'users'],
    queryFn: () => orgApi.userPage(1, 200),
    enabled: open,
    staleTime: 60_000,
  });

  const flatDepts = useMemo(() => flattenDeptTree(deptTree ?? []), [deptTree]);
  const users = usersPage?.records ?? [];

  const [title, setTitle] = useState('');
  const [deptId, setDeptId] = useState('');
  const [templateType, setTemplateType] = useState<MeetingTemplateType>('GENERAL');
  const [startTime, setStartTime] = useState('');
  const [location, setLocation] = useState('');
  const [participantIds, setParticipantIds] = useState<number[]>([]);

  useEffect(() => {
    if (!open) return;
    if (meeting) {
      setTitle(meeting.title || '');
      setDeptId(meeting.deptId != null ? String(meeting.deptId) : '');
      setTemplateType(meeting.templateType || 'GENERAL');
      setStartTime(meeting.startTime ? toLocalDateTimeInput(meeting.startTime) : nowLocalDateTimeInput());
      setLocation(meeting.location || '');
      setParticipantIds(meeting.participantIds ?? []);
    } else {
      setTitle('');
      setDeptId(user?.deptId != null ? String(user.deptId) : '');
      setTemplateType('GENERAL');
      setStartTime(nowLocalDateTimeInput());
      setLocation('');
      const defaults = users
        .filter((u) => ['zhangsan', 'lisi', 'wangwu'].includes(u.account))
        .map((u) => u.id);
      setParticipantIds(defaults);
    }
  }, [open, meeting, user?.deptId, users.length]);

  const mutation = useMutation({
    mutationFn: async () => {
      if (!user) throw new Error('请先登录');
      const trimmedTitle = title.trim();
      if (!trimmedTitle) throw new Error('请填写会议标题');
      if (!startTime) throw new Error('请选择开始时间');

      const payload = {
        title: trimmedTitle,
        organizerId: user.id,
        deptId: deptId ? Number(deptId) : null,
        templateType,
        startTime: formatDateTimeForApi(startTime),
        location: location.trim(),
        participantIds,
      };
      if (isEditing && meeting) {
        await meetingApi.update(meeting.id, payload, user.id);
        return meeting.id;
      }
      return meetingApi.create(payload, user.id);
    },
    onSuccess: (resultId) => {
      toast.success(isEditing ? '会议信息已更新' : '会议已创建，可进入详情开始会议');
      queryClient.invalidateQueries({ queryKey: ['meetings'] });
      queryClient.invalidateQueries({ queryKey: ['home'] });
      onOpenChange(false);
      onSuccess?.(resultId, isEditing);
    },
    onError: (err: Error) => {
      toast.error(err.message || '保存会议失败');
    },
  });

  const tplMeta = MEETING_TEMPLATES[templateType] ?? MEETING_TEMPLATES.GENERAL;

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="w-[min(640px,94vw)] max-h-[90vh] p-5">
        <DialogHeader className="mb-3">
          <DialogTitle>{isEditing ? '编辑会议信息' : '新建会议'}</DialogTitle>
          <DialogDescription>
            结束时间无需预先填写，点击「结束会议」时会自动记录实际时间。
          </DialogDescription>
        </DialogHeader>

        <form
          id="meeting-form"
          className="flex-1 min-h-0 space-y-2.5 overflow-y-auto px-1.5 -mx-1.5 py-0.5"
          onSubmit={(e) => {
            e.preventDefault();
            mutation.mutate();
          }}
        >
          <div className="space-y-1">
            <label className="text-xs font-medium text-[var(--ink-2)]">会议标题</label>
            <Input
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder={tplMeta.titleHint}
              maxLength={128}
              className="h-9"
              autoFocus
            />
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
            <div className="space-y-1">
              <label className="text-xs font-medium text-[var(--ink-2)]">归属部门</label>
              <Select
                value={deptId}
                onValueChange={setDeptId}
                ariaLabel="归属部门"
                placeholder="不限部门"
                className="h-9"
                options={[
                  { value: '', label: '不限部门' },
                  ...flatDepts.map((d) => ({
                    value: String(d.id),
                    label: d.name,
                    indent: d.level,
                  })),
                ]}
              />
            </div>

            <div className="space-y-1">
              <label className="text-xs font-medium text-[var(--ink-2)]">会议模板</label>
              <Select
                value={templateType}
                onValueChange={(v) => setTemplateType(v as MeetingTemplateType)}
                ariaLabel="会议模板"
                className="h-9"
                options={(Object.keys(MEETING_TEMPLATES) as MeetingTemplateType[]).map((k) => ({
                  value: k,
                  label: MEETING_TEMPLATES[k].label,
                  description: MEETING_TEMPLATES[k].desc,
                }))}
              />
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-1.5 rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] px-2.5 py-1.5 text-[11.5px] text-[var(--muted)]">
            <span className="font-medium text-[var(--ink-2)]">纪要侧重：</span>
            {tplMeta.focus.map((item) => (
              <span
                key={item}
                className="rounded-full bg-[var(--surface)] border border-[var(--line)] px-2 py-0.5 text-[11px] leading-tight text-[var(--ink-2)]"
              >
                {item}
              </span>
            ))}
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
            <div className="space-y-1">
              <label className="text-xs font-medium text-[var(--ink-2)]">开始时间</label>
              <Input
                type="datetime-local"
                value={startTime}
                onChange={(e) => setStartTime(e.target.value)}
                className="h-9"
              />
            </div>

            <div className="space-y-1">
              <label className="text-xs font-medium text-[var(--ink-2)]">会议地点</label>
              <Input
                value={location}
                onChange={(e) => setLocation(e.target.value)}
                placeholder="例如：3F 会议室"
                maxLength={128}
                className="h-9"
              />
            </div>
          </div>

          <ParticipantPicker
            deptTree={deptTree ?? []}
            users={users}
            value={participantIds}
            onChange={setParticipantIds}
            currentDeptId={deptId ? Number(deptId) : user?.deptId ?? null}
          />
        </form>

        <DialogFooter className="mt-3 pt-3 shrink-0">
          <Button variant="ghost" onClick={() => onOpenChange(false)}>
            取消
          </Button>
          <Button type="submit" form="meeting-form" variant="primary" disabled={mutation.isPending}>
            {mutation.isPending ? '保存中…' : isEditing ? '保存修改' : '创建会议'}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
