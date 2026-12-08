'use strict';

(function () {
  let user = null;
  try {
    user = JSON.parse(localStorage.getItem('meetingUser') || 'null');
  } catch (e) {
    // 本地缓存被手改/损坏时不让整个应用停在空白页
    localStorage.removeItem('meetingUser');
  }
  if (!user || typeof user !== 'object' || user.id == null || !user.name || !user.role) {
    localStorage.removeItem('meetingUser');
    location.href = '/index.html';
    return;
  }

  const TodoSort = window.TodoSort;

  const MEETING_STATUS = {
    DRAFT: ['草稿', 'gray'],
    ONGOING: ['进行中', 'blue'],
    FINISHED: ['已结束', 'purple'],
    MINUTES_PENDING: ['纪要待确认', 'amber'],
    PUBLISHED: ['已发布', 'green'],
    CANCELLED: ['已取消', 'red']
  };

  const TODO_STATUS = {
    PENDING: ['待接收', 'amber'],
    ACCEPTED: ['已接单', 'blue'],
    DOING: ['处理中', 'blue'],
    DONE: ['已完成', 'green'],
    OVERDUE: ['已逾期', 'red'],
    CANCELLED: ['已取消', 'gray']
  };

  const STAGES = {
    QUEUED: '已排队',
    TRANSCRIBE: '① ASR 转写',
    SEGMENT: '② 转待办 · 切分',
    EXTRACT: '② 转待办 · 提炼',
    MERGE: '② 转待办 · 归并',
    NORMALIZE: '② 转待办 · 校对',
    REVIEW: '② 转待办 · 复核',
    DONE: '已完成',
    FAILED: '已失败'
  };

  const ROLE = { ADMIN: '管理员', MANAGER: '部门经理', EMPLOYEE: '员工' };

  const MEETING_TEMPLATES = {
    GENERAL: ['通用会议', '常规纪要结构'],
    REVIEW: ['评审会', '突出结论、风险与待确认项'],
    WEEKLY: ['周会', '突出进展、阻塞与下周计划'],
    ONE_ON_ONE: ['1:1', '突出反馈、承诺与跟进'],
    RETRO: ['复盘会', '突出根因与改进动作']
  };

  const TEMPLATE_FOCUS = {
    GENERAL: ['议题与结论', '决策与依据', '待办与负责人'],
    REVIEW: ['评审结论', '风险与待确认项', '改进动作'],
    WEEKLY: ['本周进展', '阻塞与风险', '下周计划'],
    ONE_ON_ONE: ['反馈与诉求', '双方承诺', '后续跟进'],
    RETRO: ['问题与根因', '改进动作', '责任人与时间']
  };

  const TEMPLATE_TITLE_HINT = {
    GENERAL: '例如：登录模块进度会',
    REVIEW: '例如：支付模块方案评审会',
    WEEKLY: '例如：研发组第 12 周周会',
    ONE_ON_ONE: '例如：与李四的季度 1:1',
    RETRO: '例如：双十一活动复盘会'
  };

  const state = {
    view: 'meetings',
    users: [],
    depts: [],
    aiStatus: null,
    meeting: null,
    meetingTodos: [],
    minutes: null,
    minutesVersions: [],
    tasks: new Map(),
    taskTimer: null,
    smoothTimer: null,
    previewEsc: null,
    uploadId: null,
    filterDept: null,
    todoTab: null,
    todoSummary: {},
    todoView: localStorage.getItem('todoView') === 'list' ? 'list' : 'board',
    selectedTodoId: null,
    todoKeyword: '',
    todoMeeting: null,
    todoRecords: [],
    queueSelected: new Set(),
    todoCacheKey: null,
    todoCreatedTotal: 0,
    todoSort: TodoSort.normalize({
      field: localStorage.getItem('todoSortField') || 'due',
      dir: localStorage.getItem('todoSortDir') || 'asc'
    }),
    todoMore: null,
    todoMoreOutside: null,
    todoMoreEsc: null,
    inlineEditor: null,
    inlineEsc: null,
    meetingTodoSort: { field: 'due', dir: 'asc' },
    todoKeyHandler: null,
    suppressNoteClick: false,
    minutesDirty: false,
    modalGuard: null,
    meetingFilter: { status: '', keyword: '' },
    meetingFiles: [],
    fileFilter: { category: '', keyword: '' },
    deptTree: [],
    orgUsers: []
  };

  const $ = (sel, el = document) => el.querySelector(sel);
  const $$ = (sel, el = document) => Array.from(el.querySelectorAll(sel));

  function esc(s) {
    return String(s === null || s === undefined ? '' : s)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  }

  function fmt(t) {
    if (!t) return '—';
    return String(t).replace('T', ' ').slice(0, 16);
  }

  function dt(v) {
    if (!v) return null;
    return v.length === 16 ? v.replace('T', ' ') + ':00' : v.replace('T', ' ');
  }

  function pill(map, key) {
    const v = map[key] || [key || '—', 'gray'];
    return `<span class="pill ${v[1]}">${esc(v[0])}</span>`;
  }

  /* ---------- 页面版式辅助 ---------- */
  function pageHead(title, sub, actionsHtml = '') {
    return `<header class="page-head"><div><h2>${title}</h2>${sub ? `<p>${sub}</p>` : ''}</div>${actionsHtml ? `<div class="head-actions">${actionsHtml}</div>` : ''}</header>`;
  }

  function sectionCard(title, body, id = '', headExtra = '') {
    return `<section class="card section-card"${id ? ` id="${id}"` : ''}>
      <div class="card-head"><h3>${esc(title)}</h3>${headExtra}</div>
      <div class="section-body">${body}</div>
    </section>`;
  }

  function meetingStamp(status) {
    return pill(MEETING_STATUS, status);
  }

  function priorityText(p) {
    if (p === 'HIGH') return '<span class="pill red">高</span>';
    if (p === 'LOW') return '<span class="pill gray">低</span>';
    return '<span class="pill gray">普通</span>';
  }

  function isManagerUser() {
    return user.role === 'ADMIN' || user.role === 'MANAGER';
  }

  function isTodoAssignee(t) {
    return t.assigneeId !== null && t.assigneeId !== undefined && Number(t.assigneeId) === Number(user.id);
  }

  function isTodoCreator(t) {
    return t.creatorId !== null && t.creatorId !== undefined && Number(t.creatorId) === Number(user.id);
  }

  function canManageTodo(t) {
    return user.role === 'ADMIN'
      || isTodoCreator(t)
      || (t.dispatcherId && Number(t.dispatcherId) === Number(user.id));
  }

  /** 草稿只有会议组织者（创建人）或管理员能确认，避免别的部门经理越权派发 */
  function canConfirmDraft(t) {
    return user.role === 'ADMIN' || isTodoCreator(t);
  }

  /** 把“派发状态 + 执行状态”合成一个用户能看懂的业务状态 */
  function todoDisplay(t) {
    if (t.status === 'CANCELLED') return ['已取消', 'gray'];
    if (t.status === 'DONE') return ['已完成', 'green'];
    if (t.status === 'OVERDUE') return ['已逾期', 'red'];
    if (t.dispatchStatus === 'DRAFT') {
      return t.assigneeId ? ['待确认', 'amber'] : ['待指派', 'amber'];
    }
    if (t.status === 'PENDING') return ['待接收', 'amber'];
    if (t.status === 'ACCEPTED') return ['已接单', 'blue'];
    if (t.status === 'DOING') return ['处理中', 'blue'];
    return [t.status || '—', 'gray'];
  }

  function todoStatusPill(t) {
    const v = todoDisplay(t);
    return `<span class="pill ${v[1]}">${esc(v[0])}</span>`;
  }

  function toLocalInput(t) {
    if (!t) return '';
    return String(t).replace(' ', 'T').slice(0, 16);
  }

  function localDateTimeValue(date = new Date()) {
    const p = (n) => String(n).padStart(2, '0');
    return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())}T${p(date.getHours())}:${p(date.getMinutes())}`;
  }

  function meetingTimeRange(m) {
    if (!m || !m.startTime) return '时间待定';
    const start = fmt(m.startTime);
    if (!m.endTime) return start + ' 开始';
    const end = fmt(m.endTime);
    return start.slice(0, 10) === end.slice(0, 10)
      ? start + '–' + end.slice(11)
      : start + '–' + end;
  }

  function meetingEndText(m) {
    if (!m) return '—';
    if (m.endTime) return fmt(m.endTime);
    if (m.status === 'CANCELLED') return '会议已取消';
    if (['FINISHED', 'MINUTES_PENDING', 'PUBLISHED'].includes(m.status)) return '未记录';
    return '结束后自动记录';
  }

  function meetingDurationText(m) {
    if (!m || !m.startTime || !m.endTime) return '';
    const start = new Date(String(m.startTime).replace(' ', 'T'));
    const end = new Date(String(m.endTime).replace(' ', 'T'));
    const minutes = Math.round((end - start) / 60000);
    if (!Number.isFinite(minutes) || minutes <= 0) return '';
    if (minutes < 60) return minutes + ' 分钟';
    const hours = Math.floor(minutes / 60);
    const rest = minutes % 60;
    return hours + ' 小时' + (rest ? ' ' + rest + ' 分钟' : '');
  }

  function quickDue(key) {
    const d = new Date();
    d.setSeconds(0, 0);
    d.setHours(18, 0, 0, 0);
    if (key === 'tomorrow') {
      d.setDate(d.getDate() + 1);
    } else if (key === 'friday') {
      const delta = (5 - d.getDay() + 7) % 7;
      d.setDate(d.getDate() + delta);
    } else if (key === 'monday') {
      const delta = (1 - d.getDay() + 7) % 7 || 7;
      d.setDate(d.getDate() + delta);
    }
    const p = (n) => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`;
  }

  /* 导出返回二进制，api() 写死 res.json() 会直接抛「服务返回异常」，所以单独处理。
     出错时仍然按 JSON 读 message，保证错误提示和其他接口一致。 */
  async function downloadFile(path, fallbackName) {
    const res = await fetch(path);
    if (!res.ok) {
      let message = '导出失败（HTTP ' + res.status + '）';
      try {
        const json = await res.json();
        if (json && json.message) message = json.message;
      } catch (e) { /* 二进制或空响应，保留默认提示 */ }
      throw new Error(message);
    }
    const blob = await res.blob();
    const disposition = res.headers.get('Content-Disposition') || '';
    const match = /filename\*=UTF-8''([^;]+)/i.exec(disposition);
    const name = match ? decodeURIComponent(match[1]) : fallbackName;
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = name;
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
  }

  async function api(path, opts = {}) {
    const config = Object.assign({}, opts);
    if (!(config.body instanceof FormData)) {
      config.headers = Object.assign({ 'Content-Type': 'application/json' }, config.headers || {});
      if (config.body && typeof config.body !== 'string') {
        config.body = JSON.stringify(config.body);
      }
    }
    const res = await fetch(path, config);
    let json = null;
    try {
      json = await res.json();
    } catch (e) {
      throw new Error('服务返回异常（HTTP ' + res.status + '）');
    }
    if (!json || json.code !== 0) {
      throw new Error((json && json.message) || ('请求失败（HTTP ' + res.status + '）'));
    }
    return json.data;
  }

  function toast(message, type) {
    const root = $('#toastRoot');
    const el = document.createElement('div');
    el.className = 'toast' + (type === 'err' ? ' err' : '');
    el.textContent = message;
    root.appendChild(el);
    setTimeout(() => el.remove(), 3200);
  }

  function modal(title, bodyHtml, onOk, okText, hideCancel = false, extraFootHtml = '', cancelText = '取消') {
    const root = $('#modalRoot');
    cleanupModalRoot();
    root.innerHTML = `
      <div class="mask">
        <div class="modal">
          <h3>${esc(title)}</h3>
          <div class="modal-body">${bodyHtml}</div>
          <div class="modal-foot">
            ${hideCancel ? '' : `<button class="btn ghost" id="mCancel">${esc(cancelText || '取消')}</button>`}
            ${extraFootHtml}
            <button class="btn primary" id="mOk">${esc(okText || '保存')}</button>
          </div>
        </div>
      </div>`;
    root.classList.add('show');
    const cancelBtn = $('#mCancel');
    const tryClose = () => {
      if (state.modalGuard && state.modalGuard() === false) return;
      closeModal();
    };
    if (cancelBtn) cancelBtn.onclick = tryClose;
    $('#mOk').onclick = async () => {
      const btn = $('#mOk');
      btn.disabled = true;
      try {
        const result = await onOk();
        if (result === false) {
          btn.disabled = false;
          return;
        }
        closeModal();
      } catch (e) {
        toast(friendlyError(e), 'err');
        btn.disabled = false;
      }
    };
    root.querySelector('.mask').addEventListener('click', (e) => {
      if (e.target.classList.contains('mask')) tryClose();
    });
  }

  function closeModal() {
    state.modalGuard = null;
    state.minutesDirty = false;
    cleanupModalRoot();
    const root = $('#modalRoot');
    root.classList.remove('show');
    root.innerHTML = '';
  }

  /** 关闭弹窗前的统一清理：停止预览音频、移除 Esc 监听，避免内存泄漏 */
  function cleanupModalRoot() {
    const audio = $('#previewAudio');
    if (audio) {
      audio.pause();
      audio.removeAttribute('src');
      audio.load();
    }
    if (state.previewEsc) {
      document.removeEventListener('keydown', state.previewEsc);
      state.previewEsc = null;
    }
  }

  function flattenDepts(nodes, level, out) {
    nodes.forEach((n) => {
      out.push({
        id: n.id, name: n.name, level: level,
        parentId: n.parentId, leaderId: n.leaderId, leaderName: n.leaderName,
        sortOrder: n.sortOrder
      });
      flattenDepts(n.children || [], level + 1, out);
    });
    return out;
  }

  async function loadUsers() {
    const data = await api('/api/user/page?page=1&size=200');
    state.users = data.records || [];
  }

  async function loadDepts() {
    const tree = await api('/api/dept/tree');
    state.deptTree = tree || [];
    state.depts = flattenDepts(tree || [], 0, []);
  }

  async function loadAiStatus() {
    try {
      state.aiStatus = await api('/api/ai/status');
    } catch (e) {
      state.aiStatus = null;
    }
    renderAiStatus();
    renderAiEngine();
  }

  function aiProviderLabel(s) {
    if (!s) return '在线';
    if (!s.enabled) return '已关闭';
    if (s.provider === 'cloud') return s.apiKeyConfigured ? '云端 API' : '云端未配置';
    return '本地 Ollama';
  }

  function asrEngineLabel(s) {
    if (!s) return '—';
    if (s.asrLabel) return s.asrLabel;
    if (s.asrProvider === 'tencent') return '腾讯云 ASR';
    if (s.asrProvider === 'dashscope') return '云端百炼 ASR';
    if (s.asrProvider === 'mock') return '模拟转写';
    return '本地 Whisper';
  }

  function renderAiStatus() {
    const el = $('#aiStatusBtn');
    if (!el) return;
    const s = state.aiStatus;
    const label = aiProviderLabel(s);
    const labelEl = el.querySelector('[data-ai-label]');
    const metaEl = el.querySelector('[data-ai-meta]');
    const isCloud = !!(s && s.provider === 'cloud');
    const isOffline = !!(s && !s.enabled);
    if (labelEl) labelEl.textContent = label;
    if (metaEl) {
      metaEl.textContent = s
        ? (s.model || '—') + ' · ' + asrEngineLabel(s)
        : '点击查看配置';
    }
    el.classList.toggle('offline', isOffline);
    el.classList.toggle('cloud', !isOffline && isCloud);
    el.classList.toggle('local', !isOffline && !isCloud);
    const action = el.querySelector('.ai-status-action');
    if (action) action.hidden = user.role !== 'ADMIN';
    el.title = s
      ? '纪要模型：' + label + '（' + (s.model || '—') + '）'
        + (isCloud && !s.apiKeyConfigured ? ' · 未配置 API Key' : '')
        + '\n语音转写：' + asrEngineLabel(s) + (s.asrModel ? '（' + s.asrModel + '）' : '')
      : '配置 AI 引擎';
  }

  function renderAiEngine() {
    const s = state.aiStatus;
    const el = $('#aiEngine');
    if (el) {
      el.textContent = s
        ? 'AI 总结：' + aiProviderLabel(s) + '（' + (s.model || '—') + '） · 语音转写：' + asrEngineLabel(s)
        : '';
    }
    const detailEl = $('#detailAiEngine');
    if (detailEl) {
      if (!s) {
        detailEl.innerHTML = '';
        detailEl.hidden = true;
      } else {
        detailEl.hidden = false;
        const isCloud = s.provider === 'cloud';
        const asrCloud = !!s.asrCloud;
        detailEl.innerHTML = `
          <div class="side-ai-head">
            <span>当前 AI 引擎</span>
            ${user && user.role === 'ADMIN' ? '<button type="button" class="text-btn" id="detailAiSwitch">切换</button>' : ''}
          </div>
          <div class="side-ai-row">
            <span class="side-ai-k">纪要总结</span>
            <span class="side-ai-tag ${isCloud ? 'cloud' : 'local'}">${esc(aiProviderLabel(s))} · ${esc(s.model || '—')}</span>
          </div>
          <div class="side-ai-row">
            <span class="side-ai-k">语音转写</span>
            <span class="side-ai-tag ${asrCloud ? 'cloud' : 'local'}">${esc(asrEngineLabel(s))}</span>
          </div>`;
        const switchBtn = $('#detailAiSwitch');
        if (switchBtn) switchBtn.onclick = openAiSettings;
      }
    }
  }

  /**
   * AI 设置弹窗：本地/云端双套配置，Key 只写不读。
   * 保存后后端立即切换，前端状态栏同步刷新，不需要重启服务。
   */
  async function openAiSettings() {
    if (!user || user.role !== 'ADMIN') {
      toast('只有管理员可以修改 AI 引擎设置', 'err');
      return;
    }
    let s;
    try {
      s = await api('/api/ai/settings');
    } catch (e) {
      toast('读取 AI 设置失败：' + e.message, 'err');
      return;
    }

    let provider = s.provider === 'cloud' ? 'cloud' : 'ollama';
    let clearKey = false;
    const keyConfigured = !!s.apiKeyConfigured;
    const activeStatus = state.aiStatus;
    const activeLlmText = activeStatus
      ? aiProviderLabel(activeStatus) + ' · ' + (activeStatus.model || '—')
      : (provider === 'cloud' ? '云端 API · ' + (s.cloudModel || '—') : '本地 Ollama · ' + (s.localModel || 'MiniCPM5-15B-A2.5B'));
    const activeAsrText = activeStatus
      ? asrEngineLabel(activeStatus) + (activeStatus.asrModel ? '（' + activeStatus.asrModel + '）' : '')
      : '随后端配置';

    const rawAsrEngine = s.asrEngineType || (activeStatus && activeStatus.asrModel) || '16k_zh';
    const asrEngine = rawAsrEngine === 'local' ? 'local_auto' : rawAsrEngine;
    const renderAsrGroup = (groupLabel, opts) => `<optgroup label="${esc(groupLabel)}">${opts.map((opt) =>
      `<option value="${opt.value}"${asrEngine === opt.value ? ' selected' : ''}>${esc(opt.label)}</option>`
    ).join('')}</optgroup>`;
    const asrOptions = [
      renderAsrGroup('腾讯云 ASR（云端）', [
        { value: '16k_zh', label: '普通话通用（16k_zh）— 普通话 + 少量英语' },
        { value: '16k_zh-PY', label: '中英粤三语混合（16k_zh-PY）— 普通话 + 英语 + 粤语' },
        { value: '16k_en', label: '英语专精（16k_en）— 纯英语会议' },
        { value: '16k_ca', label: '粤语专精（16k_ca）— 纯粤语会议' }
      ]),
      renderAsrGroup('本地 Whisper（离线 · 不消耗云端额度）', [
        { value: 'local_auto', label: '本地 Whisper · 自动识别（中英粤混合）' },
        { value: 'local_zh', label: '本地 Whisper · 普通话' },
        { value: 'local_en', label: '本地 Whisper · 英语' },
        { value: 'local_yue', label: '本地 Whisper · 粤语' }
      ])
    ].join('');

    const body = `
      <div class="ai-current-banner ${provider === 'cloud' ? 'cloud' : 'local'}">
        <div><b>当前生效纪要引擎：</b>${esc(activeLlmText)}</div>
        <div><b>当前生效语音转写：</b>${esc(activeAsrText)}</div>
      </div>

      <div class="ai-mode" role="group" aria-label="AI 运行模式">
        <button type="button" class="ai-mode-btn${provider === 'ollama' ? ' active' : ''}" data-ai-provider="ollama">
          <b>本地 Ollama</b><span>离线可用 · 数据不出本地</span>
        </button>
        <button type="button" class="ai-mode-btn${provider === 'cloud' ? ' active' : ''}" data-ai-provider="cloud">
          <b>云端 API</b><span>高速精准 · 需 API Key</span>
        </button>
      </div>

      <div class="ai-fields" id="aiLocalFields"${provider === 'cloud' ? ' hidden' : ''}>
        <div class="field">
          <label for="aiLocalBaseUrl">本地服务地址</label>
          <input id="aiLocalBaseUrl" value="${esc(s.localBaseUrl || 'http://127.0.0.1:11434')}"
            placeholder="http://127.0.0.1:11434" autocomplete="off">
        </div>
        <div class="field">
          <label for="aiLocalModel">本地模型</label>
          <input id="aiLocalModel" value="${esc(s.localModel || 'MiniCPM5-15B-A2.5B')}"
            placeholder="MiniCPM5-15B-A2.5B" autocomplete="off">
        </div>
        <div class="ai-presets">
          <button type="button" class="ai-preset" data-local-model="MiniCPM5-15B-A2.5B">MiniCPM5-15B-A2.5B（默认）</button>
          <button type="button" class="ai-preset" data-local-model="qwen3.5:9b">qwen3.5:9b</button>
          <button type="button" class="ai-preset" data-local-model="gpt-oss:20b">gpt-oss:20b</button>
        </div>
        <div class="form-hint">需先启动 Ollama 并加载对应模型；本地模式不读取云端 Key。</div>
      </div>

      <div class="ai-fields" id="aiCloudFields"${provider === 'cloud' ? '' : ' hidden'}>
        <div class="field">
          <label for="aiCloudBaseUrl">API 地址（Base URL）</label>
          <input id="aiCloudBaseUrl" value="${esc(s.cloudBaseUrl || '')}"
            placeholder="https://dashscope.aliyuncs.com/compatible-mode/v1" autocomplete="off">
        </div>
        <div class="field">
          <label for="aiCloudModel">模型名</label>
          <input id="aiCloudModel" value="${esc(s.cloudModel || '')}" placeholder="qwen-plus" autocomplete="off">
        </div>
        <div class="ai-presets">
          <button type="button" class="ai-preset" data-preset-kind="bailian" data-base="https://dashscope.aliyuncs.com/compatible-mode/v1" data-model="qwen-max">百炼 qwen-max</button>
          <button type="button" class="ai-preset" data-preset-kind="bailian" data-base="https://dashscope.aliyuncs.com/compatible-mode/v1" data-model="qwen-plus">百炼 qwen-plus</button>
          <button type="button" class="ai-preset" data-preset-kind="bailian" data-base="https://dashscope.aliyuncs.com/compatible-mode/v1" data-model="qwen-flash">百炼 qwen-flash</button>
          <button type="button" class="ai-preset" data-base="https://api.deepseek.com/v1" data-model="deepseek-chat">DeepSeek</button>
          <button type="button" class="ai-preset" data-base="https://ark.cn-beijing.volces.com/api/v3" data-model="">火山方舟</button>
        </div>
        <div class="field">
          <div class="ai-label-row">
            <label for="aiCloudKey">API Key</label>
            <button type="button" class="text-btn" id="aiClearKey"${keyConfigured ? '' : ' hidden'}>清除已保存</button>
          </div>
          <div class="ai-key-row">
            <input id="aiCloudKey" type="password" value=""
              placeholder="${keyConfigured ? '已保存，留空不修改' : 'sk-...'}" autocomplete="new-password">
            <button type="button" class="text-btn" id="aiToggleKey">显示</button>
          </div>
          <div class="form-hint" id="aiKeyHint"></div>
        </div>
        <div class="field">
          <label class="ai-check"><input type="checkbox" id="aiJsonMode"${s.jsonMode ? ' checked' : ''}> 使用 JSON 模式（response_format）</label>
        </div>
      </div>

      <div class="ai-asr-section">
        <div class="field">
          <div class="ai-label-row">
            <label for="aiAsrEngine">语音转写语种（腾讯云 ASR / 本地）</label>
            <button type="button" class="text-btn" id="aiAsrTestBtn">测试转写连接</button>
          </div>
          <select id="aiAsrEngine">${asrOptions}</select>
          <div class="form-hint">切换后立即生效，无需重启；混合语种云端推荐 16k_zh-PY，离线或节约额度可选本地 Whisper。</div>
          <div class="ai-test-result" id="aiAsrTestResult"></div>
        </div>
      </div>

      <div class="ai-test-result" id="aiTestResult"></div>
    `;

    const collectAiSettings = () => {
      const payload = {
        provider,
        localBaseUrl: $('#aiLocalBaseUrl').value.trim(),
        localModel: $('#aiLocalModel').value.trim(),
        cloudBaseUrl: $('#aiCloudBaseUrl').value.trim(),
        cloudModel: $('#aiCloudModel').value.trim(),
        jsonMode: $('#aiJsonMode').checked,
        clearApiKey: clearKey,
        asrEngineType: $('#aiAsrEngine') ? $('#aiAsrEngine').value : '16k_zh'
      };
      const key = $('#aiCloudKey').value.trim();
      if (key) payload.apiKey = key;
      return payload;
    };

    modal('AI 引擎设置', body, async () => {
      const payload = collectAiSettings();
      if (provider === 'cloud' && !keyConfigured && !payload.apiKey) {
        toast('请填写云端 API Key', 'err');
        return false;
      }
      await api('/api/ai/settings?operatorId=' + encodeURIComponent(user.id), {
        method: 'PUT',
        body: payload
      });
      await loadAiStatus();
      toast('已保存 AI 与语音转写设置并即时生效');
      return true;
    }, '保存并切换', false, '<button type="button" class="btn ghost ai-test-btn" id="aiTestBtn">测试连接</button>');

    const resetTest = () => {
      ['#aiTestResult', '#aiAsrTestResult'].forEach((sel) => {
        const el = $(sel);
        if (!el) return;
        el.className = 'ai-test-result';
        el.textContent = '';
      });
    };

    const keyHint = () => {
      const el = $('#aiKeyHint');
      if (!el) return;
      if (clearKey) {
        el.textContent = '保存后将清除已保存的 Key';
      } else if (keyConfigured) {
        el.textContent = '已保存 ' + (s.apiKeyMasked || '****') + '，留空不修改。';
      } else {
        el.textContent = '尚未配置。保存后只显示掩码，不回显原文。';
      }
    };

    const syncProvider = () => {
      $$('#modalRoot [data-ai-provider]').forEach((b) => {
        b.classList.toggle('active', b.dataset.aiProvider === provider);
      });
      $('#aiLocalFields').hidden = provider !== 'ollama';
      $('#aiCloudFields').hidden = provider !== 'cloud';
      keyHint();
    };

    $$('#modalRoot [data-ai-provider]').forEach((b) => {
      b.onclick = () => {
        provider = b.dataset.aiProvider;
        syncProvider();
        resetTest();
      };
    });

    $('#aiClearKey').onclick = () => {
      clearKey = true;
      $('#aiCloudKey').value = '';
      $('#aiClearKey').hidden = true;
      keyHint();
      resetTest();
    };

    $('#aiToggleKey').onclick = () => {
      const input = $('#aiCloudKey');
      const show = input.type === 'password';
      input.type = show ? 'text' : 'password';
      $('#aiToggleKey').textContent = show ? '隐藏' : '显示';
    };

    $$('#modalRoot [data-local-model]').forEach((b) => {
      b.onclick = () => {
        $('#aiLocalModel').value = b.dataset.localModel;
        resetTest();
      };
    });

    $$('#modalRoot .ai-preset[data-base]').forEach((b) => {
      b.onclick = () => {
        const curBase = $('#aiCloudBaseUrl').value.trim();
        const isBailianUrl = curBase.includes('maas.aliyuncs.com') || curBase.includes('dashscope.aliyuncs.com');
        if (!(b.dataset.presetKind === 'bailian' && isBailianUrl)) {
          $('#aiCloudBaseUrl').value = b.dataset.base;
        }
        if (b.dataset.model) {
          $('#aiCloudModel').value = b.dataset.model;
        } else {
          $('#aiCloudModel').value = '';
          $('#aiCloudModel').focus();
        }
        resetTest();
      };
    });

    ['aiLocalBaseUrl', 'aiLocalModel', 'aiCloudBaseUrl', 'aiCloudModel', 'aiCloudKey'].forEach((id) => {
      const el = $('#' + id);
      if (el) el.oninput = resetTest;
    });
    $('#aiJsonMode').onchange = resetTest;
    if ($('#aiAsrEngine')) $('#aiAsrEngine').onchange = resetTest;

    const formatAsrTestText = (asr) => {
      if (!asr) return '';
      const target = (asr.label || asr.engineType || '').trim();
      if (asr.success) {
        const parts = [asr.message || '连接成功'];
        if (target) parts.push(target);
        if (asr.detail) parts.push(asr.detail);
        parts.push(((asr.latencyMs || 0) / 1000).toFixed(1) + 's');
        return parts.join(' · ');
      }
      return '连接失败' + (target ? '（' + target + '）' : '') + '：' + (asr.message || '未知错误');
    };

    const asrTestBtn = $('#aiAsrTestBtn');
    if (asrTestBtn) {
      asrTestBtn.onclick = async () => {
        const asrResult = $('#aiAsrTestResult');
        const engine = $('#aiAsrEngine') ? $('#aiAsrEngine').value : '16k_zh';
        asrTestBtn.disabled = true;
        asrResult.className = 'ai-test-result testing';
        asrResult.textContent = '正在测试语音转写连接…';
        try {
          const data = await api('/api/ai/settings/test-asr?operatorId=' + encodeURIComponent(user.id), {
            method: 'POST',
            body: { asrEngineType: engine }
          });
          asrResult.className = 'ai-test-result ' + (data.success ? 'ok' : 'err');
          asrResult.textContent = formatAsrTestText(data);
        } catch (e) {
          asrResult.className = 'ai-test-result err';
          asrResult.textContent = '连接失败：' + e.message;
        } finally {
          asrTestBtn.disabled = false;
        }
      };
    }

    $('#aiTestBtn').onclick = async () => {
      const btn = $('#aiTestBtn');
      const result = $('#aiTestResult');
      const payload = collectAiSettings();
      if (provider === 'cloud' && !keyConfigured && !payload.apiKey) {
        result.className = 'ai-test-result err';
        result.textContent = '请先填写 API Key';
        return;
      }
      btn.disabled = true;
      result.className = 'ai-test-result testing';
      result.textContent = '正在连接模型并测试语音转写…';
      try {
        const data = await api('/api/ai/settings/test?operatorId=' + encodeURIComponent(user.id), {
          method: 'POST',
          body: payload
        });
        const llmOk = !!data.success;
        const llmText = llmOk
          ? '纪要模型：连接成功 · ' + (data.model || '') + ' · ' + ((data.latencyMs || 0) / 1000).toFixed(1) + 's'
          : '纪要模型：连接失败：' + (data.message || '未知错误');
        const lines = [`<div class="ai-test-line ${llmOk ? 'ok' : 'err'}">${esc(llmText)}</div>`];
        if (data.asr) {
          lines.push(`<div class="ai-test-line ${data.asr.success ? 'ok' : 'err'}">${esc('语音转写：' + formatAsrTestText(data.asr))}</div>`);
        }
        result.className = 'ai-test-result';
        result.innerHTML = lines.join('');
      } catch (e) {
        result.className = 'ai-test-result err';
        result.textContent = '连接失败：' + e.message;
      } finally {
        btn.disabled = false;
      }
    };

    keyHint();
    syncProvider();
  }

  function userOptions(selected) {
    return ['<option value="">请选择</option>'].concat(state.users.map((u) => {
      const sel = selected && Number(selected) === u.id ? ' selected' : '';
      return `<option value="${u.id}"${sel}>${esc(u.name)}（${esc(u.deptName || '—')}）</option>`;
    })).join('');
  }

  function meetingUserOptions(selected) {
    const ids = new Set([...(state.meeting?.participantIds || []), state.meeting?.organizerId]
      .filter(Boolean).map(Number));
    const list = state.users.filter((u) => ids.has(Number(u.id)));
    return ['<option value="">请选择负责人</option>'].concat(list.map((u) => {
      const sel = selected && Number(selected) === Number(u.id) ? ' selected' : '';
      return `<option value="${u.id}"${sel}>${esc(u.name)}（${esc(u.deptName || '—')}）</option>`;
    })).join('');
  }

  function priorityOptions(selected) {
    const p = selected || 'NORMAL';
    return `<option value="NORMAL"${p === 'NORMAL' ? ' selected' : ''}>普通</option>
      <option value="HIGH"${p === 'HIGH' ? ' selected' : ''}>高</option>
      <option value="LOW"${p === 'LOW' ? ' selected' : ''}>低</option>`;
  }

  /* ================= 工作台 ================= */

  async function renderHome() {
    state.view = 'home';
    location.hash = '#home';
    $$('.nav-item').forEach((b) => b.classList.toggle('active', b.dataset.view === 'home'));

    const [summary, todoData, draftData, meetingData] = await Promise.all([
      api('/api/todo/summary?userId=' + user.id),
      api('/api/todo/page?page=1&size=50&assigneeId=' + user.id + '&dispatchStatus=DISPATCHED&viewerId=' + user.id),
      api('/api/todo/page?page=1&size=50&creatorId=' + user.id + '&dispatchStatus=DRAFT&viewerId=' + user.id),
      api('/api/meeting/page?page=1&size=20')
    ]);

    const myTodos = (todoData.records || [])
      .filter((t) => ['PENDING', 'ACCEPTED', 'DOING', 'OVERDUE'].includes(t.status));
    const drafts = draftData.records || [];
    const meetings = (meetingData.records || []).filter((m) => m.status !== 'CANCELLED'
      && (user.role === 'ADMIN' || Number(m.organizerId) === Number(user.id)));

    const now = new Date();
    const pad = (n) => String(n).padStart(2, '0');
    const todayKey = now.getFullYear() + '-' + pad(now.getMonth() + 1) + '-' + pad(now.getDate());
    const dateLabel = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(now);
    const hour = now.getHours();
    const greeting = hour < 12 ? '上午好' : (hour < 18 ? '下午好' : '晚上好');

    const sorted = meetings.slice().sort((a, b) => String(a.startTime).localeCompare(String(b.startTime)));
    const todays = sorted.filter((m) => String(m.startTime || '').slice(0, 10) === todayKey);
    const upcoming = sorted
      .filter((m) => String(m.startTime || '').slice(0, 10) > todayKey)
      .slice(0, 3);
    const later = sorted
      .filter((m) => String(m.startTime || '').slice(0, 10) !== todayKey)
      .slice(0, 4);

    const timeText = (m) => {
      const t = String(m.startTime || '');
      return t.length >= 16 ? t.slice(11, 16) : '—';
    };

    const timelineRow = (m) => {
      const live = m.status === 'ONGOING';
      const na = nextAction(m, null);
      return `
        <div class="tl-row${live ? ' is-live' : ''}" data-act="open-meeting" data-id="${m.id}">
          <div class="tl-time">${timeText(m)}</div>
          <div class="tl-rail">${live ? '<span class="wave"><i></i><i></i><i></i></span>' : '<span class="tl-dot"></span>'}</div>
          <div class="tl-main">
            <div class="content">${esc(m.title)}</div>
            <div class="sub">${esc(meetingTimeRange(m))}</div>
          </div>
          <div class="tl-side">
            ${meetingStamp(m.status)}
            ${na ? `<span class="next-hint">${esc(na.label)}</span>` : ''}
          </div>
        </div>`;
    };

    const todoRows = myTodos.slice(0, 5).map((t) => `
      <div class="home-row">
        <div class="hr-main">
          <div class="content">${esc(t.content)}</div>
          <div class="sub">${t.meetingTitle ? esc(t.meetingTitle) + ' · ' : ''}截止 ${fmt(t.dueTime)}</div>
        </div>
        <div class="hr-side">${todoStatusPill(t)}${todoActions(t)}</div>
      </div>`).join('');

    const draftRows = drafts.slice(0, 5).map((t) => `
      <div class="home-row">
        <div class="hr-main">
          <div class="content">${esc(t.content)}</div>
          <div class="sub">建议负责人：${t.assigneeName ? esc(t.assigneeName) : '待指派'} · 截止 ${fmt(t.dueTime)}</div>
        </div>
        <div class="hr-side"><span class="pill amber">待确认</span>
          <button class="btn sm primary" data-act="dispatch-todo" data-id="${t.id}">确认派发</button>
        </div>
      </div>`).join('');

    const sectionMore = (tab, count) => count > 0
      ? `<div class="section-more"><button class="btn sm ghost" data-act="go-todos" data-tab="${tab}">查看全部 ${count} 条</button></div>`
      : '';

    const meetingRows = later.map((m) => {
      const na = nextAction(m, null);
      return `
        <div class="home-row clickable" data-act="open-meeting" data-id="${m.id}">
          <div class="hr-main">
            <div class="content">${esc(m.title)}</div>
            <div class="sub">${esc(meetingTimeRange(m))}</div>
          </div>
          <div class="hr-side">${pill(MEETING_STATUS, m.status)}
            ${na ? `<span class="next-hint">${esc(na.label)}</span>` : ''}
          </div>
        </div>`;
    }).join('');

    const timelineHtml = todays.length
      ? todays.map(timelineRow).join('')
      : `<div class="empty">今天没有会议安排${upcoming.length ? '，可以先看看接下来的会议' : ''}。</div>`;

    const upcomingHtml = upcoming.length ? `
      <div class="timeline-upcoming">
        <div class="timeline-subtitle">接下来</div>
        ${upcoming.map((m) => `
          <div class="tl-row" data-act="open-meeting" data-id="${m.id}">
            <div class="tl-time">${esc(fmt(m.startTime).slice(5, 10))}</div>
            <div class="tl-rail"><span class="tl-dot"></span></div>
            <div class="tl-main">
              <div class="content">${esc(m.title)}</div>
              <div class="sub">${esc(meetingTimeRange(m))}</div>
            </div>
            <div class="tl-side">${meetingStamp(m.status)}</div>
          </div>`).join('')}
      </div>` : '';

    const overdue = Number(summary.overdue || 0);
    const todayLabel = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(now);

    $('#view').innerHTML = `
      <div class="page">
        ${pageHead(`${greeting}，${esc(user.name)}`, `今天有 ${todays.length} 场会议 · ${myTodos.length} 件待办需要处理`)}
        <div class="page-meta">
          <span><b>今日会议</b>${todays.length}</span>
          <span><b>待我处理</b>${myTodos.length}</span>
          <span><b>已逾期</b>${overdue}</span>
        </div>
        <div class="page-layout">
          <div class="page-main">
            ${sectionCard('今日议程', `<div class="timeline">${timelineHtml}</div>${upcomingHtml}`)}
            ${sectionCard('待我处理', (todoRows || '<div class="empty">没有待处理的任务</div>') + sectionMore('mine', myTodos.length))}
            ${sectionCard('我发起的待确认', (draftRows || '<div class="empty">没有待确认的草稿</div>') + sectionMore('draft', drafts.length))}
            ${sectionCard('接下来', meetingRows || '<div class="empty">没有需要推进的会议</div>')}
          </div>
          <aside class="page-side">
            <div class="side-card">
              <h4>助理批注</h4>
              <div class="side-note"><b>01</b>今日 ${todays.length} 场会议，${myTodos.length} 件待办待处理。</div>
              <div class="side-note"><b>02</b>${overdue > 0 ? `有 ${overdue} 件已逾期，建议优先处理。` : '暂无逾期，节奏正常。'}</div>
              <div class="side-note"><b>03</b>纪要发布与待办派发都需人工确认，助理只产草稿。</div>
              <div class="side-actions">
                <button class="btn primary" data-act="new-meeting">+ 新建会议</button>
                <button class="btn ghost" data-act="go-todos">去待办中心</button>
              </div>
            </div>
          </aside>
        </div>
      </div>`;
  }

  /* ================= 会议列表 ================= */

  async function renderMeetings() {
    state.view = 'meetings';
    location.hash = '#meetings';
    $$('.nav-item').forEach((b) => b.classList.toggle('active', b.dataset.view === 'meetings'));
    let url = '/api/meeting/page?page=1&size=50';
    if (state.meetingFilter.status) url += '&status=' + encodeURIComponent(state.meetingFilter.status);
    if (state.meetingFilter.keyword) url += '&keyword=' + encodeURIComponent(state.meetingFilter.keyword);
    const data = await api(url);
    const rows = (data.records || []).map((m) => `
      <tr class="hover" data-act="open-meeting" data-id="${m.id}">
        <td>
          <div class="title">${esc(m.title)}</div>
          <div class="sub">${esc(m.deptName || '—')} · ${esc(meetingTimeRange(m))}</div>
        </td>
        <td>${esc(m.organizerName || '—')}</td>
        <td>${(m.participantNames || []).map(esc).join('、') || '—'}</td>
        <td>${pill(MEETING_STATUS, m.status)}</td>
        <td>${m.hasTranscript ? '<span class="chip">已转写</span>' : '<span class="chip">无转写</span>'}</td>
      </tr>`).join('');

    const chips = [['', '全部'], ['ONGOING', '进行中'], ['MINUTES_PENDING', '待纪要'], ['PUBLISHED', '已发布']]
      .map(([v, label]) => `<button class="chip${state.meetingFilter.status === v ? ' active' : ''}" data-act="meeting-filter" data-status="${v}">${label}</button>`)
      .join('');

    $('#view').innerHTML = `
      <div class="page">
        ${pageHead('会议目录', `共 ${data.total} 场 · 点击任意一行进入会议记录`, '<button class="btn primary" data-act="new-meeting">+ 新建会议</button>')}
        <div class="filter-bar">
          <div class="chips">${chips}</div>
          <input id="mSearch" class="search-input" placeholder="搜索会议标题，回车确认" value="${esc(state.meetingFilter.keyword)}">
        </div>
        <div class="card table-card ledger">
          ${rows ? `<table>
            <thead><tr><th>会议</th><th>发起人</th><th>参会人</th><th>状态</th><th>转写</th></tr></thead>
            <tbody>${rows}</tbody></table>` : '<div class="empty">没有符合条件的会议，调整筛选或新建一场</div>'}
        </div>
      </div>`;

    const search = $('#mSearch');
    if (search) {
      search.onkeydown = (e) => {
        if (e.key !== 'Enter') return;
        state.meetingFilter.keyword = search.value.trim();
        renderMeetings();
      };
    }
  }

  /* ================= 会议详情 ================= */

  async function openMeeting(id, focus) {
    closeTodoMore();
    closeInlineEditor();
    try {
      const m = await api('/api/meeting/' + id);
      const minutes = await api('/api/minutes/meeting/' + id + '/latest').catch(() => null);
      const versions = await api('/api/minutes/meeting/' + id + '/versions').catch(() => []);
      const todos = (await api('/api/todo/page?page=1&size=100&meetingId=' + id)).records || [];
      let fileUrl = '/api/file/page?page=1&size=100&meetingId=' + id;
      if (state.fileFilter.category) fileUrl += '&category=' + encodeURIComponent(state.fileFilter.category);
      if (state.fileFilter.keyword) fileUrl += '&keyword=' + encodeURIComponent(state.fileFilter.keyword);
      const files = (await api(fileUrl).catch(() => ({ records: [] }))).records || [];
      state.view = 'detail';
      state.meeting = m;
      state.minutes = minutes;
      state.minutesVersions = versions || [];
      state.meetingFiles = files;
      location.hash = '#meeting/' + id;
      renderDetail(m, minutes, todos, state.minutesVersions, files);
      if (m.hasTranscript) loadTranscript(m.id);
      restoreAiProgress(m.id);
      if (focus) setTimeout(() => focusMeetingSection(focus), 120);
    } catch (e) {
      toast(e.message, 'err');
      state.meeting = null;
      state.minutes = null;
      state.minutesVersions = [];
      state.meetingTodos = [];
      state.meetingFiles = [];
      // 直接打开不存在/已删除的会议链接时，回到目录而不是留下空白主区域
      await renderMeetings();
    }
  }

  /** 深链高亮：先移除再重加，保证连续搜索同一目标时动画能重新触发 */
  function flashElement(el) {
    if (!el) return;
    el.classList.remove('focus-flash');
    void el.offsetWidth;
    el.classList.add('focus-flash');
    setTimeout(() => el.classList.remove('focus-flash'), 1600);
  }

  /** 搜索深链：滚动到对应章节并高亮具体记录 */
  function focusMeetingSection(focus) {
    const map = {
      meeting: 'sec-info', minutes: 'sec-minutes',
      todo: 'sec-todos', todos: 'sec-todos',
      file: 'sec-files', files: 'sec-files'
    };
    const section = document.getElementById(map[focus.type] || 'sec-info');
    if (!section) return;
    section.scrollIntoView({ block: 'start', behavior: 'smooth' });
    flashElement(section);
    if (focus.id && (focus.type === 'todo' || focus.type === 'file')) {
      const selector = focus.type === 'todo'
        ? `[data-todo-id="${focus.id}"]`
        : `[data-file-row="${focus.id}"]`;
      const row = document.querySelector(selector);
      if (row) {
        row.scrollIntoView({ block: 'center', behavior: 'smooth' });
        flashElement(row);
      }
    }
  }

  const FILE_STATUS = {
    UPLOADED: ['待整理', 'gray'],
    QUEUED: ['已排队', 'gray'],
    PARSING: ['整理中', 'blue'],
    TRANSCRIBING: ['转写中', 'blue'],
    EXTRACTING: ['提炼中', 'blue'],
    SUCCESS: ['已整理', 'green'],
    FAILED: ['失败', 'red']
  };

  const FILE_RUNNING = new Set(['QUEUED', 'PARSING', 'TRANSCRIBING', 'EXTRACTING']);

  function renderFilesCard(meeting, files) {
    const canParse = ['FINISHED', 'MINUTES_PENDING'].includes(meeting.status);
    const parseHint = canParse ? '' : '结束会议后才能整理纪要';
    const canManageFiles = canEditMeeting(meeting);
    const rows = (files || []).map((f) => {
      const isPendingAudio = f.category === 'AUDIO' && !f.hasContent && f.parseStatus === 'UPLOADED';
      const st = isPendingAudio
        ? ['待转写', 'gray']
        : (FILE_STATUS[f.parseStatus] || [f.parseStatus || '—', 'gray']);
      const tags = (f.tags || []).map((t) => `<span class="file-tag">${esc(t)}</span>`).join('');
      const running = FILE_RUNNING.has(f.parseStatus);
      const canManageFile = canManageFiles
        || (f.uploadedBy != null && Number(f.uploadedBy) === Number(user.id));
      const parseBtnText = f.parseStatus === 'SUCCESS'
        ? '重新整理'
        : (f.category === 'AUDIO' && !f.hasContent ? '转写并整理' : '整理');
      const audioSub = f.category === 'AUDIO'
        ? (f.asrModel ? ' · 转写：' + esc(f.asrModel) : (f.hasContent ? ' · 已转写' : ' · 未转写'))
        : '';
      return `<tr data-file-row="${f.id}">
        <td>${canManageFiles ? `<input type="checkbox" data-file-id="${f.id}">` : ''}</td>
        <td>
          <div class="content"><button class="file-link" data-act="preview-file" data-id="${f.id}" title="预览${f.category === 'TEXT' ? '文字稿' : '录音和对应文字稿'}">${esc(f.originalName)}</button></div>
          <div class="sub">${f.category === 'TEXT' ? '文字稿' : '录音'} · ${esc(f.uploadedByName || '—')} · ${fmt(f.createdAt)}${audioSub}</div>
          <div class="file-tags">${tags}</div>
          ${f.errorMsg ? `<div class="file-error" data-file-error="${f.id}">${esc(f.errorMsg)}</div>` : ''}
        </td>
        <td>${esc(f.fileSizeText || '—')}</td>
        <td><span class="pill ${st[1]}" data-file-status="${f.id}">${st[0]}</span></td>
        <td class="file-actions">
          <button class="btn sm ghost" data-act="preview-file" data-id="${f.id}">预览</button>
          ${canManageFile ? `<button class="btn sm ${running ? '' : 'primary'}" data-act="parse-file" data-id="${f.id}"
            ${running || !canParse ? 'disabled' : ''} title="${esc(parseHint)}">
            ${parseBtnText}
          </button>
          <button class="btn sm ghost" data-act="edit-file-tags" data-id="${f.id}">标签</button>
          <button class="btn sm danger" data-act="delete-file" data-id="${f.id}">删除</button>` : ''}
        </td>
      </tr>`;
    }).join('');

    const chips = [['', '全部'], ['AUDIO', '录音'], ['TEXT', '文字稿']]
      .map(([v, l]) => `<button class="chip${state.fileFilter.category === v ? ' active' : ''}" data-act="file-filter" data-category="${v}">${l}</button>`)
      .join('');

    return `<div class="card file-card" id="fileCard">
      <div class="card-head">
        <h3>会议文件 <span class="muted">${(files || []).length} 个</span></h3>
        <div class="head-actions">
          ${canManageFiles ? `<button class="btn sm primary" data-act="batch-parse-files" ${canParse ? '' : 'disabled'}
            title="${esc(parseHint)}">批量整理纪要</button>
          <button class="btn sm" data-act="upload-files">+ 上传文件</button>
          <button class="btn sm ghost" data-act="batch-delete-files">删除选中</button>` : ''}
        </div>
      </div>
      <div class="filter-bar">
        <div class="chips">${chips}</div>
        <input id="fileSearch" class="search-input" placeholder="搜索文件名，回车确认" value="${esc(state.fileFilter.keyword)}">
      </div>
      ${rows ? `<div class="table-card"><table>
        <thead><tr><th>${canManageFiles ? '<input type="checkbox" id="fileSelectAll" title="全选">' : ''}</th><th>文件</th><th>大小</th><th>整理状态</th><th>操作</th></tr></thead>
        <tbody>${rows}</tbody></table></div>`
        : '<div class="empty">还没有文件。上传录音或 txt 文字稿后，可在列表中确认转写并整理，或勾选多个文件点「批量整理纪要」。</div>'}
      <div class="upload-progress" id="uploadProgress" style="display:none">
        <div class="row"><b id="uploadText">0%</b><span class="muted">正在上传…</span></div>
        <div class="bar"><i id="uploadBar"></i></div>
      </div>
      <input type="file" id="fileInputMulti" accept=".mp3,.m4a,.wav,.aac,.amr,.webm,.ogg,.mp4,.txt,.md" multiple hidden>
      <div class="hint-line">支持 mp3/m4a/wav/aac/amr/webm/ogg/mp4 录音与 txt/md 文字稿，可多选；勾选文件后点「批量整理纪要」会生成一份统一纪要草稿。</div>
    </div>`;
  }

  function bindFileSelection() {
    const selectAll = $('#fileSelectAll');
    const boxes = $$('#fileCard input[data-file-id]');
    if (!selectAll) return;
    const refresh = () => {
      selectAll.checked = boxes.length > 0 && boxes.every((b) => b.checked);
    };
    selectAll.onchange = () => {
      boxes.forEach((b) => { b.checked = selectAll.checked; });
    };
    boxes.forEach((b) => { b.onchange = refresh; });
    refresh();
  }

  /** 上传完成后预选刚上传的文件，再交给批量预检；只影响当前文件列表 */
  function setFileSelection(ids) {
    const selected = new Set((ids || []).map(Number));
    const boxes = $$('#fileCard input[data-file-id]');
    boxes.forEach((b) => { b.checked = selected.has(Number(b.dataset.fileId)); });
    const selectAll = $('#fileSelectAll');
    if (selectAll) selectAll.checked = boxes.length > 0 && boxes.every((b) => b.checked);
  }

  function bindFileInput() {
    const input = $('#fileInputMulti');
    if (!input) return;
    input.onchange = async () => {
      const picked = Array.from(input.files || []);
      if (!picked.length) return;
      await doUploadFiles(picked);
      input.value = '';
    };
  }

  const DUP_BADGE_MAP = {
    SAME_CONTENT_IN_MEETING: { label: '内容完全相同', cls: 'is-content' },
    SAME_NAME_IN_MEETING: { label: '同名文件', cls: 'is-name' },
    SAME_CONTENT_OTHER_MEETING: { label: '其他会议重复', cls: 'is-cross' },
    DUPLICATE_IN_BATCH: { label: '本次选择重复', cls: 'is-batch' }
  };

  async function computeFileHash(file) {
    if (!file || !window.crypto || !window.crypto.subtle) return null;
    try {
      const name = String(file.name || '').toLowerCase();
      let buffer;
      if (name.endsWith('.txt') || name.endsWith('.md')) {
        let text = await file.text();
        while (text.startsWith('\uFEFF')) text = text.slice(1);
        const normalized = text.replace(/\r\n?/g, '\n').trim();
        buffer = normalized
          ? new TextEncoder().encode(normalized).buffer
          : await file.arrayBuffer();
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

  async function checkUploadDuplicates(meetingId, files) {
    try {
      const candidates = await Promise.all(files.map(async (f) => ({
        originalName: f.name,
        fileSize: f.size,
        contentHash: await computeFileHash(f)
      })));
      return await api('/api/file/check-duplicate?meetingId=' + meetingId + '&operatorId=' + user.id, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ files: candidates })
      });
    } catch {
      // 预查重失败不阻断，后续正式上传由服务端 409 兜底拦截
      return null;
    }
  }

  function openDuplicateUploadModal(files, check) {
    const dups = (check && check.duplicates) || [];
    const dupIdx = new Set(dups.map((d) => Number(d.index)));
    const nonDupFiles = files.filter((_, idx) => !dupIdx.has(idx));
    const listHtml = dups.map((d) => {
      const meta = DUP_BADGE_MAP[d.matchType] || { label: '疑似重复', cls: 'is-name' };
      const catLabel = d.category === 'TEXT' ? '文字稿' : '录音';
      const timeHtml = d.existingCreatedAt ? `<div class="dup-meta">已上传时间：${esc(d.existingCreatedAt)}</div>` : '';
      return `
        <div class="dup-item">
          <div class="dup-item-head">
            <span class="dup-name">${esc(d.fileName || '')}</span>
            <span class="chip">${catLabel}</span>
            <span class="dup-badge ${meta.cls}">${meta.label}</span>
          </div>
          <div class="dup-reason">${esc(d.reason || '检测到重复文件')}</div>
          ${timeHtml}
        </div>`;
    }).join('');

    const bodyHtml = `
      <div class="dup-banner">
        检测到 <b>${dups.length}</b> 个文件与已有录音或文字稿重复。继续上传会额外保留一份副本；如需覆盖提醒继续提交，可点击「强制上传」。
      </div>
      <div class="dup-list">${listHtml}</div>`;
    const extraFootHtml = nonDupFiles.length > 0
      ? `<button type="button" class="btn ghost" id="dupUploadUnique">仅上传非重复（${nonDupFiles.length} 个）</button>`
      : '';

    modal('检测到重复文件', bodyHtml, () => {
      void doUploadFiles(files, true);
    }, '强制上传', false, extraFootHtml);

    const uniqueBtn = $('#dupUploadUnique');
    if (uniqueBtn) {
      uniqueBtn.onclick = () => {
        closeModal();
        void doUploadFiles(nonDupFiles, false);
      };
    }
  }

  function hideUploadProgress() {
    const box = $('#uploadProgress');
    if (!box) return;
    box.style.display = 'none';
  }

  async function doUploadFiles(files, force = false) {
    const meeting = state.meeting;
    if (!meeting) return;
    const canBatch = ['FINISHED', 'MINUTES_PENDING'].includes(meeting.status);
    try {
      if (!force) {
        const dupCheck = await checkUploadDuplicates(meeting.id, files);
        if (dupCheck && dupCheck.hasDuplicates) {
          openDuplicateUploadModal(files, dupCheck);
          return;
        }
      }
      showUploadProgress(0);
      const r = await uploadFiles(meeting.id, files, force);
      const uploadedIds = (r.ids || []).map(Number);
      await openMeeting(meeting.id);
      if (uploadedIds.length > 0) {
        setFileSelection(uploadedIds);
      }
      const uploadedFiles = uploadedIds
        .map((fid) => (state.meetingFiles || []).find((x) => Number(x.id) === fid))
        .filter(Boolean);
      const hasAudio = uploadedFiles.some((x) => x.category === 'AUDIO');
      const prefix = (force ? '已强制上传 ' : '已上传 ') + r.count + ' 个文件';
      if (!canBatch) {
        toast(prefix + '；结束会议后可手动确认转写并整理纪要');
      } else if (hasAudio && uploadedIds.length > 1) {
        toast(prefix + '（未自动转写）；请点击「批量整理纪要」或单条「转写并整理」确认');
      } else if (hasAudio) {
        toast(prefix + '（未自动转写）；请在列表中点击「转写并整理」确认后再调用 ASR');
      } else {
        toast(prefix + '；可在列表中点击「整理」或「批量整理纪要」生成纪要');
      }
    } catch (e) {
      if (e && e.duplicateCheck && e.duplicateCheck.hasDuplicates) {
        hideUploadProgress();
        openDuplicateUploadModal(files, e.duplicateCheck);
        return;
      }
      toast(friendlyError(e), 'err');
      showUploadRetry(files, force);
    }
  }

  function uploadFiles(meetingId, files, force = false) {
    return new Promise((resolve, reject) => {
      const fd = new FormData();
      files.forEach((f) => fd.append('files', f));
      const xhr = new XMLHttpRequest();
      xhr.open('POST', '/api/file/upload?meetingId=' + meetingId + '&uploadedBy=' + user.id
        + '&force=' + (force ? 'true' : 'false'));
      xhr.upload.onprogress = (e) => {
        if (e.lengthComputable) {
          showUploadProgress(Math.round(e.loaded * 100 / e.total));
        }
      };
      xhr.onload = () => {
        try {
          const json = JSON.parse(xhr.responseText);
          if (!json || json.code !== 0) {
            const err = new Error(json && json.message ? json.message : '上传失败');
            if (json && json.code === 409 && json.data && json.data.hasDuplicates) {
              err.duplicateCheck = json.data;
            }
            reject(err);
          } else {
            resolve(json.data);
          }
        } catch (err) {
          reject(new Error('上传失败：响应解析错误'));
        }
      };
      xhr.onerror = () => reject(new Error('上传失败：网络异常'));
      xhr.send(fd);
    });
  }

  function showUploadProgress(percent) {
    const box = $('#uploadProgress');
    if (!box) return;
    box.style.display = 'block';
    const bar = $('#uploadBar');
    const text = $('#uploadText');
    if (bar) bar.style.width = Math.max(2, percent) + '%';
    if (text) text.textContent = percent + '%';
  }

  function showUploadRetry(files, force = false) {
    const box = $('#uploadProgress');
    if (!box) return;
    box.style.display = 'block';
    box.innerHTML = `<div class="row"><b class="err-text">上传失败</b>
      <button class="btn sm" id="uploadRetry">重试</button></div>`;
    const btn = $('#uploadRetry');
    if (btn) btn.onclick = () => doUploadFiles(files, force);
  }

  async function executeParseFile(fileId, silent) {
    try {
      if (!silent) toast('正在创建整理任务…');
      const task = await api('/api/file/' + fileId + '/parse?operatorId=' + user.id, { method: 'POST' });
      trackTask(task, state.meeting ? state.meeting.title : '');
      if (!silent) toast('已开始整理，任务在后台执行，可继续浏览其他页面');
    } catch (e) {
      toast(friendlyError(e), 'err');
    }
  }

  async function openSingleParseConfirmModal(fileId, opts = {}) {
    if (!state.meeting) return;
    let data;
    try {
      data = await api('/api/file/batch-precheck?meetingId=' + state.meeting.id
        + '&operatorId=' + user.id + '&fileIds=' + fileId);
    } catch (e) {
      toast(friendlyError(e), 'err');
      return;
    }
    const needAsr = Number(data.pendingAudioCount || 0) > 0 || Number(data.estimatedAsrSeconds || 0) > 0;
    const title = needAsr
      ? (opts.fromUpload ? '文件已上传 · 确认 ASR 转写'
        : (opts.fromRecording ? '录音已保存 · 确认 ASR 转写' : '确认 ASR 转写并整理'))
      : '确认整理纪要';
    const okText = needAsr ? '确认转写并整理' : '开始整理';
    const cancelText = needAsr ? '暂不转写' : '取消';
    modal(title, renderBatchPrecheckHtml(data, opts), async () => {
      if (!data.canStart) {
        throw new Error(data.blockReason || '当前条件不满足，无法开始');
      }
      await executeParseFile(fileId, false);
    }, okText, false, '', cancelText);
    if (!data.canStart) {
      const ok = $('#mOk');
      if (ok) ok.disabled = true;
    }
  }

  async function doParseFile(fileId, silent) {
    const f = (state.meetingFiles || []).find((x) => Number(x.id) === Number(fileId));
    if (f && f.category === 'AUDIO') {
      await openSingleParseConfirmModal(fileId);
      return;
    }
    await executeParseFile(fileId, silent);
  }

  /* ================= 文件预览 ================= */

  async function previewFile(id) {
    const f = (state.meetingFiles || []).find((x) => Number(x.id) === Number(id));
    if (!f) return;
    const isAudio = f.category === 'AUDIO';
    const root = $('#modalRoot');
    cleanupModalRoot();
    root.innerHTML = `
      <div class="mask">
        <div class="modal preview-modal" role="dialog" aria-modal="true" aria-label="${esc(f.originalName)}">
          <div class="preview-head">
            <div>
              <h3>${esc(f.originalName)}</h3>
              <div class="sub">${isAudio ? '录音 · 在线播放与对应文字稿' : '文字稿 · 纯文本预览'}</div>
            </div>
            <button class="preview-close" id="previewClose" title="关闭">×</button>
          </div>
          ${isAudio ? `<audio id="previewAudio" class="preview-audio" controls preload="metadata"
            src="/api/file/${f.id}/preview"></audio>` : ''}
          <div class="preview-text-head" id="previewTextHead">${isAudio ? '对应文字稿' : '文件内容'}</div>
          <div class="preview-text" id="previewText">加载中…</div>
          <div class="preview-foot">
            <span class="muted">${isAudio
              ? '文字稿来自会议转写结果，整理完成后自动更新。'
              : '仅展示文本内容，不会修改文件。'}</span>
            <button class="btn ghost" id="previewCloseBtn">关闭</button>
          </div>
        </div>
      </div>`;
    root.classList.add('show');
    const close = () => closeModal();
    root.querySelector('.mask').addEventListener('click', (e) => {
      if (e.target.classList.contains('mask')) close();
    });
    $('#previewClose').onclick = close;
    $('#previewCloseBtn').onclick = close;
    state.previewEsc = (e) => {
      if (e.key === 'Escape') close();
    };
    document.addEventListener('keydown', state.previewEsc);

    try {
      const data = await api('/api/file/' + f.id + '/text');
      const box = $('#previewText');
      if (!box) return;
      const head = $('#previewTextHead');
      if (head && isAudio && data.asrModel) {
        head.textContent = '对应文字稿 · 转写模型：' + data.asrModel;
      }
      const audio = $('#previewAudio');
      if (isAudio && Array.isArray(data.segments) && data.segments.length) {
        box.classList.add('has-segments');
        box.innerHTML = data.segments.map((s) => {
          const start = Number(s.start) || 0;
          const t = String(Math.floor(start / 60)).padStart(2, '0') + ':'
            + String(Math.floor(start % 60)).padStart(2, '0');
          return `<button type="button" class="seg-line" data-start="${start}">
            <span class="seg-time">${t}</span><span class="seg-text">${esc(s.text)}</span></button>`;
        }).join('');
        const lines = Array.from(box.querySelectorAll('.seg-line'));
        const highlight = (time) => {
          let active = null;
          lines.forEach((line) => {
            const start = Number(line.dataset.start);
            const nextLine = line.nextElementSibling;
            const next = nextLine ? Number(nextLine.dataset.start) : Infinity;
            const on = time >= start && time < next;
            line.classList.toggle('active', on);
            if (on) active = line;
          });
          if (active) active.scrollIntoView({ block: 'nearest' });
        };
        lines.forEach((line) => {
          line.onclick = () => {
            if (!audio) return;
            audio.currentTime = Number(line.dataset.start);
            audio.play();
          };
        });
        if (audio) audio.addEventListener('timeupdate', () => highlight(audio.currentTime));
        return;
      }
      box.textContent = data.content || (isAudio
        ? '还没有文字稿。完成一次「整理」后，这里会显示对应文字稿。'
        : '（文件内容为空）');
    } catch (e) {
      const box = $('#previewText');
      if (box) box.textContent = '加载失败：' + e.message;
    }
  }

  /* ================= 网页录音 ================= */

  function pickRecorderMime() {
    if (!window.MediaRecorder) return '';
    const candidates = ['audio/webm;codecs=opus', 'audio/webm', 'audio/mp4', 'audio/ogg'];
    return candidates.find((m) => MediaRecorder.isTypeSupported(m)) || '';
  }

  async function startRecording(meetingId) {
    if (state.recording) {
      toast('已有一场录音正在进行');
      return;
    }
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia || !window.MediaRecorder) {
      toast('当前浏览器不支持网页录音，请改用上传录音', 'err');
      return;
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true }
      });
      const mime = pickRecorderMime();
      const recorder = new MediaRecorder(stream, mime ? { mimeType: mime, audioBitsPerSecond: 64000 } : undefined);
      const chunks = [];
      recorder.ondataavailable = (e) => {
        if (e.data && e.data.size) chunks.push(e.data);
      };
      state.recording = {
        meetingId: Number(meetingId),
        title: state.meeting ? state.meeting.title : '',
        recorder,
        stream,
        chunks,
        mime: (recorder.mimeType || mime || 'audio/webm').split(';')[0],
        startedAt: Date.now(),
        pausedAt: 0,
        pausedTotal: 0,
        timer: null
      };
      recorder.onstop = () => finishRecording(state.recording ? state.recording.uploadOnStop !== false : true);
      recorder.start(1000);
      state.recording.timer = setInterval(renderRecBar, 1000);
      renderRecBar();
      refreshMeetingActions();
      toast('已开始录音');
    } catch (e) {
      toast('无法访问麦克风：' + (e.message || '请检查浏览器权限'), 'err');
    }
  }

  async function stopRecording(upload = true) {
    const r = state.recording;
    if (!r) return Promise.resolve();
    return new Promise((resolve) => {
      r.resolveStop = resolve;
      r.uploadOnStop = upload;
      if (r.recorder.state === 'inactive') {
        finishRecording(upload).finally(resolve);
        return;
      }
      r.recorder.stop();
    });
  }

  async function finishRecording(upload) {
    const r = state.recording;
    if (!r) return;
    clearInterval(r.timer);
    r.stream.getTracks().forEach((t) => t.stop());
    const blob = new Blob(r.chunks, { type: r.mime });
    state.recording = null;
    renderRecBar();
    refreshMeetingActions();
    if (upload && blob.size > 0) {
      await uploadRecording(blob, r.meetingId, r.mime);
    } else {
      toast('录音已丢弃');
    }
    if (r.resolveStop) r.resolveStop();
  }

  async function uploadRecording(blob, meetingId, mime) {
    const ext = mime.includes('mp4') ? 'm4a' : (mime.includes('ogg') ? 'ogg' : 'webm');
    const d = new Date();
    const pad = (n) => String(n).padStart(2, '0');
    const name = `网页录音-${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}`
      + `-${pad(d.getHours())}${pad(d.getMinutes())}${pad(d.getSeconds())}.${ext}`;
    const fd = new FormData();
    fd.append('files', blob, name);
    try {
      const res = await fetch('/api/file/upload?meetingId=' + meetingId + '&uploadedBy=' + user.id + '&force=true', {
        method: 'POST',
        body: fd
      });
      const json = await res.json();
      if (!json || json.code !== 0) throw new Error((json && json.message) || '上传失败');
      const fileId = json.data.ids[0];
      if (state.meeting && Number(state.meeting.id) === Number(meetingId)) {
        await openMeeting(meetingId);
        if (fileId != null) setFileSelection([Number(fileId)]);
      }
      const canParseNow = ['FINISHED', 'MINUTES_PENDING'].includes(state.meeting && state.meeting.status);
      toast('录音已保存：' + name + (canParseNow
        ? '（未自动转写，请在文件列表点击「转写并整理」确认）'
        : '（未自动转写，结束会议后可确认转写并整理）'));
    } catch (e) {
      toast('录音上传失败：' + e.message, 'err');
    }
  }

  function renderRecBar() {
    const bar = $('#recBar');
    if (!bar) return;
    const r = state.recording;
    if (!r) {
      bar.classList.remove('show');
      bar.innerHTML = '';
      return;
    }
    const paused = r.recorder.state === 'paused';
    const pausedNow = paused && r.pausedAt ? Date.now() - r.pausedAt : 0;
    const elapsed = Math.max(0, Math.floor((Date.now() - r.startedAt - r.pausedTotal - pausedNow) / 1000));
    const mm = String(Math.floor(elapsed / 60)).padStart(2, '0');
    const ss = String(elapsed % 60).padStart(2, '0');
    bar.classList.add('show');
    bar.innerHTML = `
      <span class="rec-dot${paused ? ' paused' : ''}"></span>
      <b>${paused ? '已暂停' : '录音中'} ${mm}:${ss}</b>
      <span class="rec-meta">${esc(r.title || '会议录音')}</span>
      <button type="button" class="btn sm ghost" data-rec="pause">${paused ? '继续' : '暂停'}</button>
      <button type="button" class="btn sm danger" data-rec="stop">停止并保存</button>`;
    const pauseBtn = bar.querySelector('[data-rec="pause"]');
    const stopBtn = bar.querySelector('[data-rec="stop"]');
    if (pauseBtn) {
      pauseBtn.onclick = () => {
        if (!state.recording) return;
        if (state.recording.recorder.state === 'paused') {
          state.recording.recorder.resume();
          state.recording.pausedTotal += Date.now() - state.recording.pausedAt;
        } else {
          state.recording.recorder.pause();
          state.recording.pausedAt = Date.now();
        }
        renderRecBar();
      };
    }
    if (stopBtn) stopBtn.onclick = () => stopRecording(true);
  }

  /* ================= 批量生成纪要 ================= */

  function selectedFileIds() {
    return $$('#fileCard input[data-file-id]:checked').map((x) => Number(x.dataset.fileId));
  }

  async function openBatchParseModal(presetIds, opts = {}) {
    if (!state.meeting) return;
    const ids = (presetIds && presetIds.length ? presetIds : selectedFileIds()).map(Number);
    if (!ids.length) {
      toast('请先勾选要整理的文件');
      return;
    }
    let data;
    try {
      data = await api('/api/file/batch-precheck?meetingId=' + state.meeting.id
        + '&operatorId=' + user.id + '&fileIds=' + ids.join(','));
    } catch (e) {
      toast(friendlyError(e), 'err');
      return;
    }
    const needAsr = Number(data.pendingAudioCount || 0) > 0 || Number(data.estimatedAsrSeconds || 0) > 0;
    const title = needAsr && opts.fromUpload ? '文件已上传 · 确认批量转写与整理' : '批量整理纪要';
    const okText = needAsr ? '确认转写并生成' : '开始生成';
    const cancelText = needAsr ? '暂不转写' : '取消';
    modal(title, renderBatchPrecheckHtml(data, opts), async () => {
      if (!data.canStart) {
        throw new Error(data.blockReason || '当前条件不满足，无法开始');
      }
      const eligibleIds = (data.eligibleFiles || []).map((f) => f.id);
      const task = await api('/api/file/batch-parse?meetingId=' + state.meeting.id
        + '&operatorId=' + user.id, { method: 'POST', body: { fileIds: eligibleIds } });
      trackTask(task, state.meeting ? state.meeting.title : '');
      toast('已创建批量整理任务，可在右下角查看进度');
    }, okText, false, '', cancelText);
    if (!data.canStart) {
      const ok = $('#mOk');
      if (ok) ok.disabled = true;
    }
  }

  function renderBatchPrecheckHtml(data, opts = {}) {
    const eligible = data.eligibleFiles || [];
    const unavailable = data.unavailableFiles || [];
    const warnings = data.warnings || [];
    const needAsr = Number(data.pendingAudioCount || 0) > 0 || Number(data.estimatedAsrSeconds || 0) > 0;
    const hasAudio = eligible.some((f) => f.category === 'AUDIO');
    const asrNotice = needAsr
      ? `<div class="batch-warnings">${opts.fromUpload ? '文件已上传，尚未调用 ASR 转写。' : (opts.fromRecording ? '录音已保存，尚未调用 ASR 转写。' : '本次包含未转写录音，')}确认后将调用当前 ASR 引擎进行语音转写并继续整理纪要；暂不转写请点「暂不转写」。</div>`
      : (hasAudio ? '<div class="batch-warnings">所选录音已有转写文本，本次将直接复用，免重复调用 ASR。</div>' : '');
    const eligibleHtml = eligible.length ? eligible.map((f) => `
      <div class="batch-file">
        <span class="batch-file-name">${esc(f.originalName)}</span>
        <span class="batch-file-meta">${f.category === 'TEXT' ? '文字稿' : '录音'}
          · ${esc(f.fileSizeText || '—')}${f.durationText && f.durationText !== '—' ? ' · ' + esc(f.durationText) : ''}</span>
      </div>`).join('') : '<div class="batch-empty">没有可用文件</div>';
    const unavailableHtml = unavailable.length ? `
      <div class="batch-list-title">不可用文件 <span class="muted">${unavailable.length} 个</span></div>
      <div class="batch-file-list">${unavailable.map((f) => `
        <div class="batch-file disabled">
          <span class="batch-file-name">${esc(f.originalName)}</span>
          <span class="batch-reason">${esc(f.reason)}</span>
        </div>`).join('')}
      </div>` : '';
    return `
      ${asrNotice}
      <div class="batch-summary">
        <div><b>${data.totalSelected}</b><span>文件</span></div>
        <div><b>${esc(data.totalSizeText || '—')}</b><span>总大小</span></div>
        <div><b>${esc(data.audioDurationText || '—')}</b><span>音频时长</span></div>
        <div><b>${esc(data.estimatedText || '—')}</b><span>预计耗时</span></div>
      </div>
      ${data.engineSummary ? `<div class="batch-est-detail">当前引擎：<b>${esc(data.engineSummary)}</b> ｜ ① ASR：<b>${esc(data.estimatedAsrText || '—')}</b> ｜ ② 转待办：<b>${esc(data.estimatedLlmText || '—')}</b></div>` : ''}
      ${data.canStart ? '' : `<div class="batch-block">${esc(data.blockReason || '当前条件不满足，无法开始')}</div>`}
      ${warnings.length ? `<div class="batch-warnings">${warnings.map((w) => `<div>提示：${esc(w)}</div>`).join('')}</div>` : ''}
      <div class="batch-list-title">将纳入本次纪要 <span class="muted">${eligible.length} 个</span></div>
      <div class="batch-file-list">${eligibleHtml}</div>
      ${unavailableHtml}
      <div class="hint-line">不可用文件会自动跳过；生成期间可切换到其他页面，任务不会中断；完成后会生成一份统一纪要草稿，再人工确认发布。</div>
    `;
  }

  async function openFileTagsModal(id) {
    const f = (state.meetingFiles || []).find((x) => Number(x.id) === Number(id));
    if (!f) return;
    modal('编辑文件标签', `
      <div class="field"><label>标签（逗号分隔，最多 5 个）</label>
        <input id="fTags" value="${esc((f.tags || []).join(','))}" placeholder="例如：周会,录音">
      </div>
      <div class="hint-line">标签用于会议内检索，不会改变文件内容。</div>
    `, async () => {
      const tags = $('#fTags').value.split(',').map((s) => s.trim()).filter(Boolean);
      await api('/api/file/' + id + '?operatorId=' + user.id, { method: 'PUT', body: { tags } });
      toast('标签已更新');
      await openMeeting(state.meeting.id);
    }, '保存');
  }

  function renderDetail(m, minutes, todos, versions = [], files = []) {
    const actions = meetingActions(m, minutes);
    const minutesHtml = renderMinutes(minutes, versions);
    const todoHtml = renderMeetingTodos(todos);
    const main = nextAction(m, minutes);

    $('#view').innerHTML = `
      <div class="page">
        ${pageHead(esc(m.title), `${esc(m.deptName || '—')} · 发起人 ${esc(m.organizerName || '—')}`, `
          ${meetingStamp(m.status)}
          <button class="btn ghost" data-act="back-meetings">← 返回目录</button>`)}
        <div class="page-meta">
          <span><b>开始</b>${fmt(m.startTime)}</span>
          <span><b>结束</b>${esc(meetingEndText(m))}</span>
          <span><b>地点</b>${esc(m.location || '—')}</span>
          <span><b>模板</b>${esc((MEETING_TEMPLATES[m.templateType] || MEETING_TEMPLATES.GENERAL)[0])}</span>
        </div>
        <div class="page-layout">
          <div class="page-main">
            ${sectionCard('会议信息', `
              <div class="meta-grid">
                <div class="meta-item"><div class="k">开始时间</div><div class="v">${fmt(m.startTime)}</div></div>
                <div class="meta-item"><div class="k">结束时间</div><div class="v">${esc(meetingEndText(m))}</div>
                  ${meetingDurationText(m) ? `<div class="muted meta-sub">${esc(meetingDurationText(m))}</div>` : ''}
                </div>
                <div class="meta-item"><div class="k">会议地点</div><div class="v">${esc(m.location || '—')}</div></div>
                <div class="meta-item"><div class="k">录音文件</div><div class="v">${esc(m.audioName || '未上传')}</div></div>
              </div>
              <div class="actionbar">${actions}</div>
              <div class="ai-progress" id="aiProgress" style="display:none">
                <div class="row"><b id="aiStageText">排队中</b><span id="aiPercent">0.0%</span></div>
                <div class="phase-steps" id="aiPhases"></div>
                <div class="bar"><i id="aiBar"></i></div>
                <div class="ai-stage" id="aiHint">正在准备…</div>
                <div class="ai-engine" id="aiEngine"></div>
              </div>`, 'sec-info')}
            ${sectionCard('会议文件', renderFilesCard(m, files), 'sec-files')}
            ${sectionCard('会议纪要', minutesHtml, 'sec-minutes')}
            ${sectionCard('待办', todoHtml, 'sec-todos')}
            ${sectionCard('转写全文', `
              <details class="transcript-card">
                <summary class="card-head"><h3>转写全文</h3><span class="muted" id="transcriptMeta">${m.hasTranscript ? '来源：' + transcriptSourceLabel(m.transcriptSource, m.audioName) + (m.transcriptModel ? ' · ' + esc(m.transcriptModel) : '') : '点击展开'}</span></summary>
                ${m.hasTranscript
                  ? '<pre class="transcript" id="transcriptBox">加载中…</pre>'
                  : '<div class="empty">还没有转写文本。上传录音后请确认转写并整理，或直接上传 txt/md 文字稿。</div>'}
              </details>`, 'sec-transcript')}
          </div>
          <aside class="page-side">
            <div class="side-card">
              <div class="side-ai-card" id="detailAiEngine" hidden></div>
              <h4>下一步</h4>
              ${main ? `<div class="side-note"><b>ACTION</b>${esc(main.label)}<br><span class="muted">${esc(main.hint)}</span></div>`
                : '<div class="side-note"><b>—</b>当前没有需要你处理的动作。</div>'}
              <div class="side-note"><b>NOTE</b>AI 只产草稿；发布纪要与派发待办都需要人工确认。</div>
              <div class="side-actions">
                ${canEditMeeting(m) ? `<button class="btn" data-act="edit-meeting" data-id="${m.id}">编辑会议信息</button>` : ''}
                <button class="btn ghost" data-act="back-meetings">返回会议目录</button>
              </div>
            </div>
          </aside>
        </div>
      </div>`;

    const fileSearch = $('#fileSearch');
    if (fileSearch) {
      fileSearch.onkeydown = (e) => {
        if (e.key !== 'Enter') return;
        state.fileFilter.keyword = fileSearch.value.trim();
        openMeeting(m.id);
      };
    }
    bindFileInput();
    bindFileSelection();
    renderAiEngine();
  }

  function canEditMeeting(m) {
    return !!m && m.status !== 'PUBLISHED'
      && (user.role === 'ADMIN' || Number(m.organizerId) === Number(user.id));
  }

  function canCreateMinutes(m) {
    return !!m && (user.role === 'ADMIN' || Number(m.organizerId) === Number(user.id));
  }

  function canEditMinutes(m, minutes) {
    if (!m || !minutes) return false;
    if (user.role === 'ADMIN') return true;
    if (Number(m.organizerId) === Number(user.id)) return true;
    return Number(minutes.createdBy) === Number(user.id);
  }

  /** 当前状态下的唯一下一步动作，详情页和工作台共用；无权限时返回 null */
  function nextAction(m, minutes) {
    if (!m || m.status === 'CANCELLED') return null;
    if (m.status === 'DRAFT') {
      if (!canEditMeeting(m)) return null;
      return { label: '开始会议', act: 'meeting-status', status: 'ONGOING', hint: '会议尚未开始' };
    }
    if (m.status === 'ONGOING') {
      if (!canEditMeeting(m)) return null;
      return { label: '结束会议', act: 'meeting-status', status: 'FINISHED', hint: '结束后自动记录实际结束时间' };
    }
    if (m.status === 'PUBLISHED') {
      return { label: '查看待办', act: 'go-todos', hint: '纪要已发布，可继续跟踪待办执行' };
    }
    if (!minutes) {
      if (!canEditMeeting(m)) return null;
      if (m.hasTranscript || m.hasAudio) {
        return { label: '整理纪要', act: 'gen-ai', hint: '已有录音或转写，可直接整理出草稿' };
      }
      return { label: '上传录音/文字稿', act: 'upload-files', hint: '上传录音或文字稿后，确认转写再生成纪要' };
    }
    if (minutes.confirmStatus === 'DRAFT') {
      if (!canEditMinutes(m, minutes)) return null;
      return { label: '确认并发布纪要', act: 'publish-minutes', id: minutes.id, hint: '发布后会通知参会人，且版本只读' };
    }
    if (!canCreateMinutes(m)) return null;
    return { label: '新建纪要版本', act: 'new-minutes-version', hint: '已发布版本只读，可基于它新建版本' };
  }

  /** 危险动作统一二次确认 */
  function confirmDanger(title, message, onOk, okText = '确认') {
    modal(title, `<div class="confirm-body">${esc(message)}</div>`, onOk, okText);
  }

  function refreshMeetingActions() {
    const bar = document.querySelector('.actionbar');
    if (!bar || !state.meeting) return;
    bar.innerHTML = meetingActions(state.meeting, state.minutes);
  }

  function meetingActions(m, minutes) {
    const main = nextAction(m, minutes);
    let html = '';
    if (main) {
      html += `<button class="btn primary" data-act="${main.act}" data-id="${main.id || m.id}"`
        + (main.status ? ` data-status="${main.status}"` : '') + `>${main.label}</button>`;
    }

    const more = [];
    const canManageMeeting = canEditMeeting(m);
    if (canManageMeeting) {
      more.push(`<button class="btn sm ghost" data-act="edit-meeting" data-id="${m.id}">编辑会议信息</button>`);
    }
    if (canManageMeeting
        && ['DRAFT', 'ONGOING', 'FINISHED', 'MINUTES_PENDING'].includes(m.status)
        && (!main || main.act !== 'upload-files')) {
      more.push(`<button class="btn sm ghost" data-act="upload-files" data-id="${m.id}">${m.hasAudio ? '重新上传文件' : '上传录音/文字稿'}</button>`);
    }
    if (minutes && minutes.confirmStatus === 'DRAFT' && canEditMinutes(m, minutes)) {
      more.push(`<button class="btn sm ghost" data-act="edit-minutes" data-id="${minutes.id}">编辑纪要</button>`);
    }
    if (!minutes && canCreateMinutes(m)
        && ['FINISHED', 'MINUTES_PENDING', 'PUBLISHED'].includes(m.status)) {
      more.push(`<button class="btn sm ghost" data-act="manual-minutes" data-id="${m.id}">手动写纪要</button>`);
    }
    if (canCreateMinutes(m) && ['FINISHED', 'MINUTES_PENDING'].includes(m.status)
        && (!main || main.act !== 'gen-ai')) {
      more.push(`<button class="btn sm ghost" data-act="gen-ai" data-id="${m.id}">重新整理</button>`);
    }
    if (canManageMeeting && ['DRAFT', 'ONGOING'].includes(m.status)) {
      more.push(`<button class="btn sm danger" data-act="meeting-status" data-status="CANCELLED" data-id="${m.id}">取消会议</button>`);
    }
    if (m.status === 'ONGOING' && canEditMeeting(m)) {
      const recordingThis = state.recording && Number(state.recording.meetingId) === Number(m.id);
      html += recordingThis
        ? `<button class="btn danger recording" data-act="record-stop" data-id="${m.id}" title="点击停止并保存录音"><span class="rec-dot" aria-hidden="true"></span>正在录音</button>`
        : `<button class="btn" data-act="record-start" data-id="${m.id}">开始录音</button>`;
    }
    if (more.length) {
      html += `<details class="action-more"><summary class="btn ghost">更多操作</summary>
        <div class="action-more-menu">${more.join('')}</div></details>`;
    }
    return html;
  }

  function sourceTagHtml(item) {
    const list = Array.isArray(item.sourceFiles) ? item.sourceFiles.filter(Boolean) : [];
    if (!list.length) return '';
    return `<span class="source-tag">${esc(list.join(' / '))}</span>`;
  }

  function minutesContentHtml(minutes) {
    const topics = parseList(minutes.topics);
    const decisions = parseList(minutes.decisions);
    const sourceFiles = parseList(minutes.sourceFiles);
    const conflicts = parseList(minutes.conflicts);
    const gaps = parseList(minutes.gaps);
    const missing = sourceFiles.filter((f) => f.status === 'FAILED');
    const gapBlock = gaps.length ? `
      <div class="minutes-block gap-block">
        <div class="block-label">未处理到的片段 <span class="pill amber">${gaps.length}</span></div>
        <div class="missing-hint">以下片段抽取失败，未纳入本次纪要：${gaps.map((g) => `第 ${esc(String(g.chunkIndex || '?'))}/${esc(String(g.total || '?'))} 段`).join('、')}</div>
      </div>` : '';
    const sourceBlock = sourceFiles.length ? `
      <div class="minutes-block source-block">
        <div class="block-label">来源文件 <span class="muted">${sourceFiles.length} 个</span></div>
        <div class="source-chips">
          ${sourceFiles.map((f) => `<span class="source-chip ${f.status === 'FAILED' ? 'missing' : ''}"
            title="${f.category === 'TEXT' ? '文字稿' : '录音'}">${esc(f.fileName || '')}</span>`).join('')}
        </div>
        ${missing.length ? `<div class="missing-hint">以下文件整理失败，未纳入本次纪要：${missing.map((f) => esc(f.fileName || '')).join('、')}</div>` : ''}
      </div>` : '';
    const conflictBlock = conflicts.length ? `
      <div class="minutes-block conflict-block">
        <div class="block-label">冲突待确认 <span class="pill amber">${conflicts.length}</span></div>
        <div class="conflict-list">
          ${conflicts.map((c) => `<div class="conflict-item">
            <b>${esc(c.topic || '同一事项存在不同说法')}</b>
            <div class="conflict-side"><span>${esc(c.statementA || '')}</span><em>${esc(c.sourceA || '')}</em></div>
            <div class="conflict-side"><span>${esc(c.statementB || '')}</span><em>${esc(c.sourceB || '')}</em></div>
          </div>`).join('')}
        </div>
      </div>` : '';
    return `
      ${sourceBlock}
      ${gapBlock}
      <div class="summary-text">${esc(minutes.summary || '（无摘要）')}</div>
      ${topics.length ? `<div class="minutes-block">
        <div class="block-label">议题与结论</div>
        <ul class="list">${topics.map((t) => `<li><b>${esc(t.title || '')}</b>${sourceTagHtml(t)}<div>${esc(t.conclusion || '')}</div></li>`).join('')}</ul>
      </div>` : ''}
      ${decisions.length ? `<div class="minutes-block">
        <div class="block-label">决策点与依据</div>
        <ul class="list">${decisions.map((d) => `<li>${esc(d.content || '')}${sourceTagHtml(d)}${d.quote ? `<div class="q">依据：${esc(d.quote)}</div>` : ''}</li>`).join('')}</ul>
      </div>` : ''}
      ${conflictBlock}`;
  }

  function renderMinutes(minutes, versions = []) {
    if (!minutes) {
      return `<div class="card"><div class="card-head"><h3>会议纪要</h3></div>
        <div class="empty">还没有纪要。可以点“手动写纪要”走传统流程，或点“一键整理纪要”出草稿。</div></div>`;
    }
    const editable = minutes.confirmStatus !== 'PUBLISHED';
    const canEdit = canEditMinutes(state.meeting, minutes);
    const published = (versions || []).find((v) => v.confirmStatus === 'PUBLISHED');
    const newDraft = editable && published && published.id !== minutes.id;
    const versionHtml = versions.length > 1 ? `
      <div class="minutes-versions">
        <div class="version-title">版本记录 <span class="muted">共 ${versions.length} 个版本</span></div>
        <div class="version-list">
          ${versions.map((v) => `<button class="version-item ${v.id === minutes.id ? 'current' : ''}" data-act="view-minutes" data-id="${v.id}">
            <span><b>v${v.version}</b> ${v.source === 'AI' ? '助理整理' : '手动'} · ${v.confirmStatus === 'PUBLISHED' ? '已发布' : '草稿'}</span>
            <span class="version-time">${fmt(v.publishedAt || v.createdAt)}</span>
          </button>`).join('')}
        </div>
      </div>` : '';

    return `
      <div class="card">
        <div class="card-head">
          <h3>会议纪要 <span class="muted">v${minutes.version}</span></h3>
          <div>
            ${minutes.source === 'AI' ? '<span class="pill purple">助理整理</span>' : '<span class="pill gray">手动</span>'}
            ${minutes.batchTaskNo ? '<span class="pill blue">批量整理</span>' : ''}
            ${minutes.confirmStatus === 'PUBLISHED' ? '<span class="pill green">已发布</span>' : '<span class="pill amber">草稿待确认</span>'}
          </div>
        </div>
        ${newDraft ? `<div class="version-banner">正式版本 v${published.version} 已发布；v${minutes.version} 是待发布草稿，发布后作为新正式版本生效。</div>` : ''}
        ${minutesContentHtml(minutes)}
        ${editable && canEdit ? `<div class="actionbar">
          <button class="btn sm" data-act="edit-minutes" data-id="${minutes.id}">编辑</button>
        </div>` : ''}
        <div class="actionbar">
          <button class="btn sm ghost" data-act="export-minutes" data-id="${minutes.id}" data-format="docx">导出 Word</button>
          <button class="btn sm ghost" data-act="export-minutes" data-id="${minutes.id}" data-format="pdf">导出 PDF</button>
        </div>
        ${!editable ? `<div class="minutes-readonly">该版本已发布，内容只读；如需调整请新建纪要版本。</div>` : ''}
        ${versionHtml}
      </div>`;
  }

  function parseList(json) {
    try {
      const v = JSON.parse(json || '[]');
      return Array.isArray(v) ? v : [];
    } catch (e) {
      return [];
    }
  }

  function renderMeetingTodos(todos) {
    state.meetingTodos = todos || [];
    const drafts = state.meetingTodos.filter((t) => t.dispatchStatus === 'DRAFT' && t.status !== 'CANCELLED');
    const dispatched = state.meetingTodos.filter((t) => t.dispatchStatus !== 'DRAFT');
    const canBatch = drafts.length > 0 && drafts.every(canConfirmDraft);
    const sortedDrafts = TodoSort.sortTodos(drafts, state.meetingTodoSort);
    const sortedDispatched = TodoSort.sortTodos(dispatched, state.meetingTodoSort);
    let prevGroup = null;
    sortedDispatched.forEach((t, index) => {
      const group = TodoSort.groupKey(t, state.meetingTodoSort.field);
      t._groupStart = index === 0 || group !== prevGroup;
      prevGroup = group;
    });
    const meetingSortOptions = TodoSort.FIELDS.map((field) =>
      `<option value="${field}"${state.meetingTodoSort.field === field ? ' selected' : ''}>${TodoSort.FIELD_LABELS[field]}</option>`).join('');

    const draftHtml = drafts.length ? `
      <div class="card confirm-card">
        <div class="card-head">
          <h3>待办确认 <span class="pill amber">${drafts.length} 条待确认</span></h3>
          ${canBatch ? `<button class="btn primary sm" data-act="batch-confirm">全部按建议确认</button>` : '<span class="muted">等待会议组织者确认</span>'}
        </div>
        <div class="confirm-list">
          ${sortedDrafts.map((t) => `
            <div class="confirm-item" data-todo-id="${t.id}">
              <div class="ci-body">
                <div class="content">${esc(t.content)}</div>
                ${t.sourceQuote ? `<div class="sub">依据：${esc(t.sourceQuote.slice(0, 80))}</div>` : ''}
                <div class="ci-meta">
                  <span class="meta-chip">建议负责人：${todoInlineField(t, 'assignee',
                    t.assigneeName ? esc(t.assigneeName) : '待指派')}</span>
                  <span class="meta-chip">截止：${todoInlineField(t, 'due', fmt(t.dueTime))}</span>
                  ${t.confidence !== null && t.confidence !== undefined ? `<span class="meta-chip">置信度 ${t.confidence}</span>` : ''}
                </div>
              </div>
              <div class="ci-actions">
                ${canConfirmDraft(t) ? `
                  <button class="btn sm primary" data-act="dispatch-todo" data-id="${t.id}">确认派发</button>
                  <button class="btn sm ghost" data-act="dispatch-todo" data-id="${t.id}">换人</button>
                  <button class="btn sm ghost" data-act="todo-status" data-id="${t.id}" data-status="CANCELLED">忽略</button>
                ` : '<span class="muted">等待组织者确认</span>'}
              </div>
            </div>`).join('')}
        </div>
        <div class="confirm-hint">待办先以草稿保存。确认派发后才会给负责人发站内信，并进入“待接收”。</div>
      </div>` : '';

    const rows = sortedDispatched.map((t) => `
      <tr data-todo-id="${t.id}" class="${t._groupStart ? 'group-start' : ''}">
        <td>
          <div class="content">${esc(t.content)}</div>
          ${t.sourceQuote ? `<div class="sub">依据：${esc(t.sourceQuote.slice(0, 60))}</div>` : ''}
        </td>
        <td>${todoInlineField(t, 'assignee', t.assigneeName ? esc(t.assigneeName) : '<span class="pill amber">待指派</span>')}</td>
        <td>${todoInlineField(t, 'due', fmt(t.dueTime))}</td>
        <td>${todoInlineField(t, 'priority', priorityText(t.priority))}</td>
        <td>${t.source === 'AI' ? `<span class="pill purple">助理</span> <span class="confidence">${t.confidence !== null && t.confidence !== undefined ? t.confidence : ''}</span>` : '<span class="pill gray">手动</span>'}</td>
        <td>${todoStatusPill(t)}</td>
        <td>${todoActions(t)}</td>
      </tr>`).join('');

    if (!draftHtml && !dispatched.length) {
      return `<div class="card"><div class="card-head"><h3>待办</h3></div><div class="empty">还没有待办，助理整理或手动创建后出现在这里。</div></div>`;
    }

    return draftHtml + (dispatched.length ? `
      <div class="card">
        <div class="card-head">
          <h3>已派发待办</h3>
          <div class="meeting-todo-head-actions">
            <div class="todo-sort" title="排序作用于本场会议全部待办">
              <span class="sort-label">排序</span>
              <select id="meetingTodoSortField" class="sort-select">${meetingSortOptions}</select>
              <button type="button" class="btn sm" data-act="meeting-todo-sort-dir">${state.meetingTodoSort.dir === 'asc' ? '升序 ↑' : '降序 ↓'}</button>
            </div>
            <span class="muted">共 ${dispatched.length} 条</span>
            <button class="btn sm ghost" data-act="go-todos">去待办中心</button>
          </div>
        </div>
        <div class="table-card">
          <table><thead><tr><th>内容</th><th>负责人</th><th>截止日期</th><th>重要度</th><th>来源</th><th>状态</th><th>操作</th></tr></thead>
          <tbody>${rows}</tbody></table>
        </div>
      </div>` : '');
  }

  function todoActions(t) {
    if (t.status === 'DONE' || t.status === 'CANCELLED') {
      return '<span class="muted">—</span>';
    }
    const assignee = isTodoAssignee(t);
    const manage = canManageTodo(t);
    let primary = '';
    const more = [];

    if (t.dispatchStatus === 'DRAFT') {
      if (!canConfirmDraft(t)) return '<span class="muted">等待组织者确认</span>';
      primary = `<button class="btn sm primary" data-act="dispatch-todo" data-id="${t.id}">确认派发</button>`;
      more.push({ act: 'dispatch-todo', label: '换人' }, { act: 'todo-status', label: '忽略', status: 'CANCELLED' });
    } else if (t.status === 'PENDING') {
      if (assignee) {
        primary = `<button class="btn sm primary" data-act="todo-status" data-id="${t.id}" data-status="ACCEPTED">接单</button>`;
        more.push({ act: 'todo-status', label: '取消', status: 'CANCELLED' });
      } else if (manage) {
        primary = `<button class="btn sm" data-act="reassign-todo" data-id="${t.id}">改派</button>`;
        more.push({ act: 'todo-status', label: '取消', status: 'CANCELLED' });
      } else {
        return '<span class="muted">等待接单</span>';
      }
    } else if (t.status === 'ACCEPTED') {
      if (assignee) {
        primary = `<button class="btn sm primary" data-act="todo-status" data-id="${t.id}" data-status="DOING">开始</button>`;
        more.push({ act: 'todo-status', label: '取消', status: 'CANCELLED' });
      } else if (manage) {
        primary = `<button class="btn sm" data-act="reassign-todo" data-id="${t.id}">改派</button>`;
        more.push({ act: 'todo-status', label: '取消', status: 'CANCELLED' });
      } else {
        return '<span class="muted">已接单</span>';
      }
    } else if (t.status === 'DOING') {
      if (assignee) {
        primary = `<button class="btn sm primary" data-act="todo-status" data-id="${t.id}" data-status="DONE">完成</button>`;
        more.push({ act: 'todo-status', label: '取消', status: 'CANCELLED' });
      } else if (canManageTodo(t)) {
        primary = '<span class="muted">处理中</span>';
        more.push({ act: 'todo-status', label: '取消', status: 'CANCELLED' });
      } else {
        return '<span class="muted">处理中</span>';
      }
    } else if (t.status === 'OVERDUE') {
      if (assignee) {
        primary = `<button class="btn sm primary" data-act="todo-status" data-id="${t.id}" data-status="DONE">完成</button>`;
        more.push({ act: 'todo-status', label: '取消', status: 'CANCELLED' });
      } else if (manage) {
        primary = `<button class="btn sm" data-act="reassign-todo" data-id="${t.id}">改派</button>`;
        more.push({ act: 'todo-status', label: '取消', status: 'CANCELLED' });
      } else {
        return '<span class="muted">已逾期</span>';
      }
    }

    const moreHtml = more.length
      ? `<button type="button" class="btn sm ghost row-more-trigger" data-act="todo-more"
          data-todo-id="${t.id}" data-more="${esc(JSON.stringify(more))}">更多</button>`
      : '';
    return (primary ? primary + ' ' : '') + moreHtml;
  }

  /** 可编辑字段统一渲染：无权限/已完成时退化为只读文本 */
  function todoInlineField(t, field, html, cls = '') {
    const editable = canManageTodo(t) && !['DONE', 'CANCELLED'].includes(t.status);
    if (!editable) return `<span class="${cls}">${html}</span>`;
    return `<button type="button" class="inline-field ${cls}" data-act="inline-edit"
      data-field="${field}" data-todo-id="${t.id}"
      title="点击修改${TodoSort.FIELD_LABELS[field] || ''}">${html}</button>`;
  }

  /** “更多”使用 body 级浮层，避免 details 展开把列表行/便签撑高造成跳动 */
  function closeTodoMore() {
    if (state.todoMoreOutside) {
      document.removeEventListener('pointerdown', state.todoMoreOutside);
      state.todoMoreOutside = null;
    }
    if (state.todoMoreEsc) {
      document.removeEventListener('keydown', state.todoMoreEsc);
      state.todoMoreEsc = null;
    }
    window.removeEventListener('scroll', closeTodoMore, true);
    window.removeEventListener('resize', closeTodoMore);
    if (state.todoMore) {
      state.todoMore.remove();
      state.todoMore = null;
    }
  }

  function openTodoMore(anchor, actions, todoId) {
    closeTodoMore();
    if (!actions || !actions.length) return;
    const pop = document.createElement('div');
    pop.className = 'todo-more-popover';
    // 即使样式缓存异常，也强制脱离文档流，避免按钮点击把列表撑高
    pop.style.position = 'fixed';
    pop.style.zIndex = '130';
    pop.innerHTML = actions.map((a) =>
      `<button type="button" class="btn sm ghost" data-act="${a.act}" data-id="${todoId}"
        ${a.status ? `data-status="${a.status}"` : ''}>${esc(a.label)}</button>`).join('');
    document.body.appendChild(pop);
    const rect = anchor.getBoundingClientRect();
    const width = pop.offsetWidth;
    const height = pop.offsetHeight;
    const left = Math.min(Math.max(8, rect.right - width), window.innerWidth - width - 8);
    let top = rect.bottom + 6;
    if (top + height > window.innerHeight - 8) top = Math.max(8, rect.top - height - 6);
    pop.style.left = left + 'px';
    pop.style.top = top + 'px';
    state.todoMore = pop;
    state.todoMoreOutside = (e) => {
      if (state.todoMore && !state.todoMore.contains(e.target) && !anchor.contains(e.target)) {
        closeTodoMore();
      }
    };
    document.addEventListener('pointerdown', state.todoMoreOutside);
    state.todoMoreEsc = (e) => {
      if (e.key === 'Escape') closeTodoMore();
    };
    document.addEventListener('keydown', state.todoMoreEsc);
    window.addEventListener('scroll', closeTodoMore, true);
    window.addEventListener('resize', closeTodoMore);
  }

  function transcriptSourceLabel(source, audioName) {
    if (source === 'ASR') return '语音转写';
    if (source === 'MANUAL') return '文字稿';
    return audioName ? '语音转写' : '手工录入';
  }

  async function loadTranscript(id) {
    try {
      const data = await api('/api/meeting/' + id + '/transcript');
      const box = $('#transcriptBox');
      if (box) box.textContent = data.transcript || '（空）';
      const meta = $('#transcriptMeta');
      if (meta && data.transcript) {
        const label = transcriptSourceLabel(data.source, state.meeting && state.meeting.audioName);
        meta.textContent = '来源：' + label + (data.asrModel ? ' · ' + data.asrModel : '') + ' · ' + data.transcript.length + ' 字';
      }
    } catch (e) {
      const box = $('#transcriptBox');
      if (box) box.textContent = '加载失败：' + e.message;
    }
  }

  /* ================= AI 生成 ================= */

  const AI_RUNNING = new Set([
    'QUEUED', 'TRANSCRIBING', 'SEGMENTING', 'EXTRACTING', 'MERGING', 'NORMALIZING'
  ]);

  function isAiRunning(status) {
    return AI_RUNNING.has(status);
  }

  async function startAi(id) {
    try {
      const existing = await api('/api/ai/task/latest?meetingId=' + id).catch(() => null);
      if (existing && isAiRunning(existing.status)) {
        trackTask(existing, state.meeting ? state.meeting.title : '');
        toast('已有任务在后台执行，可在右下角查看进度');
        return;
      }
      const m = state.meeting;
      if (m && Number(m.id) === Number(id) && !m.hasTranscript && m.hasAudio) {
        const engine = asrEngineLabel(state.aiStatus);
        const model = state.aiStatus && state.aiStatus.asrModel ? `（${state.aiStatus.asrModel}）` : '';
        modal(
          '确认 ASR 转写并整理',
          `<div class="confirm-body">当前会议尚无转写文本，确认后将调用 <b>${esc(engine)}${esc(model)}</b> 对录音「${esc(m.audioName || '会议录音')}」进行语音转写，并生成纪要草稿。</div>`,
          async () => {
            const task = await api('/api/ai/task?meetingId=' + id + '&operatorId=' + user.id, { method: 'POST' });
            trackTask(task, state.meeting ? state.meeting.title : '');
          },
          '确认转写并整理',
          false,
          '',
          '暂不转写'
        );
        return;
      }
      const task = await api('/api/ai/task?meetingId=' + id + '&operatorId=' + user.id, { method: 'POST' });
      trackTask(task, state.meeting ? state.meeting.title : '');
    } catch (e) {
      toast(e.message, 'err');
    }
  }

  /** 进入详情时恢复该会议的任务进度（全局任务中心已跟踪的直接复用） */
  async function restoreAiProgress(id) {
    try {
      const tracked = Array.from(state.tasks.values())
        .find((t) => Number(t.meetingId) === Number(id) && isAiRunning(t.status));
      if (tracked) {
        syncDetailProgress(tracked);
        return;
      }
      const t = await api('/api/ai/task/latest?meetingId=' + id);
      if (!t) return;
      if (isAiRunning(t.status)) {
        trackTask(t, state.meeting && Number(state.meeting.id) === Number(id) ? state.meeting.title : '');
      } else if (t.status === 'FAILED') {
        showAiProgress(t.progress || 0, t.stage || 'FAILED',
          '上次整理失败：' + (t.errorMsg || '未知原因') + '；可用「重新整理」重试，或改为手动写纪要');
      }
    } catch (e) {
      /* 恢复失败不影响页面 */
    }
  }

  function showAiProgress(progress, stage, hint, task) {
    const box = $('#aiProgress');
    if (!box) return;
    box.style.display = 'block';
    const pct = Number(progress || 0);
    const pctText = pct >= 100 ? '100%' : pct.toFixed(1) + '%';
    $('#aiBar').style.width = Math.max(2, Math.min(100, pct)) + '%';
    $('#aiPercent').textContent = pctText;
    $('#aiStageText').textContent = STAGES[stage] || stage || '处理中';
    $('#aiHint').textContent = hint || '';
    const phasesEl = $('#aiPhases');
    if (phasesEl) {
      phasesEl.innerHTML = task ? renderPhasePillsHtml(task) : '';
    }
  }

  function formatCostSec(ms) {
    if (ms == null || Number.isNaN(Number(ms))) return '—';
    const sec = Math.max(0, Number(ms) / 1000);
    if (sec < 60) return sec.toFixed(1) + 's';
    const m = Math.floor(sec / 60);
    const rest = sec - m * 60;
    return m + '分' + rest.toFixed(1) + '秒';
  }

  function isAsrPhase(task) {
    const st = task && task.stage;
    const status = task && task.status;
    return status === 'QUEUED' || status === 'TRANSCRIBING' || st === 'QUEUED' || st === 'TRANSCRIBE';
  }

  function initTaskClock(item) {
    const now = Date.now();
    const raw = Number(item.progress || 0);
    if (item._anchorRaw == null || raw !== item._anchorRaw) {
      item._anchorRaw = raw;
      item._anchorTime = now;
    }
    if (item._phase1Start == null) item._phase1Start = now;
    if (!isAsrPhase(item) && item._phase2Start == null) item._phase2Start = now;
  }

  function computeDisplayProgress(task) {
    if (!task) return 0;
    if (task.status === 'SUCCESS' || task.status === 'PARTIAL_SUCCESS') {
      task._displayProgress = 100;
      return 100;
    }
    const raw = Math.max(0, Math.min(99.9, Number(task.progress || 0)));
    if (!isAiRunning(task.status)) return raw;
    initTaskClock(task);
    const asrPhase = isAsrPhase(task);
    const stageCap = asrPhase ? Math.max(raw, 43.9) : Math.max(raw, 98.8);
    const span = Math.min(asrPhase ? 18 : 16, Math.max(0, stageCap - raw));
    const elapsedSec = Math.max(0, (Date.now() - (task._anchorTime || Date.now())) / 1000);
    const smoothAdd = span * (1 - Math.exp(-elapsedSec / 6.0));
    const candidate = Math.min(stageCap, raw + smoothAdd);
    const prev = Number(task._displayProgress || 0);
    const next = Math.max(prev, Math.max(raw, candidate));
    task._displayProgress = Number(next.toFixed(1));
    return task._displayProgress;
  }

  function resolvePhaseCosts(task) {
    const now = Date.now();
    const running = isAiRunning(task.status);
    const asrPhase = running && isAsrPhase(task);
    let asrMs = task.asrCostMs;
    let llmMs = task.llmCostMs;
    if (asrMs == null && asrPhase && task._phase1Start) {
      asrMs = now - task._phase1Start;
    }
    if (llmMs == null && running && !asrPhase && task._phase2Start) {
      llmMs = now - task._phase2Start;
    }
    const totalMs = task.costMs != null
      ? task.costMs
      : ((asrMs != null || llmMs != null) ? ((asrMs || 0) + (llmMs || 0)) : null);
    return { asrMs, llmMs, totalMs, asrPhase, running };
  }

  function renderPhasePillsHtml(task) {
    const running = isAiRunning(task.status);
    const done = task.status === 'SUCCESS' || task.status === 'PARTIAL_SUCCESS';
    const asrPhase = isAsrPhase(task);
    const { asrMs, llmMs } = resolvePhaseCosts(task);

    const p1Cls = done || (running && !asrPhase) || task.asrCostMs != null
      ? 'done'
      : (running && asrPhase ? 'active' : '');
    const p2Cls = done
      ? 'done'
      : (running && !asrPhase ? 'active' : '');

    const p1Time = p1Cls === 'done'
      ? (asrMs === 0 ? '免转写' : formatCostSec(asrMs))
      : (p1Cls === 'active' && asrMs != null ? formatCostSec(asrMs) : '待开始');
    const p2Time = p2Cls === 'done'
      ? formatCostSec(llmMs)
      : (p2Cls === 'active' && llmMs != null ? formatCostSec(llmMs) : '待 ASR');

    return `<span class="phase-pill ${p1Cls}">① ASR 转写 <em>${esc(p1Time)}</em></span>`
      + `<span class="phase-pill ${p2Cls}">② 转待办 <em>${esc(p2Time)}</em></span>`;
  }

  /* ================= 全局任务中心 =================
     解析任务跑在服务端线程池里，前端只负责跟踪进度：
     所有任务集中在一个 Map，全局只有一个轮询器，
     切换页面/路由不会清掉任务，也不会互相覆盖。 */

  function trackTask(task, meetingTitle) {
    if (!task || !task.taskNo) return null;
    // 复用同一个对象，避免轮询进行中时被新对象替换导致进度丢失
    let item = state.tasks.get(task.taskNo);
    if (!item) {
      item = { taskNo: task.taskNo, failures: 0 };
      state.tasks.set(task.taskNo, item);
    }
    if (item.removeTimer) {
      clearTimeout(item.removeTimer);
      item.removeTimer = null;
    }
    Object.assign(item, {
      meetingId: task.meetingId != null ? task.meetingId : item.meetingId,
      meetingTitle: task.meetingTitle || meetingTitle || item.meetingTitle || '',
      status: task.status || item.status || 'QUEUED',
      stage: task.stage || item.stage || null,
      progress: task.progress != null ? task.progress : (item.progress || 0),
      errorMsg: task.errorMsg != null ? task.errorMsg : item.errorMsg,
      costMs: task.costMs != null ? task.costMs : item.costMs,
      asrCostMs: task.asrCostMs != null ? task.asrCostMs : item.asrCostMs,
      llmCostMs: task.llmCostMs != null ? task.llmCostMs : item.llmCostMs,
      model: task.model || item.model || '',
      asrModel: task.asrModel || item.asrModel || '',
      batchTotal: task.batchTotal != null ? task.batchTotal : (item.batchTotal || 0),
      batchSucceeded: task.batchSucceeded != null ? task.batchSucceeded : (item.batchSucceeded || 0),
      batchFailed: task.batchFailed != null ? task.batchFailed : (item.batchFailed || 0),
      currentFile: task.currentFile != null ? task.currentFile : (item.currentFile || ''),
      items: task.items || item.items || null,
      failures: 0
    });
    if (isAiRunning(item.status)) initTaskClock(item);
    if (!isAiRunning(item.status)) scheduleTaskDismiss(item);
    renderTaskDock();
    syncFileCard(item);
    syncDetailProgress(item);
    ensureTaskPoller();
    return item;
  }

  function ensureTaskPoller() {
    if (!state.taskTimer) {
      state.taskTimer = setInterval(pollTrackedTasks, 1000);
      pollTrackedTasks();
    }
    if (!state.smoothTimer) {
      state.smoothTimer = setInterval(() => {
        const active = Array.from(state.tasks.values()).filter((t) => isAiRunning(t.status));
        if (!active.length) {
          stopTaskPoller();
          return;
        }
        renderTaskDock();
        active.forEach((t) => syncDetailProgress(t));
      }, 500);
    }
  }

  function stopTaskPoller() {
    if (state.taskTimer) {
      clearInterval(state.taskTimer);
      state.taskTimer = null;
    }
    if (state.smoothTimer) {
      clearInterval(state.smoothTimer);
      state.smoothTimer = null;
    }
  }

  async function pollTrackedTasks() {
    const active = Array.from(state.tasks.values()).filter((t) => isAiRunning(t.status));
    if (!active.length) {
      stopTaskPoller();
      return;
    }
    let changed = false;
    await Promise.all(active.map(async (t) => {
      try {
        const data = await api('/api/ai/task/' + t.taskNo);
        if (!state.tasks.has(t.taskNo)) return; // 任务卡已被用户关闭
        t.failures = 0;
        const previous = t.status;
        t.status = data.status;
        t.stage = data.stage;
        t.progress = data.progress == null ? 0 : data.progress;
        t.errorMsg = data.errorMsg;
        t.costMs = data.costMs;
        t.asrCostMs = data.asrCostMs;
        t.llmCostMs = data.llmCostMs;
        if (data.model) t.model = data.model;
        if (data.asrModel) t.asrModel = data.asrModel;
        t.batchTotal = data.batchTotal == null ? t.batchTotal : data.batchTotal;
        t.batchSucceeded = data.batchSucceeded == null ? t.batchSucceeded : data.batchSucceeded;
        t.batchFailed = data.batchFailed == null ? t.batchFailed : data.batchFailed;
        t.currentFile = data.currentFile == null ? t.currentFile : data.currentFile;
        t.items = data.items || t.items;
        if (data.meetingTitle) t.meetingTitle = data.meetingTitle;
        if (isAiRunning(t.status)) initTaskClock(t);
        changed = true;
        if (!isAiRunning(t.status)) onTaskSettled(t, previous);
        syncFileCard(t);
        syncDetailProgress(t);
      } catch (e) {
        // 单次网络抖动不终止轮询；连续失败才判定失联，避免无限重试
        t.failures = (t.failures || 0) + 1;
        if (t.failures >= 5) {
          t.status = 'FAILED';
          t.errorMsg = '任务状态获取失败：' + e.message;
          onTaskSettled(t, null);
          syncDetailProgress(t);
        }
      }
    }));
    if (changed) renderTaskDock();
  }

  function taskTitle(t) {
    return t.meetingTitle || ('会议 #' + t.meetingId);
  }

  function onTaskSettled(t, previous) {
    if (previous === t.status) return;
    const timingSuffix = t.costMs != null
      ? '（总用时 ' + formatCostSec(t.costMs)
        + (t.asrCostMs != null ? '：ASR ' + formatCostSec(t.asrCostMs) : '')
        + (t.llmCostMs != null ? ' + 转待办 ' + formatCostSec(t.llmCostMs) : '')
        + (t.asrModel ? ' · 转写：' + t.asrModel : '') + '）'
      : '';
    if (t.status === 'SUCCESS') {
      toast((t.batchTotal > 0
        ? '「' + taskTitle(t) + '」批量整理完成'
        : '「' + taskTitle(t) + '」整理完成') + timingSuffix);
    } else if (t.status === 'PARTIAL_SUCCESS') {
      toast('「' + taskTitle(t) + '」部分完成：' + (t.batchFailed || 0) + ' 个文件失败，已整理出草稿' + timingSuffix);
    } else if (t.status === 'FAILED') {
      toast('「' + taskTitle(t) + '」整理失败：' + String(t.errorMsg || '未知错误').slice(0, 80), 'err');
    }
    if (isCurrentMeeting(t.meetingId)) {
      refreshCurrentMeeting(t.meetingId, t.status === 'FAILED' ? { type: 'files' } : { type: 'minutes' });
    }
    scheduleTaskDismiss(t);
  }

  function scheduleTaskDismiss(t) {
    if (t.removeTimer) clearTimeout(t.removeTimer);
    // 结果卡片保留十分钟，方便跨页面查看；仍可点 × 立即关闭
    t.removeTimer = setTimeout(() => {
      if (state.tasks.get(t.taskNo) === t) state.tasks.delete(t.taskNo);
      renderTaskDock();
    }, 600000);
  }

  function dismissTask(taskNo) {
    const t = state.tasks.get(taskNo);
    if (t && t.removeTimer) clearTimeout(t.removeTimer);
    state.tasks.delete(taskNo);
    renderTaskDock();
  }

  async function retryTask(taskNo) {
    const old = state.tasks.get(taskNo);
    if (!old) return;
    const title = old.meetingTitle || '';
    try {
      const task = await api('/api/ai/task/' + encodeURIComponent(taskNo)
        + '/retry?operatorId=' + user.id, { method: 'POST' });
      dismissTask(taskNo);
      trackTask(task, title);
      toast('已重新开始整理');
    } catch (e) {
      toast(friendlyError(e), 'err');
    }
  }

  function isCurrentMeeting(meetingId) {
    return state.view === 'detail' && state.meeting
      && Number(state.meeting.id) === Number(meetingId);
  }

  async function refreshCurrentMeeting(meetingId, focus) {
    if (!isCurrentMeeting(meetingId)) return;
    await openMeeting(meetingId, focus);
  }

  function syncDetailProgress(t) {
    if (!isCurrentMeeting(t.meetingId)) return;
    const box = $('#aiProgress');
    if (!box) return;
    const batchHint = t.batchTotal > 0
      ? '批量：' + (t.batchSucceeded || 0) + '/' + t.batchTotal + ' 完成'
        + (t.batchFailed ? '，' + t.batchFailed + ' 个失败' : '')
        + (t.currentFile ? ' · 当前 ' + t.currentFile : '')
      : '';
    const { asrMs, llmMs, totalMs } = resolvePhaseCosts(t);
    const doneTiming = totalMs != null
      ? '（ASR ' + formatCostSec(asrMs) + ' · 转待办 ' + formatCostSec(llmMs) + ' · 总用时 ' + formatCostSec(totalMs)
        + (t.asrModel ? ' · 转写模型：' + t.asrModel : '') + '）'
      : '';
    if (isAiRunning(t.status)) {
      const displayPct = computeDisplayProgress(t);
      const runningTiming = totalMs != null ? ' · 已用时 ' + formatCostSec(totalMs) : '';
      showAiProgress(displayPct, t.stage || t.status,
        (batchHint || ('当前阶段：' + (STAGES[t.stage || t.status] || t.status))) + runningTiming, t);
    } else if (t.status === 'SUCCESS') {
      showAiProgress(100, 'DONE', (batchHint ? batchHint + ' · 已生成统一纪要草稿' : '生成完成，纪要草稿已更新') + doneTiming, t);
    } else if (t.status === 'PARTIAL_SUCCESS') {
      showAiProgress(100, 'FAILED',
        batchHint + ' · 缺失文件未纳入，请在纪要草稿中核对' + doneTiming, t);
    } else if (t.status === 'FAILED') {
      showAiProgress(t.progress || 0, 'FAILED', '失败：' + (t.errorMsg || '未知错误'), t);
    }
  }

  /** 批量任务轮询时，用文件级状态实时更新会议详情的文件卡片 */
  function syncFileCard(t) {
    if (!isCurrentMeeting(t.meetingId) || !Array.isArray(t.items)) return;
    if (!$('#fileCard')) return;
    t.items.forEach((item) => {
      const row = $('#fileCard [data-file-row="' + item.fileId + '"]');
      if (!row) return;
      const pill = $('[data-file-status="' + item.fileId + '"]', row);
      const st = FILE_STATUS[item.status] || [item.status || '—', 'gray'];
      if (pill) {
        pill.className = 'pill ' + st[1];
        pill.textContent = st[0];
      }
      let err = $('[data-file-error="' + item.fileId + '"]', row);
      if (item.errorMsg) {
        if (!err) {
          err = document.createElement('div');
          err.className = 'file-error';
          err.dataset.fileError = item.fileId;
          const cell = row.children[1];
          if (cell) cell.appendChild(err);
        }
        err.textContent = item.errorMsg;
      } else if (err) {
        err.remove();
      }
      const parseBtn = $('[data-act="parse-file"]', row);
      if (parseBtn) {
        const running = FILE_RUNNING.has(item.status);
        parseBtn.disabled = running;
        parseBtn.classList.toggle('primary', !running);
      }
    });
  }

  function createTaskCard(task) {
    const card = document.createElement('div');
    card.className = 'task-card';
    card.dataset.act = 'task-open';
    card.dataset.task = task.taskNo;
    card.title = '点击查看任务所属会议';
    card.innerHTML = `
      <div class="task-head">
        <span class="task-wave"><i></i><i></i><i></i></span>
        <b></b>
        <button class="task-close" data-act="task-dismiss" title="关闭" hidden>×</button>
      </div>
      <div class="task-meta"></div>
      <div class="task-phases"></div>
      <div class="task-bar"><i></i></div>
      <div class="task-timing" hidden></div>
      <div class="task-error" hidden></div>
      <div class="task-actions" hidden>
        <button type="button" class="btn sm" data-act="task-retry">重试</button>
      </div>`;
    card.querySelector('.task-close').dataset.task = task.taskNo;
    return card;
  }

  function updateTaskCard(card, task) {
    const running = isAiRunning(task.status);
    const partial = task.status === 'PARTIAL_SUCCESS';
    const done = task.status === 'SUCCESS' || partial;
    const percent = computeDisplayProgress(task);
    const pctText = percent >= 100 ? '100%' : percent.toFixed(1) + '%';
    const stageText = task.stage ? (STAGES[task.stage] || task.stage) : (STAGES[task.status] || task.status);
    const cls = task.status === 'SUCCESS' ? 'ok' : (task.status === 'FAILED' ? 'bad' : (partial ? 'warn' : 'run'));
    const modelSuffix = task.model ? ' · ' + task.model : '';

    let meta;
    if (running) {
      meta = stageText + ' · ' + pctText + modelSuffix;
      if (task.batchTotal > 0) {
        const doneFiles = (task.batchSucceeded || 0) + (task.batchFailed || 0);
        meta += ' · ' + doneFiles + '/' + task.batchTotal + ' 文件';
        if (task.currentFile) meta += ' · ' + task.currentFile;
      }
    } else if (task.status === 'SUCCESS') {
      meta = task.batchTotal > 0
        ? '批量完成 ' + task.batchSucceeded + '/' + task.batchTotal + ' 个文件 · 点击查看结果'
        : '整理完成 · 点击查看草稿';
      meta += modelSuffix;
    } else if (partial) {
      meta = '部分完成 ' + task.batchSucceeded + '/' + task.batchTotal + '，' + task.batchFailed + ' 个文件失败' + modelSuffix;
    } else {
      meta = '整理失败' + modelSuffix;
    }

    card.className = 'task-card ' + cls;
    card.dataset.task = task.taskNo;
    card.querySelector('.task-head b').textContent = taskTitle(task);

    const closeButton = card.querySelector('.task-close');
    closeButton.dataset.task = task.taskNo;
    closeButton.hidden = running;

    const metaNode = card.querySelector('.task-meta');
    if (metaNode.textContent !== meta) metaNode.textContent = meta;
    metaNode.title = task.currentFile || '';

    const phasesNode = card.querySelector('.task-phases');
    if (phasesNode) {
      const phasesHtml = renderPhasePillsHtml(task);
      if (phasesNode.innerHTML !== phasesHtml) phasesNode.innerHTML = phasesHtml;
    }

    const bar = card.querySelector('.task-bar i');
    const width = Math.max(2, Math.min(100, percent)) + '%';
    if (bar.style.width !== width) bar.style.width = width;

    const timingNode = card.querySelector('.task-timing');
    if (timingNode) {
      if (done) {
        const { asrMs, llmMs, totalMs } = resolvePhaseCosts(task);
        const timingHtml = `
          <span>ASR 用时 <b>${esc(asrMs === 0 ? '0.0s' : formatCostSec(asrMs))}</b></span>
          <span>转待办用时 <b>${esc(formatCostSec(llmMs))}</b></span>
          <span>总用时 <b>${esc(formatCostSec(totalMs))}</b></span>`
          + (task.asrModel ? `<span class="task-timing-model">转写模型 <b>${esc(task.asrModel)}</b></span>` : '');
        if (timingNode.innerHTML !== timingHtml) timingNode.innerHTML = timingHtml;
        timingNode.hidden = false;
      } else {
        timingNode.hidden = true;
        timingNode.innerHTML = '';
      }
    }

    const errorNode = card.querySelector('.task-error');
    const errorText = (task.status === 'FAILED' || partial) && task.errorMsg
      ? String(task.errorMsg).slice(0, 70) : '';
    if (errorText) {
      if (errorNode.textContent !== errorText) errorNode.textContent = errorText;
      errorNode.hidden = false;
    } else {
      errorNode.hidden = true;
      errorNode.textContent = '';
    }

    const retryWrap = card.querySelector('.task-actions');
    const retryBtn = card.querySelector('[data-act="task-retry"]');
    const canRetry = task.status === 'FAILED' && task.meetingId != null;
    if (retryWrap) retryWrap.hidden = !canRetry;
    if (retryBtn) retryBtn.dataset.task = task.taskNo;
  }

  function renderTaskDock() {
    const dock = $('#taskDock');
    if (!dock) return;
    const items = Array.from(state.tasks.values());
    if (!items.length) {
      dock.classList.remove('show');
      dock.innerHTML = '';
      return;
    }

    // 增量更新已有卡片：轮询只改文字和进度，不重建 DOM，避免反复触发 dockIn 动画与高度抖动
    const existing = new Map();
    Array.from(dock.children).forEach((card) => existing.set(card.dataset.task, card));
    const keep = new Set();
    items.forEach((task) => {
      let card = existing.get(task.taskNo);
      if (!card) {
        card = createTaskCard(task);
        dock.appendChild(card);
      }
      updateTaskCard(card, task);
      keep.add(card);
    });
    Array.from(dock.children).forEach((card) => {
      if (!keep.has(card)) card.remove();
    });
    dock.classList.add('show');
  }

  async function restoreRunningTasks() {
    try {
      const list = await api('/api/ai/task/running');
      (list || []).forEach((t) => trackTask(t));
    } catch (e) {
      /* 任务中心恢复失败不影响主流程 */
    }
  }

  function bindTaskDock() {
    const dock = $('#taskDock');
    if (!dock) return;
    dock.addEventListener('click', (e) => {
      const retryBtn = e.target.closest('[data-act="task-retry"]');
      if (retryBtn) {
        e.stopPropagation();
        retryTask(retryBtn.dataset.task);
        return;
      }
      const closeBtn = e.target.closest('[data-act="task-dismiss"]');
      if (closeBtn) {
        e.stopPropagation();
        dismissTask(closeBtn.dataset.task);
        return;
      }
      const card = e.target.closest('[data-act="task-open"]');
      if (!card) return;
      const t = state.tasks.get(card.dataset.task);
      if (!t || t.meetingId == null) return;
      const focus = (t.status === 'SUCCESS' || t.status === 'PARTIAL_SUCCESS')
        ? { type: 'minutes' }
        : (t.status === 'FAILED' ? { type: 'files' } : null);
      openMeeting(t.meetingId, focus);
    });
  }

  /* ================= 弹窗表单 ================= */

  function openMeetingModal(meeting = null) {
    const editing = !!meeting;
    const m = meeting || {};
    const selectedDept = m.deptId == null
      ? String(user.deptId == null ? '' : user.deptId)
      : String(m.deptId);
    const deptOptions = state.depts.map((d) => {
      const selected = selectedDept && String(d.id) === selectedDept ? ' selected' : '';
      return `<option value="${d.id}"${selected}>${'　'.repeat(d.level)}${esc(d.name)}</option>`;
    }).join('');
    const checkedIds = new Set((m.participantIds || []).map(Number));
    const checks = state.users.map((u) => {
      const checked = editing
        ? checkedIds.has(Number(u.id))
        : ['zhangsan', 'lisi', 'wangwu'].includes(u.account);
      return `<label data-dept-id="${u.deptId == null ? '' : u.deptId}"><input type="checkbox" value="${u.id}"${checked ? ' checked' : ''}>${esc(u.name)}<span class="muted"> ${esc(u.deptName || '')}</span></label>`;
    }).join('');
    const startValue = m.startTime ? toLocalInput(m.startTime) : localDateTimeValue();

    modal(editing ? '编辑会议信息' : '新建会议', `
      <div class="field"><label>会议标题</label><input id="fTitle" placeholder="${esc(TEMPLATE_TITLE_HINT[m.templateType] || TEMPLATE_TITLE_HINT.GENERAL)}" value="${esc(m.title || '')}"></div>
      <div class="field"><label>归属部门</label><select id="fDept">${deptOptions}</select></div>
      <div class="field"><label>会议模板</label>
        <select id="fTemplate">${Object.entries(MEETING_TEMPLATES).map(([k, v]) =>
          `<option value="${k}"${(m.templateType || 'GENERAL') === k ? ' selected' : ''}>${v[0]} · ${v[1]}</option>`).join('')}</select>
      </div>
      <div class="template-focus" id="templateFocus"></div>
      <div class="form-hint" id="templateHint"></div>
      <div class="field"><label>开始时间</label><input id="fStart" type="datetime-local" value="${startValue}"></div>
      <div class="form-hint">结束时间不用填写：点「结束会议」时会自动记录实际结束时间。</div>
      <div class="field"><label>会议地点</label><input id="fLoc" maxlength="128" placeholder="例如：3F 会议室" value="${esc(m.location || '')}"></div>
      <div class="field">
        <label>参会人 <span class="muted" id="participantCount"></span></label>
        <div class="checks-tools">
          <button type="button" class="text-btn" data-participant="all">全选</button>
          <button type="button" class="text-btn" data-participant="none">清空</button>
          <button type="button" class="text-btn" data-participant="dept">本部门</button>
        </div>
        <div class="checks">${checks || '<span class="muted">暂无员工</span>'}</div>
      </div>
    `, async () => {
      const title = $('#fTitle').value.trim();
      if (!title) throw new Error('请填写会议标题');
      const start = $('#fStart').value;
      if (!start) throw new Error('请选择开始时间');
      const participantIds = $$('#modalRoot .checks input:checked').map((x) => Number(x.value));
      const body = {
        title: title,
        organizerId: user.id,
        deptId: $('#fDept').value ? Number($('#fDept').value) : null,
        templateType: $('#fTemplate').value,
        startTime: dt(start),
        location: $('#fLoc').value.trim(),
        participantIds: participantIds
      };
      if (editing) {
        await api('/api/meeting/' + m.id + '?userId=' + user.id, { method: 'PUT', body: body });
        toast('会议信息已更新');
        await openMeeting(m.id);
      } else {
        const newId = await api('/api/meeting?organizerId=' + user.id, { method: 'POST', body: body });
        toast('会议已创建，可点击「开始会议」');
        await openMeeting(newId);
      }
    }, editing ? '保存' : '创建');
    bindMeetingFormControls();
  }

  /** 模板选择器下方的“助理会提取什么”，以及参会人快捷勾选 */
  function templateFocusHtml(type) {
    const key = MEETING_TEMPLATES[type] ? type : 'GENERAL';
    const label = MEETING_TEMPLATES[key][0];
    const desc = MEETING_TEMPLATES[key][1];
    const focus = TEMPLATE_FOCUS[key] || TEMPLATE_FOCUS.GENERAL;
    return `<div class="template-focus-head"><b>AI 提取重点</b><span>${esc(label)}</span></div>
      <div class="template-focus-chips">${focus.map((x) => `<span>${esc(x)}</span>`).join('')}</div>
      <div class="template-focus-note">${esc(desc)}；纪要将按此结构生成草稿，发布前可人工修改。</div>`;
  }

  function syncMeetingTemplatePreview() {
    const select = $('#fTemplate');
    if (!select) return;
    const type = MEETING_TEMPLATES[select.value] ? select.value : 'GENERAL';
    const focus = TEMPLATE_FOCUS[type] || TEMPLATE_FOCUS.GENERAL;
    const box = $('#templateFocus');
    if (box) box.innerHTML = templateFocusHtml(type);
    const hint = $('#templateHint');
    if (hint) {
      hint.textContent = '助理会先产出纪要草稿：' + focus.join('、') + '。发布会通知参会人，必须人工确认。';
    }
    const title = $('#fTitle');
    if (title) title.placeholder = TEMPLATE_TITLE_HINT[type] || TEMPLATE_TITLE_HINT.GENERAL;
  }

  function bindMeetingFormControls() {
    const select = $('#fTemplate');
    if (select) {
      select.onchange = syncMeetingTemplatePreview;
      syncMeetingTemplatePreview();
    }
    const boxes = $$('#modalRoot .checks input[type="checkbox"]');
    const count = $('#participantCount');
    const refreshCount = () => {
      if (!count) return;
      count.textContent = boxes.length ? '已选 ' + boxes.filter((b) => b.checked).length + ' 人' : '';
    };
    boxes.forEach((b) => { b.onchange = refreshCount; });
    $$('#modalRoot [data-participant]').forEach((btn) => {
      btn.onclick = () => {
        const mode = btn.dataset.participant;
        const deptId = Number($('#fDept') && $('#fDept').value ? $('#fDept').value : (user.deptId || 0));
        boxes.forEach((b) => {
          if (mode === 'all') b.checked = true;
          else if (mode === 'none') b.checked = false;
          else {
            const label = b.closest('label');
            b.checked = !!deptId && Number(label && label.dataset.deptId) === deptId;
          }
        });
        refreshCount();
      };
    });
    refreshCount();
  }

  function topicEditorRow(t = {}, index = 0) {
    return `<div class="editor-row topic-row">
      <div class="editor-row-head">
        <span class="editor-row-index">议题 ${index + 1}</span>
        <button type="button" class="editor-remove" title="删除这条议题">删除</button>
      </div>
      <div class="editor-row-fields">
        <div class="editor-field">
          <span>议题</span>
          <textarea class="row-title" placeholder="例如：登录失败率偏高">${esc(t.title || '')}</textarea>
        </div>
        <div class="editor-field">
          <span>结论</span>
          <textarea class="row-conclusion" placeholder="例如：优先修复验证码接口">${esc(t.conclusion || '')}</textarea>
        </div>
      </div>
      <input type="hidden" class="row-source-files" value="${esc(JSON.stringify(t.sourceFiles || []))}">
    </div>`;
  }

  function decisionEditorRow(d = {}, index = 0) {
    return `<div class="editor-row decision-row">
      <div class="editor-row-head">
        <span class="editor-row-index">决策 ${index + 1}</span>
        <button type="button" class="editor-remove" title="删除这条决策">删除</button>
      </div>
      <div class="editor-row-fields">
        <div class="editor-field">
          <span>决策</span>
          <textarea class="row-content" placeholder="例如：JWT 校验统一放到网关层">${esc(d.content || '')}</textarea>
        </div>
        <div class="editor-field">
          <span>原文依据（可选）</span>
          <textarea class="row-quote" placeholder="例如：会上明确不使用 Session">${esc(d.quote || '')}</textarea>
        </div>
      </div>
      <input type="hidden" class="row-source-files" value="${esc(JSON.stringify(d.sourceFiles || []))}">
    </div>`;
  }

  function todoEditorRow(t = {}, index = 0) {
    return `<div class="editor-row todo-row">
      <div class="editor-row-head">
        <span class="editor-row-index">待办 ${index + 1}</span>
        <button type="button" class="editor-remove" title="删除这条待办">删除</button>
      </div>
      <div class="todo-editor-fields">
        <div class="editor-field">
          <span>待办内容</span>
          <textarea class="todo-content" placeholder="例如：完成验证码接口对接，并交付可演示版本">${esc(t.content || '')}</textarea>
        </div>
        <div class="todo-meta-grid">
          <div class="editor-field">
            <span>负责人</span>
            <select class="todo-assignee">${meetingUserOptions(t.assigneeId)}</select>
          </div>
          <div class="editor-field">
            <span>截止时间</span>
            <input type="datetime-local" class="todo-due" value="${toLocalInput(t.dueTime)}">
          </div>
          <div class="editor-field">
            <span>优先级</span>
            <select class="todo-priority">${priorityOptions(t.priority)}</select>
          </div>
        </div>
      </div>
    </div>`;
  }

  function collectTodoRows() {
    const rows = $$('#todoList .editor-row').map((row) => {
      const content = $('.todo-content', row).value.trim();
      const assigneeRaw = $('.todo-assignee', row).value;
      const dueRaw = $('.todo-due', row).value;
      return {
        content,
        assigneeId: assigneeRaw ? Number(assigneeRaw) : null,
        dueTime: dueRaw ? dt(dueRaw) : null,
        priority: $('.todo-priority', row).value || 'NORMAL'
      };
    });
    const filled = rows.filter((r) => r.content || r.assigneeId || r.dueTime);
    filled.forEach((r) => {
      if (!r.content) throw new Error('待办中有一行缺少内容');
      if (!r.assigneeId) throw new Error('待办中有一行还没有选择负责人');
    });
    return filled;
  }

  function refreshEditorCount(listId, countId) {
    const list = $('#' + listId);
    const countEl = $('#' + countId);
    if (!list || !countEl) return;
    const rows = $$('.editor-row', list).length;
    countEl.textContent = rows ? rows + ' 行' : '未填写';
  }

  function renumberEditorRows(listId, label) {
    $$('#' + listId + ' .editor-row').forEach((row, index) => {
      const el = $('.editor-row-index', row);
      if (el) el.textContent = label + ' ' + (index + 1);
    });
  }

  function addEditorRow(listId, countId, label, makeRow) {
    const list = $('#' + listId);
    if (!list) return;
    const index = list.querySelectorAll('.editor-row').length;
    list.insertAdjacentHTML('beforeend', makeRow({}, index));
    const row = list.lastElementChild;
    if (row) {
      const field = $('textarea', row);
      if (field) field.focus({ preventScroll: true });
      row.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
    }
    renumberEditorRows(listId, label);
    refreshEditorCount(listId, countId);
  }

  function replaceEditorRows(listId, countId, label, items, makeRow) {
    const list = $('#' + listId);
    if (!list) return;
    const rows = (items && items.length) ? items : [{}];
    list.innerHTML = rows.map((item, index) => makeRow(item, index)).join('');
    renumberEditorRows(listId, label);
    refreshEditorCount(listId, countId);
  }

  function collectEditorRows(listId, requiredField, optionalField, label) {
    const rows = $$('#' + listId + ' .editor-row').map((row) => {
      const item = {
        [requiredField]: $(`.row-${requiredField}`, row).value.trim(),
        [optionalField]: $(`.row-${optionalField}`, row).value.trim()
      };
      const sourceEl = $('.row-source-files', row);
      if (sourceEl) {
        try {
          const sources = JSON.parse(sourceEl.value || '[]');
          if (Array.isArray(sources) && sources.filter(Boolean).length) {
            item.sourceFiles = sources.filter(Boolean);
          }
        } catch (e) {
          /* 来源解析失败不影响编辑 */
        }
      }
      return item;
    });
    const filled = rows.filter((r) => r[requiredField] || r[optionalField]);
    filled.forEach((r) => {
      if (!r[requiredField]) throw new Error(label + '中有一行缺少必填内容');
    });
    return filled;
  }

  function openMinutesModal(mode = 'new') {
    const m = state.meeting;
    if (!m) return;
    const current = state.minutes;
    const summary = current ? (current.summary || '') : '';
    const topics = current ? parseList(current.topics) : [];
    const decisions = current ? parseList(current.decisions) : [];
    const topicRows = (topics.length ? topics : [{ title: '', conclusion: '' }])
      .map((t, i) => topicEditorRow(t, i)).join('');
    const decisionRows = (decisions.length ? decisions : [{ content: '', quote: '' }])
      .map((d, i) => decisionEditorRow(d, i)).join('');
    const manualTodos = (mode === 'edit' && current && current.confirmStatus === 'DRAFT')
      ? (state.meetingTodos || []).filter((t) => t.source === 'MANUAL'
        && t.dispatchStatus === 'DRAFT' && Number(t.minutesId) === Number(current.id))
      : [];
    const todoRows = (manualTodos.length ? manualTodos : [{ content: '', assigneeId: null, dueTime: null, priority: 'NORMAL' }])
      .map((t, i) => todoEditorRow(t, i)).join('');
    const title = mode === 'edit' ? '编辑纪要' : (current ? '新建纪要版本' : '手动写纪要');
    const modeLabel = mode === 'edit' ? '编辑草稿' : '新建版本';
    const sourceNote = current
      ? (current.confirmStatus === 'PUBLISHED'
        ? `基于 v${current.version} 已发布版本新建；保存草稿不会影响正式版本。`
        : `正在编辑 v${current.version} 草稿。`)
      : '空白模板，可直接填写。';
    const hasPublished = !!(current && current.confirmStatus === 'PUBLISHED')
      || (state.minutesVersions || []).some((v) => v.confirmStatus === 'PUBLISHED');
    const draftNote = hasPublished
      ? '保存草稿会生成新版本，会议保持已发布，不会通知参会人；「保存并发布」会立即替换为新的正式版本。'
      : '保存草稿后会议进入「纪要待确认」，不会通知参会人；「保存并发布」会立即发布并通知。';

    modal(title, `
      <div class="minutes-editor">
        <div class="minutes-editor-meta">
          <div>
            <b>${esc(m.title)}</b>
            <div class="muted">${fmt(m.startTime)} · 发起人 ${esc(m.organizerName || '—')}</div>
            <div class="editor-source">${sourceNote}</div>
          </div>
          <span class="pill ${mode === 'edit' ? 'amber' : 'blue'}">${modeLabel}</span>
        </div>

        <div class="field editor-summary-field">
          <div class="editor-summary-head">
            <label>会议摘要 <span id="mSummaryCount" class="muted">${summary.length}/2000</span></label>
            <button type="button" class="btn sm ghost ai-extract-btn" id="aiExtract" title="根据当前摘要生成议题、决策和待办，不会直接保存">识别议题/决策/待办</button>
          </div>
          <textarea id="mSummary" maxlength="2000" placeholder="用 1–3 句话写清会议结论、范围和后续动作">${esc(summary)}</textarea>
          <div class="editor-summary-tip">先写摘要，再点「识别」；生成结果会填入下方，仍可手动修改。</div>
        </div>

        <div class="editor-section">
          <div class="editor-section-head">
            <div class="editor-section-title">
              <span class="editor-index">01</span>议题与结论
              <span class="editor-hint">每行一条，结论可补充上下文</span>
            </div>
            <span class="editor-count" id="topicCount">未填写</span>
          </div>
          <div class="editor-list" id="topicList">${topicRows}</div>
          <button type="button" class="editor-add" id="addTopic"><b>＋</b> 添加一条议题</button>
        </div>

        <div class="editor-section">
          <div class="editor-section-head">
            <div class="editor-section-title">
              <span class="editor-index">02</span>决策点与原文依据
              <span class="editor-hint">依据可选，建议保留原话</span>
            </div>
            <span class="editor-count" id="decisionCount">未填写</span>
          </div>
          <div class="editor-list" id="decisionList">${decisionRows}</div>
          <button type="button" class="editor-add" id="addDecision"><b>＋</b> 添加一条决策</button>
        </div>

        <div class="editor-section">
          <div class="editor-section-head">
            <div class="editor-section-title">
              <span class="editor-index">03</span>待办与负责人
              <span class="editor-hint">保存后先生成待办草稿，确认派发后才通知负责人</span>
            </div>
            <span class="editor-count" id="todoCount">未填写</span>
          </div>
          <div class="editor-list" id="todoList">${todoRows}</div>
          <button type="button" class="editor-add" id="addTodo"><b>＋</b> 添加一条待办</button>
        </div>

        <div class="editor-footer-note">${draftNote}</div>
      </div>
    `, async () => {
      return saveMinutes(mode, true);
    }, '保存并发布', false, '<button type="button" class="btn ghost" id="mSaveDraft">仅保存草稿</button>');

    const modalEl = $('#modalRoot .modal');
    if (modalEl) modalEl.classList.add('modal-wide');

    // 关闭前拦截：有未保存修改时二次确认，避免误关丢稿
    state.minutesDirty = false;
    state.modalGuard = () => {
      if (!state.minutesDirty) return true;
      return window.confirm('纪要尚未保存，确认放弃本次修改？');
    };
    const editorRoot = $('#modalRoot .minutes-editor');
    if (editorRoot) {
      editorRoot.addEventListener('input', () => { state.minutesDirty = true; });
      editorRoot.addEventListener('change', () => { state.minutesDirty = true; });
    }
    const summaryEl = $('#mSummary');
    const countEl = $('#mSummaryCount');
    if (summaryEl && countEl) {
      summaryEl.addEventListener('input', () => {
        countEl.textContent = summaryEl.value.length + '/2000';
      });
    }

    const setupEditorList = (listId, countId, label) => {
      const list = $('#' + listId);
      if (!list) return;
      list.addEventListener('input', () => refreshEditorCount(listId, countId));
      list.addEventListener('click', (e) => {
        const btn = e.target.closest('.editor-remove');
        if (!btn) return;
        const row = btn.closest('.editor-row');
        if (!row) return;
        row.remove();
        renumberEditorRows(listId, label);
        refreshEditorCount(listId, countId);
      });
      refreshEditorCount(listId, countId);
    };
    setupEditorList('topicList', 'topicCount', '议题');
    setupEditorList('decisionList', 'decisionCount', '决策');
    setupEditorList('todoList', 'todoCount', '待办');

    const addTopic = $('#addTopic');
    if (addTopic) {
      addTopic.onclick = () => addEditorRow('topicList', 'topicCount', '议题', (item, index) => topicEditorRow(item, index));
    }
    const addDecision = $('#addDecision');
    if (addDecision) {
      addDecision.onclick = () => addEditorRow('decisionList', 'decisionCount', '决策', (item, index) => decisionEditorRow(item, index));
    }
    const addTodo = $('#addTodo');
    if (addTodo) {
      addTodo.onclick = () => addEditorRow('todoList', 'todoCount', '待办', (item, index) => todoEditorRow(item, index));
    }
    const aiBtn = $('#aiExtract');
    if (aiBtn) {
      aiBtn.onclick = async () => {
        const summaryText = ($('#mSummary')?.value || '').trim();
        if (!summaryText) {
          toast('请先填写会议摘要', 'err');
          $('#mSummary')?.focus();
          return;
        }
        if (summaryText.length > 2000) {
          toast('会议摘要不能超过 2000 字', 'err');
          return;
        }
        const hasContent = ['topicList', 'decisionList', 'todoList'].some((listId) =>
          $$('#' + listId + ' .editor-row').some((row) => {
            const textFilled = $$('textarea', row).some((el) => el.value.trim());
            const assignee = $('.todo-assignee', row);
            const due = $('.todo-due', row);
            return textFilled || (assignee && assignee.value) || (due && due.value);
          })
        );
        if (hasContent && !window.confirm('识别会替换已有内容的议题/决策/待办，继续吗？')) {
          return;
        }
        const originalText = aiBtn.textContent;
        aiBtn.disabled = true;
        aiBtn.textContent = '识别中…';
        try {
          const result = await api('/api/minutes/ai/extract?userId=' + user.id, {
            method: 'POST',
            body: { meetingId: m.id, summary: summaryText }
          });
          const topics = Array.isArray(result.topics) ? result.topics : [];
          const decisions = Array.isArray(result.decisions) ? result.decisions : [];
          const todos = Array.isArray(result.todos) ? result.todos : [];
          if (!topics.length && !decisions.length && !todos.length) {
            toast('未识别到明确的议题、决策或待办，请手动补充或完善摘要', 'err');
            return;
          }
          if (topics.length) {
            replaceEditorRows('topicList', 'topicCount', '议题', topics, (item, index) => topicEditorRow(item, index));
          }
          if (decisions.length) {
            replaceEditorRows('decisionList', 'decisionCount', '决策', decisions, (item, index) => decisionEditorRow(item, index));
          }
          if (todos.length) {
            replaceEditorRows('todoList', 'todoCount', '待办', todos, (item, index) => todoEditorRow(item, index));
          }
          const parts = [];
          if (topics.length) parts.push(topics.length + ' 条议题');
          if (decisions.length) parts.push(decisions.length + ' 条决策');
          if (todos.length) parts.push(todos.length + ' 条待办');
          state.minutesDirty = true;
          toast('已识别 ' + parts.join('、') + '，请核对后保存');
        } catch (e) {
          toast(e.message, 'err');
        } finally {
          aiBtn.disabled = false;
          aiBtn.textContent = originalText;
        }
      };
    }

    const draftBtn = $('#mSaveDraft');
    if (draftBtn) {
      draftBtn.onclick = async () => {
        draftBtn.disabled = true;
        try {
          await saveMinutes(mode, false);
        } catch (e) {
          toast(e.message, 'err');
          draftBtn.disabled = false;
        }
      };
    }
  }

  async function saveMinutes(mode, publishNow) {
    const m = state.meeting;
    if (!m) throw new Error('会议不存在');
    if (publishNow) {
      const count = (m.participantNames || []).length + 1;
      if (!window.confirm(`发布后将通知约 ${count} 位参会人，且该版本只读。确认发布？`)) return false;
    }
    const toastRoot = $('#toastRoot');
    if (toastRoot) toastRoot.innerHTML = '';
    const summary = $('#mSummary').value.trim();
    if (!summary) throw new Error('请填写会议摘要');
    if (summary.length > 2000) throw new Error('会议摘要不能超过 2000 字');
    const topics = collectEditorRows('topicList', 'title', 'conclusion', '议题');
    const decisions = collectEditorRows('decisionList', 'content', 'quote', '决策点');
    const todos = collectTodoRows();
    const body = {
      meetingId: m.id,
      summary: summary,
      topics: JSON.stringify(topics),
      decisions: JSON.stringify(decisions),
      todos: JSON.stringify(todos),
      publishNow: !!publishNow
    };
    if (mode === 'edit') {
      if (!state.minutes) throw new Error('没有可编辑的纪要草稿');
      await api('/api/minutes/' + state.minutes.id + '?userId=' + user.id, { method: 'PUT', body: body });
    } else {
      await api('/api/minutes?userId=' + user.id, { method: 'POST', body: body });
    }
    state.minutesDirty = false;
    closeModal();
    toast(publishNow ? '纪要已发布，参会人已收到通知' : '纪要草稿已保存，确认后再发布');
    await openMeeting(m.id);
  }

  async function openMinutesView(id) {
    try {
      const m = await api('/api/minutes/' + id);
      const body = `<div class="minutes-view-meta">
        <span>v${m.version} · ${m.source === 'AI' ? '助理整理' : '手动'}</span>
        <span>${m.confirmStatus === 'PUBLISHED' ? '已发布' : '草稿'}</span>
      </div>${minutesContentHtml(m)}`;
      modal('纪要详情 v' + m.version, body, async () => {}, '关闭', true);
    } catch (e) {
      toast(e.message, 'err');
    }
  }

  async function refreshTodoView() {
    if (state.view === 'detail' && state.meeting) {
      await openMeeting(state.meeting.id);
    } else if (state.view === 'todos') {
      await renderTodos();
    }
  }

  async function doTodoStatus(id, status) {
    try {
      await api('/api/todo/' + id + '/status?status=' + status + '&operatorId=' + user.id, { method: 'POST' });
      toast(status === 'CANCELLED' ? '已取消' : '状态已更新');
      await refreshTodoView();
    } catch (e) {
      toast(e.message, 'err');
    }
  }

  function bindQuickDates() {
    $$('#modalRoot [data-quick]').forEach((b) => {
      b.onclick = () => {
        const input = $('#dDue');
        if (input) input.value = quickDue(b.dataset.quick);
      };
    });
  }

  async function openDispatchModal(todoId, presetAssigneeId) {
    let t;
    try {
      t = await api('/api/todo/' + todoId);
    } catch (e) {
      toast(e.message, 'err');
      return;
    }
    const dueVal = toLocalInput(t.dueTime) || quickDue('tomorrow');
    modal('确认派发', `
      <div class="dispatch-task">
        <div class="content">${esc(t.content)}</div>
        ${t.sourceQuote ? `<div class="sub">依据：${esc(t.sourceQuote.slice(0, 80))}</div>` : ''}
      </div>
      <div class="field"><label>负责人</label><select id="dUser">${userOptions(presetAssigneeId || t.assigneeId)}</select></div>
      <div class="field"><label>截止时间</label><input id="dDue" type="datetime-local" value="${dueVal}"></div>
      <div class="quick-dates">
        <button type="button" class="chip" data-quick="today">今天 18:00</button>
        <button type="button" class="chip" data-quick="tomorrow">明天 18:00</button>
        <button type="button" class="chip" data-quick="friday">本周五 18:00</button>
        <button type="button" class="chip" data-quick="monday">下周一 18:00</button>
      </div>
      <div class="hint-line">确认后立即给负责人发站内信，任务进入“待接收”。</div>
    `, async () => {
      const assigneeId = $('#dUser').value;
      if (!assigneeId) throw new Error('请选择负责人');
      const name = $('#dUser').selectedOptions[0].textContent;
      await api('/api/todo/' + todoId + '/dispatch?operatorId=' + user.id, {
        method: 'POST',
        body: { assigneeId: Number(assigneeId), dueTime: dt($('#dDue').value) }
      });
      toast('已派发并通知：' + name);
      await afterTodoDispatched(todoId);
    }, '确认派发并通知');
    bindQuickDates();
  }

  async function openReassignModal(todoId) {
    let t;
    try {
      t = await api('/api/todo/' + todoId);
    } catch (e) {
      toast(e.message, 'err');
      return;
    }
    const dueVal = toLocalInput(t.dueTime) || quickDue('tomorrow');
    modal('改派待办', `
      <div class="dispatch-task">
        <div class="content">${esc(t.content)}</div>
        <div class="sub">当前负责人：${esc(t.assigneeName || '待指派')}</div>
      </div>
      <div class="field"><label>新负责人</label><select id="dUser">${userOptions('')}</select></div>
      <div class="field"><label>截止时间</label><input id="dDue" type="datetime-local" value="${dueVal}"></div>
      <div class="quick-dates">
        <button type="button" class="chip" data-quick="today">今天 18:00</button>
        <button type="button" class="chip" data-quick="tomorrow">明天 18:00</button>
        <button type="button" class="chip" data-quick="friday">本周五 18:00</button>
        <button type="button" class="chip" data-quick="monday">下周一 18:00</button>
      </div>
      <div class="hint-line">改派后新负责人收到任务通知，原负责人收到“任务已改派”。</div>
    `, async () => {
      const assigneeId = $('#dUser').value;
      if (!assigneeId) throw new Error('请选择新的负责人');
      const name = $('#dUser').selectedOptions[0].textContent;
      await api('/api/todo/' + todoId + '/reassign?operatorId=' + user.id, {
        method: 'POST',
        body: { assigneeId: Number(assigneeId), dueTime: dt($('#dDue').value) }
      });
      toast('已改派并通知：' + name);
      await refreshTodoView();
    }, '确认改派');
    bindQuickDates();
  }

  async function openBatchConfirm(todos) {
    const drafts = (todos || []).filter((t) => t.dispatchStatus === 'DRAFT' && t.status !== 'CANCELLED');
    if (!drafts.length) {
      toast('没有待确认的助理待办');
      return;
    }
    const selectable = drafts.filter((t) => t.assigneeId);
    modal('确认派发助理待办', `
      <div class="field">
        <label>未指派统一给</label>
        <select id="batchDefaultAssignee">${userOptions('')}</select>
        <div class="hint-line">选择后，未指派条目会一起参与本次派发；也可以逐条勾选或取消。</div>
      </div>
      <div class="batch-list">
        ${drafts.map((t) => `
          <label class="batch-row${t.assigneeId ? '' : ' disabled'}" data-assignee="${t.assigneeId || ''}">
            <input type="checkbox" data-batch-id="${t.id}" ${t.assigneeId ? 'checked' : 'disabled'}>
            <span class="batch-main">${esc(t.content)}</span>
            <span class="batch-meta">${t.assigneeName ? esc(t.assigneeName) : '待指派'} · ${fmt(t.dueTime)}</span>
          </label>`).join('')}
      </div>
      <div class="hint-line">默认按助理建议的负责人和截止时间派发；统一负责人只作用于未指派条目。确认后统一发站内信。</div>
    `, async () => {
      const defaultSelect = $('#batchDefaultAssignee');
      const fallback = defaultSelect ? Number(defaultSelect.value || 0) : 0;
      const forms = [];
      $$('#modalRoot [data-batch-id]').forEach((cb) => {
        if (!cb.checked) return;
        const t = drafts.find((x) => String(x.id) === cb.dataset.batchId);
        if (!t) return;
        const assigneeId = t.assigneeId || fallback;
        if (!assigneeId) return;
        forms.push({ id: t.id, assigneeId, dueTime: t.dueTime || null });
      });
      if (!forms.length) throw new Error('至少选择一条待办并指定负责人');
      const r = await api('/api/todo/dispatch-batch?operatorId=' + user.id, { method: 'POST', body: forms });
      toast('已确认派发 ' + r.count + ' 条，负责人已收到站内信');
      await refreshTodoView();
    }, '确认派发 ' + selectable.length + ' 条');

    const defaultSelect = $('#batchDefaultAssignee');
    const syncDefault = () => {
      if (!defaultSelect) return;
      const fallback = Number(defaultSelect.value || 0);
      $$('#modalRoot [data-batch-id]').forEach((cb) => {
        const row = cb.closest('.batch-row');
        if (!row || row.dataset.assignee) return;
        cb.disabled = !fallback;
        cb.checked = !!fallback;
        row.classList.toggle('disabled', !fallback);
      });
    };
    const syncCount = () => {
      const count = $$('#modalRoot [data-batch-id]').filter((cb) => cb.checked).length;
      const ok = $('#mOk');
      if (ok) {
        ok.textContent = '确认派发 ' + count + ' 条';
        ok.disabled = count === 0;
      }
    };
    if (defaultSelect) {
      defaultSelect.onchange = () => {
        syncDefault();
        syncCount();
      };
      $$('#modalRoot [data-batch-id]').forEach((cb) => { cb.onchange = syncCount; });
    }
    syncDefault();
    syncCount();
  }

  function openCreateTodoModal() {
    const dueVal = quickDue('tomorrow');
    modal('新建待办', `
      <div class="field"><label>待办内容</label><input id="cContent" placeholder="例如：补充登录失败提示文案"></div>
      <div class="field"><label>负责人（可先不选）</label><select id="cUser">${userOptions('')}</select></div>
      <div class="field"><label>截止时间</label><input id="cDue" type="datetime-local" value="${dueVal}"></div>
      <div class="quick-dates">
        <button type="button" class="chip" data-quick="today">今天 18:00</button>
        <button type="button" class="chip" data-quick="tomorrow">明天 18:00</button>
        <button type="button" class="chip" data-quick="friday">本周五 18:00</button>
        <button type="button" class="chip" data-quick="monday">下周一 18:00</button>
      </div>
      <label class="check-row"><input type="checkbox" id="cDispatch"> 创建后立即派发（不勾选则先存为待确认草稿）</label>
    `, async () => {
      const content = $('#cContent').value.trim();
      const assigneeId = $('#cUser').value;
      const dispatchNow = $('#cDispatch').checked;
      if (!content) throw new Error('待办内容不能为空');
      if (dispatchNow && !assigneeId) throw new Error('立即派发必须选择负责人');
      await api('/api/todo?creatorId=' + user.id, {
        method: 'POST',
        body: {
          content,
          assigneeId: assigneeId ? Number(assigneeId) : null,
          dueTime: dt($('#cDue').value),
          source: 'MANUAL',
          needReview: 0,
          dispatchNow
        }
      });
      toast(dispatchNow ? '已创建并派发，负责人已收到通知' : '已存为待确认草稿');
      await renderTodos();
    }, '创建待办');
    $$('#modalRoot [data-quick]').forEach((b) => {
      b.onclick = () => {
        const input = $('#cDue');
        if (input) input.value = quickDue(b.dataset.quick);
      };
    });
  }

  function openUserModal(userId = null) {
    const editing = !!userId;
    const u = editing ? (state.users.find((x) => Number(x.id) === Number(userId)) || {}) : {};
    const deptOptions = state.depts.map((d) =>
      `<option value="${d.id}"${Number(u.deptId) === Number(d.id) ? ' selected' : ''}>${'　'.repeat(d.level)}${esc(d.name)}</option>`).join('');
    modal(editing ? '编辑员工' : '新增员工', `
      <div class="field"><label>姓名</label><input id="uName" value="${esc(u.name || '')}" placeholder="例如：赵六"></div>
      <div class="field"><label>账号</label><input id="uAccount" value="${esc(u.account || '')}" placeholder="例如：zhaoliu"></div>
      <div class="field"><label>所属部门</label><select id="uDept">${deptOptions}</select></div>
      <div class="field"><label>角色</label><select id="uRole">
        ${['EMPLOYEE', 'MANAGER', 'ADMIN'].map((r) =>
          `<option value="${r}"${u.role === r ? ' selected' : ''}>${ROLE[r]}</option>`).join('')}
      </select></div>
      <div class="field"><label>${editing ? '重置密码（留空不修改）' : '初始密码'}</label>
        <input id="uPwd" value="${editing ? '' : '123456'}"></div>
      ${editing ? `<div class="field"><label>状态</label><select id="uStatus">
        <option value="1"${u.status === 1 ? ' selected' : ''}>在职</option>
        <option value="0"${u.status === 0 ? ' selected' : ''}>离职</option>
      </select></div>` : ''}
    `, async () => {
      const name = $('#uName').value.trim();
      const account = $('#uAccount').value.trim();
      if (!name || !account) throw new Error('姓名和账号必填');
      const body = {
        name: name,
        account: account,
        deptId: $('#uDept').value ? Number($('#uDept').value) : null,
        role: $('#uRole').value,
        status: editing ? Number($('#uStatus').value) : 1
      };
      const pwd = $('#uPwd').value.trim();
      if (pwd) body.password = pwd;
      if (editing) {
        await api('/api/user/' + userId + '?operatorId=' + user.id, { method: 'PUT', body: body });
        toast('员工信息已更新');
      } else {
        body.password = pwd || '123456';
        await api('/api/user?operatorId=' + user.id, { method: 'POST', body: body });
        toast('员工已创建');
      }
      await loadUsers();
      await renderOrg();
    }, editing ? '保存' : '创建');
  }

  function openDeptModal(deptId = null) {
    const editing = !!deptId;
    const d = editing ? (state.depts.find((x) => Number(x.id) === Number(deptId)) || {}) : {};
    const parentId = d.parentId == null ? 0 : d.parentId;
    const options = [`<option value="0"${Number(parentId) === 0 ? ' selected' : ''}>无（作为根部门）</option>`]
      .concat(state.depts
        .filter((x) => !editing || Number(x.id) !== Number(deptId))
        .map((x) => `<option value="${x.id}"${Number(parentId) === Number(x.id) ? ' selected' : ''}>${'　'.repeat(x.level)}${esc(x.name)}</option>`))
      .join('');
    modal(editing ? '编辑部门' : '新增部门', `
      <div class="field"><label>部门名称</label><input id="deptName" value="${esc(d.name || '')}" placeholder="例如：测试组"></div>
      <div class="field"><label>上级部门</label><select id="deptParent">${options}</select></div>
      <div class="field"><label>部门负责人（可选）</label><select id="deptLeader">${userOptions(d.leaderId)}</select></div>
      ${editing ? `<div class="field"><label>排序</label><input id="deptSort" type="number" value="${d.sortOrder == null ? 0 : d.sortOrder}"></div>` : ''}
    `, async () => {
      const name = $('#deptName').value.trim();
      if (!name) throw new Error('请填写部门名称');
      const leaderValue = $('#deptLeader').value;
      const body = {
        name: name,
        parentId: Number($('#deptParent').value || 0),
        leaderId: leaderValue ? Number(leaderValue) : (editing ? 0 : null)
      };
      if (editing) {
        body.sortOrder = Number($('#deptSort').value || 0);
        await api('/api/dept/' + deptId + '?operatorId=' + user.id, { method: 'PUT', body: body });
        toast('部门已更新');
      } else {
        await api('/api/dept?operatorId=' + user.id, { method: 'POST', body: body });
        toast('部门已创建');
      }
      await loadDepts();
      await renderOrg();
    }, editing ? '保存' : '创建');
  }

  /* ================= 待办中心 ================= */

  function findTodoById(id) {
    return (state.todoRecords || []).find((t) => Number(t.id) === Number(id))
      || (state.meetingTodos || []).find((t) => Number(t.id) === Number(id))
      || null;
  }

  function closeInlineEditor() {
    if (state.inlineEsc) {
      document.removeEventListener('keydown', state.inlineEsc);
      state.inlineEsc = null;
    }
    if (state.inlineOutside) {
      document.removeEventListener('pointerdown', state.inlineOutside);
      state.inlineOutside = null;
    }
    if (state.inlineEditor) {
      state.inlineEditor.remove();
      state.inlineEditor = null;
    }
  }

  /** 字段内联编辑：小浮层不改变卡片/行高，选择和日期变化后立即保存 */
  function openInlineEditor(anchor) {
    const field = anchor.dataset.field;
    const todo = findTodoById(Number(anchor.dataset.todoId));
    if (!todo || !['assignee', 'due', 'priority'].includes(field)) return;
    if (!canManageTodo(todo) || ['DONE', 'CANCELLED'].includes(todo.status)) {
      toast('已完成或已取消的待办不能修改', 'err');
      return;
    }
    closeInlineEditor();
    const pop = document.createElement('div');
    pop.className = 'inline-editor';
    // 强制 fixed，避免样式未加载时浮层参与文档流导致页面跳动
    pop.style.position = 'fixed';
    pop.style.zIndex = '130';
    let control = '';
    if (field === 'assignee') {
      control = `<select id="inlineValue">${userOptions(todo.assigneeId)}</select>`;
    } else if (field === 'due') {
      const value = todo.dueTime ? toLocalInput(todo.dueTime) : quickDue('tomorrow');
      control = `<input id="inlineValue" type="datetime-local" value="${esc(value)}">`;
    } else {
      control = `<select id="inlineValue">${priorityOptions(todo.priority)}</select>`;
    }
    pop.innerHTML = `<div class="inline-editor-head">
        <span>修改${TodoSort.FIELD_LABELS[field]}</span>
        <button type="button" class="inline-editor-close" title="关闭">×</button>
      </div>
      ${control}
      <div class="inline-editor-foot">
        <span>选择后立即保存</span>
        <button type="button" class="btn sm primary" id="inlineSave">保存</button>
      </div>`;
    document.body.appendChild(pop);

    const rect = anchor.getBoundingClientRect();
    const width = pop.offsetWidth;
    const height = pop.offsetHeight;
    let left = Math.min(Math.max(8, rect.left), window.innerWidth - width - 8);
    let top = rect.bottom + 6;
    if (top + height > window.innerHeight - 8) top = Math.max(8, rect.top - height - 6);
    pop.style.left = left + 'px';
    pop.style.top = top + 'px';
    state.inlineEditor = pop;

    const input = pop.querySelector('#inlineValue');
    if (input) {
      input.focus();
      if (input.select) input.select();
    }

    let committed = false;
    const commit = async () => {
      if (committed || !input) return;
      committed = true;
      const value = input.value;
      closeInlineEditor();
      if (!value) return;
      await saveTodoField(todo, field, value);
    };
    if (input) {
      input.addEventListener('change', commit);
      input.addEventListener('keydown', (e) => {
        if (e.key === 'Enter') {
          e.preventDefault();
          commit();
        } else if (e.key === 'Escape') {
          e.preventDefault();
          closeInlineEditor();
        }
      });
    }
    const saveBtn = pop.querySelector('#inlineSave');
    if (saveBtn) saveBtn.onclick = commit;
    const closeBtn = pop.querySelector('.inline-editor-close');
    if (closeBtn) closeBtn.onclick = closeInlineEditor;

    state.inlineEsc = (e) => {
      if (e.key === 'Escape') closeInlineEditor();
    };
    document.addEventListener('keydown', state.inlineEsc);
    state.inlineOutside = (e) => {
      if (state.inlineEditor && !state.inlineEditor.contains(e.target) && !anchor.contains(e.target)) {
        closeInlineEditor();
      }
    };
    document.addEventListener('pointerdown', state.inlineOutside);
  }

  async function saveTodoField(todo, field, value) {
    const snapshot = {
      assigneeId: todo.assigneeId,
      assigneeName: todo.assigneeName,
      dueTime: todo.dueTime,
      priority: todo.priority,
      status: todo.status
    };
    if (field === 'assignee') {
      const target = (state.users || []).find((u) => Number(u.id) === Number(value));
      todo.assigneeId = Number(value);
      todo.assigneeName = target ? target.name : '';
      if (todo.dispatchStatus === 'DISPATCHED') todo.status = 'PENDING';
    } else if (field === 'due') {
      todo.dueTime = dt(value);
    } else if (field === 'priority') {
      todo.priority = value;
    }
    if (field === 'assignee' && state.todoTab === 'mine'
        && Number(todo.assigneeId) !== Number(user.id)) {
      state.todoRecords = state.todoRecords.filter((t) => Number(t.id) !== Number(todo.id));
    }

    // 待办中心先本地重排并反馈，再提交服务端；失败时回滚
    if (state.view === 'todos') {
      await renderTodos(true);
    }

    try {
      if (field === 'assignee' && snapshot.status !== 'CANCELLED'
          && todo.dispatchStatus === 'DISPATCHED') {
        await api('/api/todo/' + todo.id + '/reassign?operatorId=' + user.id, {
          method: 'POST',
          body: { assigneeId: todo.assigneeId, dueTime: todo.dueTime || null }
        });
      } else {
        await api('/api/todo/' + todo.id + '?operatorId=' + user.id, {
          method: 'PUT',
          body: {
            meetingId: todo.meetingId,
            minutesId: todo.minutesId,
            assigneeId: todo.assigneeId,
            content: todo.content,
            detail: todo.detail,
            dueTime: todo.dueTime,
            priority: todo.priority,
            source: todo.source
          }
        });
      }
      toast('已更新' + TodoSort.FIELD_LABELS[field]);
      if (state.view === 'detail' && state.meeting) {
        await openMeeting(state.meeting.id);
      }
    } catch (e) {
      Object.assign(todo, snapshot);
      toast(friendlyError(e), 'err');
      if (state.view === 'todos') {
        await renderTodos();
      } else if (state.view === 'detail' && state.meeting) {
        await openMeeting(state.meeting.id);
      }
    }
  }

  /** 分页拉取全部待办，排序基于完整数据而不是当前可见页 */
  async function fetchAllTodos(params) {
    const all = [];
    let page = 1;
    const size = 100;
    while (page <= 50) {
      const data = await api('/api/todo/page?page=' + page + '&size=' + size + params);
      const rows = data.records || [];
      all.push(...rows);
      const total = Number(data.total || 0);
      if (!rows.length || all.length >= total) break;
      page++;
    }
    return all;
  }

  async function renderTodos(reuse = false) {
    state.view = 'todos';
    location.hash = '#todos';
    $$('.nav-item').forEach((b) => b.classList.toggle('active', b.dataset.view === 'todos'));

    if (!state.todoTab) state.todoTab = 'mine';
    if (state.todoTab === 'all' && !isManagerUser()) state.todoTab = 'mine';
    const cacheKey = user.id + ':' + state.todoTab;

    let summary;
    let records;
    let createdTotal;
    if (reuse && state.todoCacheKey === cacheKey) {
      summary = state.todoSummary;
      records = state.todoRecords;
      createdTotal = state.todoCreatedTotal;
    } else {
      summary = await api('/api/todo/summary?userId=' + user.id);
      let params = '&viewerId=' + user.id;
      if (state.todoTab === 'draft') {
        params += '&creatorId=' + user.id;
      } else if (state.todoTab === 'mine') {
        params += '&assigneeId=' + user.id + '&dispatchStatus=DISPATCHED';
      }
      const all = await fetchAllTodos(params);
      const createdPage = await api('/api/todo/page?page=1&size=1&creatorId=' + user.id + '&viewerId=' + user.id)
        .catch(() => ({ total: 0 }));
      createdTotal = Number(createdPage.total || 0);
      records = state.todoTab === 'mine'
        ? all.filter((t) => !['DONE', 'CANCELLED'].includes(t.status))
        : all;
      state.todoSummary = summary;
      state.todoRecords = records;
      state.todoCreatedTotal = createdTotal;
      state.todoCacheKey = cacheKey;
    }

    const tabs = [
      {
        key: 'mine', label: '待我处理',
        count: (summary.pending || 0) + (summary.doing || 0) + (summary.overdue || 0)
      },
      { key: 'draft', label: '我发起的', count: createdTotal },
      { key: 'all', label: '全部', count: summary.total || 0, managerOnly: true }
    ];
    const tabsHtml = tabs
      .filter((t) => !t.managerOnly || isManagerUser())
      .map((t) => `<button class="tab${state.todoTab === t.key ? ' active' : ''}" data-act="todo-tab" data-tab="${t.key}">${t.label}<span class="tab-count">${t.count}</span></button>`)
      .join('');

    const emptyText = {
      mine: '你没有待处理的任务。',
      draft: '你还没有发起过待办。',
      all: '还没有待办。'
    }[state.todoTab] || '当前页签没有待办。';

    // 会议文件夹
    const folderMap = new Map();
    records.forEach((t) => {
      if (!t.meetingId) return;
      const key = String(t.meetingId);
      const item = folderMap.get(key) || { id: t.meetingId, title: t.meetingTitle || '未命名会议', count: 0 };
      item.count += 1;
      folderMap.set(key, item);
    });
    const foldersHtml = Array.from(folderMap.values()).map((f) => `
      <button class="folder-item${state.todoMeeting === Number(f.id) ? ' active' : ''}" data-act="todo-folder" data-meeting="${f.id}">
        <span>${esc(f.title)}</span><em>${f.count}</em>
      </button>`).join('');

    // 便签
    const noteDueMeta = (t) => {
      if (!t.dueTime) return { text: '未设截止', cls: 'none', title: '未设置截止时间' };
      const raw = String(t.dueTime).replace('T', ' ');
      const d = new Date(raw.replace(/-/g, '/'));
      if (Number.isNaN(d.getTime())) return { text: raw.slice(0, 16), cls: '', title: raw };
      const now = new Date();
      const pad = (n) => String(n).padStart(2, '0');
      const time = `${pad(d.getHours())}:${pad(d.getMinutes())}`;
      const sameDay = d.toDateString() === now.toDateString();
      const tomorrow = new Date(now);
      tomorrow.setDate(now.getDate() + 1);
      const isTomorrow = d.toDateString() === tomorrow.toDateString();
      const overdue = d < now && !['DONE', 'CANCELLED'].includes(t.status);
      const text = sameDay ? `今天 ${time}` : (isTomorrow ? `明天 ${time}` : `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${time}`);
      return { text, cls: overdue ? 'overdue' : (sameDay ? 'today' : ''), title: raw };
    };

    const sortedRecords = TodoSort.sortTodos(records, state.todoSort);
    let prevGroup = null;
    sortedRecords.forEach((t, index) => {
      const group = TodoSort.groupKey(t, state.todoSort.field);
      t._groupStart = index === 0 || group !== prevGroup;
      prevGroup = group;
    });

    const inlineField = todoInlineField;
    const meetingLinkHtml = (t, cls = 'note-meeting') => t.meetingId
      ? `<button type="button" class="inline-field ${cls}" data-act="open-meeting" data-id="${t.meetingId}"
          title="打开所属会议">${esc(t.meetingTitle || '未命名会议')}</button>`
      : `<span class="${cls}">未关联会议</span>`;

    const noteHtml = sortedRecords.map((t) => {
      const draggable = t.dispatchStatus === 'DRAFT' && canConfirmDraft(t);
      const tone = t.status === 'DONE' ? 'tone-green'
        : (t.status === 'OVERDUE' ? 'tone-rose'
          : (t.source === 'AI' ? 'tone-blue' : 'tone-yellow'));
      const due = noteDueMeta(t);
      const statusInfo = todoDisplay(t);
      const ownerName = t.assigneeName || '';
      const priorityLabel = t.priority === 'HIGH' ? '高优先级' : (t.priority === 'LOW' ? '低' : '普通');
      const priorityClass = 'note-chip note-priority' + (t.priority === 'HIGH' ? ' chip-high' : '');
      return `<article class="stick-note ${tone}${t.status === 'DONE' ? ' is-done' : ''}${draggable ? ' can-drag' : ''}${t._groupStart ? ' group-start' : ''}"
        data-note-id="${t.id}" data-meeting-id="${t.meetingId || ''}" data-can-drag="${draggable}"
        data-search="${esc((t.content + ' ' + (t.meetingTitle || '') + ' ' + (t.assigneeName || '')).toLowerCase())}"
        tabindex="0"
        aria-label="${esc(t.content)}，负责人 ${esc(ownerName || '待指派')}，截止 ${esc(due.text)}"
        title="${draggable ? '拖到右侧同事完成派发' : ''}">
        <span class="note-tape" aria-hidden="true"></span>
        <div class="note-head">
          ${inlineField(t, 'assignee', `<span class="owner-ava">${esc(ownerName ? ownerName.slice(0, 1) : '?')}</span>
            <span class="owner-text"><b>${ownerName ? esc(ownerName) : '待指派'}</b><small>负责人</small></span>`,
            'note-owner' + (ownerName ? '' : ' is-unassigned'))}
          ${inlineField(t, 'due', `<span class="due-label">截止</span><b>${esc(due.text)}</b>`,
            'note-due ' + due.cls)}
        </div>
        <h4 class="note-title">${esc(t.content)}</h4>
        ${t.sourceQuote ? `<div class="note-evidence" title="${esc(t.sourceQuote)}">依据：${esc(t.sourceQuote.slice(0, 60))}</div>` : ''}
        <div class="note-meta-row">
          ${inlineField(t, 'priority', priorityLabel, priorityClass)}
          <span class="note-chip">${t.source === 'AI' ? '助理整理' : '手写'}</span>
          ${t.confidence !== null && t.confidence !== undefined ? `<span class="note-chip${Number(t.confidence) < 0.6 ? ' chip-high' : ''}">置信度 ${t.confidence}</span>` : ''}
          <span class="note-status ${statusInfo[1]}">${esc(statusInfo[0])}</span>
        </div>
        <div class="note-foot">
          ${meetingLinkHtml(t)}
          <div class="note-actions">${todoActions(t)}</div>
        </div>
      </article>`;
    }).join('');

    // 人员卡槽
    const people = (state.users || []).filter((u) => u.status !== 0);
    const peopleHtml = people.map((u) => {
      const count = records.filter((t) => Number(t.assigneeId) === Number(u.id) && t.status !== 'DONE').length;
      return `<div class="person-slot" data-person-id="${u.id}" tabindex="0" role="button"
        aria-label="派发给 ${esc(u.name)}">
        <span class="person-ava">${esc((u.name || '?').slice(0, 1))}</span>
        <span class="person-info"><b>${esc(u.name)}</b><small>${esc(u.deptName || '—')} · ${count} 张</small></span>
        <span class="person-drop">放下</span>
      </div>`;
    }).join('');

    // 列表视图：DRAFT 行渲染为行内审核队列
    const rows = sortedRecords.map((t) => {
      const isQueue = confirmableDraft(t);
      const checked = state.queueSelected.has(Number(t.id));
      const lowConf = t.confidence !== null && t.confidence !== undefined && Number(t.confidence) < 0.6;
      const contentCell = isQueue ? `
        <div class="queue-content">
          <input type="checkbox" class="queue-check" data-act="queue-check" data-id="${t.id}" ${checked ? 'checked' : ''} aria-label="选择这条待办">
          <div>
            <div class="content">${esc(t.content)}</div>
            ${t.sourceQuote ? `<div class="queue-evidence" title="${esc(t.sourceQuote)}">依据：${esc(t.sourceQuote.slice(0, 80))}</div>` : ''}
            ${t.confidence !== null && t.confidence !== undefined ? `<span class="queue-confidence${lowConf ? ' low' : ''}">置信度 ${t.confidence}</span>` : ''}
            ${t.meetingId ? `<div class="sub">${meetingLinkHtml(t, 'inline-meeting')}</div>` : ''}
          </div>
        </div>` : `
        <div class="content">${esc(t.content)}</div>
        ${t.meetingId ? `<div class="sub">${meetingLinkHtml(t, 'inline-meeting')}</div>` : ''}`;
      const actionsCell = isQueue ? `
        <button class="btn sm primary" data-act="queue-dispatch" data-id="${t.id}" ${t.assigneeId ? '' : 'disabled title="先指派负责人"'}>派发</button>
        <button type="button" class="btn sm ghost row-more-trigger" data-act="todo-more" data-todo-id="${t.id}"
          data-more="${esc(JSON.stringify([{ act: 'todo-status', label: '忽略', status: 'CANCELLED' }]))}">更多</button>`
        : todoActions(t);
      return `
      <tr class="${t._groupStart ? 'group-start' : ''}${isQueue ? ' queue-row' : ''}" data-todo-id="${t.id}" data-meeting-id="${t.meetingId || ''}">
        <td>${contentCell}</td>
        <td>${inlineField(t, 'assignee', t.assigneeName ? esc(t.assigneeName) : '<span class="queue-unassigned">待指派</span>')}</td>
        <td>${inlineField(t, 'due', fmt(t.dueTime))}</td>
        <td>${inlineField(t, 'priority', priorityText(t.priority))}</td>
        <td>${t.source === 'AI' ? '<span class="pill purple">助理</span>' : '<span class="pill gray">手动</span>'}</td>
        <td>${todoStatusPill(t)}</td>
        <td>${actionsCell}</td>
      </tr>`;
    }).join('');

    const boardHtml = `
      <div class="todo-board">
        <aside class="board-folders">
          <h4>会议文件夹</h4>
          <button class="folder-item${!state.todoMeeting ? ' active' : ''}" data-act="todo-folder" data-meeting="0">
            <span>全部会议</span><em>${records.length}</em>
          </button>
          ${foldersHtml || '<div class="folder-empty">暂无可归属的会议</div>'}
        </aside>
        <div class="board-main">
          <div class="board-hint">拖一张便签到右侧同事，确认负责人与截止时间后完成派发；也可点击便签后点人员。</div>
          <div class="notes-grid" id="notesGrid">${noteHtml || `<div class="empty">${emptyText}</div>`}</div>
        </div>
        <aside class="board-people">
          <h4>拖到这里派发</h4>
          ${peopleHtml}
          <div class="board-note">只有“我发起的”草稿可以拖拽；其他便签只读。键盘：J/K 选择，D 派发。</div>
        </aside>
      </div>`;

    const sortHeader = (field, label) => {
      const active = state.todoSort.field === field;
      const mark = active ? (state.todoSort.dir === 'asc' ? '↑' : '↓') : '↕';
      return `<button type="button" class="th-sort${active ? ' active' : ''}" data-act="todo-sort"
        data-field="${field}">${label}<span>${mark}</span></button>`;
    };

    const queueDrafts = sortedRecords.filter(confirmableDraft);
    const batchBarHtml = (state.todoView === 'list' && queueDrafts.length)
      ? `<div class="batch-bar" id="queueBatchBar">${queueBarInner()}</div>` : '';
    const listHtml = `${batchBarHtml}<div class="card table-card ledger">
      ${rows ? `<table><thead><tr><th>内容</th><th>${sortHeader('assignee', '负责人')}</th><th>${sortHeader('due', '截止日期')}</th><th>${sortHeader('priority', '重要度')}</th><th>${sortHeader('source', '来源')}</th><th>状态</th><th>操作</th></tr></thead><tbody>${rows}</tbody></table>`
        : `<div class="empty">${emptyText}</div>`}
    </div>`;

    const sortOptions = TodoSort.FIELDS.map((field) =>
      `<option value="${field}"${state.todoSort.field === field ? ' selected' : ''}>${TodoSort.FIELD_LABELS[field]}</option>`).join('');
    const sortDirText = state.todoSort.dir === 'asc' ? '升序 ↑' : '降序 ↓';

    $('#view').innerHTML = `
      <div class="page">
        ${pageHead('待办中心', '草稿行内审核派发；便签视图可拖拽到同事完成派发', '<button class="btn primary" data-act="create-todo">+ 新建待办</button>')}
        <div class="todo-toolbar">
          <div class="tabs">${tabsHtml}</div>
          <div class="todo-tools">
            <div class="todo-sort" title="排序作用于当前页签的全部待办">
              <span class="sort-label">排序</span>
              <select id="todoSortField" class="sort-select">${sortOptions}</select>
              <button type="button" class="btn sm" data-act="todo-sort-dir" data-dir="${state.todoSort.dir}">${sortDirText}</button>
            </div>
            <input id="todoSearch" class="search-input" placeholder="搜索内容、会议或负责人" value="${esc(state.todoKeyword)}">
            <div class="view-toggle">
              <button class="${state.todoView === 'board' ? 'on' : ''}" data-act="todo-view" data-view="board">便签</button>
              <button class="${state.todoView === 'list' ? 'on' : ''}" data-act="todo-view" data-view="list">列表</button>
            </div>
          </div>
        </div>
        ${state.todoView === 'board' ? boardHtml : listHtml}
      </div>`;

    bindTodoBoard();
    const sortFieldSelect = $('#todoSortField');
    if (sortFieldSelect) {
      sortFieldSelect.onchange = () => {
        state.todoSort.field = sortFieldSelect.value;
        localStorage.setItem('todoSortField', state.todoSort.field);
        renderTodos(true);
      };
    }
    const search = $('#todoSearch');
    if (search) {
      let timer = null;
      search.addEventListener('input', () => {
        clearTimeout(timer);
        timer = setTimeout(() => {
          state.todoKeyword = search.value.trim();
          applyTodoFilter();
        }, 200);
      });
    }
    // 从会议详情带过来的会议筛选要立刻生效，而不是等用户再点一次文件夹
    applyTodoFilter();
  }

  /* ---------- 便签墙交互 ---------- */

  function applyTodoFilter() {
    const key = (state.todoKeyword || '').toLowerCase();
    $$('#notesGrid .stick-note').forEach((note) => {
      const hitKey = !key || (note.dataset.search || '').includes(key);
      const hitMeeting = !state.todoMeeting || Number(note.dataset.meetingId) === Number(state.todoMeeting);
      note.classList.toggle('hidden', !(hitKey && hitMeeting));
    });
    const grid = $('#notesGrid');
    if (grid && !grid.querySelector('.stick-note:not(.hidden)')) {
      if (!grid.querySelector('.empty')) {
        const tip = document.createElement('div');
        tip.className = 'empty';
        tip.textContent = '没有匹配的便签，换个关键词或文件夹。';
        grid.appendChild(tip);
      }
    } else {
      const tip = grid && grid.querySelector('.empty');
      if (tip) tip.remove();
    }
    // 列表视图同样保留会议/关键词筛选，避免从会议详情跳过来只过滤了便签
    $$('#view .ledger tbody tr').forEach((row) => {
      const hitKey = !key || (row.textContent || '').toLowerCase().includes(key);
      const hitMeeting = !state.todoMeeting || Number(row.dataset.meetingId) === Number(state.todoMeeting);
      row.classList.toggle('hidden', !(hitKey && hitMeeting));
    });
  }

  function selectTodoNote(note) {
    $$('#notesGrid .stick-note.selected').forEach((n) => n.classList.remove('selected'));
    if (!note) { state.selectedTodoId = null; return; }
    note.classList.add('selected');
    state.selectedTodoId = Number(note.dataset.noteId);
  }

  function bindTodoBoard() {
    if (state.todoKeyHandler) {
      document.removeEventListener('keydown', state.todoKeyHandler);
      state.todoKeyHandler = null;
    }
    const board = $('#view .todo-board');
    if (!board) return;
    const grid = $('#notesGrid');
    if (!grid) return;

    grid.addEventListener('pointerdown', (e) => {
      if (e.pointerType === 'touch' || e.button !== 0) return;
      const note = e.target.closest('.stick-note');
      if (!note || note.dataset.canDrag !== 'true' || e.target.closest('button')) return;

      const rect = note.getBoundingClientRect();
      const offsetX = e.clientX - rect.left;
      const offsetY = e.clientY - rect.top;
      let active = false;
      let ghost = null;
      let hitSlot = null;

      const move = (ev) => {
        if (!active) {
          if (Math.hypot(ev.clientX - e.clientX, ev.clientY - e.clientY) < 6) return;
          active = true;
          note.classList.add('dragging');
          selectTodoNote(note);
          ghost = note.cloneNode(true);
          ghost.classList.add('drag-ghost');
          ghost.classList.remove('selected', 'dragging');
          ghost.style.width = rect.width + 'px';
          ghost.style.height = rect.height + 'px';
          document.body.appendChild(ghost);
          document.body.classList.add('note-dragging');
        }
        ev.preventDefault();
        ghost.style.left = (ev.clientX - offsetX) + 'px';
        ghost.style.top = (ev.clientY - offsetY) + 'px';
        const el = document.elementFromPoint(ev.clientX, ev.clientY);
        const slot = el && el.closest('.person-slot');
        if (slot !== hitSlot) {
          $$('.person-slot.drop-over').forEach((s) => s.classList.remove('drop-over'));
          hitSlot = slot;
          if (slot) slot.classList.add('drop-over');
        }
      };

      const finish = () => {
        window.removeEventListener('pointermove', move);
        window.removeEventListener('pointerup', finish);
        window.removeEventListener('pointercancel', finish);
        document.body.classList.remove('note-dragging');
        note.classList.remove('dragging');
        if (ghost) ghost.remove();
        $$('.person-slot.drop-over').forEach((s) => s.classList.remove('drop-over'));
        if (active && hitSlot) {
          state.suppressNoteClick = true;
          setTimeout(() => { state.suppressNoteClick = false; }, 0);
          openDispatchModal(Number(note.dataset.noteId), Number(hitSlot.dataset.personId));
        }
        active = false;
        hitSlot = null;
      };

      window.addEventListener('pointermove', move);
      window.addEventListener('pointerup', finish);
      window.addEventListener('pointercancel', finish);
    });
    grid.addEventListener('click', (e) => {
      if (state.suppressNoteClick) return;
      if (e.target.closest('button')) return;
      selectTodoNote(e.target.closest('.stick-note'));
    });

    $$('.person-slot').forEach((slot) => {
      slot.addEventListener('click', () => {
        if (!state.selectedTodoId) { toast('先点一张便签，再点同事'); return; }
        const note = $(`#notesGrid .stick-note[data-note-id="${state.selectedTodoId}"]`);
        if (note && note.dataset.canDrag !== 'true') {
          toast('只有待确认的草稿可以派发');
          return;
        }
        openDispatchModal(state.selectedTodoId, Number(slot.dataset.personId));
      });
      slot.addEventListener('keydown', (e) => {
        if (e.key !== 'Enter' && e.key !== ' ') return;
        e.preventDefault();
        slot.click();
      });
    });

    state.todoKeyHandler = (e) => {
      if (state.view !== 'todos') return;
      const tag = (e.target.tagName || '').toLowerCase();
      if (tag === 'input' || tag === 'textarea' || tag === 'select') return;
      if (e.key === '/') {
        e.preventDefault();
        const input = $('#todoSearch');
        if (input) input.focus();
        return;
      }
      if (['1', '2', '3'].includes(e.key)) {
        const tab = ['mine', 'draft', 'all'][Number(e.key) - 1];
        const btn = $(`#view .tab[data-tab="${tab}"]`);
        if (btn) btn.click();
        return;
      }
      const notes = $$('#notesGrid .stick-note:not(.hidden)');
      if (!notes.length) return;
      const current = notes.findIndex((n) => Number(n.dataset.noteId) === state.selectedTodoId);
      if (e.key === 'j' || e.key === 'k') {
        e.preventDefault();
        const next = e.key === 'j'
          ? Math.min(notes.length - 1, current + 1)
          : Math.max(0, current < 0 ? 0 : current - 1);
        selectTodoNote(notes[next]);
        notes[next].scrollIntoView({ block: 'nearest' });
        return;
      }
      if (!state.selectedTodoId) return;
      if (e.key === 'd' || e.key === 'D') {
        e.preventDefault();
        const note = notes[current];
        if (!note || note.dataset.canDrag !== 'true') {
          toast('只有待确认的草稿可以派发');
          return;
        }
        openDispatchModal(state.selectedTodoId);
      } else if (e.key === 'Enter') {
        e.preventDefault();
        const note = notes[current];
        const meetingId = note && note.dataset.meetingId;
        if (meetingId) openMeeting(Number(meetingId));
      } else if (e.key === 'Escape') {
        selectTodoNote(null);
      }
    };
    document.addEventListener('keydown', state.todoKeyHandler);
  }

  /** 派发成功后增量更新；失败或不在便签墙时回退整页刷新 */
  async function afterTodoDispatched(todoId) {
    if (state.view !== 'todos' || state.todoView !== 'board') {
      await refreshTodoView();
      return;
    }
    const note = $(`#notesGrid .stick-note[data-note-id="${todoId}"]`);
    if (!note) { await refreshTodoView(); return; }
    const cached = (state.todoRecords || []).find((t) => Number(t.id) === Number(todoId));
    if (cached) {
      if (state.todoTab === 'draft') {
        state.todoRecords = state.todoRecords.filter((t) => Number(t.id) !== Number(todoId));
      } else {
        cached.dispatchStatus = 'DISPATCHED';
        cached.status = 'PENDING';
      }
    }
    note.classList.add('leaving');
    setTimeout(() => note.remove(), 160);
    try {
      const summary = await api('/api/todo/summary?userId=' + user.id);
      state.todoSummary = summary;
      const counts = {
        mine: (summary.pending || 0) + (summary.doing || 0) + (summary.overdue || 0),
        draft: summary.draftMine || 0,
        all: summary.total || 0
      };
      Object.keys(counts).forEach((k) => {
        const el = $(`#view .tab[data-tab="${k}"] .tab-count`);
        if (el) el.textContent = counts[k];
      });
    } catch (e) {
      /* 静默校准失败不影响主流程 */
    }
  }

  /* ---------- 行内审核队列 ---------- */
  function confirmableDraft(t) {
    return t.dispatchStatus === 'DRAFT' && t.status !== 'CANCELLED' && canConfirmDraft(t);
  }

  function queueBarInner() {
    const drafts = (state.todoRecords || []).filter(confirmableDraft);
    const sel = drafts.filter((t) => state.queueSelected.has(Number(t.id)));
    const unassigned = sel.filter((t) => !t.assigneeId).length;
    const allChecked = drafts.length > 0 && sel.length === drafts.length;
    return `
      <label class="check-row" style="padding:0"><input type="checkbox" class="queue-check" data-act="queue-select-all" ${allChecked ? 'checked' : ''}> 全选</label>
      <span class="batch-count">已选 ${sel.length} 条</span>
      ${unassigned ? `<span class="batch-hint">${unassigned} 条待指派，先指派或取消勾选</span>` : ''}
      <span class="spacer"></span>
      <button class="btn sm ghost" data-act="queue-clear" ${sel.length ? '' : 'disabled'}>清除选择</button>
      <button class="btn sm primary" data-act="queue-batch" ${sel.length && !unassigned ? '' : 'disabled'}>派发已选 ${sel.length} 条</button>`;
  }

  function updateQueueBar() {
    const bar = $('#queueBatchBar');
    if (bar) bar.innerHTML = queueBarInner();
  }

  async function refreshQueueView() {
    const y = window.scrollY;
    state.todoCacheKey = null;
    await renderTodos();
    window.scrollTo(0, y);
  }

  /* ================= 组织架构 ================= */

  async function renderOrg() {
    state.view = 'org';
    location.hash = '#org';
    $$('.nav-item').forEach((b) => b.classList.toggle('active', b.dataset.view === 'org'));
    const tree = await api('/api/dept/tree');
    const data = await api('/api/user/page?page=1&size=200' + (state.filterDept ? '&deptId=' + state.filterDept : ''));
    state.orgUsers = data.records || [];
    const canAdmin = user.role === 'ADMIN';

    const rows = (data.records || []).map((u) => `
      <tr>
        <td><div class="title">${esc(u.name)}</div><div class="sub">${esc(u.account)}</div></td>
        <td>${esc(u.deptName || '—')}</td>
        <td>${ROLE[u.role] || esc(u.role)}</td>
        <td>${u.status === 1 ? '<span class="pill green">在职</span>' : '<span class="pill gray">离职</span>'}</td>
        <td>${canAdmin ? `<button class="btn sm ghost" data-act="edit-user" data-id="${u.id}">编辑</button>` : '<span class="muted">—</span>'}</td>
      </tr>`).join('');

    $('#view').innerHTML = `
      <div class="page">
        ${pageHead('人员名录', '部门与员工；助理识别人名的白名单', canAdmin ? `
          <button class="btn" data-act="add-dept">+ 新增部门</button>
          <button class="btn primary" data-act="add-user">+ 新增员工</button>` : '')}
        <div class="grid-2 org-grid">
          <div class="card">
            <div class="card-head"><h3>部门索引</h3><button class="btn sm ghost" data-act="filter-dept" data-dept="0">查看全部</button></div>
            <ul class="dept-tree">${deptNodes(tree, canAdmin)}</ul>
          </div>
          <div class="card table-card">
            <div class="card-head" style="padding:12px 14px 0"><h3>员工 ${state.filterDept ? '（已按部门筛选）' : ''}</h3></div>
            ${rows ? `<table><thead><tr><th>员工</th><th>部门</th><th>角色</th><th>状态</th><th>操作</th></tr></thead><tbody>${rows}</tbody></table>`
              : '<div class="empty">该部门暂无员工</div>'}
          </div>
        </div>
      </div>`;
  }

  function deptNodes(nodes, canAdmin = false) {
    return (nodes || []).map((n) => `
      <li class="${state.filterDept === n.id ? 'active' : ''}" data-act="filter-dept" data-dept="${n.id}">
        <span class="dept-name">${esc(n.name)}${n.leaderName ? `<em>${esc(n.leaderName)}</em>` : ''}</span>
        ${canAdmin ? `<span class="dept-ops">
          <button class="btn sm ghost" data-act="edit-dept" data-id="${n.id}">编辑</button>
          <button class="btn sm danger" data-act="delete-dept" data-id="${n.id}">删除</button>
        </span>` : ''}
      </li>
      ${(n.children && n.children.length) ? '<div class="children">' + deptNodes(n.children, canAdmin) + '</div>' : ''}
    `).join('');
  }

  /* ================= 消息中心 ================= */

  async function renderNotify() {
    state.view = 'notify';
    location.hash = '#notify';
    $$('.nav-item').forEach((b) => b.classList.toggle('active', b.dataset.view === 'notify'));
    const list = await api('/api/notify/list?userId=' + user.id + '&limit=50');
    const cards = (list || []).map((n) => `
      <div class="notice clickable ${n.readFlag === 0 ? 'unread' : ''}"
        data-act="open-notify" data-id="${n.id}" data-read="${n.readFlag === 0 ? '1' : '0'}"
        data-biz-type="${esc(n.bizType || '')}" data-biz-id="${n.bizId || ''}"
        role="button" tabindex="0" title="点击查看关联记录">
        <div class="icon">${n.type === 'TODO_OVERDUE' ? '!' : n.type === 'MINUTES_PUBLISHED' ? 'M' : 'T'}</div>
        <div class="body">
          <h4>${esc(n.title)}</h4>
          <p>${esc(n.content || '')}</p>
        </div>
        <div class="time">
          ${fmt(n.createdAt)}<br>
          ${n.readFlag === 0 ? `<button class="btn sm ghost" data-act="mark-read" data-id="${n.id}">标为已读</button>` : '<span class="muted">已读</span>'}
        </div>
      </div>`).join('');

    $('#view').innerHTML = `
      <div class="page">
        ${pageHead('消息中心', '派发、逾期、纪要发布都会发站内信', '<button class="btn" data-act="read-all">全部标为已读</button>')}
        <div class="notice-list">${cards || '<div class="empty">暂无消息</div>'}</div>
      </div>`;

    // 通知卡是 role=button，补齐键盘 Enter/Space 打开，避免只能鼠标点击
    $$('#view .notice[data-act="open-notify"]').forEach((el) => {
      el.addEventListener('keydown', (e) => {
        if (e.target !== el) return;
        if (e.key !== 'Enter' && e.key !== ' ') return;
        e.preventDefault();
        handleViewAction(el);
      });
    });
  }

  async function refreshUnread() {
    try {
      const data = await api('/api/notify/unread-count?userId=' + user.id);
      const dot = $('#navDot');
      if (dot) dot.classList.toggle('show', (data.count || 0) > 0);
    } catch (e) {
      /* 忽略轮询失败 */
    }
  }

  /* ================= 事件分发 ================= */

  /** 把后端错误翻译成“原因 + 下一步” */
  function friendlyError(err) {
    const msg = err && err.message ? err.message : '操作失败';
    if (msg.includes('已有生成任务')) return '已有任务进行中，正在为你恢复进度';
    if (msg.includes('请先上传录音')) return '请先上传录音或文字稿，或改为手动写纪要';
    if (msg.includes('请先结束会议')) return '请先结束会议，再发布纪要';
    if (msg.includes('会议已取消')) return '会议已取消，不能再发布纪要';
    if (msg.includes('只有')) return msg + '；可联系会议组织者或管理员处理';
    return msg;
  }

  const WRITE_ACTS = new Set([
    'meeting-status', 'publish-minutes', 'gen-ai', 'dispatch-todo', 'todo-status', 'scan-overdue',
    'parse-file', 'delete-file', 'batch-delete-files', 'queue-dispatch', 'queue-batch', 'batch-confirm'
  ]);

  async function onViewClick(e) {
    const el = e.target.closest('[data-act]');
    if (!el) return;
    await handleViewAction(el);
  }

  async function handleViewAction(el) {
    const act = el.dataset.act;
    const id = Number(el.dataset.id || 0);
    const btn = el.tagName === 'BUTTON' ? el : null;
    if (btn && WRITE_ACTS.has(act)) btn.disabled = true;
    try {
      switch (act) {
        case 'open-meeting':
          await openMeeting(id);
          break;
        case 'back-meetings':
          await renderMeetings();
          break;
        case 'meeting-filter':
          state.meetingFilter.status = el.dataset.status || '';
          await renderMeetings();
          break;
        case 'new-meeting':
          openMeetingModal();
          break;
        case 'edit-meeting':
          openMeetingModal(state.meeting);
          break;
        case 'meeting-status': {
          const target = el.dataset.status;
          const run = async () => {
            if ((target === 'CANCELLED' || target === 'FINISHED') && state.recording
                && Number(state.recording.meetingId) === Number(id)) {
              await stopRecording(target === 'FINISHED');
            }
            await api('/api/meeting/' + id + '/status?status=' + target + '&operatorId=' + user.id, { method: 'POST' });
            toast(target === 'CANCELLED' ? '会议已取消' : '会议状态已更新');
            await openMeeting(id);
            if (target === 'ONGOING') {
              modal('会议已开始', '是否同时录制本次会议？录音会保存到本机部署的服务端，结束后可一键整理。',
                async () => startRecording(id), '开始录音');
            }
          };
          if (target === 'CANCELLED') {
            confirmDanger('取消会议', '取消后会议不再推进，已生成的纪要仍会保留。确认取消？', run, '确认取消');
          } else if (target === 'FINISHED') {
            confirmDanger('结束会议', '结束时间将自动记录且不可修改；已有纪要草稿会直接进入待确认。确认结束？', run, '确认结束');
          } else {
            await run();
          }
          break;
        }
        case 'upload-files': {
          const fileInput = $('#fileInputMulti');
          if (fileInput) fileInput.click();
          break;
        }
        case 'record-start':
          await startRecording(id);
          break;
        case 'record-stop':
          if (!state.recording) break;
          confirmDanger('停止录音', '停止后会保存这段录音并上传，确认停止？',
            async () => { await stopRecording(true); }, '停止并保存');
          break;
        case 'file-filter':
          state.fileFilter.category = el.dataset.category || '';
          await openMeeting(state.meeting.id);
          break;
        case 'parse-file':
          await doParseFile(id, false);
          break;
        case 'batch-parse-files':
          await openBatchParseModal();
          break;
        case 'preview-file':
          await previewFile(id);
          break;
        case 'edit-file-tags':
          await openFileTagsModal(id);
          break;
        case 'delete-file':
          confirmDanger('删除文件', '文件会从磁盘和列表中删除，且不可恢复。确认删除？', async () => {
            await api('/api/file/' + id + '?operatorId=' + user.id, { method: 'DELETE' });
            toast('文件已删除');
            await openMeeting(state.meeting.id);
          }, '确认删除');
          break;
        case 'batch-delete-files': {
          const ids = $$('#fileCard input[data-file-id]:checked').map((x) => Number(x.dataset.fileId));
          if (!ids.length) {
            toast('请先勾选要删除的文件');
            break;
          }
          confirmDanger('批量删除文件', `将删除 ${ids.length} 个文件，且不可恢复。确认删除？`, async () => {
            const r = await api('/api/file/batch-delete?operatorId=' + user.id, { method: 'POST', body: ids });
            toast('已删除 ' + r.count + ' 个文件');
            await openMeeting(state.meeting.id);
          }, '确认删除');
          break;
        }
        case 'gen-ai':
          await startAi(id);
          break;
        case 'publish-minutes': {
          const conflictCount = state.minutes ? parseList(state.minutes.conflicts).length : 0;
          const publishMsg = '发布后会通知参会人，且该版本只读；如需调整只能新建版本。'
            + (conflictCount ? `当前还有 ${conflictCount} 条冲突待确认，建议先核对。` : '')
            + '确认发布？';
          confirmDanger('发布纪要', publishMsg, async () => {
            await api('/api/minutes/' + id + '/publish?userId=' + user.id, { method: 'POST' });
            toast('纪要已发布，参会人已收到通知');
            // 发布成功即把组织者带到待办确认区，避免还要自己往下找
            await openMeeting(state.meeting.id, { type: 'todos' });
          }, '确认发布');
          break;
        }
        case 'edit-minutes':
          openMinutesModal('edit');
          break;
        case 'export-minutes': {
          const format = el.dataset.format || 'docx';
          try {
            await downloadFile('/api/minutes/' + id + '/export?format=' + format, '会议纪要.' + format);
          } catch (e) {
            toast(e.message, 'error');
          }
          break;
        }
        case 'manual-minutes':
        case 'new-minutes-version':
          openMinutesModal('new');
          break;
        case 'view-minutes':
          await openMinutesView(id);
          break;
        case 'dispatch-todo':
          await openDispatchModal(id);
          break;
        case 'reassign-todo':
          await openReassignModal(id);
          break;
        case 'queue-dispatch': {
          const t = (state.todoRecords || []).find((x) => Number(x.id) === Number(id));
          if (!t || !t.assigneeId) { toast('请先指派负责人', 'err'); break; }
          await api('/api/todo/' + id + '/dispatch?operatorId=' + user.id, {
            method: 'POST', body: { assigneeId: Number(t.assigneeId), dueTime: t.dueTime || null }
          });
          toast('已派发并通知：' + (t.assigneeName || ''));
          state.queueSelected.delete(Number(id));
          await refreshQueueView();
          break;
        }
        case 'queue-batch': {
          const forms = [];
          state.queueSelected.forEach((tid) => {
            const t = (state.todoRecords || []).find((x) => Number(x.id) === Number(tid));
            if (t && t.assigneeId && confirmableDraft(t)) {
              forms.push({ id: t.id, assigneeId: Number(t.assigneeId), dueTime: t.dueTime || null });
            }
          });
          if (!forms.length) { toast('没有可派发的已选待办', 'err'); break; }
          const r = await api('/api/todo/dispatch-batch?operatorId=' + user.id, { method: 'POST', body: forms });
          toast('已确认派发 ' + r.count + ' 条，负责人已收到站内信');
          state.queueSelected.clear();
          await refreshQueueView();
          break;
        }
        case 'queue-check':
          if (el.checked) state.queueSelected.add(Number(id));
          else state.queueSelected.delete(Number(id));
          updateQueueBar();
          break;
        case 'queue-select-all': {
          const drafts = (state.todoRecords || []).filter(confirmableDraft);
          drafts.forEach((t) => {
            if (el.checked) state.queueSelected.add(Number(t.id));
            else state.queueSelected.delete(Number(t.id));
          });
          $$('#view .queue-row .queue-check').forEach((cb) => { cb.checked = el.checked; });
          updateQueueBar();
          break;
        }
        case 'queue-clear':
          state.queueSelected.clear();
          $$('#view .queue-row .queue-check').forEach((cb) => { cb.checked = false; });
          updateQueueBar();
          break;
        case 'todo-sort': {
          const field = el.dataset.field;
          if (state.todoSort.field === field) {
            state.todoSort.dir = state.todoSort.dir === 'asc' ? 'desc' : 'asc';
          } else {
            state.todoSort.field = field;
            state.todoSort.dir = 'asc';
          }
          state.todoSort = TodoSort.normalize(state.todoSort);
          localStorage.setItem('todoSortField', state.todoSort.field);
          localStorage.setItem('todoSortDir', state.todoSort.dir);
          await renderTodos(true);
          break;
        }
        case 'todo-sort-dir':
          state.todoSort.dir = state.todoSort.dir === 'asc' ? 'desc' : 'asc';
          localStorage.setItem('todoSortDir', state.todoSort.dir);
          await renderTodos(true);
          break;
        case 'meeting-todo-sort-dir':
          state.meetingTodoSort.dir = state.meetingTodoSort.dir === 'asc' ? 'desc' : 'asc';
          if (state.meeting) await openMeeting(state.meeting.id);
          break;
        case 'inline-edit':
          openInlineEditor(el);
          break;
        case 'todo-more': {
          let actions = [];
          try {
            actions = JSON.parse(el.dataset.more || '[]');
          } catch (e) {
            actions = [];
          }
          openTodoMore(el, actions, Number(el.dataset.todoId));
          break;
        }
        case 'todo-tab':
          state.todoTab = el.dataset.tab;
          state.todoMeeting = null;
          state.queueSelected.clear();
          await renderTodos();
          break;
        case 'todo-view':
          state.todoView = el.dataset.view === 'list' ? 'list' : 'board';
          localStorage.setItem('todoView', state.todoView);
          await renderTodos();
          break;
        case 'todo-folder': {
          const meetingId = Number(el.dataset.meeting) || null;
          state.todoMeeting = meetingId;
          $$('#view .folder-item').forEach((b) => {
            b.classList.toggle('active', Number(b.dataset.meeting) === (meetingId || 0));
          });
          applyTodoFilter();
          break;
        }
        case 'batch-confirm':
          await openBatchConfirm(state.meetingTodos);
          break;
        case 'go-todos': {
          const fromDetail = state.view === 'detail' && state.meeting;
          const targetTab = el.dataset.tab;
          if (targetTab) {
            state.todoTab = targetTab;
            state.todoMeeting = null;
          } else if (fromDetail) {
            state.todoTab = isManagerUser() ? 'all' : 'mine';
            state.todoMeeting = state.meeting.id;
          } else {
            state.todoTab = null;
            state.todoMeeting = null;
          }
          await renderTodos();
          break;
        }
        case 'create-todo':
          openCreateTodoModal();
          break;
        case 'todo-status': {
          const status = el.dataset.status;
          if (status === 'CANCELLED') {
            confirmDanger('取消待办', '取消后负责人将不再看到这条任务，且不可恢复。确认取消？',
              () => doTodoStatus(id, status), '确认取消');
          } else {
            await doTodoStatus(id, status);
          }
          break;
        }
        case 'scan-overdue': {
          const r = await api('/api/todo/scan-overdue?operatorId=' + user.id, { method: 'POST' });
          toast('扫描完成，' + r.count + ' 条待办转为逾期');
          await refreshTodoView();
          break;
        }
        case 'add-user':
          openUserModal();
          break;
        case 'edit-user':
          openUserModal(id);
          break;
        case 'add-dept':
          openDeptModal();
          break;
        case 'edit-dept':
          openDeptModal(id);
          break;
        case 'delete-dept': {
          const dept = state.depts.find((d) => Number(d.id) === Number(id));
          confirmDanger('删除部门', `确认删除「${dept ? dept.name : id}」？部门下还有子部门或员工时会被拒绝。`, async () => {
            await api('/api/dept/' + id + '?operatorId=' + user.id, { method: 'DELETE' });
            toast('部门已删除');
            await loadDepts();
            await renderOrg();
          }, '确认删除');
          break;
        }
        case 'filter-dept':
          state.filterDept = Number(el.dataset.dept) || null;
          await renderOrg();
          break;
        case 'open-notify': {
          const notifyId = id;
          const bizType = String(el.dataset.bizType || '').toUpperCase();
          const bizId = Number(el.dataset.bizId || 0);
          if (el.dataset.read === '1') {
            await api('/api/notify/' + notifyId + '/read?userId=' + user.id, { method: 'POST' }).catch(() => {});
            await refreshUnread();
          }
          if (bizType === 'MEETING' && bizId) {
            await openMeeting(bizId);
            break;
          }
          if (bizType === 'TODO' && bizId) {
            const todo = await api('/api/todo/' + bizId);
            if (todo && todo.meetingId) {
              await openMeeting(todo.meetingId, { type: 'todo', id: bizId });
            } else {
              toast('该待办未关联会议');
            }
            break;
          }
          if (bizType === 'MINUTES' && bizId) {
            const minutes = await api('/api/minutes/' + bizId);
            if (minutes && minutes.meetingId) {
              await openMeeting(minutes.meetingId, { type: 'minutes', id: bizId });
            } else {
              toast('该纪要未关联会议');
            }
            break;
          }
          toast('该消息没有可跳转的记录');
          break;
        }
        case 'mark-read':
          await api('/api/notify/' + id + '/read?userId=' + user.id, { method: 'POST' });
          await renderNotify();
          await refreshUnread();
          break;
        case 'read-all':
          await api('/api/notify/read-all?userId=' + user.id, { method: 'POST' });
          toast('已全部标为已读');
          await renderNotify();
          await refreshUnread();
          break;
        default:
          break;
      }
    } catch (err) {
      toast(friendlyError(err), 'err');
    } finally {
      if (btn) btn.disabled = false;
    }
  }

  function bindGlobalSearch() {
    const trigger = $('#searchTrigger');
    if (trigger) trigger.onclick = openSearchPalette;
    document.addEventListener('keydown', (e) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        openSearchPalette();
      }
    });
  }

  function openSearchPalette() {
    if ($('#searchPalette')) return;
    const root = document.createElement('div');
    root.id = 'searchPalette';
    root.className = 'search-palette';
    root.innerHTML = `
      <div class="sp-mask"></div>
      <div class="sp-panel" role="dialog" aria-modal="true" aria-label="全局检索">
        <div class="sp-head"><span>全局检索</span><span class="sp-hint">ESC 关闭</span></div>
        <input id="spInput" placeholder="搜索会议、纪要、待办、转写…" autocomplete="off">
        <div class="sp-results" id="spResults"><div class="sp-empty">输入关键词开始检索</div></div>
      </div>`;
    document.body.appendChild(root);
    const close = () => root.remove();
    root.querySelector('.sp-mask').onclick = close;
    root.addEventListener('keydown', (e) => { if (e.key === 'Escape') close(); });
    const input = root.querySelector('#spInput');
    const results = root.querySelector('#spResults');

    const render = (data) => {
      const groups = [['meetings', '会议'], ['minutes', '纪要'], ['todos', '待办'], ['files', '转写']];
      const html = groups.map(([key, label]) => {
        const list = data[key] || [];
        if (!list.length) return '';
        return `<div class="sp-group"><div class="sp-group-title">${label}</div>${list.map((item) => `
          <button type="button" class="sp-item" data-meeting="${item.meetingId || ''}"
            data-type="${item.type}" data-id="${item.id}">
            <span class="sp-title">${esc(item.title || item.meetingTitle || '')}</span>
            <span class="sp-snippet">${esc(item.snippet || '')}</span>
          </button>`).join('')}</div>`;
      }).join('');
      results.innerHTML = html || '<div class="sp-empty">没有匹配结果</div>';
      results.querySelectorAll('.sp-item').forEach((btn) => {
        btn.onclick = () => {
          close();
          const id = Number(btn.dataset.meeting);
          if (id) openMeeting(id, { type: btn.dataset.type, id: Number(btn.dataset.id) });
          else toast('该结果未关联会议');
        };
      });
    };

    let timer = null;
    input.addEventListener('input', () => {
      clearTimeout(timer);
      const kw = input.value.trim();
      if (!kw) {
        results.innerHTML = '<div class="sp-empty">输入关键词开始检索</div>';
        return;
      }
      timer = setTimeout(async () => {
        try {
          const data = await api('/api/search?keyword=' + encodeURIComponent(kw) + '&limit=5');
          render(data);
        } catch (e) {
          results.innerHTML = `<div class="sp-empty">检索失败：${esc(e.message)}</div>`;
        }
      }, 200);
    });
    input.focus();
  }

  async function init() {
    $('#userName').textContent = user.name;
    $('#avatar').textContent = (user.name || '?').slice(0, 1);
    $('#userRole').textContent = (user.deptName || '—') + ' · ' + (ROLE[user.role] || user.role);
    $('#logoutBtn').onclick = () => {
      localStorage.removeItem('meetingUser');
      location.href = '/index.html';
    };
    const aiStatusBtn = $('#aiStatusBtn');
    if (aiStatusBtn) {
      aiStatusBtn.onclick = openAiSettings;
      aiStatusBtn.onkeydown = (e) => {
        if (e.key === 'Enter' || e.key === ' ') {
          e.preventDefault();
          openAiSettings();
        }
      };
    }
    $$('.nav-item').forEach((b) => {
      b.onclick = () => setView(b.dataset.view);
    });
    $('#view').addEventListener('click', onViewClick);
    document.addEventListener('click', (e) => {
      const btn = e.target.closest('.todo-more-popover [data-act]');
      if (!btn) return;
      closeTodoMore();
      handleViewAction(btn);
    });
    document.addEventListener('change', (e) => {
      if (e.target.id !== 'meetingTodoSortField') return;
      state.meetingTodoSort.field = e.target.value;
      if (state.meeting) openMeeting(state.meeting.id);
    });
    bindTaskDock();
    bindGlobalSearch();
    window.addEventListener('hashchange', async () => {
      const raw = location.hash.replace('#', '');
      if (!raw) return;
      if (raw.startsWith('meeting/')) {
        const id = Number(raw.split('/')[1].split('?')[0]);
        if (state.view !== 'detail' || !state.meeting || Number(state.meeting.id) !== id) {
          await openMeeting(id);
        }
      } else {
        if (state.view === raw) return;
        await setView(raw);
      }
    });
    window.addEventListener('beforeunload', (e) => {
      if (state.minutesDirty) {
        e.preventDefault();
        e.returnValue = '';
      }
      if (state.recording) {
        state.recording.stream.getTracks().forEach((t) => t.stop());
      }
      stopTaskPoller();
      state.tasks.forEach((t) => {
        if (t.removeTimer) clearTimeout(t.removeTimer);
      });
      cleanupModalRoot();
    });

    try {
      await Promise.all([loadUsers(), loadDepts(), loadAiStatus()]);
    } catch (e) {
      toast('加载基础数据失败：' + e.message, 'err');
    }

    const hash = location.hash.replace('#', '');
    const query = new URLSearchParams(location.search);
    const tab = query.get('tab');
    if (['mine', 'draft', 'all'].includes(tab)) state.todoTab = tab;
    if (hash.indexOf('meeting/') === 0) {
      await openMeeting(Number(hash.split('/')[1]));
    } else {
      await setView(hash || 'home');
    }
    // 页面刷新/重新进入时恢复后台正在跑的任务；任务本身不依赖当前页面
    await restoreRunningTasks();
    refreshUnread();
    setInterval(refreshUnread, 30000);
  }

  async function setView(view) {
    closeTodoMore();
    closeInlineEditor();
    if (view === 'home') return renderHome();
    if (view === 'meetings') return renderMeetings();
    if (view === 'todos') return renderTodos();
    if (view === 'org') return renderOrg();
    if (view === 'notify') return renderNotify();
    // 未知 hash（手输/旧链接）回工作台，避免主区域空白
    return renderHome();
  }

  init();
})();
