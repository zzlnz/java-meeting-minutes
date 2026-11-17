/**
 * 待办排序纯函数模块（浏览器 + Node 单元测试共用）
 * 排序字段：due（截止日期，默认）、assignee（负责人）、priority（重要度）、source（来源）
 * 相同字段值通过稳定排序聚合在一起；字段值缺失的条目始终排在最后。
 */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) {
    module.exports = factory();
  } else {
    root.TodoSort = factory();
  }
})(typeof self !== 'undefined' ? self : this, function () {
  const FIELDS = ['due', 'assignee', 'priority', 'source'];
  const FIELD_LABELS = {
    due: '截止日期',
    assignee: '负责人',
    priority: '重要度',
    source: '来源'
  };
  const PRIORITY_RANK = { HIGH: 0, NORMAL: 1, LOW: 2 };
  const SOURCE_RANK = { AI: 0, MANUAL: 1 };

  function normalize(sort) {
    const field = sort && FIELDS.includes(sort.field) ? sort.field : 'due';
    const dir = sort && sort.dir === 'desc' ? 'desc' : 'asc';
    return { field, dir };
  }

  function isMissing(value) {
    return value === null || value === undefined || value === '';
  }

  function valueOf(todo, field) {
    if (!todo) return null;
    if (field === 'due') return isMissing(todo.dueTime) ? null : String(todo.dueTime);
    if (field === 'assignee') {
      if (todo.assigneeId === null || todo.assigneeId === undefined) return null;
      return String(todo.assigneeName || '').trim() || ('#' + todo.assigneeId);
    }
    if (field === 'priority') return PRIORITY_RANK[todo.priority] === undefined ? null : PRIORITY_RANK[todo.priority];
    if (field === 'source') return SOURCE_RANK[todo.source] === undefined ? null : SOURCE_RANK[todo.source];
    return null;
  }

  /** 同组内固定用截止日期、id 兜底，保证多次排序结果稳定 */
  function tieBreak(a, b) {
    const ad = isMissing(a.dueTime) ? '9999-12-31 23:59:59' : String(a.dueTime);
    const bd = isMissing(b.dueTime) ? '9999-12-31 23:59:59' : String(b.dueTime);
    const byDue = ad.localeCompare(bd);
    if (byDue) return byDue;
    return Number(a.id || 0) - Number(b.id || 0);
  }

  function compare(a, b, sort) {
    const s = normalize(sort);
    const dir = s.dir === 'desc' ? -1 : 1;
    const av = valueOf(a, s.field);
    const bv = valueOf(b, s.field);
    const aMissing = av === null;
    const bMissing = bv === null;

    // 缺失值不参与升降序反转，始终排在最后
    if (aMissing && bMissing) return tieBreak(a, b);
    if (aMissing) return 1;
    if (bMissing) return -1;

    let result = 0;
    if (s.field === 'due' || s.field === 'assignee') {
      result = String(av).localeCompare(String(bv), 'zh-CN');
    } else {
      result = Number(av) - Number(bv);
    }
    if (result !== 0) return result * dir;
    return tieBreak(a, b);
  }

  function sortTodos(list, sort) {
    return (list || []).slice().sort((a, b) => compare(a, b, sort));
  }

  /** 用于列表/便签的分组视觉分隔：同负责人、同一天、同重要度、同来源为一组 */
  function groupKey(todo, field) {
    const f = normalize({ field }).field;
    if (!todo) return '';
    if (f === 'assignee') {
      return todo.assigneeId === null || todo.assigneeId === undefined
        ? 'unassigned' : 'assignee:' + todo.assigneeId;
    }
    if (f === 'due') {
      return isMissing(todo.dueTime) ? 'no-due' : String(todo.dueTime).slice(0, 10);
    }
    if (f === 'priority') return todo.priority || 'NORMAL';
    if (f === 'source') return todo.source || 'MANUAL';
    return '';
  }

  return { FIELDS, FIELD_LABELS, normalize, compare, sortTodos, groupKey };
});
