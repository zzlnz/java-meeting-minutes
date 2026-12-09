import { useEffect, useMemo, useRef, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import {
  AlertCircle,
  CheckCircle2,
  Cloud,
  Cpu,
  Eye,
  EyeOff,
  KeyRound,
  Loader2,
  Mic,
  RefreshCw,
  RotateCcw,
  ShieldAlert,
  Sparkles,
  Wifi,
} from 'lucide-react';
import { aiApi } from '@/lib/api';
import { cn } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import type { AiAsrTestVO, AiLlmSettingsVO, AiLlmTestVO, AiStatusVO } from '@/types/api';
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

interface AiSettingsModalProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
}

type SettingsTab = 'llm' | 'asr';
type ProviderType = 'ollama' | 'cloud';
type AsrMode = 'cloud' | 'local';

interface SavedSnapshot {
  provider: ProviderType;
  localBaseUrl: string;
  localModel: string;
  cloudBaseUrl: string;
  cloudModel: string;
  jsonMode: boolean;
  apiKeyConfigured: boolean;
  apiKeyMasked: string;
  asrEngineType: string;
  updatedAt: string | null;
}

const DEFAULT_OLLAMA_URL = 'http://127.0.0.1:11434';
const DEFAULT_LOCAL_MODEL = 'MiniCPM5-15B-A2.5B';
const DEFAULT_CLOUD_URL = 'https://dashscope.aliyuncs.com/compatible-mode/v1';
const DEFAULT_CLOUD_MODEL = 'qwen-max';

const OLLAMA_PRESETS = [
  { value: 'MiniCPM5-15B-A2.5B', label: 'MiniCPM5-15B-A2.5B（默认）' },
  { value: 'qwen3.5:9b', label: 'qwen3.5:9b' },
  { value: 'gpt-oss:20b', label: 'gpt-oss:20b' },
];

const CLOUD_PRESETS = [
  {
    id: 'bailian-max',
    label: '百炼 qwen-max',
    baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    model: 'qwen-max',
    requiresCustomModel: false,
  },
  {
    id: 'bailian-plus',
    label: '百炼 qwen-plus',
    baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    model: 'qwen-plus',
    requiresCustomModel: false,
  },
  {
    id: 'bailian-flash',
    label: '百炼 qwen-flash',
    baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    model: 'qwen-flash',
    requiresCustomModel: false,
  },
  {
    id: 'deepseek',
    label: 'DeepSeek',
    baseUrl: 'https://api.deepseek.com/v1',
    model: 'deepseek-chat',
    requiresCustomModel: false,
  },
  {
    id: 'volcengine',
    label: '火山方舟',
    baseUrl: 'https://ark.cn-beijing.volces.com/api/v3',
    model: '',
    requiresCustomModel: true,
  },
];

const ASR_CLOUD_OPTIONS = [
  { value: '16k_zh', title: '中文普通话', desc: '推荐通用会议' },
  { value: '16k_zh-PY', title: '中英粤混合', desc: '双语/夹杂英语' },
  { value: '16k_en', title: '纯英文', desc: '全英文会议' },
  { value: '16k_ca', title: '中文粤语', desc: '粤语专精识别' },
];

const ASR_LOCAL_OPTIONS = [
  { value: 'local_auto', title: '自动语种', desc: '自动检测中/英/粤' },
  { value: 'local_zh', title: '中文普通话', desc: '离线中文增强' },
  { value: 'local_en', title: '纯英文', desc: '离线英文识别' },
  { value: 'local_yue', title: '中文粤语', desc: '离线粤语识别' },
];

function normalizeAsrEngine(engineType?: string | null): string {
  const val = (engineType || '').trim();
  if (!val) return '16k_zh';
  if (val === 'local') return 'local_auto';
  return val;
}

function isLocalAsrEngine(engineType: string): boolean {
  return engineType === 'local' || engineType.startsWith('local_');
}

function formatAsrDisplay(engineType: string): string {
  const normalized = normalizeAsrEngine(engineType);
  const cloudOpt = ASR_CLOUD_OPTIONS.find((item) => item.value === normalized);
  if (cloudOpt) return `腾讯云 ASR · ${cloudOpt.title}（${normalized}）`;
  const localOpt = ASR_LOCAL_OPTIONS.find((item) => item.value === normalized);
  if (localOpt) return `本地 Whisper · ${localOpt.title}（${normalized}）`;
  return normalized;
}

function isValidHttpUrl(raw: string): boolean {
  const trimmed = raw.trim();
  if (!trimmed) return false;
  try {
    const parsed = new URL(trimmed);
    return parsed.protocol === 'http:' || parsed.protocol === 'https:';
  } catch {
    return false;
  }
}

export function AiSettingsModal({ open, onOpenChange }: AiSettingsModalProps) {
  const user = useAuthStore((s) => s.user);
  const isAdmin = user?.role === 'ADMIN';
  const queryClient = useQueryClient();

  const [activeTab, setActiveTab] = useState<SettingsTab>('llm');
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [testingLlm, setTestingLlm] = useState(false);
  const [testingAsr, setTestingAsr] = useState(false);

  const [savedSnapshot, setSavedSnapshot] = useState<SavedSnapshot | null>(null);
  const [liveStatus, setLiveStatus] = useState<AiStatusVO | null>(null);

  // LLM 草稿状态
  const [provider, setProvider] = useState<ProviderType>('ollama');
  const [localBaseUrl, setLocalBaseUrl] = useState(DEFAULT_OLLAMA_URL);
  const [localModel, setLocalModel] = useState(DEFAULT_LOCAL_MODEL);
  const [cloudBaseUrl, setCloudBaseUrl] = useState(DEFAULT_CLOUD_URL);
  const [cloudModel, setCloudModel] = useState(DEFAULT_CLOUD_MODEL);
  const [apiKeyInput, setApiKeyInput] = useState('');
  const [clearApiKey, setClearApiKey] = useState(false);
  const [showApiKey, setShowApiKey] = useState(false);
  const [jsonMode, setJsonMode] = useState(true);

  // ASR 草稿状态
  const [asrEngineType, setAsrEngineType] = useState('16k_zh');
  const [lastCloudAsr, setLastCloudAsr] = useState('16k_zh');
  const [lastLocalAsr, setLastLocalAsr] = useState('local_auto');

  // 测试结果与全局反馈
  const [llmTestResult, setLlmTestResult] = useState<AiLlmTestVO | null>(null);
  const [asrTestResult, setAsrTestResult] = useState<AiAsrTestVO | null>(null);
  const [feedback, setFeedback] = useState<{ type: 'success' | 'error'; message: string } | null>(
    null,
  );

  const cloudModelInputRef = useRef<HTMLInputElement | null>(null);

  const applySnapshotToForm = (snap: SavedSnapshot) => {
    setProvider(snap.provider);
    setLocalBaseUrl(snap.localBaseUrl);
    setLocalModel(snap.localModel);
    setCloudBaseUrl(snap.cloudBaseUrl);
    setCloudModel(snap.cloudModel);
    setJsonMode(snap.jsonMode);
    setApiKeyInput('');
    setClearApiKey(false);
    setShowApiKey(false);
    setAsrEngineType(snap.asrEngineType);
    if (isLocalAsrEngine(snap.asrEngineType)) {
      setLastLocalAsr(snap.asrEngineType);
    } else {
      setLastCloudAsr(snap.asrEngineType);
    }
  };

  const toSnapshot = (s: AiLlmSettingsVO): SavedSnapshot => ({
    provider: s.provider === 'cloud' ? 'cloud' : 'ollama',
    localBaseUrl: s.localBaseUrl || DEFAULT_OLLAMA_URL,
    localModel: s.localModel || DEFAULT_LOCAL_MODEL,
    cloudBaseUrl: s.cloudBaseUrl || DEFAULT_CLOUD_URL,
    cloudModel: s.cloudModel || DEFAULT_CLOUD_MODEL,
    jsonMode: Boolean(s.jsonMode),
    apiKeyConfigured: Boolean(s.apiKeyConfigured),
    apiKeyMasked: s.apiKeyMasked || '',
    asrEngineType: normalizeAsrEngine(s.asrEngineType),
    updatedAt: s.updatedAt || null,
  });

  useEffect(() => {
    if (!open) return;
    let cancelled = false;
    setLoading(true);
    setFeedback(null);
    setLlmTestResult(null);
    setAsrTestResult(null);

    Promise.all([aiApi.getSettings(), aiApi.status().catch(() => null)])
      .then(([settingsData, statusData]) => {
        if (cancelled) return;
        const snap = toSnapshot(settingsData);
        setSavedSnapshot(snap);
        applySnapshotToForm(snap);
        if (statusData) setLiveStatus(statusData);
      })
      .catch((err) => {
        if (cancelled) return;
        setFeedback({
          type: 'error',
          message: err instanceof Error ? err.message : '加载 AI 设置失败',
        });
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [open]);

  // 脏检查
  const llmDirty = useMemo(() => {
    if (!savedSnapshot) return false;
    return (
      provider !== savedSnapshot.provider ||
      localBaseUrl.trim() !== savedSnapshot.localBaseUrl.trim() ||
      localModel.trim() !== savedSnapshot.localModel.trim() ||
      cloudBaseUrl.trim() !== savedSnapshot.cloudBaseUrl.trim() ||
      cloudModel.trim() !== savedSnapshot.cloudModel.trim() ||
      jsonMode !== savedSnapshot.jsonMode ||
      apiKeyInput.trim().length > 0 ||
      clearApiKey
    );
  }, [
    savedSnapshot,
    provider,
    localBaseUrl,
    localModel,
    cloudBaseUrl,
    cloudModel,
    jsonMode,
    apiKeyInput,
    clearApiKey,
  ]);

  const asrDirty = useMemo(() => {
    if (!savedSnapshot) return false;
    return normalizeAsrEngine(asrEngineType) !== savedSnapshot.asrEngineType;
  }, [savedSnapshot, asrEngineType]);

  const isDirty = llmDirty || asrDirty;

  // 字段校验
  const validation = useMemo(() => {
    const errors: {
      localBaseUrl?: string;
      localModel?: string;
      cloudBaseUrl?: string;
      cloudModel?: string;
      cloudApiKey?: string;
    } = {};

    if (provider === 'ollama') {
      if (!localBaseUrl.trim()) {
        errors.localBaseUrl = '请填写本地 Ollama 服务地址';
      } else if (!isValidHttpUrl(localBaseUrl)) {
        errors.localBaseUrl = '请输入有效的 http:// 或 https:// 地址';
      }
      if (!localModel.trim()) {
        errors.localModel = '请填写或选择一个本地模型名称';
      }
    } else {
      if (!cloudBaseUrl.trim()) {
        errors.cloudBaseUrl = '请填写云端 OpenAI 兼容端点 Base URL';
      } else if (!isValidHttpUrl(cloudBaseUrl)) {
        errors.cloudBaseUrl = '请输入有效的 http:// 或 https:// 地址';
      }
      if (!cloudModel.trim()) {
        errors.cloudModel = '请填写云端模型名或接入点 ID';
      }
      const hasEffectiveKey =
        apiKeyInput.trim().length > 0 ||
        (Boolean(savedSnapshot?.apiKeyConfigured) && !clearApiKey);
      if (!hasEffectiveKey) {
        errors.cloudApiKey = '使用云端 API 需填写 API Key 或保留已保存密钥';
      }
    }

    const hasError = Object.keys(errors).length > 0;
    return { errors, hasError };
  }, [
    provider,
    localBaseUrl,
    localModel,
    cloudBaseUrl,
    cloudModel,
    apiKeyInput,
    clearApiKey,
    savedSnapshot,
  ]);

  const asrMode: AsrMode = isLocalAsrEngine(asrEngineType) ? 'local' : 'cloud';
  const currentAsrOptions = asrMode === 'cloud' ? ASR_CLOUD_OPTIONS : ASR_LOCAL_OPTIONS;

  const buildPayload = () => ({
    provider,
    localBaseUrl: localBaseUrl.trim(),
    localModel: localModel.trim(),
    cloudBaseUrl: cloudBaseUrl.trim(),
    cloudModel: cloudModel.trim(),
    apiKey: apiKeyInput.trim() || undefined,
    clearApiKey,
    jsonMode,
    asrEngineType: normalizeAsrEngine(asrEngineType),
  });

  const handleSelectAsrMode = (mode: AsrMode) => {
    if (!isAdmin) return;
    setAsrTestResult(null);
    if (mode === 'cloud') {
      setAsrEngineType(lastCloudAsr || '16k_zh');
    } else {
      setAsrEngineType(lastLocalAsr || 'local_auto');
    }
  };

  const handleSelectAsrOption = (val: string) => {
    if (!isAdmin) return;
    setAsrTestResult(null);
    setAsrEngineType(val);
    if (isLocalAsrEngine(val)) {
      setLastLocalAsr(val);
    } else {
      setLastCloudAsr(val);
    }
  };

  const handleResetChanges = () => {
    if (!savedSnapshot) return;
    applySnapshotToForm(savedSnapshot);
    setLlmTestResult(null);
    setAsrTestResult(null);
    setFeedback(null);
  };

  const handleTestLlm = async () => {
    if (!user?.id || !isAdmin || validation.hasError) return;
    setTestingLlm(true);
    setFeedback(null);
    setLlmTestResult(null);
    try {
      const res = await aiApi.testSettings(buildPayload(), user.id);
      setLlmTestResult(res);
      if (res.asr) {
        setAsrTestResult(res.asr);
      }
    } catch (err) {
      setLlmTestResult({
        success: false,
        message: err instanceof Error ? err.message : '大模型连接测试失败',
        provider,
        model: provider === 'cloud' ? cloudModel.trim() : localModel.trim(),
        latencyMs: 0,
        promptTokens: 0,
        outputTokens: 0,
        sample: null,
        asr: null,
      });
    } finally {
      setTestingLlm(false);
    }
  };

  const handleTestAsr = async () => {
    if (!user?.id || !isAdmin) return;
    setTestingAsr(true);
    setFeedback(null);
    setAsrTestResult(null);
    try {
      const res = await aiApi.testAsr(
        { asrEngineType: normalizeAsrEngine(asrEngineType) },
        user.id,
      );
      setAsrTestResult(res);
    } catch (err) {
      setAsrTestResult({
        success: false,
        message: err instanceof Error ? err.message : '语音转写连接测试失败',
        provider: asrMode === 'cloud' ? 'tencent' : 'local_whisper',
        engineType: normalizeAsrEngine(asrEngineType),
        label: formatAsrDisplay(asrEngineType),
        latencyMs: 0,
        detail: null,
      });
    } finally {
      setTestingAsr(false);
    }
  };

  const handleSave = async () => {
    if (!user?.id || !isAdmin || !isDirty || validation.hasError) return;
    setSaving(true);
    setFeedback(null);
    try {
      const updated = await aiApi.saveSettings(buildPayload(), user.id);
      const nextSnap = toSnapshot(updated);
      setSavedSnapshot(nextSnap);
      applySnapshotToForm(nextSnap);
      const nextStatus = await aiApi.status().catch(() => null);
      if (nextStatus) {
        setLiveStatus(nextStatus);
        queryClient.setQueryData(['ai', 'status'], nextStatus);
      }
      await queryClient.invalidateQueries({ queryKey: ['ai', 'status'] });
      setFeedback({ type: 'success', message: '配置已保存并立即生效' });
    } catch (err) {
      setFeedback({
        type: 'error',
        message: err instanceof Error ? err.message : '保存设置失败',
      });
    } finally {
      setSaving(false);
    }
  };

  const activeLlmLabel = savedSnapshot
    ? savedSnapshot.provider === 'cloud'
      ? `云端 API · ${savedSnapshot.cloudModel}`
      : `本地 Ollama · ${savedSnapshot.localModel}`
    : liveStatus
      ? `${liveStatus.cloud ? '云端 API' : '本地 Ollama'} · ${liveStatus.model}`
      : '加载中…';

  const activeAsrLabel = savedSnapshot
    ? formatAsrDisplay(savedSnapshot.asrEngineType)
    : liveStatus?.asrLabel || '加载中…';

  const dirtyParts: string[] = [];
  if (llmDirty) dirtyParts.push('纪要引擎');
  if (asrDirty) dirtyParts.push('语音转写');

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[90vh] max-w-2xl flex-col gap-0 overflow-hidden p-0">
        {/* 头部区域 */}
        <div className="border-b border-[var(--line)] px-6 pt-5 pb-4">
          <DialogHeader>
            <div className="flex items-center gap-2.5 pr-8">
              <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-xl bg-[var(--accent-soft)] text-[var(--accent)]">
                <Sparkles className="h-4 w-4" />
              </div>
              <div className="min-w-0 flex-1">
                <DialogTitle>AI 与语音转写引擎设置</DialogTitle>
                <DialogDescription>
                  支持本地 Ollama 离线与云端 OpenAI 兼容端点切换；API Key 仅写不读。
                </DialogDescription>
              </div>
            </div>
          </DialogHeader>

          {/* 顶部固定：当前生效状态摘要栏 */}
          <div className="mt-3.5 flex flex-wrap items-center justify-between gap-2 rounded-2xl border border-[var(--line)] bg-[var(--surface-subtle)] px-3.5 py-2.5 text-xs">
            <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-[var(--muted)]">
              <span className="inline-flex items-center gap-1.5">
                <span className="h-2 w-2 rounded-full bg-[var(--sys-green)]" />
                当前纪要引擎：
                <strong className="font-semibold text-[var(--ink)]">{activeLlmLabel}</strong>
              </span>
              <span className="inline-flex items-center gap-1.5">
                <Mic className="h-3.5 w-3.5 text-[var(--accent)]" />
                当前语音转写：
                <strong className="font-semibold text-[var(--ink)]">{activeAsrLabel}</strong>
              </span>
            </div>
            {isDirty ? (
              <Badge tone="amber">有未保存修改</Badge>
            ) : (
              <Badge tone="green">已同步</Badge>
            )}
          </div>

          {!isAdmin && (
            <div className="mt-2.5 flex items-center gap-2 rounded-xl border border-[color-mix(in_srgb,var(--sys-amber)_34%,transparent)] bg-[var(--sys-amber-soft)] px-3 py-2 text-xs text-[var(--sys-amber)]">
              <ShieldAlert className="h-4 w-4 shrink-0 text-[var(--sys-amber)]" />
              <span>当前账号为只读权限，仅管理员（ADMIN）可修改、测试或清除系统 AI 配置。</span>
            </div>
          )}

          {/* 二元 Tab 切换栏 */}
          <div className="mt-3.5 grid grid-cols-2 gap-1.5 rounded-2xl border border-[var(--line)] bg-[var(--surface-subtle)] p-1">
            <button
              type="button"
              onClick={() => setActiveTab('llm')}
              className={cn(
                'flex items-center justify-center gap-2 rounded-xl px-3 py-2 text-xs font-medium transition-all cursor-pointer',
                activeTab === 'llm'
                  ? 'bg-[var(--surface)] text-[var(--ink)] shadow-xs'
                  : 'text-[var(--muted)] hover:text-[var(--ink)]',
              )}
            >
              <Cpu className="h-3.5 w-3.5 text-[var(--accent)]" />
              <span>纪要大模型 (LLM)</span>
              {llmDirty && (
                <span
                  className="h-1.5 w-1.5 rounded-full bg-[var(--sys-amber)]"
                  title="纪要引擎有未保存修改"
                />
              )}
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('asr')}
              className={cn(
                'flex items-center justify-center gap-2 rounded-xl px-3 py-2 text-xs font-medium transition-all cursor-pointer',
                activeTab === 'asr'
                  ? 'bg-[var(--surface)] text-[var(--ink)] shadow-xs'
                  : 'text-[var(--muted)] hover:text-[var(--ink)]',
              )}
            >
              <Mic className="h-3.5 w-3.5 text-[var(--accent)]" />
              <span>语音转写 (ASR)</span>
              {asrDirty && (
                <span
                  className="h-1.5 w-1.5 rounded-full bg-[var(--sys-amber)]"
                  title="语音转写有未保存修改"
                />
              )}
            </button>
          </div>
        </div>

        {/* 中间内容滚动区 */}
        <div className="flex-1 overflow-y-auto px-6 py-4">
          {loading ? (
            <div className="flex items-center justify-center py-14 text-sm text-[var(--muted)]">
              <Loader2 className="mr-2 h-4 w-4 animate-spin text-[var(--accent)]" />
              正在加载 AI 与语音转写配置…
            </div>
          ) : activeTab === 'llm' ? (
            <div className="space-y-4">
              {/* 引擎模式选择卡片 */}
              <div className="grid grid-cols-2 gap-3">
                <button
                  type="button"
                  disabled={!isAdmin}
                  onClick={() => {
                    setProvider('ollama');
                    setLlmTestResult(null);
                  }}
                  className={cn(
                    'flex items-center gap-3 rounded-2xl border p-3.5 text-left transition-all cursor-pointer',
                    provider === 'ollama'
                      ? 'border-[var(--accent)] bg-[var(--accent-soft)] shadow-sm ring-2 ring-[var(--accent-ring)]'
                      : 'border-[var(--line)] bg-[var(--surface)]/75 hover:border-[var(--line-strong)] hover:bg-[var(--surface)]',
                    !isAdmin && 'cursor-not-allowed opacity-70',
                  )}
                >
                  <div
                    className={cn(
                      'flex h-9 w-9 shrink-0 items-center justify-center rounded-xl',
                      provider === 'ollama'
                        ? 'bg-[var(--accent)] text-white'
                        : 'border border-[var(--line)] bg-[var(--surface-subtle)] text-[var(--muted)]',
                    )}
                  >
                    <Cpu className="h-4.5 w-4.5" />
                  </div>
                  <div className="min-w-0">
                    <div className="text-sm font-semibold text-[var(--ink)]">本地 Ollama</div>
                    <div className="text-[11px] text-[var(--muted)]">离线可用 · 数据不出本地</div>
                  </div>
                </button>

                <button
                  type="button"
                  disabled={!isAdmin}
                  onClick={() => {
                    setProvider('cloud');
                    setLlmTestResult(null);
                  }}
                  className={cn(
                    'flex items-center gap-3 rounded-2xl border p-3.5 text-left transition-all cursor-pointer',
                    provider === 'cloud'
                      ? 'border-[var(--accent)] bg-[var(--accent-soft)] shadow-sm ring-2 ring-[var(--accent-ring)]'
                      : 'border-[var(--line)] bg-[var(--surface)]/75 hover:border-[var(--line-strong)] hover:bg-[var(--surface)]',
                    !isAdmin && 'cursor-not-allowed opacity-70',
                  )}
                >
                  <div
                    className={cn(
                      'flex h-9 w-9 shrink-0 items-center justify-center rounded-xl',
                      provider === 'cloud'
                        ? 'bg-[var(--accent)] text-white'
                        : 'border border-[var(--line)] bg-[var(--surface-subtle)] text-[var(--muted)]',
                    )}
                  >
                    <Cloud className="h-4.5 w-4.5" />
                  </div>
                  <div className="min-w-0">
                    <div className="text-sm font-semibold text-[var(--ink)]">云端 API</div>
                    <div className="text-[11px] text-[var(--muted)]">高速精准 · 需 API Key</div>
                  </div>
                </button>
              </div>

              {provider === 'ollama' ? (
                <div className="space-y-3.5 rounded-2xl border border-[var(--line)] bg-[var(--surface-subtle)] p-4">
                  <div>
                    <div className="mb-1.5 flex items-center justify-between">
                      <label className="text-xs font-medium text-[var(--ink-2)]">
                        Ollama 服务地址
                      </label>
                      {isAdmin && localBaseUrl.trim() !== DEFAULT_OLLAMA_URL && (
                        <button
                          type="button"
                          onClick={() => setLocalBaseUrl(DEFAULT_OLLAMA_URL)}
                          className="inline-flex items-center gap-1 text-[11px] font-medium text-[var(--accent)] hover:underline cursor-pointer"
                        >
                          <RefreshCw className="h-3 w-3" />
                          恢复默认
                        </button>
                      )}
                    </div>
                    <Input
                      value={localBaseUrl}
                      onChange={(e) => setLocalBaseUrl(e.target.value)}
                      disabled={!isAdmin}
                      placeholder={DEFAULT_OLLAMA_URL}
                    />
                    {validation.errors.localBaseUrl && (
                      <p className="mt-1 text-[11px] text-[var(--sys-red)]">
                        {validation.errors.localBaseUrl}
                      </p>
                    )}
                  </div>

                  <div>
                    <label className="mb-1.5 block text-xs font-medium text-[var(--ink-2)]">
                      本地模型名
                    </label>
                    <Input
                      value={localModel}
                      onChange={(e) => setLocalModel(e.target.value)}
                      disabled={!isAdmin}
                      placeholder={DEFAULT_LOCAL_MODEL}
                    />
                    {validation.errors.localModel && (
                      <p className="mt-1 text-[11px] text-[var(--sys-red)]">
                        {validation.errors.localModel}
                      </p>
                    )}
                    <div className="mt-2 flex flex-wrap gap-1.5">
                      {OLLAMA_PRESETS.map((preset) => {
                        const active = localModel.trim() === preset.value;
                        return (
                          <button
                            key={preset.value}
                            type="button"
                            disabled={!isAdmin}
                            onClick={() => setLocalModel(preset.value)}
                            className={cn(
                              'rounded-full border px-2.5 py-0.5 text-[11px] transition cursor-pointer',
                              active
                                ? 'border-[var(--accent)] bg-[var(--accent-soft)] font-medium text-[var(--accent)]'
                                : 'border-[var(--line-strong)] bg-[var(--surface)]/80 text-[var(--muted)] hover:border-[var(--accent)]/60 hover:text-[var(--ink)]',
                              !isAdmin && 'cursor-not-allowed opacity-60',
                            )}
                          >
                            {preset.label}
                          </button>
                        );
                      })}
                    </div>
                  </div>
                </div>
              ) : (
                <div className="space-y-3.5 rounded-2xl border border-[var(--line)] bg-[var(--surface-subtle)] p-4">
                  <div>
                    <label className="mb-1.5 block text-xs font-medium text-[var(--ink-2)]">
                      API 地址（Base URL）
                    </label>
                    <Input
                      value={cloudBaseUrl}
                      onChange={(e) => setCloudBaseUrl(e.target.value)}
                      disabled={!isAdmin}
                      placeholder={DEFAULT_CLOUD_URL}
                    />
                    <p className="mt-1 text-[11px] text-[var(--muted-2)]">
                      支持 OpenAI 兼容端点（如百炼 Coding Plan / maas.aliyuncs.com / DeepSeek / 火山方舟）
                    </p>
                    {validation.errors.cloudBaseUrl && (
                      <p className="mt-1 text-[11px] text-[var(--sys-red)]">
                        {validation.errors.cloudBaseUrl}
                      </p>
                    )}
                  </div>

                  <div>
                    <label className="mb-1.5 block text-xs font-medium text-[var(--ink-2)]">
                      模型名
                    </label>
                    <Input
                      ref={cloudModelInputRef}
                      value={cloudModel}
                      onChange={(e) => setCloudModel(e.target.value)}
                      disabled={!isAdmin}
                      placeholder="例如 qwen-max / deepseek-chat / ep-..."
                    />
                    {validation.errors.cloudModel && (
                      <p className="mt-1 text-[11px] text-[var(--sys-red)]">
                        {validation.errors.cloudModel}
                      </p>
                    )}
                    <div className="mt-2 flex flex-wrap gap-1.5">
                      {CLOUD_PRESETS.map((preset) => {
                        const urlMatch = cloudBaseUrl.trim() === preset.baseUrl;
                        const active = preset.requiresCustomModel
                          ? urlMatch
                          : urlMatch && cloudModel.trim() === preset.model;
                        return (
                          <button
                            key={preset.id}
                            type="button"
                            disabled={!isAdmin}
                            onClick={() => {
                              setCloudBaseUrl(preset.baseUrl);
                              if (!preset.requiresCustomModel) {
                                setCloudModel(preset.model);
                              } else {
                                setTimeout(() => cloudModelInputRef.current?.focus(), 0);
                              }
                            }}
                            className={cn(
                              'rounded-full border px-2.5 py-0.5 text-[11px] transition cursor-pointer',
                              active
                                ? 'border-[var(--accent)] bg-[var(--accent-soft)] font-medium text-[var(--accent)]'
                                : 'border-[var(--line-strong)] bg-[var(--surface)]/80 text-[var(--muted)] hover:border-[var(--accent)]/60 hover:text-[var(--ink)]',
                              !isAdmin && 'cursor-not-allowed opacity-60',
                            )}
                          >
                            {preset.label}
                          </button>
                        );
                      })}
                    </div>
                  </div>

                  <div>
                    <div className="mb-1.5 flex items-center justify-between gap-2">
                      <label className="flex items-center gap-1.5 text-xs font-medium text-[var(--ink-2)]">
                        <KeyRound className="h-3.5 w-3.5 text-[var(--muted-2)]" />
                        API Key
                      </label>
                      {savedSnapshot?.apiKeyConfigured && (
                        <div className="flex items-center gap-2">
                          {clearApiKey ? (
                            <>
                              <Badge tone="red">保存时将清除已存密钥</Badge>
                              {isAdmin && (
                                <button
                                  type="button"
                                  onClick={() => setClearApiKey(false)}
                                  className="text-[11px] font-medium text-[var(--accent)] hover:underline cursor-pointer"
                                >
                                  撤销清除
                                </button>
                              )}
                            </>
                          ) : (
                            <>
                              <Badge tone="green">
                                已配置（{savedSnapshot.apiKeyMasked || '****'}）
                              </Badge>
                              {isAdmin && (
                                <button
                                  type="button"
                                  onClick={() => {
                                    setClearApiKey(true);
                                    setApiKeyInput('');
                                  }}
                                  className="text-[11px] text-[var(--sys-red)] hover:underline cursor-pointer"
                                >
                                  清除已保存
                                </button>
                              )}
                            </>
                          )}
                        </div>
                      )}
                    </div>

                    <div className="relative">
                      <Input
                        type={showApiKey ? 'text' : 'password'}
                        value={apiKeyInput}
                        disabled={!isAdmin}
                        onChange={(e) => {
                          setApiKeyInput(e.target.value);
                          if (e.target.value.trim() && clearApiKey) {
                            setClearApiKey(false);
                          }
                        }}
                        placeholder={
                          savedSnapshot?.apiKeyConfigured && !clearApiKey
                            ? '留空则保留当前已保存的密钥，输入新 Key 将覆盖'
                            : '输入新的 API Key（例如 sk-...）'
                        }
                        className="pr-9"
                      />
                      <button
                        type="button"
                        onClick={() => setShowApiKey((v) => !v)}
                        title={showApiKey ? '隐藏密钥' : '显示密钥'}
                        className="absolute inset-y-0 right-2.5 flex items-center text-[var(--muted-2)] hover:text-[var(--ink-2)] cursor-pointer"
                      >
                        {showApiKey ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
                      </button>
                    </div>
                    {validation.errors.cloudApiKey && (
                      <p className="mt-1 text-[11px] text-[var(--sys-red)]">
                        {validation.errors.cloudApiKey}
                      </p>
                    )}
                  </div>

                  <label className="flex cursor-pointer items-center gap-2 pt-0.5 text-xs text-[var(--ink-2)]">
                    <input
                      type="checkbox"
                      checked={jsonMode}
                      disabled={!isAdmin}
                      onChange={(e) => setJsonMode(e.target.checked)}
                      className="h-3.5 w-3.5 rounded accent-[var(--accent)]"
                    />
                    启用 JSON 模式（response_format=json_object）
                  </label>
                </div>
              )}

              {/* LLM 专属内联测试区 */}
              <div className="rounded-2xl border border-[var(--line)] bg-[var(--surface-subtle)] p-3.5">
                <div className="flex items-center justify-between gap-3">
                  <div className="text-xs text-[var(--muted)]">
                    <div className="font-medium text-[var(--ink)]">大模型连通性测试</div>
                    <div className="text-[11px] text-[var(--muted-2)]">
                      使用上方当前填写的参数即时验证握手与返回，不会自动覆盖已保存配置
                    </div>
                  </div>
                  <Button
                    type="button"
                    variant="glass"
                    size="sm"
                    disabled={!isAdmin || testingLlm || validation.hasError}
                    onClick={handleTestLlm}
                  >
                    {testingLlm ? (
                      <Loader2 className="h-3.5 w-3.5 animate-spin" />
                    ) : (
                      <Wifi className="h-3.5 w-3.5" />
                    )}
                    测试大模型连接
                  </Button>
                </div>

                {llmTestResult && (
                  <div
                    className={cn(
                      'mt-3 rounded-xl border px-3 py-2 text-xs',
                      llmTestResult.success
                        ? 'border-[color-mix(in_srgb,var(--sys-green)_32%,transparent)] bg-[var(--sys-green-soft)] text-[var(--sys-green)]'
                        : 'border-[color-mix(in_srgb,var(--sys-red)_32%,transparent)] bg-[var(--sys-red-soft)] text-[var(--sys-red)]',
                    )}
                  >
                    <div className="flex items-center gap-1.5 font-medium">
                      {llmTestResult.success ? (
                        <CheckCircle2 className="h-4 w-4 shrink-0 text-[var(--sys-green)]" />
                      ) : (
                        <AlertCircle className="h-4 w-4 shrink-0 text-[var(--sys-red)]" />
                      )}
                      <span>{llmTestResult.message}</span>
                    </div>
                    <div className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] opacity-85">
                      <span>模型：{llmTestResult.model || '-'}</span>
                      {llmTestResult.latencyMs > 0 && <span>耗时：{llmTestResult.latencyMs} ms</span>}
                      {llmTestResult.outputTokens > 0 && (
                        <span>
                          Tokens：{llmTestResult.promptTokens} / {llmTestResult.outputTokens}
                        </span>
                      )}
                    </div>
                    {llmTestResult.sample && (
                      <div className="mt-1.5 line-clamp-2 rounded-lg border border-[var(--line)] bg-[var(--surface)]/75 px-2 py-1 text-[11px] text-[var(--ink-2)]">
                        响应片段：{llmTestResult.sample}
                      </div>
                    )}
                  </div>
                )}
              </div>
            </div>
          ) : (
            <div className="space-y-4">
              {/* 第一层：ASR 提供方模式选择 */}
              <div className="grid grid-cols-2 gap-3">
                <button
                  type="button"
                  disabled={!isAdmin}
                  onClick={() => handleSelectAsrMode('local')}
                  className={cn(
                    'flex items-center gap-3 rounded-2xl border p-3.5 text-left transition-all cursor-pointer',
                    asrMode === 'local'
                      ? 'border-[var(--accent)] bg-[var(--accent-soft)] shadow-sm ring-2 ring-[var(--accent-ring)]'
                      : 'border-[var(--line)] bg-[var(--surface)]/75 hover:border-[var(--line-strong)] hover:bg-[var(--surface)]',
                    !isAdmin && 'cursor-not-allowed opacity-70',
                  )}
                >
                  <div
                    className={cn(
                      'flex h-9 w-9 shrink-0 items-center justify-center rounded-xl',
                      asrMode === 'local'
                        ? 'bg-[var(--accent)] text-white'
                        : 'border border-[var(--line)] bg-[var(--surface-subtle)] text-[var(--muted)]',
                    )}
                  >
                    <Cpu className="h-4.5 w-4.5" />
                  </div>
                  <div className="min-w-0">
                    <div className="text-sm font-semibold text-[var(--ink)]">本地 Whisper（离线）</div>
                    <div className="text-[11px] text-[var(--muted)]">本地音频推理 · 无需外网</div>
                  </div>
                </button>

                <button
                  type="button"
                  disabled={!isAdmin}
                  onClick={() => handleSelectAsrMode('cloud')}
                  className={cn(
                    'flex items-center gap-3 rounded-2xl border p-3.5 text-left transition-all cursor-pointer',
                    asrMode === 'cloud'
                      ? 'border-[var(--accent)] bg-[var(--accent-soft)] shadow-sm ring-2 ring-[var(--accent-ring)]'
                      : 'border-[var(--line)] bg-[var(--surface)]/75 hover:border-[var(--line-strong)] hover:bg-[var(--surface)]',
                    !isAdmin && 'cursor-not-allowed opacity-70',
                  )}
                >
                  <div
                    className={cn(
                      'flex h-9 w-9 shrink-0 items-center justify-center rounded-xl',
                      asrMode === 'cloud'
                        ? 'bg-[var(--accent)] text-white'
                        : 'border border-[var(--line)] bg-[var(--surface-subtle)] text-[var(--muted)]',
                    )}
                  >
                    <Cloud className="h-4.5 w-4.5" />
                  </div>
                  <div className="min-w-0">
                    <div className="text-sm font-semibold text-[var(--ink)]">腾讯云 ASR（云端）</div>
                    <div className="text-[11px] text-[var(--muted)]">高精度实时流式转写</div>
                  </div>
                </button>
              </div>

              {/* 第二层：2×2 语种选项卡片 */}
              <div className="rounded-2xl border border-[var(--line)] bg-[var(--surface-subtle)] p-4">
                <div className="mb-2.5 flex items-center justify-between">
                  <span className="text-xs font-medium text-[var(--ink-2)]">
                    {asrMode === 'cloud' ? '腾讯云识别语种' : '本地 Whisper 识别语种'}
                  </span>
                  <span className="text-[11px] text-[var(--muted-2)]">
                    引擎代码：<code className="font-mono text-[var(--muted)]">{asrEngineType}</code>
                  </span>
                </div>
                <div className="grid grid-cols-2 gap-2.5">
                  {currentAsrOptions.map((opt) => {
                    const selected = normalizeAsrEngine(asrEngineType) === opt.value;
                    return (
                      <button
                        key={opt.value}
                        type="button"
                        disabled={!isAdmin}
                        onClick={() => handleSelectAsrOption(opt.value)}
                        className={cn(
                          'flex flex-col rounded-xl border px-3.5 py-2.5 text-left transition-all cursor-pointer',
                          selected
                            ? 'border-[var(--accent)] bg-[var(--accent-soft)] ring-2 ring-[var(--accent-ring)]'
                            : 'border-[var(--line)] bg-[var(--surface)]/75 hover:border-[var(--accent)]/60 hover:bg-[var(--surface)]',
                          !isAdmin && 'cursor-not-allowed opacity-65',
                        )}
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="text-xs font-semibold text-[var(--ink)]">{opt.title}</span>
                          {selected && <CheckCircle2 className="h-3.5 w-3.5 text-[var(--accent)]" />}
                        </div>
                        <div className="mt-0.5 flex items-center justify-between gap-2 text-[11px] text-[var(--muted)]">
                          <span>{opt.desc}</span>
                          <span className="font-mono text-[10px] text-[var(--muted-2)]">{opt.value}</span>
                        </div>
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* ASR 专属内联测试区 */}
              <div className="rounded-2xl border border-[var(--line)] bg-[var(--surface-subtle)] p-3.5">
                <div className="flex items-center justify-between gap-3">
                  <div className="text-xs text-[var(--muted)]">
                    <div className="font-medium text-[var(--ink)]">语音转写服务连通测试</div>
                    <div className="text-[11px] text-[var(--muted-2)]">
                      检测当前所选 {asrMode === 'cloud' ? '腾讯云 ASR 密钥与接口' : '本地 Whisper 推理服务'} 是否可用
                    </div>
                  </div>
                  <Button
                    type="button"
                    variant="glass"
                    size="sm"
                    disabled={!isAdmin || testingAsr}
                    onClick={handleTestAsr}
                  >
                    {testingAsr ? (
                      <Loader2 className="h-3.5 w-3.5 animate-spin" />
                    ) : (
                      <Wifi className="h-3.5 w-3.5" />
                    )}
                    测试语音转写连接
                  </Button>
                </div>

                {asrTestResult && (
                  <div
                    className={cn(
                      'mt-3 rounded-xl border px-3 py-2 text-xs',
                      asrTestResult.success
                        ? 'border-[color-mix(in_srgb,var(--sys-green)_32%,transparent)] bg-[var(--sys-green-soft)] text-[var(--sys-green)]'
                        : 'border-[color-mix(in_srgb,var(--sys-red)_32%,transparent)] bg-[var(--sys-red-soft)] text-[var(--sys-red)]',
                    )}
                  >
                    <div className="flex items-center gap-1.5 font-medium">
                      {asrTestResult.success ? (
                        <CheckCircle2 className="h-4 w-4 shrink-0 text-[var(--sys-green)]" />
                      ) : (
                        <AlertCircle className="h-4 w-4 shrink-0 text-[var(--sys-red)]" />
                      )}
                      <span>{asrTestResult.message}</span>
                    </div>
                    <div className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] opacity-85">
                      <span>引擎：{asrTestResult.label || asrTestResult.engineType}</span>
                      {asrTestResult.latencyMs > 0 && <span>耗时：{asrTestResult.latencyMs} ms</span>}
                    </div>
                    {asrTestResult.detail && (
                      <div className="mt-1 text-[11px] opacity-80">{asrTestResult.detail}</div>
                    )}
                  </div>
                )}
              </div>
            </div>
          )}

          {/* 全局保存/加载反馈提示 */}
          {feedback && (
            <div
              className={cn(
                'mt-3.5 flex items-center gap-2 rounded-2xl border px-3.5 py-2.5 text-xs',
                feedback.type === 'success'
                  ? 'border-[color-mix(in_srgb,var(--sys-green)_32%,transparent)] bg-[var(--sys-green-soft)] text-[var(--sys-green)]'
                  : 'border-[color-mix(in_srgb,var(--sys-red)_32%,transparent)] bg-[var(--sys-red-soft)] text-[var(--sys-red)]',
              )}
            >
              {feedback.type === 'success' ? (
                <CheckCircle2 className="h-4 w-4 shrink-0" />
              ) : (
                <AlertCircle className="h-4 w-4 shrink-0" />
              )}
              <span>{feedback.message}</span>
            </div>
          )}
        </div>

        {/* 底部统一操作栏 */}
        <DialogFooter className="items-center justify-between border-t border-[var(--line)] bg-[var(--surface-subtle)]/70 px-6 py-3.5 sm:justify-between">
          <div className="flex items-center gap-2 text-xs text-[var(--muted)]">
            {isDirty ? (
              <>
                <span className="font-medium text-[var(--sys-amber)]">
                  待保存：{dirtyParts.join('、')}
                </span>
                {isAdmin && (
                  <button
                    type="button"
                    onClick={handleResetChanges}
                    className="inline-flex items-center gap-1 rounded-lg px-2 py-1 text-[11px] font-medium text-[var(--muted)] transition hover:bg-[var(--surface-hover)] hover:text-[var(--ink)] cursor-pointer"
                  >
                    <RotateCcw className="h-3 w-3" />
                    重置修改
                  </button>
                )}
              </>
            ) : (
              <span>当前无未保存修改</span>
            )}
          </div>

          <div className="flex items-center gap-2">
            <Button variant="ghost" size="sm" onClick={() => onOpenChange(false)}>
              关闭
            </Button>
            <Button
              variant="primary"
              size="sm"
              disabled={!isAdmin || !isDirty || validation.hasError || saving || loading}
              onClick={handleSave}
            >
              {saving && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
              保存并生效
            </Button>
          </div>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
