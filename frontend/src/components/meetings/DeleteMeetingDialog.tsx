import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { meetingApi } from '@/lib/api';
import { useAuthStore } from '@/stores/useAuthStore';
import { useTaskStore } from '@/stores/useTaskStore';
import type { MeetingVO } from '@/types/api';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';

interface DeleteMeetingDialogProps {
  meeting: MeetingVO | null;
  onOpenChange: (open: boolean) => void;
  onDeleted?: (id: number) => void;
}

export function DeleteMeetingDialog({ meeting, onOpenChange, onDeleted }: DeleteMeetingDialogProps) {
  const user = useAuthStore((s) => s.user);
  const queryClient = useQueryClient();

  const mutation = useMutation({
    mutationFn: async () => {
      if (!meeting || !user) return;
      await meetingApi.delete(meeting.id, user.id);
    },
    onSuccess: () => {
      if (!meeting) return;
      useTaskStore.getState().removeByMeeting(meeting.id);
      toast.success(`已删除会议「${meeting.title}」`);
      queryClient.invalidateQueries({ queryKey: ['meetings'] });
      queryClient.invalidateQueries({ queryKey: ['home'] });
      onOpenChange(false);
      onDeleted?.(meeting.id);
    },
    onError: (err: Error) => {
      toast.error(err.message || '删除会议失败');
    },
  });

  return (
    <Dialog open={!!meeting} onOpenChange={onOpenChange}>
      <DialogContent className="w-[min(440px,92vw)]">
        <DialogHeader>
          <DialogTitle>删除会议</DialogTitle>
          <DialogDescription>此操作不可撤销</DialogDescription>
        </DialogHeader>
        <p className="text-[13.5px] leading-relaxed text-[var(--ink-2)]">
          确认永久删除会议 <b className="text-[var(--ink)]">「{meeting?.title}」</b>？
          该会议的录音文件、转写全文、会议纪要及关联待办将一并清理。
        </p>
        <DialogFooter>
          <Button variant="ghost" onClick={() => onOpenChange(false)}>
            取消
          </Button>
          <Button
            variant="danger"
            disabled={mutation.isPending}
            onClick={() => mutation.mutate()}
          >
            {mutation.isPending ? '删除中…' : '确认删除'}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
