import { Pause, Play, Square, Trash2, UploadCloud } from 'lucide-react';
import { useAuthStore } from '@/stores/useAuthStore';
import { useRecorderStore } from '@/stores/useRecorderStore';
import { Button } from '@/components/ui/button';

function formatElapsed(sec: number): string {
  const m = Math.floor(sec / 60);
  const s = sec % 60;
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
}

export function RecordingBar() {
  const { active, paused, uploading, meetingTitle, elapsedSec, togglePause, stop } =
    useRecorderStore();
  const user = useAuthStore((s) => s.user);

  if (!active && !uploading) return null;

  return (
    <div className="fixed bottom-4 left-1/2 -translate-x-1/2 z-40 rounded-full glass-modal px-4 py-2 flex items-center gap-3 max-w-[94vw]">
      {uploading ? (
        <div className="flex items-center gap-2 px-2 py-1 text-xs font-medium text-[var(--ink)]">
          <UploadCloud className="h-4 w-4 text-[var(--accent)] animate-pulse" />
          <span>正在上传录音文件…</span>
        </div>
      ) : (
        <>
          <span className="inline-flex h-2.5 w-2.5 rounded-full bg-[var(--sys-red)] animate-pulse shrink-0" />
          <span className="text-xs font-semibold tabular-nums text-[var(--ink)]">
            {formatElapsed(elapsedSec)}
          </span>
          <span className="text-xs text-[var(--muted)] truncate max-w-[160px] hidden sm:inline">
            {meetingTitle}
          </span>
          <div className="h-4 w-px bg-[var(--line)]" />
          <Button size="sm" variant="subtle" onClick={togglePause}>
            {paused ? <Play className="h-3 w-3" /> : <Pause className="h-3 w-3" />}
            {paused ? '继续' : '暂停'}
          </Button>
          <Button
            size="sm"
            variant="primary"
            onClick={() => user && void stop(true, user.id)}
          >
            <Square className="h-3 w-3" />
            停止并保存
          </Button>
          <Button
            size="sm"
            variant="ghost"
            title="放弃本次录音"
            onClick={() => user && void stop(false, user.id)}
          >
            <Trash2 className="h-3.5 w-3.5 text-[var(--sys-red)]" />
          </Button>
        </>
      )}
    </div>
  );
}
