import { Calendar, Clock, MapPin, Pencil, Trash2, Users } from 'lucide-react';
import { formatDateTime } from '@/lib/utils';
import { MEETING_TEMPLATES, type MeetingVO } from '@/types/api';
import { Button } from '@/components/ui/button';

function durationText(m: MeetingVO): string | null {
  if (!m.startTime || !m.endTime) return null;
  const s = new Date(m.startTime.replace(' ', 'T')).getTime();
  const e = new Date(m.endTime.replace(' ', 'T')).getTime();
  if (!Number.isFinite(s) || !Number.isFinite(e) || e <= s) return null;
  const mins = Math.round((e - s) / 60000);
  if (mins < 60) return `${mins} 分钟`;
  const h = Math.floor(mins / 60);
  const rem = mins % 60;
  return rem ? `${h} 小时 ${rem} 分钟` : `${h} 小时`;
}

interface InfoInspectorTabProps {
  meeting: MeetingVO;
  canEdit: boolean;
  canDelete: boolean;
  onEdit: () => void;
  onDelete: () => void;
}

export function InfoInspectorTab({
  meeting,
  canEdit,
  canDelete,
  onEdit,
  onDelete,
}: InfoInspectorTabProps) {
  const tpl = MEETING_TEMPLATES[meeting.templateType] ?? MEETING_TEMPLATES.GENERAL;
  const dur = durationText(meeting);

  return (
    <div className="space-y-4">
      <div className="grid grid-cols-1 gap-2.5">
        <div className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-3 flex items-start gap-2.5">
          <Calendar className="h-4 w-4 text-[var(--accent)] mt-0.5 shrink-0" />
          <div className="min-w-0">
            <div className="text-[11px] text-[var(--muted)]">开始时间</div>
            <div className="text-[13px] font-medium text-[var(--ink)]">
              {formatDateTime(meeting.startTime)}
            </div>
          </div>
        </div>

        <div className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-3 flex items-start gap-2.5">
          <Clock className="h-4 w-4 text-[var(--sys-purple)] mt-0.5 shrink-0" />
          <div className="min-w-0">
            <div className="text-[11px] text-[var(--muted)]">结束时间</div>
            <div className="text-[13px] font-medium text-[var(--ink)]">
              {meeting.endTime ? formatDateTime(meeting.endTime) : '结束会议后自动记录'}
            </div>
            {dur && <div className="text-[11px] text-[var(--muted)] mt-0.5">时长：{dur}</div>}
          </div>
        </div>

        <div className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-3 flex items-start gap-2.5">
          <MapPin className="h-4 w-4 text-[var(--sys-green)] mt-0.5 shrink-0" />
          <div className="min-w-0">
            <div className="text-[11px] text-[var(--muted)]">会议地点与模板</div>
            <div className="text-[13px] font-medium text-[var(--ink)]">
              {meeting.location || '未填地点'} · {tpl.label}
            </div>
            <div className="flex flex-wrap gap-1 mt-1.5">
              {tpl.focus.map((f) => (
                <span
                  key={f}
                  className="rounded-full bg-[var(--surface)] border border-[var(--line)] px-2 py-0.5 text-[10.5px] text-[var(--ink-2)]"
                >
                  {f}
                </span>
              ))}
            </div>
          </div>
        </div>

        <div className="rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-3 flex items-start gap-2.5">
          <Users className="h-4 w-4 text-[var(--sys-amber)] mt-0.5 shrink-0" />
          <div className="min-w-0 flex-1">
            <div className="text-[11px] text-[var(--muted)]">
              发起人：{meeting.organizerName || '—'} · 参会人（{meeting.participantNames?.length ?? 0}）
            </div>
            <div className="mt-1.5 flex flex-wrap gap-1.5">
              {(meeting.participantNames ?? []).length > 0 ? (
                meeting.participantNames.map((name, i) => (
                  <span
                    key={i}
                    className="rounded-full bg-[var(--surface)] border border-[var(--line)] px-2.5 py-0.5 text-xs text-[var(--ink)]"
                  >
                    {name}
                  </span>
                ))
              ) : (
                <span className="text-xs text-[var(--muted)]">暂无指定参会人</span>
              )}
            </div>
          </div>
        </div>
      </div>

      {(canEdit || canDelete) && (
        <div className="pt-2 border-t border-[var(--line)] flex items-center gap-2 flex-wrap">
          {canEdit && (
            <Button size="sm" variant="default" onClick={onEdit}>
              <Pencil className="h-3.5 w-3.5" />
              编辑会议信息
            </Button>
          )}
          {canDelete && (
            <Button size="sm" variant="danger" onClick={onDelete}>
              <Trash2 className="h-3.5 w-3.5" />
              删除会议
            </Button>
          )}
        </div>
      )}
    </div>
  );
}
