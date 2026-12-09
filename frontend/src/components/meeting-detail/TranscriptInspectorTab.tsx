import { useEffect, useMemo, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Copy, FileAudio, Sparkles } from 'lucide-react';
import { toast } from 'sonner';
import { fileApi, meetingApi } from '@/lib/api';
import { cn } from '@/lib/utils';
import type { FileVO, MeetingVO } from '@/types/api';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Select } from '@/components/ui/select';
import { Skeleton } from '@/components/ui/skeleton';

function formatSegTime(seconds: number): string {
  const s = Math.max(0, Math.floor(seconds || 0));
  const m = Math.floor(s / 60);
  const rem = s % 60;
  return `${String(m).padStart(2, '0')}:${String(rem).padStart(2, '0')}`;
}

interface TranscriptInspectorTabProps {
  meeting: MeetingVO;
  files: FileVO[];
  selectedAudioFileId: number | null;
  onSelectAudioFileId: (id: number | null) => void;
}

export function TranscriptInspectorTab({
  meeting,
  files,
  selectedAudioFileId,
  onSelectAudioFileId,
}: TranscriptInspectorTabProps) {
  const audioFiles = useMemo(() => files.filter((f) => f.category === 'AUDIO'), [files]);
  const activeAudioId = selectedAudioFileId ?? audioFiles[0]?.id ?? null;

  const audioRef = useRef<HTMLAudioElement>(null);
  const segRefs = useRef<Array<HTMLButtonElement | null>>([]);
  const [currentTime, setCurrentTime] = useState(0);

  const { data: fileText, isLoading: loadingFileText } = useQuery({
    queryKey: ['meeting', meeting.id, 'fileText', activeAudioId],
    queryFn: () => fileApi.text(activeAudioId!),
    enabled: !!activeAudioId,
  });

  const { data: meetingTranscript, isLoading: loadingMeetingTranscript } = useQuery({
    queryKey: ['meeting', meeting.id, 'transcript'],
    queryFn: () => meetingApi.transcript(meeting.id),
    enabled: !!meeting.hasTranscript,
  });

  const segments = fileText?.segments ?? [];
  const fullText = fileText?.content || meetingTranscript?.transcript || '';
  const usedModel = fileText?.asrModel || meetingTranscript?.asrModel || meeting.transcriptModel;
  const sourceType = fileText?.contentSource || meetingTranscript?.source || meeting.transcriptSource;

  const activeSegmentIndex = useMemo(() => {
    if (!segments.length) return -1;
    for (let i = 0; i < segments.length; i++) {
      const start = Number(segments[i].start) || 0;
      const nextStart = i + 1 < segments.length ? Number(segments[i + 1].start) || Infinity : Infinity;
      if (currentTime >= start && currentTime < nextStart) {
        return i;
      }
    }
    return -1;
  }, [segments, currentTime]);

  useEffect(() => {
    if (activeSegmentIndex >= 0 && segRefs.current[activeSegmentIndex]) {
      segRefs.current[activeSegmentIndex]?.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
    }
  }, [activeSegmentIndex]);

  const jumpTo = (sec: number) => {
    const el = audioRef.current;
    if (!el) return;
    el.currentTime = sec;
    void el.play().catch(() => {});
  };

  const handleCopy = async () => {
    if (!fullText) return;
    try {
      await navigator.clipboard.writeText(fullText);
      toast.success('已复制转写全文');
    } catch {
      toast.error('复制失败，请手动选中复制');
    }
  };

  const isLoading = (!!activeAudioId && loadingFileText) || (meeting.hasTranscript && loadingMeetingTranscript);

  return (
    <div className="space-y-4">
      {/* 录音播放器（只要有音频文件即呈现） */}
      {audioFiles.length > 0 && (
        <div className="rounded-2xl border border-[var(--line)] bg-[var(--surface-subtle)] p-3.5 space-y-2.5">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-1.5 text-xs font-semibold text-[var(--ink)]">
              <FileAudio className="h-3.5 w-3.5 text-[var(--accent)]" />
              <span>录音播放与分句联动</span>
            </div>
            {audioFiles.length > 1 && (
              <Select
                size="sm"
                value={activeAudioId != null ? String(activeAudioId) : ''}
                onValueChange={(v) => v && onSelectAudioFileId(Number(v))}
                ariaLabel="选择录音文件"
                className="max-w-[180px]"
                options={audioFiles.map((af) => ({
                  value: String(af.id),
                  label: af.originalName,
                }))}
              />
            )}
          </div>

          {activeAudioId && (
            <audio
              ref={audioRef}
              controls
              preload="metadata"
              src={`/api/file/${activeAudioId}/preview`}
              onTimeUpdate={(e) => setCurrentTime(e.currentTarget.currentTime)}
              className="w-full h-9"
            />
          )}
        </div>
      )}

      {/* 元信息栏 */}
      <div className="flex items-center justify-between gap-2 flex-wrap">
        <div className="flex items-center gap-1.5 flex-wrap text-xs">
          {sourceType && (
            <Badge tone={sourceType === 'ASR' ? 'blue' : 'gray'}>
              {sourceType === 'ASR' ? '语音转写' : '文字稿'}
            </Badge>
          )}
          {usedModel && (
            <span className="inline-flex items-center gap-1 rounded-full bg-[var(--surface-subtle)] border border-[var(--line)] px-2.5 py-0.5 text-[11px] text-[var(--muted)]">
              <Sparkles className="h-3 w-3 text-[var(--accent)]" />
              {usedModel}
            </span>
          )}
        </div>
        {fullText && (
          <Button size="sm" variant="ghost" onClick={() => void handleCopy()}>
            <Copy className="h-3.5 w-3.5" />
            复制全文
          </Button>
        )}
      </div>

      {/* 正文 / 时间轴分句 */}
      {isLoading ? (
        <div className="space-y-2">
          {[1, 2, 3, 4, 5].map((i) => (
            <Skeleton key={i} className="h-10 w-full" />
          ))}
        </div>
      ) : segments.length > 0 ? (
        <div className="space-y-1.5">
          {segments.map((seg, idx) => {
            const active = idx === activeSegmentIndex;
            return (
              <button
                key={idx}
                ref={(el) => {
                  segRefs.current[idx] = el;
                }}
                type="button"
                onClick={() => jumpTo(Number(seg.start) || 0)}
                className={cn(
                  'w-full flex items-start gap-2.5 rounded-xl px-3 py-2 text-left transition-colors cursor-pointer border',
                  active
                    ? 'border-[color-mix(in_srgb,var(--accent)_40%,transparent)] bg-[var(--accent-soft)]'
                    : 'border-transparent hover:bg-[var(--surface-subtle)]',
                )}
              >
                <span
                  className={cn(
                    'mt-0.5 shrink-0 rounded-md px-1.5 py-0.5 text-[11px] font-mono tabular-nums',
                    active
                      ? 'bg-[var(--accent)] text-white'
                      : 'bg-[var(--surface-subtle)] text-[var(--muted)]',
                  )}
                >
                  {formatSegTime(Number(seg.start) || 0)}
                </span>
                <span className="text-[13px] leading-relaxed text-[var(--ink)]">
                  {seg.speaker && (
                    <b className="mr-1.5 text-[var(--accent)] font-medium">{seg.speaker}：</b>
                  )}
                  {seg.text}
                </span>
              </button>
            );
          })}
        </div>
      ) : fullText ? (
        <div className="rounded-2xl border border-[var(--line)] bg-[var(--surface-subtle)] p-4 text-[13px] leading-relaxed text-[var(--ink)] whitespace-pre-wrap">
          {fullText}
        </div>
      ) : (
        <div className="rounded-2xl border border-dashed border-[var(--line-strong)] bg-[var(--surface-subtle)] px-5 py-10 text-center">
          <div className="text-xs font-medium text-[var(--ink-2)]">暂无转写文本</div>
          <p className="mt-1 text-[11.5px] text-[var(--muted)]">
            在「文件与录音」中上传录音并点击整理，或上传 txt/md 文字稿后，这里将呈现完整转写内容与时间轴联动。
          </p>
        </div>
      )}
    </div>
  );
}
