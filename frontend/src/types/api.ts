export interface ApiResult<T> {
  code: number;
  message: string;
  data: T;
}

export interface PageResult<T> {
  total: number;
  page: number;
  size: number;
  records: T[];
}

export interface UserVO {
  id: number;
  deptId: number | null;
  deptName: string | null;
  name: string;
  account: string;
  role: 'ADMIN' | 'MANAGER' | 'EMPLOYEE' | string;
  email: string | null;
  status: number | null;
}

export interface DeptTreeNode {
  id: number;
  parentId: number | null;
  name: string;
  leaderId: number | null;
  leaderName: string | null;
  sortOrder: number | null;
  children: DeptTreeNode[];
}

export interface FlatDeptOption {
  id: number;
  name: string;
  level: number;
}

export type MeetingStatus =
  | 'DRAFT'
  | 'ONGOING'
  | 'FINISHED'
  | 'MINUTES_PENDING'
  | 'PUBLISHED'
  | 'CANCELLED';

export type MeetingTemplateType = 'GENERAL' | 'REVIEW' | 'WEEKLY' | 'ONE_ON_ONE' | 'RETRO';

export interface MeetingVO {
  id: number;
  title: string;
  organizerId: number;
  organizerName: string | null;
  deptId: number | null;
  deptName: string | null;
  startTime: string;
  endTime: string | null;
  location: string | null;
  status: MeetingStatus;
  templateType: MeetingTemplateType;
  audioName: string | null;
  audioSize: number | null;
  hasAudio: boolean;
  hasTranscript: boolean;
  transcriptSource: string | null;
  transcriptModel: string | null;
  participantIds: number[];
  participantNames: string[];
  createdAt: string | null;
}

export interface MeetingFormPayload {
  title: string;
  deptId: number | null;
  organizerId: number;
  startTime: string;
  location: string;
  templateType: MeetingTemplateType;
  participantIds: number[];
}

export interface TodoVO {
  id: number;
  meetingId: number | null;
  minutesId: number | null;
  meetingTitle: string | null;
  assigneeId: number | null;
  assigneeName: string | null;
  creatorId: number | null;
  creatorName: string | null;
  content: string;
  detail: string | null;
  dueTime: string | null;
  priority: 'HIGH' | 'NORMAL' | 'LOW' | string;
  status: 'PENDING' | 'ACCEPTED' | 'DOING' | 'DONE' | 'OVERDUE' | 'CANCELLED' | string;
  source: string | null;
  confidence: number | null;
  sourceQuote: string | null;
  sourceFile?: string | null;
  needReview: number | null;
  dispatchStatus: 'DRAFT' | 'DISPATCHED' | string;
  dispatcherId: number | null;
  dispatcherName: string | null;
  dispatchedAt: string | null;
  doneAt: string | null;
  createdAt: string | null;
}

export interface TodoSummaryVO {
  pending?: number;
  accepted?: number;
  doing?: number;
  done?: number;
  overdue?: number;
  draft?: number;
  [key: string]: number | undefined;
}

export interface AiStatusVO {
  enabled: boolean;
  provider: string;
  model: string;
  cloud: boolean;
  apiKeyConfigured: boolean;
  asrProvider: string | null;
  asrModel: string | null;
  asrCloud: boolean;
  asrLabel: string | null;
}

export type ToneVariant = 'gray' | 'blue' | 'green' | 'amber' | 'red' | 'purple';

export const MEETING_STATUS_META: Record<MeetingStatus, { label: string; tone: ToneVariant }> = {
  DRAFT: { label: '草稿', tone: 'gray' },
  ONGOING: { label: '进行中', tone: 'blue' },
  FINISHED: { label: '已结束', tone: 'purple' },
  MINUTES_PENDING: { label: '纪要待确认', tone: 'amber' },
  PUBLISHED: { label: '已发布', tone: 'green' },
  CANCELLED: { label: '已取消', tone: 'red' },
};

export const ROLE_LABELS: Record<string, string> = {
  ADMIN: '管理员',
  MANAGER: '部门经理',
  EMPLOYEE: '员工',
};

export const MEETING_TEMPLATES: Record<
  MeetingTemplateType,
  { label: string; desc: string; focus: string[]; titleHint: string }
> = {
  GENERAL: {
    label: '通用会议',
    desc: '常规纪要结构',
    focus: ['议题与结论', '决策与依据', '待办与负责人'],
    titleHint: '例如：登录模块进度会',
  },
  REVIEW: {
    label: '评审会',
    desc: '突出结论、风险与待确认项',
    focus: ['评审结论', '风险与待确认项', '改进动作'],
    titleHint: '例如：支付模块方案评审会',
  },
  WEEKLY: {
    label: '周会',
    desc: '突出进展、阻塞与下周计划',
    focus: ['本周进展', '阻塞与风险', '下周计划'],
    titleHint: '例如：研发组第 12 周周会',
  },
  ONE_ON_ONE: {
    label: '1:1',
    desc: '突出反馈、承诺与跟进',
    focus: ['反馈与诉求', '双方承诺', '后续跟进'],
    titleHint: '例如：与李四的季度 1:1',
  },
  RETRO: {
    label: '复盘会',
    desc: '突出根因与改进动作',
    focus: ['问题与根因', '改进动作', '责任人与时间'],
    titleHint: '例如：双十一活动复盘会',
  },
};

export interface MeetingMinutesVO {
  id: number;
  meetingId: number;
  version: number;
  summary: string | null;
  topics: string | null;
  decisions: string | null;
  source: 'MANUAL' | 'AI' | string;
  confirmStatus: 'DRAFT' | 'REVIEWING' | 'PUBLISHED' | string;
  batchTaskNo: string | null;
  sourceFiles: string | null;
  conflicts: string | null;
  gaps: string | null;
  createdBy: number | null;
  publishedBy: number | null;
  publishedAt: string | null;
  createdAt: string | null;
  updatedAt: string | null;
}

export interface MinutesTopic {
  title: string;
  conclusion: string;
  sourceFiles?: string[];
}

export interface MinutesDecision {
  content: string;
  quote?: string;
  sourceFiles?: string[];
}

export interface MinutesSourceFile {
  fileId?: number;
  fileName: string;
  category?: string;
  status?: string;
  errorMsg?: string;
}

export interface MinutesConflict {
  topic?: string;
  detail?: string;
  description?: string;
  sources?: string[];
}

export interface MinutesGap {
  chunkIndex?: number;
  total?: number;
  errorMsg?: string;
}

export interface MinutesFormPayload {
  meetingId?: number;
  summary: string;
  topics: string;
  decisions: string;
  todos?: string;
  publishNow?: boolean;
}

export interface MinutesExtractTodo {
  content: string;
  assigneeId?: number | null;
  assigneeName?: string | null;
  dueTime?: string | null;
  priority?: string | null;
  sourceQuote?: string | null;
}

export interface MinutesExtractResult {
  topics: MinutesTopic[];
  decisions: MinutesDecision[];
  todos: MinutesExtractTodo[];
}

export interface FileVO {
  id: number;
  meetingId: number;
  originalName: string;
  fileSize: number;
  fileSizeText: string;
  fileExt: string;
  category: 'AUDIO' | 'TEXT' | string;
  asrModel: string | null;
  hasContent: boolean;
  tags: string[];
  parseStatus: 'UPLOADED' | 'QUEUED' | 'TRANSCRIBING' | 'EXTRACTING' | 'SUCCESS' | 'FAILED' | string;
  taskNo: string | null;
  errorMsg: string | null;
  uploadedBy: number | null;
  uploadedByName: string | null;
  createdAt: string | null;
}

export interface TranscriptSegment {
  start: number;
  end?: number;
  text: string;
  speaker?: string;
}

export interface FileTextVO {
  id: number;
  fileName: string;
  category: string;
  contentSource?: string | null;
  asrModel?: string | null;
  content: string;
  segments?: TranscriptSegment[];
}

export interface MeetingTranscriptVO {
  meetingId: number;
  transcript: string | null;
  source: string | null;
  asrModel: string | null;
}

export interface DuplicateFileItem {
  index: number;
  fileName: string;
  category: string;
  matchType: 'SAME_CONTENT_IN_MEETING' | 'SAME_NAME_IN_MEETING' | 'SAME_CONTENT_OTHER_MEETING' | 'DUPLICATE_IN_BATCH' | string;
  reason: string;
  existingFileId: number | null;
  existingFileName: string | null;
  existingMeetingId: number | null;
  existingMeetingTitle: string | null;
  existingCreatedAt: string | null;
}

export interface UploadDuplicateCheckVO {
  hasDuplicates: boolean;
  totalChecked: number;
  duplicateCount: number;
  duplicates: DuplicateFileItem[];
}

export interface BatchPrecheckVO {
  meetingId: number;
  totalSelected: number;
  eligibleCount: number;
  unavailableCount: number;
  totalSize: number;
  totalSizeText: string;
  audioDurationSeconds: number;
  audioDurationText: string;
  pendingAudioCount: number;
  durationEstimated: boolean;
  estimatedMinSeconds: number;
  estimatedMaxSeconds: number;
  estimatedText: string;
  estimatedAsrSeconds: number;
  estimatedLlmSeconds: number;
  estimatedAsrText: string;
  estimatedLlmText: string;
  engineSummary: string;
  canStart: boolean;
  running: boolean;
  blockReason: string | null;
  warnings: string[];
  eligibleFiles: Array<{
    id: number;
    originalName: string;
    category: string;
    fileSize: number;
    fileSizeText: string;
    durationSeconds: number | null;
    durationText: string | null;
    status: string;
  }>;
  unavailableFiles: Array<{
    id: number;
    originalName: string;
    reason: string;
  }>;
}

export interface AiBatchItemVO {
  fileId: number;
  fileName: string;
  category: string;
  status: string;
  stage: string | null;
  progress: number | null;
  errorMsg: string | null;
}

export interface AiTaskVO {
  taskNo: string;
  meetingId: number;
  meetingTitle: string | null;
  status: string;
  stage: string | null;
  progress: number | null;
  errorMsg: string | null;
  model: string | null;
  asrModel: string | null;
  provider: string | null;
  costMs: number | null;
  asrCostMs: number | null;
  llmCostMs: number | null;
  batchTotal: number | null;
  batchSucceeded: number | null;
  batchFailed: number | null;
  currentFile: string | null;
  items: AiBatchItemVO[] | null;
  startedAt: string | null;
  finishedAt: string | null;
}

export interface TodoFormPayload {
  meetingId?: number;
  minutesId?: number;
  assigneeId?: number | null;
  content: string;
  detail?: string;
  dueTime?: string | null;
  priority?: string;
  dispatchNow?: boolean;
}

export const AI_RUNNING_STATUSES = new Set([
  'QUEUED',
  'TRANSCRIBING',
  'SEGMENTING',
  'EXTRACTING',
  'MERGING',
  'NORMALIZING',
]);

export const AI_STAGE_LABELS: Record<string, string> = {
  QUEUED: '已排队',
  TRANSCRIBING: '① ASR 转写中',
  TRANSCRIBE: '① ASR 转写',
  SEGMENTING: '② 切分文本',
  SEGMENT: '② 转待办 · 切分',
  EXTRACTING: '② 提炼纪要与待办',
  EXTRACT: '② 转待办 · 提炼',
  MERGING: '② 跨片段归并',
  MERGE: '② 转待办 · 归并',
  NORMALIZING: '② 校对格式',
  NORMALIZE: '② 转待办 · 校对',
  REVIEW: '② 复核',
  DONE: '已完成',
  SUCCESS: '已完成',
  PARTIAL_SUCCESS: '部分完成',
  FAILED: '已失败',
};

export const FILE_PARSE_STATUS_META: Record<string, { label: string; tone: ToneVariant }> = {
  UPLOADED: { label: '待整理', tone: 'gray' },
  QUEUED: { label: '排队中', tone: 'blue' },
  TRANSCRIBING: { label: '转写中', tone: 'blue' },
  EXTRACTING: { label: '整理中', tone: 'blue' },
  PARSING: { label: '整理中', tone: 'blue' },
  SUCCESS: { label: '已完成', tone: 'green' },
  FAILED: { label: '失败', tone: 'red' },
};

export const TODO_STATUS_META: Record<string, { label: string; tone: ToneVariant }> = {
  PENDING: { label: '待接收', tone: 'amber' },
  ACCEPTED: { label: '已接单', tone: 'blue' },
  DOING: { label: '处理中', tone: 'blue' },
  DONE: { label: '已完成', tone: 'green' },
  OVERDUE: { label: '已逾期', tone: 'red' },
  CANCELLED: { label: '已取消', tone: 'gray' },
};

export interface NotifyMessageVO {
  id: number;
  userId: number;
  type: string;
  title: string;
  content: string | null;
  bizType: string | null;
  bizId: number | null;
  readFlag: number;
  readAt: string | null;
  createdAt: string | null;
}

export interface AiLlmSettingsVO {
  provider: 'ollama' | 'cloud' | string;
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

export interface AiLlmSettingsForm {
  provider: string;
  localBaseUrl: string;
  localModel: string;
  cloudBaseUrl: string;
  cloudModel: string;
  apiKey?: string;
  clearApiKey?: boolean;
  jsonMode: boolean;
  asrEngineType: string;
}

export interface AiAsrTestVO {
  success: boolean;
  message: string;
  provider: string;
  engineType: string;
  label: string;
  latencyMs: number;
  detail: string | null;
}

export interface AiLlmTestVO {
  success: boolean;
  message: string;
  provider: string;
  model: string;
  latencyMs: number;
  promptTokens: number;
  outputTokens: number;
  sample: string | null;
  asr: AiAsrTestVO | null;
}

export interface DeptFormPayload {
  parentId: number | null;
  name: string;
  leaderId?: number | null;
  sortOrder?: number | null;
  status?: number | null;
}

export interface UserFormPayload {
  deptId: number | null;
  name: string;
  account: string;
  password?: string;
  role: string;
  email?: string;
  status?: number | null;
}

export interface GlobalSearchResult {
  meetings: Array<{
    type: 'meeting';
    id: number;
    meetingId: number;
    title: string;
    status: MeetingStatus;
    time: string | null;
  }>;
  minutes: Array<{
    type: 'minutes';
    id: number;
    meetingId: number;
    title: string;
    snippet: string;
    status: string;
  }>;
  todos: Array<{
    type: 'todo';
    id: number;
    meetingId: number | null;
    title: string | null;
    snippet: string;
    status: string;
    dispatchStatus: string;
  }>;
  files: Array<{
    type: 'file';
    id: number;
    meetingId: number;
    title: string;
    meetingTitle: string;
    snippet: string;
  }>;
}
