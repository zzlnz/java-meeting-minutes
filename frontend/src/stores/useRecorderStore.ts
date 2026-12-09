import { create } from 'zustand';
import { toast } from 'sonner';
import { fileApi } from '@/lib/api';
import { queryClient } from '@/lib/queryClient';

let mediaStream: MediaStream | null = null;
let mediaRecorder: MediaRecorder | null = null;
let chunks: Blob[] = [];
let timerHandle: number | null = null;

function pickRecorderMime(): string {
  if (typeof window === 'undefined' || !window.MediaRecorder) return '';
  const candidates = ['audio/webm;codecs=opus', 'audio/webm', 'audio/mp4', 'audio/ogg'];
  return candidates.find((m) => MediaRecorder.isTypeSupported(m)) || '';
}

function formatRecordingFileName(mime: string): string {
  const now = new Date();
  const p = (n: number) => String(n).padStart(2, '0');
  const stamp = `${now.getFullYear()}${p(now.getMonth() + 1)}${p(now.getDate())}_${p(now.getHours())}${p(now.getMinutes())}`;
  const ext = mime.includes('mp4') ? 'm4a' : mime.includes('ogg') ? 'ogg' : 'webm';
  return `网页录音_${stamp}.${ext}`;
}

interface RecorderState {
  active: boolean;
  paused: boolean;
  uploading: boolean;
  meetingId: number | null;
  meetingTitle: string;
  elapsedSec: number;
  start: (meetingId: number, meetingTitle: string) => Promise<void>;
  togglePause: () => void;
  stop: (upload: boolean, userId: number) => Promise<void>;
}

export const useRecorderStore = create<RecorderState>((set, get) => ({
  active: false,
  paused: false,
  uploading: false,
  meetingId: null,
  meetingTitle: '',
  elapsedSec: 0,

  start: async (meetingId, meetingTitle) => {
    if (get().active) {
      toast.error('已有进行中的网页录音，请先停止当前录音');
      return;
    }
    if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') {
      toast.error('当前浏览器不支持网页麦克风录音');
      return;
    }
    try {
      mediaStream = await navigator.mediaDevices.getUserMedia({ audio: true });
      const mimeType = pickRecorderMime();
      chunks = [];
      mediaRecorder = mimeType ? new MediaRecorder(mediaStream, { mimeType }) : new MediaRecorder(mediaStream);
      mediaRecorder.ondataavailable = (e) => {
        if (e.data && e.data.size > 0) chunks.push(e.data);
      };
      mediaRecorder.start(1000);

      timerHandle = window.setInterval(() => {
        if (!get().paused) {
          set((s) => ({ elapsedSec: s.elapsedSec + 1 }));
        }
      }, 1000);

      set({
        active: true,
        paused: false,
        meetingId,
        meetingTitle,
        elapsedSec: 0,
      });
      toast.success('开始网页录音');
    } catch (ex) {
      if (mediaStream) {
        mediaStream.getTracks().forEach((t) => t.stop());
        mediaStream = null;
      }
      toast.error(ex instanceof Error ? `无法开启麦克风：${ex.message}` : '无法开启麦克风');
    }
  },

  togglePause: () => {
    if (!mediaRecorder || !get().active) return;
    if (get().paused) {
      mediaRecorder.resume();
      set({ paused: false });
    } else {
      mediaRecorder.pause();
      set({ paused: true });
    }
  },

  stop: async (upload, userId) => {
    if (!get().active || !mediaRecorder) return;
    const targetMeetingId = get().meetingId;
    const mimeType = mediaRecorder.mimeType || 'audio/webm';

    if (timerHandle !== null) {
      window.clearInterval(timerHandle);
      timerHandle = null;
    }

    const blob = await new Promise<Blob | null>((resolve) => {
      if (!mediaRecorder) {
        resolve(null);
        return;
      }
      const rec = mediaRecorder;
      rec.onstop = () => {
        const result = chunks.length > 0 ? new Blob(chunks, { type: mimeType }) : null;
        resolve(result);
      };
      if (rec.state !== 'inactive') {
        rec.stop();
      } else {
        resolve(chunks.length > 0 ? new Blob(chunks, { type: mimeType }) : null);
      }
    });

    if (mediaStream) {
      mediaStream.getTracks().forEach((t) => t.stop());
      mediaStream = null;
    }
    mediaRecorder = null;
    chunks = [];

    set({
      active: false,
      paused: false,
      elapsedSec: 0,
      meetingId: null,
      meetingTitle: '',
    });

    if (!upload || !blob || !targetMeetingId) {
      if (!upload) toast.info('已放弃本次录音');
      return;
    }

    set({ uploading: true });
    try {
      const file = new File([blob], formatRecordingFileName(mimeType), { type: mimeType });
      await fileApi.upload(targetMeetingId, [file], userId, true);
      toast.success('录音已上传到会议文件，点击对应「解析」即可转写整理');
      queryClient.invalidateQueries({ queryKey: ['meeting', targetMeetingId] });
      queryClient.invalidateQueries({ queryKey: ['meetings'] });
    } catch (ex) {
      toast.error(ex instanceof Error ? `录音上传失败：${ex.message}` : '录音上传失败');
    } finally {
      set({ uploading: false });
    }
  },
}));
