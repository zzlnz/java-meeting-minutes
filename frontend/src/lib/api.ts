import type {
  AiAsrTestVO,
  AiLlmSettingsForm,
  AiLlmSettingsVO,
  AiLlmTestVO,
  AiStatusVO,
  AiTaskVO,
  ApiResult,
  BatchPrecheckVO,
  DeptFormPayload,
  DeptTreeNode,
  FileTextVO,
  FileVO,
  FlatDeptOption,
  GlobalSearchResult,
  MeetingFormPayload,
  MeetingMinutesVO,
  MeetingTranscriptVO,
  MeetingVO,
  MinutesExtractResult,
  MinutesFormPayload,
  NotifyMessageVO,
  PageResult,
  TodoFormPayload,
  TodoSummaryVO,
  TodoVO,
  UploadDuplicateCheckVO,
  UserFormPayload,
  UserVO,
} from '@/types/api';

export class ApiError extends Error {
  code?: number;
  constructor(message: string, code?: number) {
    super(message);
    this.name = 'ApiError';
    this.code = code;
  }
}

export async function apiFetch<T>(
  path: string,
  options: Omit<RequestInit, 'body'> & { body?: unknown } = {},
): Promise<T> {
  const { body, headers, ...rest } = options;
  const isFormData = typeof FormData !== 'undefined' && body instanceof FormData;
  const finalHeaders: Record<string, string> = {};
  if (!isFormData) {
    finalHeaders['Content-Type'] = 'application/json';
  }
  if (headers && !(headers instanceof Headers) && !Array.isArray(headers)) {
    Object.assign(finalHeaders, headers);
  }

  const res = await fetch(path, {
    credentials: 'same-origin',
    ...rest,
    headers: finalHeaders,
    body: isFormData
      ? body
      : body !== undefined && typeof body !== 'string'
        ? JSON.stringify(body)
        : (body as string | undefined),
  });

  let json: ApiResult<T> | null = null;
  try {
    json = (await res.json()) as ApiResult<T>;
  } catch {
    throw new ApiError(`服务返回异常（HTTP ${res.status}）`, res.status);
  }
  if (!json || json.code !== 0) {
    throw new ApiError(json?.message || `请求失败（HTTP ${res.status}）`, json?.code ?? res.status);
  }
  return json.data;
}

export function flattenDeptTree(nodes: DeptTreeNode[], level = 0): FlatDeptOption[] {
  const out: FlatDeptOption[] = [];
  for (const node of nodes || []) {
    out.push({ id: node.id, name: node.name, level });
    if (node.children?.length) {
      out.push(...flattenDeptTree(node.children, level + 1));
    }
  }
  return out;
}

export async function downloadFile(url: string, fallbackName: string): Promise<void> {
  const res = await fetch(url, { credentials: 'same-origin' });
  const contentType = res.headers.get('Content-Type') || '';
  if (!res.ok || contentType.includes('application/json')) {
    let msg = `导出失败（HTTP ${res.status}）`;
    try {
      const json = (await res.json()) as { message?: string };
      if (json?.message) msg = json.message;
    } catch {
      // ignore
    }
    throw new ApiError(msg, res.status);
  }
  const blob = await res.blob();
  const disposition = res.headers.get('Content-Disposition') || '';
  const match = /filename\*=UTF-8''([^;]+)/i.exec(disposition);
  const name = match ? decodeURIComponent(match[1]) : fallbackName;
  const objUrl = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = objUrl;
  link.download = name;
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(objUrl);
}

export async function computeFileSha256(file: File): Promise<string | null> {
  if (!file || typeof window === 'undefined' || !window.crypto?.subtle) return null;
  try {
    const lower = (file.name || '').toLowerCase();
    let buffer: ArrayBuffer;
    if (lower.endsWith('.txt') || lower.endsWith('.md')) {
      let text = await file.text();
      while (text.startsWith('\uFEFF')) text = text.slice(1);
      const normalized = text.replace(/\r\n?/g, '\n').trim();
      buffer = normalized ? new TextEncoder().encode(normalized).buffer : await file.arrayBuffer();
    } else {
      if (file.size > 150 * 1024 * 1024) return null;
      buffer = await file.arrayBuffer();
    }
    const digest = await window.crypto.subtle.digest('SHA-256', buffer);
    return Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('');
  } catch {
    return null;
  }
}

export const authApi = {
  login: (account: string, password: string) =>
    apiFetch<UserVO>('/api/auth/login', {
      method: 'POST',
      body: { account, password },
    }),
};

export const aiApi = {
  status: () => apiFetch<AiStatusVO>('/api/ai/status'),
  getSettings: () => apiFetch<AiLlmSettingsVO>('/api/ai/settings'),
  saveSettings: (form: AiLlmSettingsForm, operatorId: number) =>
    apiFetch<AiLlmSettingsVO>(`/api/ai/settings?operatorId=${operatorId}`, {
      method: 'PUT',
      body: form,
    }),
  testSettings: (form: AiLlmSettingsForm, operatorId: number) =>
    apiFetch<AiLlmTestVO>(`/api/ai/settings/test?operatorId=${operatorId}`, {
      method: 'POST',
      body: form,
    }),
  testAsr: (form: Partial<AiLlmSettingsForm>, operatorId: number) =>
    apiFetch<AiAsrTestVO>(`/api/ai/settings/test-asr?operatorId=${operatorId}`, {
      method: 'POST',
      body: form,
    }),
};

export const notifyApi = {
  unreadCount: (userId: number) =>
    apiFetch<{ count?: number; unread?: number }>(`/api/notify/unread-count?userId=${userId}`),
  list: (userId: number, readFlag?: number | null, limit = 50) => {
    const qs = new URLSearchParams();
    qs.set('userId', String(userId));
    qs.set('limit', String(limit));
    if (readFlag != null) qs.set('readFlag', String(readFlag));
    return apiFetch<NotifyMessageVO[]>(`/api/notify/list?${qs.toString()}`);
  },
  markRead: (id: number, userId: number) =>
    apiFetch<void>(`/api/notify/${id}/read?userId=${userId}`, { method: 'POST' }),
  readAll: (userId: number) =>
    apiFetch<void>(`/api/notify/read-all?userId=${userId}`, { method: 'POST' }),
};

export const orgApi = {
  deptTree: () => apiFetch<DeptTreeNode[]>('/api/dept/tree'),
  createDept: (form: DeptFormPayload, operatorId: number) =>
    apiFetch<number>(`/api/dept?operatorId=${operatorId}`, { method: 'POST', body: form }),
  updateDept: (id: number, form: DeptFormPayload, operatorId: number) =>
    apiFetch<void>(`/api/dept/${id}?operatorId=${operatorId}`, { method: 'PUT', body: form }),
  deleteDept: (id: number, operatorId: number) =>
    apiFetch<void>(`/api/dept/${id}?operatorId=${operatorId}`, { method: 'DELETE' }),
  userPage: (page = 1, size = 200, deptId?: number | null, keyword?: string) => {
    const qs = new URLSearchParams();
    qs.set('page', String(page));
    qs.set('size', String(size));
    if (deptId != null) qs.set('deptId', String(deptId));
    if (keyword) qs.set('keyword', keyword);
    return apiFetch<PageResult<UserVO>>(`/api/user/page?${qs.toString()}`);
  },
  createUser: (form: UserFormPayload, operatorId: number) =>
    apiFetch<number>(`/api/user?operatorId=${operatorId}`, { method: 'POST', body: form }),
  updateUser: (id: number, form: UserFormPayload, operatorId: number) =>
    apiFetch<void>(`/api/user/${id}?operatorId=${operatorId}`, { method: 'PUT', body: form }),
  deleteUser: (id: number, operatorId: number) =>
    apiFetch<void>(`/api/user/${id}?operatorId=${operatorId}`, { method: 'DELETE' }),
};

export const searchApi = {
  search: (keyword: string, limit = 5) => {
    const qs = new URLSearchParams();
    qs.set('keyword', keyword);
    qs.set('limit', String(limit));
    return apiFetch<GlobalSearchResult>(`/api/search?${qs.toString()}`);
  },
};

export const meetingApi = {
  page: (params: { page?: number; size?: number; status?: string; keyword?: string; deptId?: number } = {}) => {
    const qs = new URLSearchParams();
    qs.set('page', String(params.page ?? 1));
    qs.set('size', String(params.size ?? 50));
    if (params.status) qs.set('status', params.status);
    if (params.keyword) qs.set('keyword', params.keyword);
    if (params.deptId != null) qs.set('deptId', String(params.deptId));
    return apiFetch<PageResult<MeetingVO>>(`/api/meeting/page?${qs.toString()}`);
  },
  detail: (id: number) => apiFetch<MeetingVO>(`/api/meeting/${id}`),
  create: (form: MeetingFormPayload, organizerId: number) =>
    apiFetch<number>(`/api/meeting?organizerId=${organizerId}`, {
      method: 'POST',
      body: form,
    }),
  update: (id: number, form: MeetingFormPayload, userId: number) =>
    apiFetch<void>(`/api/meeting/${id}?userId=${userId}`, {
      method: 'PUT',
      body: form,
    }),
  delete: (id: number, operatorId: number) =>
    apiFetch<void>(`/api/meeting/${id}?operatorId=${operatorId}`, {
      method: 'DELETE',
    }),
  changeStatus: (id: number, status: string, operatorId: number) =>
    apiFetch<void>(`/api/meeting/${id}/status?status=${encodeURIComponent(status)}&operatorId=${operatorId}`, {
      method: 'POST',
    }),
  transcript: (id: number) => apiFetch<MeetingTranscriptVO>(`/api/meeting/${id}/transcript`),
};

export const minutesApi = {
  latest: (meetingId: number) => apiFetch<MeetingMinutesVO | null>(`/api/minutes/meeting/${meetingId}/latest`),
  versions: (meetingId: number) => apiFetch<MeetingMinutesVO[]>(`/api/minutes/meeting/${meetingId}/versions`),
  create: (form: MinutesFormPayload, userId: number) =>
    apiFetch<number>(`/api/minutes?userId=${userId}`, { method: 'POST', body: form }),
  update: (id: number, form: MinutesFormPayload, userId: number) =>
    apiFetch<void>(`/api/minutes/${id}?userId=${userId}`, { method: 'PUT', body: form }),
  publish: (id: number, userId: number) =>
    apiFetch<void>(`/api/minutes/${id}/publish?userId=${userId}`, { method: 'POST' }),
  extract: (meetingId: number, summary: string, userId: number) =>
    apiFetch<MinutesExtractResult>(`/api/minutes/ai/extract?userId=${userId}`, {
      method: 'POST',
      body: { meetingId, summary },
    }),
  exportFile: (id: number, format: 'docx' | 'pdf', fallbackTitle?: string) =>
    downloadFile(
      `/api/minutes/${id}/export?format=${format}`,
      `${fallbackTitle || '会议纪要'}.${format}`,
    ),
};

export const fileApi = {
  page: (params: { meetingId: number; page?: number; size?: number; category?: string; keyword?: string }) => {
    const qs = new URLSearchParams();
    qs.set('meetingId', String(params.meetingId));
    qs.set('page', String(params.page ?? 1));
    qs.set('size', String(params.size ?? 100));
    if (params.category) qs.set('category', params.category);
    if (params.keyword) qs.set('keyword', params.keyword);
    return apiFetch<PageResult<FileVO>>(`/api/file/page?${qs.toString()}`);
  },
  checkDuplicate: (
    meetingId: number,
    files: Array<{ originalName: string; fileSize: number; contentHash: string | null }>,
    operatorId: number,
  ) =>
    apiFetch<UploadDuplicateCheckVO>(
      `/api/file/check-duplicate?meetingId=${meetingId}&operatorId=${operatorId}`,
      { method: 'POST', body: { files } },
    ),
  upload: (meetingId: number, files: File[], uploadedBy: number, force = false) => {
    const fd = new FormData();
    for (const f of files) fd.append('files', f);
    return apiFetch<{ count: number; ids: number[] }>(
      `/api/file/upload?meetingId=${meetingId}&uploadedBy=${uploadedBy}&force=${force}`,
      { method: 'POST', body: fd },
    );
  },
  batchPrecheck: (meetingId: number, fileIds: number[] | null, operatorId: number) => {
    const qs = new URLSearchParams();
    qs.set('meetingId', String(meetingId));
    qs.set('operatorId', String(operatorId));
    if (fileIds?.length) {
      fileIds.forEach((id) => qs.append('fileIds', String(id)));
    }
    return apiFetch<BatchPrecheckVO>(`/api/file/batch-precheck?${qs.toString()}`);
  },
  batchParse: (meetingId: number, fileIds: number[] | null, operatorId: number) =>
    apiFetch<AiTaskVO>(`/api/file/batch-parse?meetingId=${meetingId}&operatorId=${operatorId}`, {
      method: 'POST',
      body: { fileIds: fileIds?.length ? fileIds : null },
    }),
  updateTags: (id: number, tags: string[], operatorId: number) =>
    apiFetch<void>(`/api/file/${id}?operatorId=${operatorId}`, {
      method: 'PUT',
      body: { tags },
    }),
  delete: (id: number, operatorId: number) =>
    apiFetch<void>(`/api/file/${id}?operatorId=${operatorId}`, { method: 'DELETE' }),
  batchDelete: (ids: number[], operatorId: number) =>
    apiFetch<{ count: number }>(`/api/file/batch-delete?operatorId=${operatorId}`, {
      method: 'POST',
      body: ids,
    }),
  text: (id: number) => apiFetch<FileTextVO>(`/api/file/${id}/text`),
  parse: (id: number, operatorId: number) =>
    apiFetch<AiTaskVO>(`/api/file/${id}/parse?operatorId=${operatorId}`, { method: 'POST' }),
};

export const aiTaskApi = {
  create: (meetingId: number, operatorId: number) =>
    apiFetch<AiTaskVO>(`/api/ai/task?meetingId=${meetingId}&operatorId=${operatorId}`, {
      method: 'POST',
    }),
  latest: (meetingId: number) => apiFetch<AiTaskVO | null>(`/api/ai/task/latest?meetingId=${meetingId}`),
  running: () => apiFetch<AiTaskVO[]>('/api/ai/task/running'),
  get: (taskNo: string) => apiFetch<AiTaskVO>(`/api/ai/task/${encodeURIComponent(taskNo)}`),
  retry: (taskNo: string, operatorId: number) =>
    apiFetch<AiTaskVO>(`/api/ai/task/${encodeURIComponent(taskNo)}/retry?operatorId=${operatorId}`, {
      method: 'POST',
    }),
  cancel: (taskNo: string, operatorId: number) =>
    apiFetch<AiTaskVO>(`/api/ai/task/${encodeURIComponent(taskNo)}/cancel?operatorId=${operatorId}`, {
      method: 'POST',
    }),
};

export const todoApi = {
  summary: (userId: number) => apiFetch<TodoSummaryVO>(`/api/todo/summary?userId=${userId}`),
  page: (params: {
    page?: number;
    size?: number;
    assigneeId?: number;
    creatorId?: number;
    dispatchStatus?: string;
    status?: string;
    meetingId?: number;
    keyword?: string;
    viewerId?: number;
  }) => {
    const qs = new URLSearchParams();
    qs.set('page', String(params.page ?? 1));
    qs.set('size', String(params.size ?? 50));
    if (params.assigneeId != null) qs.set('assigneeId', String(params.assigneeId));
    if (params.creatorId != null) qs.set('creatorId', String(params.creatorId));
    if (params.dispatchStatus) qs.set('dispatchStatus', params.dispatchStatus);
    if (params.status) qs.set('status', params.status);
    if (params.meetingId != null) qs.set('meetingId', String(params.meetingId));
    if (params.keyword) qs.set('keyword', params.keyword);
    if (params.viewerId != null) qs.set('viewerId', String(params.viewerId));
    return apiFetch<PageResult<TodoVO>>(`/api/todo/page?${qs.toString()}`);
  },
  changeStatus: (id: number, status: string, operatorId: number) =>
    apiFetch<void>(`/api/todo/${id}/status?status=${encodeURIComponent(status)}&operatorId=${operatorId}`, {
      method: 'POST',
    }),
  dispatch: (id: number, body: { assigneeId: number; dueTime?: string | null }, operatorId: number) =>
    apiFetch<void>(`/api/todo/${id}/dispatch?operatorId=${operatorId}`, {
      method: 'POST',
      body,
    }),
  create: (form: TodoFormPayload, creatorId: number) =>
    apiFetch<number>(`/api/todo?creatorId=${creatorId}`, {
      method: 'POST',
      body: form,
    }),
  dispatchBatch: (
    forms: Array<{ id: number; assigneeId: number; dueTime?: string | null }>,
    operatorId: number,
  ) =>
    apiFetch<{ count: number }>(`/api/todo/dispatch-batch?operatorId=${operatorId}`, {
      method: 'POST',
      body: forms,
    }),
  reassign: (id: number, body: { assigneeId: number; dueTime?: string | null }, operatorId: number) =>
    apiFetch<void>(`/api/todo/${id}/reassign?operatorId=${operatorId}`, {
      method: 'POST',
      body,
    }),
  update: (id: number, form: TodoFormPayload, operatorId: number) =>
    apiFetch<void>(`/api/todo/${id}?operatorId=${operatorId}`, {
      method: 'PUT',
      body: form,
    }),
  delete: (id: number, operatorId: number) =>
    apiFetch<void>(`/api/todo/${id}?operatorId=${operatorId}`, {
      method: 'DELETE',
    }),
  scanOverdue: (operatorId: number) =>
    apiFetch<{ count: number }>(`/api/todo/scan-overdue?operatorId=${operatorId}`, {
      method: 'POST',
    }),
};
