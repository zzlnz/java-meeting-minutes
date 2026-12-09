import { clsx, type ClassValue } from 'clsx';
import { twMerge } from 'tailwind-merge';

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}

/** 将后端 yyyy-MM-dd HH:mm:ss 格式化为更易读的日期时间 */
export function formatDateTime(value?: string | null): string {
  if (!value) return '—';
  const s = String(value).replace('T', ' ');
  return s.length >= 16 ? s.slice(0, 16) : s;
}

/** 将后端时间转换为 <input type="datetime-local"> 所需 yyyy-MM-ddTHH:mm */
export function toLocalDateTimeInput(value?: string | null): string {
  if (!value) return '';
  return String(value).replace(' ', 'T').slice(0, 16);
}

/** 生成当前本地时间的 datetime-local 值 */
export function nowLocalDateTimeInput(date = new Date()): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())}T${p(date.getHours())}:${p(date.getMinutes())}`;
}

/** 将 <input type="datetime-local"> 值转为后端 LocalDateTime 格式 yyyy-MM-dd HH:mm:ss */
export function formatDateTimeForApi(localValue: string): string {
  if (!localValue) return '';
  const cleaned = localValue.replace('T', ' ');
  return cleaned.length === 16 ? `${cleaned}:00` : cleaned;
}

export function meetingTimeRange(startTime?: string | null, endTime?: string | null): string {
  if (!startTime) return '时间待定';
  const start = formatDateTime(startTime);
  if (!endTime) return `${start} 开始`;
  const end = formatDateTime(endTime);
  return start.slice(0, 10) === end.slice(0, 10)
    ? `${start}–${end.slice(11)}`
    : `${start}–${end}`;
}

export function getGreeting(date = new Date()): string {
  const hour = date.getHours();
  if (hour < 12) return '上午好';
  if (hour < 18) return '下午好';
  return '晚上好';
}

export function getTodayKey(date = new Date()): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())}`;
}

export function formatChineseDate(date = new Date()): string {
  return new Intl.DateTimeFormat('zh-CN', {
    month: 'long',
    day: 'numeric',
    weekday: 'long',
  }).format(date);
}
