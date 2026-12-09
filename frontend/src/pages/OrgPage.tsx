import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Building2, Pencil, Plus, Search, Trash2, UserPlus } from 'lucide-react';
import { toast } from 'sonner';
import { flattenDeptTree, orgApi } from '@/lib/api';
import { cn } from '@/lib/utils';
import { useAuthStore } from '@/stores/useAuthStore';
import { ROLE_LABELS, type DeptTreeNode, type UserVO } from '@/types/api';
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
import { Select } from '@/components/ui/select';
import { Skeleton } from '@/components/ui/skeleton';

export function OrgPage() {
  const user = useAuthStore((s) => s.user);
  const queryClient = useQueryClient();
  const isAdmin = user?.role === 'ADMIN';

  const [selectedDeptId, setSelectedDeptId] = useState<number | null>(null);
  const [keyword, setKeyword] = useState('');

  const [deptModal, setDeptModal] = useState<{
    open: boolean;
    editing: DeptTreeNode | null;
    parentId: number | null;
    name: string;
    sortOrder: string;
  }>({ open: false, editing: null, parentId: null, name: '', sortOrder: '0' });

  const [userModal, setUserModal] = useState<{
    open: boolean;
    editing: UserVO | null;
    name: string;
    account: string;
    password: string;
    role: string;
    deptId: string;
    email: string;
    status: string;
  }>({
    open: false,
    editing: null,
    name: '',
    account: '',
    password: '',
    role: 'EMPLOYEE',
    deptId: '',
    email: '',
    status: '1',
  });

  const [confirmDelete, setConfirmDelete] = useState<
    | { kind: 'dept'; item: DeptTreeNode }
    | { kind: 'user'; item: UserVO }
    | null
  >(null);

  const { data: deptTree = [], isLoading: loadingDepts } = useQuery({
    queryKey: ['org', 'deptTree'],
    queryFn: orgApi.deptTree,
  });

  const { data: usersPage, isLoading: loadingUsers } = useQuery({
    queryKey: ['org', 'users', selectedDeptId],
    queryFn: () => orgApi.userPage(1, 200, selectedDeptId),
  });

  const flatDepts = useMemo(() => flattenDeptTree(deptTree), [deptTree]);
  const users = useMemo(() => {
    const raw = usersPage?.records ?? [];
    const kw = keyword.trim().toLowerCase();
    if (!kw) return raw;
    return raw.filter(
      (u) =>
        u.name.toLowerCase().includes(kw) ||
        u.account.toLowerCase().includes(kw) ||
        (u.deptName || '').toLowerCase().includes(kw),
    );
  }, [usersPage?.records, keyword]);

  const invalidateOrg = () => {
    queryClient.invalidateQueries({ queryKey: ['org'] });
  };

  const saveDeptMutation = useMutation({
    mutationFn: async () => {
      if (!user) throw new Error('请先登录');
      if (!deptModal.name.trim()) throw new Error('请填写部门名称');
      const payload = {
        parentId: deptModal.parentId ?? 0,
        name: deptModal.name.trim(),
        sortOrder: Number(deptModal.sortOrder || 0),
        status: 1,
      };
      if (deptModal.editing) {
        await orgApi.updateDept(deptModal.editing.id, payload, user.id);
      } else {
        await orgApi.createDept(payload, user.id);
      }
    },
    onSuccess: () => {
      toast.success(deptModal.editing ? '部门已更新' : '部门已创建');
      setDeptModal((s) => ({ ...s, open: false }));
      invalidateOrg();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const saveUserMutation = useMutation({
    mutationFn: async () => {
      if (!user) throw new Error('请先登录');
      if (!userModal.name.trim()) throw new Error('请填写员工姓名');
      if (!userModal.account.trim()) throw new Error('请填写登录账号');
      const payload = {
        deptId: userModal.deptId ? Number(userModal.deptId) : null,
        name: userModal.name.trim(),
        account: userModal.account.trim(),
        password: userModal.password.trim() || undefined,
        role: userModal.role,
        email: userModal.email.trim() || undefined,
        status: Number(userModal.status || 1),
      };
      if (userModal.editing) {
        await orgApi.updateUser(userModal.editing.id, payload, user.id);
      } else {
        await orgApi.createUser(payload, user.id);
      }
    },
    onSuccess: () => {
      toast.success(userModal.editing ? '员工信息已更新' : '员工已创建');
      setUserModal((s) => ({ ...s, open: false }));
      invalidateOrg();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const deleteMutation = useMutation({
    mutationFn: async () => {
      if (!user || !confirmDelete) return;
      if (confirmDelete.kind === 'dept') {
        await orgApi.deleteDept(confirmDelete.item.id, user.id);
      } else {
        await orgApi.deleteUser(confirmDelete.item.id, user.id);
      }
    },
    onSuccess: () => {
      toast.success(confirmDelete?.kind === 'dept' ? '部门已删除' : '员工已删除');
      if (confirmDelete?.kind === 'dept' && selectedDeptId === confirmDelete.item.id) {
        setSelectedDeptId(null);
      }
      setConfirmDelete(null);
      invalidateOrg();
    },
    onError: (err: Error) => toast.error(err.message),
  });

  const renderDeptNode = (node: DeptTreeNode, depth = 0) => {
    const active = selectedDeptId === node.id;
    return (
      <div key={node.id}>
        <div
          onClick={() => setSelectedDeptId(node.id)}
          style={{ paddingLeft: `${12 + depth * 16}px` }}
          className={cn(
            'group flex items-center justify-between gap-2 rounded-xl pr-2.5 py-2 text-[13px] cursor-pointer transition-colors',
            active
              ? 'bg-[var(--accent-soft)] text-[var(--accent)] font-semibold'
              : 'text-[var(--ink-2)] hover:bg-[var(--surface-hover)] hover:text-[var(--ink)]',
          )}
        >
          <div className="flex items-center gap-2 min-w-0">
            <Building2 className="h-3.5 w-3.5 shrink-0 opacity-80" />
            <span className="truncate">{node.name}</span>
          </div>
          {isAdmin && (
            <div
              className="flex items-center gap-0.5 opacity-0 group-hover:opacity-100 transition-opacity shrink-0"
              onClick={(e) => e.stopPropagation()}
            >
              <button
                type="button"
                title="编辑部门"
                onClick={() =>
                  setDeptModal({
                    open: true,
                    editing: node,
                    parentId: node.parentId ?? 0,
                    name: node.name,
                    sortOrder: String(node.sortOrder ?? 0),
                  })
                }
                className="p-1 rounded-md hover:bg-[var(--surface)] text-[var(--muted)] hover:text-[var(--ink)] cursor-pointer"
              >
                <Pencil className="h-3 w-3" />
              </button>
              <button
                type="button"
                title="删除部门"
                onClick={() => setConfirmDelete({ kind: 'dept', item: node })}
                className="p-1 rounded-md hover:bg-[var(--surface)] text-[var(--muted)] hover:text-[var(--sys-red)] cursor-pointer"
              >
                <Trash2 className="h-3 w-3" />
              </button>
            </div>
          )}
        </div>
        {node.children?.map((child) => renderDeptNode(child, depth + 1))}
      </div>
    );
  };

  return (
    <div className="space-y-5">
      {/* 页头 */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4">
        <div>
          <h1 className="text-[26px] font-semibold tracking-tight text-[var(--ink)]">组织架构</h1>
          <p className="mt-1 text-[13.5px] text-[var(--muted)]">
            按部门筛选员工名录，成员姓名同步用于 ASR 转写人名对齐与待办指派
          </p>
        </div>
        {isAdmin && (
          <div className="flex items-center gap-2 flex-wrap">
            <Button
              variant="default"
              onClick={() =>
                setDeptModal({
                  open: true,
                  editing: null,
                  parentId: selectedDeptId ?? 0,
                  name: '',
                  sortOrder: '0',
                })
              }
            >
              <Plus className="h-4 w-4" />
              新增部门
            </Button>
            <Button
              variant="primary"
              onClick={() =>
                setUserModal({
                  open: true,
                  editing: null,
                  name: '',
                  account: '',
                  password: '',
                  role: 'EMPLOYEE',
                  deptId: selectedDeptId ? String(selectedDeptId) : '',
                  email: '',
                  status: '1',
                })
              }
            >
              <UserPlus className="h-4 w-4" />
              新增员工
            </Button>
          </div>
        )}
      </div>

      {/* 左右分栏：左部门树 + 右员工表格 */}
      <div className="grid grid-cols-1 lg:grid-cols-[280px_1fr] gap-5 items-start">
        <aside className="surface-card rounded-2xl p-3.5 space-y-2">
          <div className="px-2 py-1 text-xs font-semibold text-[var(--muted)]">部门结构</div>
          {loadingDepts ? (
            <div className="space-y-2 p-1">
              {[1, 2, 3].map((i) => (
                <Skeleton key={i} className="h-8 w-full" />
              ))}
            </div>
          ) : (
            <div className="space-y-0.5">
              <button
                type="button"
                onClick={() => setSelectedDeptId(null)}
                className={cn(
                  'w-full flex items-center gap-2 rounded-xl px-3 py-2 text-[13px] text-left cursor-pointer transition-colors',
                  selectedDeptId === null
                    ? 'bg-[var(--accent-soft)] text-[var(--accent)] font-semibold'
                    : 'text-[var(--ink-2)] hover:bg-[var(--surface-hover)]',
                )}
              >
                <Building2 className="h-3.5 w-3.5" />
                <span>全部部门</span>
              </button>
              {deptTree.map((n) => renderDeptNode(n, 0))}
            </div>
          )}
        </aside>

        <section className="surface-card rounded-2xl overflow-hidden">
          <div className="px-5 py-3.5 border-b border-[var(--line)] flex items-center justify-between gap-3 flex-wrap">
            <div className="text-[14.5px] font-semibold text-[var(--ink)]">
              员工名录{' '}
              <span className="text-xs font-normal text-[var(--muted)]">（{users.length} 人）</span>
            </div>
            <div className="relative w-56">
              <Search className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 h-3.5 w-3.5 text-[var(--muted)]" />
              <input
                value={keyword}
                onChange={(e) => setKeyword(e.target.value)}
                placeholder="搜索姓名或账号…"
                className="h-8.5 w-full rounded-full border border-[var(--line-strong)] bg-[var(--surface-subtle)] pl-8 pr-3 text-xs text-[var(--ink)] placeholder:text-[var(--muted-2)] focus:border-[var(--accent)] focus:outline-none"
              />
            </div>
          </div>

          {loadingUsers ? (
            <div className="p-5 space-y-2.5">
              {[1, 2, 3, 4].map((i) => (
                <Skeleton key={i} className="h-12 w-full" />
              ))}
            </div>
          ) : users.length === 0 ? (
            <div className="py-12 text-center text-xs text-[var(--muted)]">当前部门暂无员工</div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left border-collapse">
                <thead>
                  <tr className="border-b border-[var(--line)] bg-[var(--surface-subtle)] text-[11.5px] font-semibold text-[var(--muted)]">
                    <th className="py-3 pl-5 pr-3">姓名</th>
                    <th className="py-3 px-3">账号</th>
                    <th className="py-3 px-3">部门</th>
                    <th className="py-3 px-3">角色</th>
                    <th className="py-3 px-3">状态</th>
                    {isAdmin && <th className="py-3 pl-3 pr-5 text-right">操作</th>}
                  </tr>
                </thead>
                <tbody className="divide-y divide-[var(--line)]">
                  {users.map((u) => (
                    <tr key={u.id} className="hover:bg-[var(--surface-hover)] transition-colors">
                      <td className="py-3 pl-5 pr-3">
                        <div className="flex items-center gap-2.5">
                          <span className="inline-flex h-7 w-7 items-center justify-center rounded-full bg-[var(--accent-soft)] text-xs font-semibold text-[var(--accent)] shrink-0">
                            {u.name.slice(0, 1)}
                          </span>
                          <div>
                            <div className="text-[13.5px] font-medium text-[var(--ink)]">
                              {u.name}
                            </div>
                            {u.email && (
                              <div className="text-[11px] text-[var(--muted)]">{u.email}</div>
                            )}
                          </div>
                        </div>
                      </td>
                      <td className="py-3 px-3 text-xs font-mono text-[var(--ink-2)]">
                        {u.account}
                      </td>
                      <td className="py-3 px-3 text-xs text-[var(--ink-2)]">
                        {u.deptName || '—'}
                      </td>
                      <td className="py-3 px-3">
                        <Badge tone={u.role === 'ADMIN' ? 'purple' : u.role === 'MANAGER' ? 'blue' : 'gray'}>
                          {ROLE_LABELS[u.role] || u.role}
                        </Badge>
                      </td>
                      <td className="py-3 px-3">
                        <Badge tone={u.status === 0 ? 'red' : 'green'}>
                          {u.status === 0 ? '已停用' : '在职'}
                        </Badge>
                      </td>
                      {isAdmin && (
                        <td className="py-3 pl-3 pr-5 text-right whitespace-nowrap">
                          <div className="inline-flex items-center gap-1">
                            <Button
                              size="sm"
                              variant="ghost"
                              onClick={() =>
                                setUserModal({
                                  open: true,
                                  editing: u,
                                  name: u.name,
                                  account: u.account,
                                  password: '',
                                  role: u.role,
                                  deptId: u.deptId != null ? String(u.deptId) : '',
                                  email: u.email || '',
                                  status: String(u.status ?? 1),
                                })
                              }
                            >
                              编辑
                            </Button>
                            <Button
                              size="sm"
                              variant="ghost"
                              onClick={() => setConfirmDelete({ kind: 'user', item: u })}
                            >
                              <Trash2 className="h-3.5 w-3.5 text-[var(--sys-red)]" />
                            </Button>
                          </div>
                        </td>
                      )}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      </div>

      {/* 部门弹窗 */}
      <Dialog open={deptModal.open} onOpenChange={(o) => setDeptModal((s) => ({ ...s, open: o }))}>
        <DialogContent className="w-[min(440px,92vw)]">
          <DialogHeader>
            <DialogTitle>{deptModal.editing ? '编辑部门' : '新增部门'}</DialogTitle>
            <DialogDescription>维护组织部门层级结构</DialogDescription>
          </DialogHeader>
          <div className="space-y-3.5">
            <div className="space-y-1.5">
              <label className="text-xs font-medium text-[var(--ink-2)]">上级部门</label>
              <Select
                value={String(deptModal.parentId ?? 0)}
                onValueChange={(v) =>
                  setDeptModal((s) => ({ ...s, parentId: Number(v || 0) }))
                }
                ariaLabel="上级部门"
                options={[
                  { value: '0', label: '无（顶级部门）' },
                  ...flatDepts
                    .filter((d) => !deptModal.editing || d.id !== deptModal.editing.id)
                    .map((d) => ({
                      value: String(d.id),
                      label: d.name,
                      indent: d.level,
                    })),
                ]}
              />
            </div>
            <div className="space-y-1.5">
              <label className="text-xs font-medium text-[var(--ink-2)]">部门名称</label>
              <Input
                value={deptModal.name}
                onChange={(e) => setDeptModal((s) => ({ ...s, name: e.target.value }))}
                placeholder="例如：研发中心"
                autoFocus
              />
            </div>
            <div className="space-y-1.5">
              <label className="text-xs font-medium text-[var(--ink-2)]">排序号</label>
              <Input
                type="number"
                value={deptModal.sortOrder}
                onChange={(e) => setDeptModal((s) => ({ ...s, sortOrder: e.target.value }))}
              />
            </div>
          </div>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setDeptModal((s) => ({ ...s, open: false }))}>
              取消
            </Button>
            <Button
              variant="primary"
              disabled={saveDeptMutation.isPending}
              onClick={() => saveDeptMutation.mutate()}
            >
              {saveDeptMutation.isPending ? '保存中…' : '保存'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 员工弹窗 */}
      <Dialog open={userModal.open} onOpenChange={(o) => setUserModal((s) => ({ ...s, open: o }))}>
        <DialogContent className="w-[min(480px,94vw)]">
          <DialogHeader>
            <DialogTitle>{userModal.editing ? '编辑员工' : '新增员工'}</DialogTitle>
            <DialogDescription>
              {userModal.editing ? '密码留空则保持原密码不变' : '密码留空时默认初始密码为 123456'}
            </DialogDescription>
          </DialogHeader>
          <div className="space-y-3">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div className="space-y-1.5">
                <label className="text-xs font-medium text-[var(--ink-2)]">姓名</label>
                <Input
                  value={userModal.name}
                  onChange={(e) => setUserModal((s) => ({ ...s, name: e.target.value }))}
                  placeholder="真实姓名"
                  autoFocus
                />
              </div>
              <div className="space-y-1.5">
                <label className="text-xs font-medium text-[var(--ink-2)]">登录账号</label>
                <Input
                  value={userModal.account}
                  onChange={(e) => setUserModal((s) => ({ ...s, account: e.target.value }))}
                  placeholder="例如：zhaomin"
                />
              </div>
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div className="space-y-1.5">
                <label className="text-xs font-medium text-[var(--ink-2)]">所属部门</label>
                <Select
                  value={userModal.deptId}
                  onValueChange={(v) => setUserModal((s) => ({ ...s, deptId: v }))}
                  ariaLabel="所属部门"
                  placeholder="暂不分配"
                  options={[
                    { value: '', label: '暂不分配' },
                    ...flatDepts.map((d) => ({
                      value: String(d.id),
                      label: d.name,
                      indent: d.level,
                    })),
                  ]}
                />
              </div>
              <div className="space-y-1.5">
                <label className="text-xs font-medium text-[var(--ink-2)]">角色</label>
                <Select
                  value={userModal.role}
                  onValueChange={(v) => setUserModal((s) => ({ ...s, role: v }))}
                  ariaLabel="角色"
                  options={[
                    { value: 'EMPLOYEE', label: '员工' },
                    { value: 'MANAGER', label: '部门经理' },
                    { value: 'ADMIN', label: '管理员' },
                  ]}
                />
              </div>
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div className="space-y-1.5">
                <label className="text-xs font-medium text-[var(--ink-2)]">密码</label>
                <Input
                  type="password"
                  value={userModal.password}
                  onChange={(e) => setUserModal((s) => ({ ...s, password: e.target.value }))}
                  placeholder={userModal.editing ? '留空不修改' : '默认 123456'}
                />
              </div>
              <div className="space-y-1.5">
                <label className="text-xs font-medium text-[var(--ink-2)]">邮箱</label>
                <Input
                  value={userModal.email}
                  onChange={(e) => setUserModal((s) => ({ ...s, email: e.target.value }))}
                  placeholder="可选"
                />
              </div>
            </div>
          </div>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setUserModal((s) => ({ ...s, open: false }))}>
              取消
            </Button>
            <Button
              variant="primary"
              disabled={saveUserMutation.isPending}
              onClick={() => saveUserMutation.mutate()}
            >
              {saveUserMutation.isPending ? '保存中…' : '保存'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 删除确认弹窗 */}
      <Dialog open={!!confirmDelete} onOpenChange={(o) => !o && setConfirmDelete(null)}>
        <DialogContent className="w-[min(420px,92vw)]">
          <DialogHeader>
            <DialogTitle>
              {confirmDelete?.kind === 'dept' ? '删除部门' : '删除员工'}
            </DialogTitle>
            <DialogDescription>此操作不可恢复</DialogDescription>
          </DialogHeader>
          <p className="text-[13.5px] text-[var(--ink-2)]">
            {confirmDelete?.kind === 'dept'
              ? `确认删除部门「${confirmDelete.item.name}」？部门下仍有子部门或员工时会被拒绝。`
              : `确认删除员工「${confirmDelete?.item.name}」？`}
          </p>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setConfirmDelete(null)}>
              取消
            </Button>
            <Button
              variant="danger"
              disabled={deleteMutation.isPending}
              onClick={() => deleteMutation.mutate()}
            >
              确认删除
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
