import { useMemo, useState } from 'react';
import {
  Building2,
  Check,
  ChevronDown,
  ChevronRight,
  Minus,
  Search,
  Users,
  X,
} from 'lucide-react';
import { cn } from '@/lib/utils';
import type { DeptTreeNode, UserVO } from '@/types/api';
import { Input } from '@/components/ui/input';

interface ParticipantPickerProps {
  deptTree: DeptTreeNode[];
  users: UserVO[];
  value: number[];
  onChange: (nextIds: number[]) => void;
  currentDeptId?: number | null;
}

interface TreeMetaNode {
  id: number;
  name: string;
  path: string;
  directUsers: UserVO[];
  subtreeUserIds: number[];
  children: TreeMetaNode[];
}

function buildDeptMeta(
  nodes: DeptTreeNode[],
  usersByDept: Map<number, UserVO[]>,
  parentPath = '',
): { tree: TreeMetaNode[]; byId: Map<number, TreeMetaNode>; matchedUserIds: Set<number> } {
  const byId = new Map<number, TreeMetaNode>();
  const matchedUserIds = new Set<number>();

  const walk = (node: DeptTreeNode, prefix: string): TreeMetaNode => {
    const path = prefix ? `${prefix} / ${node.name}` : node.name;
    const directUsers = usersByDept.get(node.id) ?? [];
    directUsers.forEach((u) => matchedUserIds.add(u.id));

    const children = (node.children ?? []).map((child) => walk(child, path));
    const idSet = new Set<number>();
    directUsers.forEach((u) => idSet.add(u.id));
    children.forEach((c) => c.subtreeUserIds.forEach((uid) => idSet.add(uid)));

    const meta: TreeMetaNode = {
      id: node.id,
      name: node.name,
      path,
      directUsers,
      subtreeUserIds: Array.from(idSet),
      children,
    };
    byId.set(node.id, meta);
    return meta;
  };

  const tree = (nodes ?? []).map((n) => walk(n, parentPath));
  return { tree, byId, matchedUserIds };
}

function collectAllExpandableIds(nodes: TreeMetaNode[]): number[] {
  const ids: number[] = [];
  const walk = (node: TreeMetaNode) => {
    if (node.directUsers.length > 0 || node.children.length > 0) {
      ids.push(node.id);
    }
    node.children.forEach(walk);
  };
  nodes.forEach(walk);
  return ids;
}

function TriStateCheckbox({
  checkedCount,
  totalCount,
  disabled,
  onToggle,
  ariaLabel,
}: {
  checkedCount: number;
  totalCount: number;
  disabled?: boolean;
  onToggle: () => void;
  ariaLabel: string;
}) {
  const allChecked = totalCount > 0 && checkedCount === totalCount;
  const partialChecked = checkedCount > 0 && checkedCount < totalCount;

  return (
    <button
      type="button"
      disabled={disabled}
      aria-label={ariaLabel}
      aria-checked={allChecked ? 'true' : partialChecked ? 'mixed' : 'false'}
      role="checkbox"
      onClick={(e) => {
        e.stopPropagation();
        if (!disabled) onToggle();
      }}
      className={cn(
        'flex h-4 w-4 shrink-0 items-center justify-center rounded-[5px] border transition-all',
        disabled
          ? 'cursor-not-allowed border-[var(--line)] bg-[var(--surface)] opacity-45'
          : allChecked || partialChecked
            ? 'cursor-pointer border-[var(--accent)] bg-[var(--accent)] text-white shadow-xs'
            : 'cursor-pointer border-[var(--line-strong)] bg-[var(--surface)] hover:border-[var(--accent)]',
      )}
    >
      {allChecked && <Check className="h-3 w-3 stroke-[2.6]" />}
      {partialChecked && <Minus className="h-3 w-3 stroke-[2.6]" />}
    </button>
  );
}

export function ParticipantPicker({
  deptTree,
  users,
  value,
  onChange,
  currentDeptId,
}: ParticipantPickerProps) {
  const [keyword, setKeyword] = useState('');
  const [collapsedIds, setCollapsedIds] = useState<Set<number>>(() => new Set());
  const [showAllChips, setShowAllChips] = useState(false);

  const selectedSet = useMemo(() => new Set(value), [value]);

  const {
    treeMeta,
    deptMetaMap,
    unassignedUsers,
    userMap,
    userPathMap,
    allExpandableIds,
  } = useMemo(() => {
    const uMap = new Map<number, UserVO>();
    const usersByDept = new Map<number, UserVO[]>();

    users.forEach((u) => {
      uMap.set(u.id, u);
      if (u.deptId != null) {
        const list = usersByDept.get(u.deptId) ?? [];
        list.push(u);
        usersByDept.set(u.deptId, list);
      }
    });

    const { tree, byId, matchedUserIds } = buildDeptMeta(deptTree, usersByDept);
    const unassigned = users.filter((u) => !matchedUserIds.has(u.id));

    const pathMap = new Map<number, string>();
    byId.forEach((node) => {
      node.directUsers.forEach((u) => {
        pathMap.set(u.id, node.path);
      });
    });
    unassigned.forEach((u) => {
      if (u.deptName) pathMap.set(u.id, u.deptName);
    });

    return {
      treeMeta: tree,
      deptMetaMap: byId,
      unassignedUsers: unassigned,
      userMap: uMap,
      userPathMap: pathMap,
      allExpandableIds: collectAllExpandableIds(tree),
    };
  }, [deptTree, users]);

  const currentDeptSubtreeIds = useMemo(() => {
    if (currentDeptId == null) return [];
    const node = deptMetaMap.get(currentDeptId);
    if (node) return node.subtreeUserIds;
    return users.filter((u) => u.deptId === currentDeptId).map((u) => u.id);
  }, [currentDeptId, deptMetaMap, users]);

  const normalizedKw = keyword.trim().toLowerCase();

  // 搜索过滤：命中部门名则保留整个部门，否则按人员姓名/账号过滤并向上保留有匹配后代的祖先节点
  const filteredTree = useMemo(() => {
    if (!normalizedKw) return treeMeta;

    const filterNode = (node: TreeMetaNode): TreeMetaNode | null => {
      const deptMatched =
        node.name.toLowerCase().includes(normalizedKw) ||
        node.path.toLowerCase().includes(normalizedKw);

      if (deptMatched) {
        return node;
      }

      const matchedDirect = node.directUsers.filter(
        (u) =>
          u.name.toLowerCase().includes(normalizedKw) ||
          u.account.toLowerCase().includes(normalizedKw) ||
          (u.deptName && u.deptName.toLowerCase().includes(normalizedKw)),
      );
      const matchedChildren = node.children
        .map(filterNode)
        .filter((c): c is TreeMetaNode => c !== null);

      if (matchedDirect.length === 0 && matchedChildren.length === 0) {
        return null;
      }

      const idSet = new Set<number>();
      matchedDirect.forEach((u) => idSet.add(u.id));
      matchedChildren.forEach((c) => c.subtreeUserIds.forEach((id) => idSet.add(id)));

      return {
        ...node,
        directUsers: matchedDirect,
        children: matchedChildren,
        subtreeUserIds: Array.from(idSet),
      };
    };

    return treeMeta.map(filterNode).filter((n): n is TreeMetaNode => n !== null);
  }, [treeMeta, normalizedKw]);

  const filteredUnassigned = useMemo(() => {
    if (!normalizedKw) return unassignedUsers;
    if ('未分配部门'.includes(normalizedKw)) return unassignedUsers;
    return unassignedUsers.filter(
      (u) =>
        u.name.toLowerCase().includes(normalizedKw) ||
        u.account.toLowerCase().includes(normalizedKw) ||
        (u.deptName && u.deptName.toLowerCase().includes(normalizedKw)),
    );
  }, [unassignedUsers, normalizedKw]);

  const toggleUser = (uid: number) => {
    if (selectedSet.has(uid)) {
      onChange(value.filter((id) => id !== uid));
    } else {
      onChange([...value, uid]);
    }
  };

  const toggleBatch = (targetIds: number[]) => {
    if (targetIds.length === 0) return;
    const allSelected = targetIds.every((id) => selectedSet.has(id));
    if (allSelected) {
      const removeSet = new Set(targetIds);
      onChange(value.filter((id) => !removeSet.has(id)));
    } else {
      const next = new Set(value);
      targetIds.forEach((id) => next.add(id));
      onChange(Array.from(next));
    }
  };

  const toggleExpand = (deptId: number) => {
    setCollapsedIds((prev) => {
      const next = new Set(prev);
      if (next.has(deptId)) next.delete(deptId);
      else next.add(deptId);
      return next;
    });
  };

  const allCollapsed =
    allExpandableIds.length > 0 && allExpandableIds.every((id) => collapsedIds.has(id));

  const toggleExpandAll = () => {
    if (allCollapsed) {
      setCollapsedIds(new Set());
    } else {
      setCollapsedIds(new Set(allExpandableIds));
    }
  };

  const selectedUsers = useMemo(
    () => value.map((id) => userMap.get(id)).filter((u): u is UserVO => Boolean(u)),
    [value, userMap],
  );

  const visibleChips = showAllChips ? selectedUsers : selectedUsers.slice(0, 5);
  const hiddenChipCount = Math.max(0, selectedUsers.length - visibleChips.length);

  const renderUserCard = (u: UserVO) => {
    const checked = selectedSet.has(u.id);
    const roleTag = u.role === 'ADMIN' ? '管' : u.role === 'MANAGER' ? '主' : null;
    return (
      <label
        key={u.id}
        className={cn(
          'flex items-center gap-1.5 rounded-lg border px-2 py-1 text-xs transition-all cursor-pointer select-none',
          checked
            ? 'border-[var(--accent)]/45 bg-[var(--accent-soft)]/55 text-[var(--ink)]'
            : 'border-transparent bg-[var(--surface)]/75 text-[var(--ink-2)] hover:border-[var(--line)] hover:bg-[var(--surface)]',
        )}
      >
        <input
          type="checkbox"
          checked={checked}
          onChange={() => toggleUser(u.id)}
          className="h-3.5 w-3.5 shrink-0 accent-[var(--accent)] cursor-pointer"
        />
        <span className="flex h-4.5 w-4.5 shrink-0 items-center justify-center rounded-full bg-[var(--accent-soft)] text-[10px] font-semibold text-[var(--accent)]">
          {u.name.slice(0, 1)}
        </span>
        <span className="min-w-0 flex-1 truncate font-medium text-[var(--ink)]">{u.name}</span>
        {roleTag && (
          <span
            title={u.role === 'ADMIN' ? '管理员' : '部门负责人'}
            className="shrink-0 rounded bg-[var(--surface-subtle)] px-1 py-0.5 text-[9.5px] font-medium text-[var(--muted)]"
          >
            {roleTag}
          </span>
        )}
      </label>
    );
  };

  const renderDeptNode = (node: TreeMetaNode, depth = 0) => {
    const totalCount = node.subtreeUserIds.length;
    const checkedCount = node.subtreeUserIds.reduce(
      (acc, id) => (selectedSet.has(id) ? acc + 1 : acc),
      0,
    );
    const hasChildren = node.children.length > 0;
    const hasContent = hasChildren || node.directUsers.length > 0;
    const isExpanded = normalizedKw.length > 0 || !collapsedIds.has(node.id);
    const allChecked = totalCount > 0 && checkedCount === totalCount;

    return (
      <div key={node.id} className={cn(depth > 0 && 'border-l border-[var(--line)] pl-2.5')}>
        <div
          onClick={() => hasContent && toggleExpand(node.id)}
          className={cn(
            'flex items-center gap-2 rounded-lg px-2 py-1 transition-colors',
            hasContent ? 'cursor-pointer hover:bg-[var(--surface)]/80' : 'opacity-70',
          )}
        >
          <button
            type="button"
            tabIndex={-1}
            disabled={!hasContent}
            aria-label={isExpanded ? `收起${node.name}` : `展开${node.name}`}
            className="flex h-4 w-4 shrink-0 items-center justify-center text-[var(--muted)] disabled:opacity-0"
          >
            {hasContent &&
              (isExpanded ? (
                <ChevronDown className="h-3.5 w-3.5" />
              ) : (
                <ChevronRight className="h-3.5 w-3.5" />
              ))}
          </button>

          <TriStateCheckbox
            checkedCount={checkedCount}
            totalCount={totalCount}
            disabled={totalCount === 0}
            onToggle={() => toggleBatch(node.subtreeUserIds)}
            ariaLabel={`全选或取消${node.name}（${totalCount}人）`}
          />

          <span className="flex h-5 w-5 shrink-0 items-center justify-center rounded-md bg-[var(--surface)] text-[var(--muted)] border border-[var(--line)]">
            {hasChildren ? (
              <Building2 className="h-3 w-3 text-[var(--accent)]" />
            ) : (
              <Users className="h-3 w-3" />
            )}
          </span>

          <span className="min-w-0 flex-1 truncate text-xs font-semibold text-[var(--ink)]">
            {node.name}
          </span>

          {currentDeptId === node.id && (
            <span className="shrink-0 rounded-full bg-[var(--accent-soft)] px-1.5 py-0.5 text-[10px] font-medium text-[var(--accent)]">
              本部门
            </span>
          )}

          <span
            className={cn(
              'shrink-0 rounded-full px-2 py-0.5 text-[10.5px] font-medium',
              totalCount === 0
                ? 'text-[var(--muted-2)]'
                : allChecked
                  ? 'bg-[var(--accent-soft)] text-[var(--accent)]'
                  : checkedCount > 0
                    ? 'bg-[var(--surface)] text-[var(--ink-2)] border border-[var(--line)]'
                    : 'text-[var(--muted)]',
            )}
          >
            {totalCount === 0
              ? '0 人'
              : allChecked
                ? `全选 ${totalCount}/${totalCount}`
                : `${checkedCount}/${totalCount}`}
          </span>
        </div>

        {isExpanded && hasContent && (
          <div className="mt-0.5 ml-5 space-y-1 pb-0.5">
            {node.directUsers.length > 0 && (
              <div className="grid grid-cols-2 sm:grid-cols-3 gap-1">
                {node.directUsers.map(renderUserCard)}
              </div>
            )}
            {node.children.length > 0 && (
              <div className="space-y-1">
                {node.children.map((child) => renderDeptNode(child, depth + 1))}
              </div>
            )}
          </div>
        )}
      </div>
    );
  };

  const unassignedCheckedCount = unassignedUsers.reduce(
    (acc, u) => (selectedSet.has(u.id) ? acc + 1 : acc),
    0,
  );

  return (
    <div className="space-y-1.5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <label className="text-xs font-medium text-[var(--ink-2)]">
          参会人
          <span className="ml-1.5 text-[var(--muted)]">
            （已选 <strong className="font-semibold text-[var(--ink)]">{value.length}</strong> /{' '}
            {users.length} 人）
          </span>
        </label>

        <div className="flex flex-wrap items-center gap-2 text-xs">
          {allExpandableIds.length > 1 && !normalizedKw && (
            <button
              type="button"
              onClick={toggleExpandAll}
              className="text-[var(--muted)] hover:text-[var(--ink)] cursor-pointer"
            >
              {allCollapsed ? '全部展开' : '全部收起'}
            </button>
          )}
          <button
            type="button"
            onClick={() => onChange(users.map((u) => u.id))}
            className="text-[var(--accent)] hover:underline cursor-pointer"
          >
            全选
          </button>
          {currentDeptSubtreeIds.length > 0 && (
            <button
              type="button"
              onClick={() => {
                const next = new Set(value);
                currentDeptSubtreeIds.forEach((id) => next.add(id));
                onChange(Array.from(next));
              }}
              className="text-[var(--accent)] hover:underline cursor-pointer"
            >
              全选本部门
            </button>
          )}
          <button
            type="button"
            onClick={() => onChange([])}
            className="text-[var(--muted)] hover:underline cursor-pointer"
          >
            清空
          </button>
        </div>
      </div>

      {/* 已选人员胶囊预览 */}
      {selectedUsers.length > 0 && (
        <div className="flex flex-wrap items-center gap-1 rounded-xl border border-[var(--line)] bg-[var(--surface)]/70 px-2 py-1.5">
          {visibleChips.map((u) => {
            const deptPath = userPathMap.get(u.id);
            return (
              <span
                key={u.id}
                title={deptPath ? `${u.name} · ${deptPath}` : u.name}
                className="inline-flex items-center gap-1 rounded-full border border-[var(--line)] bg-[var(--surface-subtle)] pl-2 pr-1 py-0.5 text-[11px] leading-tight text-[var(--ink)]"
              >
                <span className="font-medium">{u.name}</span>
                {u.deptName && (
                  <span className="text-[10px] text-[var(--muted)]">· {u.deptName}</span>
                )}
                <button
                  type="button"
                  aria-label={`移除 ${u.name}`}
                  onClick={() => toggleUser(u.id)}
                  className="ml-0.5 inline-flex h-3.5 w-3.5 items-center justify-center rounded-full text-[var(--muted)] hover:bg-[var(--surface-hover)] hover:text-[var(--ink)] cursor-pointer"
                >
                  <X className="h-2.5 w-2.5" />
                </button>
              </span>
            );
          })}
          {hiddenChipCount > 0 && (
            <button
              type="button"
              onClick={() => setShowAllChips(true)}
              className="rounded-full bg-[var(--accent-soft)] px-2 py-0.5 text-[10.5px] font-medium text-[var(--accent)] hover:opacity-85 cursor-pointer"
            >
              +{hiddenChipCount}
            </button>
          )}
          {showAllChips && selectedUsers.length > 5 && (
            <button
              type="button"
              onClick={() => setShowAllChips(false)}
              className="rounded-full px-1.5 py-0.5 text-[10.5px] text-[var(--muted)] hover:text-[var(--ink)] cursor-pointer"
            >
              收起
            </button>
          )}
        </div>
      )}

      {/* 人员与部门快速搜索 */}
      <div className="relative">
        <Search className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-[var(--muted-2)]" />
        <Input
          value={keyword}
          onChange={(e) => setKeyword(e.target.value)}
          placeholder="搜索姓名、账号或部门/小组（支持按组一键勾选）…"
          className="h-8 pl-8 pr-8 text-xs"
        />
        {keyword && (
          <button
            type="button"
            aria-label="清空搜索"
            onClick={() => setKeyword('')}
            className="absolute right-2.5 top-1/2 -translate-y-1/2 text-[var(--muted)] hover:text-[var(--ink)] cursor-pointer"
          >
            <X className="h-3.5 w-3.5" />
          </button>
        )}
      </div>

      {/* 企业级部门/小组树选人容器 */}
      <div className="max-h-44 overflow-y-auto rounded-xl border border-[var(--line)] bg-[var(--surface-subtle)] p-1.5 space-y-1">
        {users.length === 0 ? (
          <div className="py-5 text-center text-xs text-[var(--muted)]">正在加载组织架构与员工列表…</div>
        ) : filteredTree.length === 0 && filteredUnassigned.length === 0 ? (
          <div className="py-5 text-center text-xs text-[var(--muted)]">
            未找到匹配的部门或员工
          </div>
        ) : (
          <>
            {filteredTree.map((node) => renderDeptNode(node, 0))}

            {filteredUnassigned.length > 0 && (
              <div className="pt-1">
                <div className="flex items-center gap-2 rounded-lg px-2 py-1.5">
                  <span className="h-4 w-4 shrink-0" />
                  <TriStateCheckbox
                    checkedCount={unassignedCheckedCount}
                    totalCount={unassignedUsers.length}
                    onToggle={() => toggleBatch(unassignedUsers.map((u) => u.id))}
                    ariaLabel="全选或取消未分配部门成员"
                  />
                  <span className="flex h-5 w-5 shrink-0 items-center justify-center rounded-md bg-[var(--surface)] text-[var(--muted)] border border-[var(--line)]">
                    <Users className="h-3 w-3" />
                  </span>
                  <span className="flex-1 text-xs font-semibold text-[var(--ink)]">
                    其他 / 未分配部门
                  </span>
                  <span className="text-[10.5px] text-[var(--muted)]">
                    {unassignedCheckedCount}/{unassignedUsers.length}
                  </span>
                </div>
                <div className="mt-1 ml-6 grid grid-cols-2 sm:grid-cols-3 gap-1.5 pb-1">
                  {filteredUnassigned.map(renderUserCard)}
                </div>
              </div>
            )}
          </>
        )}
      </div>
    </div>
  );
}
